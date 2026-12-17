package ai.antigem.data.local.droidspaces

import ai.antigem.data.ide.RunCommand
import ai.antigem.data.local.droidspaces.Droidspaces.Failure
import ai.antigem.data.local.droidspaces.Droidspaces.Problem
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** First-party ARM64 minimal image from the Droidspaces rootfs catalog and GitHub release. */
internal object UbuntuGuest {
    const val NAME = "ubuntu-2404"
    val account = Droidspaces.Account("ubuntu", 1000, "/bin/bash")
    val sizes = listOf(16, 32, 64, 128, 0)
    private const val TAG = "v20261214-211154"
    const val URL = "https://github.com/Droidspaces/Droidspaces-rootfs-builder/releases/download/$TAG/" +
        "Ubuntu-24.04-Minimal-Droidspaces-rootfs-aarch64-20261214-$TAG.tar.xz"
    const val SHA256 = "06a2ad6d01365e21ead6afb03f8e4726cdba4b30d32375d88d13472ce5c30181"
    const val BYTES = 70_914_816L

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS)
            .followSslRedirects(false).callTimeout(15, TimeUnit.MINUTES).build()
    }

    suspend fun download(file: File, image: RootfsImage, progress: suspend (Int) -> Unit) = withContext(Dispatchers.IO) {
        require(image.supported)
        if (file.parentFile!!.usableSpace < 2L * 1024 * 1024 * 1024 + image.bytes * 2) throw Failure(Problem.SPACE)
        try {
            http.newCall(Request.Builder().url(image.url).build()).execute().use { response ->
                if (!response.isSuccessful || !response.request.url.isHttps) throw Failure(Problem.DOWNLOAD)
                val body = response.body ?: throw Failure(Problem.DOWNLOAD)
                if (body.contentLength() >= 0 && body.contentLength() != image.bytes) throw Failure(Problem.ARCHIVE)
                body.byteStream().use { input ->
                    file.outputStream().use { output ->
                        copyVerified(input, output, image.bytes, image.sha256) {
                            ensureActive()
                            withContext(Dispatchers.Main.immediate) { progress(it) }
                        }
                    }
                }
            }
        } catch (_: IOException) {
            throw Failure(Problem.DOWNLOAD)
        }
    }

    internal suspend fun copyVerified(input: InputStream, output: OutputStream, size: Long, hash: String,
                                      progress: suspend (Int) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var bytes = 0L
        var shown = -1
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            bytes += count
            if (bytes > size) throw Failure(Problem.ARCHIVE)
            digest.update(buffer, 0, count)
            output.write(buffer, 0, count)
            val percent = (100 * bytes / size).toInt()
            if (percent > shown) {
                progress(percent)
                shown = percent
            }
        }
        if (bytes != size || digest.digest().joinToString("") { "%02x".format(it) } != hash)
            throw Failure(Problem.ARCHIVE)
    }

    data class Install(val archive: File, val share: ProjectsShare, val size: Int, val privileged: Boolean = false,
                       val name: String = NAME, val image: RootfsImage = RootfsImage.fallback) {
        init {
            require(GuestSystem.validName(name) && image.supported)
            require(size in sizes)
            require(!privileged || share.owner in 10000..65533)
        }

        /** control.sh has verified $release against the APK and set a trusted system PATH. */
        fun command(installer: String): String {
            val system = requireNotNull(image.system)
            val bind = if (privileged) "${share.source}:/home/${system.id}/projects:rw"
                else share.bind(system.account).removePrefix("--bind=")
            val args = listOf(archive.absolutePath, image.sha256, share.source, share.owner.toString(),
                size.toString(), bind, if (privileged) "privileged" else "isolated", name,
                system.key, image.bytes.toString(), requireNotNull(image.format))
            // Use Android sh for the host helpers. Inside the jail only the bundled BusyBox may run.
            return "\"\$release/busybox\" unshare -m -f -- /system/bin/sh -c " +
                RunCommand.quote(installer) + " setup \"\$release\" " +
                args.joinToString(" ") { RunCommand.quote(it) } + " >/dev/null"
        }
    }
}
