package ai.antigem.data.remote.core

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared client for media and artifacts fetched from ordinary http(s) servers.
 *
 * The hub client ([AgyOkHttpClient]) is not usable for these: it speaks HTTP/2 prior-knowledge on a loopback hub and
 * has no read timeout, so one stalled external server would hold a download forever. Each `OkHttpClient()` built at a
 * call site instead gets its own pool, so every picture opened a new connection and repeated the TLS handshake.
 */
object DownloadHttpClient {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .proxySelector(LocalDirectProxySelector)
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
