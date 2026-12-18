package ai.antigem.data.local.droidspaces

import android.content.Context
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** A profile is a closed set of installer inputs. Remote text never becomes a shell command or path. */
internal enum class GuestSystem(val id: String, val version: String) {
    JAMMY("ubuntu", "22.04"), NOBLE("ubuntu", "24.04"), RESOLUTE("ubuntu", "26.04"),
    BOOKWORM("debian", "12"), TRIXIE("debian", "13");

    val key get() = "$id-$version"
    val label get() = "${id.replaceFirstChar { it.uppercase() }} $version"
    val account get() = Droidspaces.Account(id, 1000, "/bin/bash")
    fun suggestedName(taken: Set<String>): String {
        val base = key.replace(".", "")
        return generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-$it" }
            .first { candidate -> taken.none { it.equals(candidate, true) } }
    }

    companion object {
        fun identify(distro: String, name: String): GuestSystem? {
            val text = "$distro $name".lowercase()
            return entries.singleOrNull { system ->
                val version = Regex.escape(system.version)
                Regex("""\b${system.id}\b""").containsMatchIn(text) &&
                    Regex("""\b(?:$version|${system.name.lowercase()})\b""").containsMatchIn(text)
            }
        }

        fun validName(name: String) = name.matches(Regex("[a-z][a-z0-9-]{0,30}[a-z0-9]|[a-z]"))
    }
}

internal data class RootfsSource(val name: String, val url: String) {
    init {
        require(name.isNotBlank() && clean(name, 60) == name)
        require(https(url))
    }
    companion object {
        val official = RootfsSource("Droidspaces", "https://raw.githubusercontent.com/Droidspaces/Droidspaces-rootfs-builder/refs/heads/main/rootfs.json")
        val mirror = RootfsSource("Linux Containers", "https://raw.githubusercontent.com/Droidspaces/linuxcontainers-mirror/refs/heads/main/rootfs.json")
        val defaults = listOf(official, mirror)

        fun https(value: String): Boolean {
            if (value.length !in 10..2048 || value.any { it.isWhitespace() || it.isISOControl() }) return false
            val url = value.toHttpUrlOrNull() ?: return false
            return url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null
        }
        fun clean(value: String, limit: Int) = value.filterNot {
            it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt()
        }.trim().take(limit)
    }
}

internal data class RootfsImage(
    val source: RootfsSource, val name: String, val description: String, val date: String,
    val url: String, val bytes: Long, val sha256: String, val system: GuestSystem?
) {
    val format get() = when {
        url.toHttpUrlOrNull()?.encodedPath?.endsWith(".tar.xz") == true -> "xz"
        url.toHttpUrlOrNull()?.encodedPath?.endsWith(".tar.gz") == true -> "gz"
        else -> null
    }
    val verifiedMetadata get() = RootfsSource.https(url) && bytes in 1..MAX_BYTES &&
        sha256.matches(Regex("[a-f0-9]{64}")) && format != null
    val supported get() = verifiedMetadata && system != null

    companion object {
        const val MAX_BYTES = 2L * 1024 * 1024 * 1024
        val fallback get() = RootfsImage(RootfsSource.official, "Ubuntu 24.04 Minimal", "", "20261214",
            UbuntuGuest.URL, UbuntuGuest.BYTES, UbuntuGuest.SHA256, GuestSystem.NOBLE)
    }
}

internal class RootfsSources(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("guest_catalogs", Context.MODE_PRIVATE)
    fun all() = RootfsSource.defaults + decode(prefs.getString("custom", null))
    fun save(items: List<RootfsSource>) {
        val custom = items.filterNot { it in RootfsSource.defaults }
        prefs.edit().putString("custom", buildJsonArray {
            custom.forEach { addJsonObject { put("name", it.name); put("url", it.url) } }
        }.toString()).apply()
    }

    companion object {
        fun decode(raw: String?): List<RootfsSource> = runCatching {
            Json.parseToJsonElement(raw ?: "[]").jsonArray.mapNotNull {
                runCatching { RootfsSource(it.jsonObject.getValue("name").jsonPrimitive.content,
                    it.jsonObject.getValue("url").jsonPrimitive.content) }.getOrNull()
            }.distinctBy { it.url }
        }.getOrDefault(emptyList())
    }
}

internal object RootfsCatalog {
    private const val LIMIT = 2 * 1024 * 1024L
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS).followSslRedirects(false).build()
    }

    /** Fetch sources independently. A broken or offline mirror must not hide another catalog. */
    suspend fun fetch(source: RootfsSource): List<RootfsImage>? = try {
        runInterruptible(Dispatchers.IO) {
            http.newCall(Request.Builder().url(source.url).build()).execute().use { response ->
                check(response.isSuccessful && response.request.url.isHttps)
                val body = requireNotNull(response.body)
                check(body.contentLength() <= LIMIT)
                val stream = body.source()
                check(!stream.request(LIMIT + 1))
                parse(source, stream.readUtf8())
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    fun parse(source: RootfsSource, text: String): List<RootfsImage> {
        val items = Json.parseToJsonElement(text).jsonArray
        return items.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            fun field(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (field("architecture") !in listOf("arm64", "aarch64")) return@mapNotNull null
            val name = RootfsSource.clean(field("name"), 120)
            val url = field("download_url")
            if (name.isBlank() || !RootfsSource.https(url)) return@mapNotNull null
            RootfsImage(source, name, RootfsSource.clean(field("description"), 512),
                RootfsSource.clean(field("build_date"), 32), url, field("size_bytes").toLongOrNull() ?: 0L,
                field("sha256").lowercase(), GuestSystem.identify(field("distro"), name))
        }.distinctBy { it.url }.sortedWith(compareByDescending<RootfsImage> { it.supported }
            .thenByDescending { it.system == GuestSystem.NOBLE && it.name.contains("minimal", true) }
            .thenBy { it.name.lowercase() })
    }
}
