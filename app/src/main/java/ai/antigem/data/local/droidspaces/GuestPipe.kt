package ai.antigem.data.local.droidspaces

import ai.antigem.data.local.waitForCompat

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import java.security.SecureRandom
import java.util.Timer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.SocketFactory
import kotlin.concurrent.schedule
import kotlin.concurrent.thread
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request

/**
 * One HTTP/2 session, including concurrent editor requests, on the two pipes of one Linux
 * process. The .invalid URL is a routing label. No DNS query, network connect or host proxy.
 */
internal class GuestPipe private constructor(
    private val process: Process,
    private val onClosed: (GuestPipe) -> Unit
) : Closeable {
    private val closed = AtomicBoolean()
    private val claimed = AtomicBoolean()
    private val secret = randomHex(32)
    private val challenge = randomHex(16)
    val online get() = !closed.get()
    private val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

    // OkHttp's HTTP/2 implementation handles framing, flow control, stream cancellation,
    // heartbeats and per-stream timeouts. Never open another socket if this process dies.
    private inner class PipeSocket : Socket() {
        private var connected = false
        override fun connect(endpoint: SocketAddress, timeout: Int) {
            if (endpoint != InetSocketAddress(loopback, 80) || !online || connected)
                throw IOException("Unexpected guest endpoint")
            connected = true
        }
        override fun connect(endpoint: SocketAddress) = connect(endpoint, 0)
        override fun getInputStream() = process.inputStream
        override fun getOutputStream() = process.outputStream
        override fun getRemoteSocketAddress() = InetSocketAddress(loopback, 80)
        override fun getInetAddress(): InetAddress = loopback
        override fun getPort() = 80
        override fun setSoTimeout(timeout: Int) = Unit
        override fun getSoTimeout() = 0
        override fun isConnected() = connected && online
        override fun isClosed() = !online
        override fun isInputShutdown() = !online
        override fun isOutputShutdown() = !online
        override fun close() = this@GuestPipe.close()
    }

    private val factory = object : SocketFactory() {
        override fun createSocket(): Socket {
            if (!online || !claimed.compareAndSet(false, true)) throw IOException("Guest pipe unavailable")
            return PipeSocket()
        }
        private fun denied(): Socket = throw IOException("Guest has no TCP route")
        override fun createSocket(host: String, port: Int) = denied()
        override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int) = denied()
        override fun createSocket(host: InetAddress, port: Int) = denied()
        override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int) = denied()
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (hostname != HOST) throw java.net.UnknownHostException()
                return listOf(loopback)
            }
        })
        .socketFactory(factory)
        .protocols(listOf(Protocol.H2_PRIOR_KNOWLEDGE))
        .connectionPool(ConnectionPool(1, 24, TimeUnit.HOURS))
        .pingInterval(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val url = chain.request().url
            if (!online || url.host != HOST || url.port != 80 || url.scheme != "http" ||
                url.username.isNotEmpty() || url.password.isNotEmpty() || !url.encodedPath.startsWith("/api/"))
                throw IOException("Not a guest IDE request")
            chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer $secret").build())
        }.build()

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        // Never block a Compose callback or an OkHttp lock waiting for the guest to exit.
        thread(isDaemon = true, name = "DS IDE close") {
            try {
                client.dispatcher.cancelAll()
                runCatching { process.outputStream.close() }
                if (!runCatching { process.waitForCompat(2, TimeUnit.SECONDS) }.getOrDefault(false))
                    process.destroy()
                runCatching { process.inputStream.close() }
                runCatching { process.errorStream.close() }
            } finally { onClosed(this) }
        }
    }

    private fun start(file: File?, verify: (String, String) -> Boolean) {
        thread(isDaemon = true, name = "DS IDE lifetime") {
            try { process.waitFor() } finally { close() }
        }
        // Limit a stalled su approval, binary transfer or handshake even if a pipe write blocks.
        val watchdog = Timer("DS IDE startup", true)
        watchdog.schedule(60_000L) { process.destroy() }
        try {
            val stream = process.outputStream
            file?.inputStream()?.use { it.copyTo(stream, 65536) }
            stream.write((secret + challenge).toByteArray(Charsets.US_ASCII))
            stream.flush()
            val request = Request.Builder().url("$URL/api/health").build()
            client.newCall(request).execute().use { reply ->
                val body = reply.body?.source() ?: throw IOException("Missing guest identity")
                if (!reply.isSuccessful || body.request(2049) || !verify(body.readUtf8(), challenge) || !online)
                    throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
            }
        } finally { watchdog.cancel() }
    }

    companion object {
        private const val HOST = "ide.droidspaces.invalid"
        const val URL = "http://$HOST"
        private val random = SecureRandom()
        private fun randomHex(size: Int) = ByteArray(size).also(random::nextBytes)
            .joinToString("") { "%02x".format(it) }

        fun open(process: Process, file: File?, verify: (String, String) -> Boolean,
                 onClosed: (GuestPipe) -> Unit): GuestPipe {
            val pipe = try { GuestPipe(process, onClosed) }
            catch (e: Throwable) { process.destroy(); throw e }
            try {
                pipe.start(file, verify)
                return pipe
            } catch (e: Throwable) {
                pipe.close()
                throw e
            }
        }
    }
}
