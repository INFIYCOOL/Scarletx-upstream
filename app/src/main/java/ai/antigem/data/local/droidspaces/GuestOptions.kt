package ai.antigem.data.local.droidspaces

import ai.antigem.data.ide.RunCommand
import android.content.Context
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
internal data class GuestSettings(
    val hostname: String, val dns: String, val memoryMiB: Long, val shares: List<String>
) {
    fun withFolder(folder: String, enabled: Boolean): GuestSettings {
        require(folder in folders)
        val next = when {
            !enabled -> shares - folder
            folder == "sdcard" -> listOf(folder)
            else -> (shares - "sdcard" + folder).distinct()
        }
        return copy(shares = next)
    }

    fun valid(initial: GuestOptions): Boolean =
        host.matches(hostname) && validDns(dns) &&
            (memoryMiB == initial.settings.memoryMiB || memoryMiB == 0L ||
                initial.hasMemory && memoryMiB in 256L..65536L) &&
            shares.all { it in folders && it in initial.available } && shares.distinct() == shares &&
            ("sdcard" !in shares || shares.size == 1)

    companion object {
        val folders = listOf("sdcard", "Download", "Documents", "DCIM", "Pictures", "Music", "Movies")
        fun mount(folder: String) = if (folder == "sdcard") "/sdcard" else "/mnt/$folder"
        val host = Regex("[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?")
        fun validDns(value: String): Boolean {
            if (value.isEmpty()) return true
            val addresses = value.split(',')
            return addresses.size <= 3 && addresses.all { ip ->
                val octets = ip.split('.')
                octets.size == 4 && ip != "0.0.0.0" && octets.all {
                    val n = it.toIntOrNull()
                    n != null && n in 0..255 && it == n.toString()
                } && octets.first().toInt() !in 224..239
            }
        }
    }
}

@Serializable
internal data class GuestOptions(
    val revision: String, val settings: GuestSettings, val hasMemory: Boolean,
    val available: List<String>, val isolated: Boolean, val image: Long, val allocated: Long,
    val free: Long, val backup: Long, val saved: Long
) {
    fun needsName(action: GuestAction) = action == GuestAction.RESTORE || action == GuestAction.DISCARD ||
        (action == GuestAction.BACKUP && saved > 0)

    fun allows(action: GuestAction, confirm: String, container: Droidspaces.Container): Boolean =
        container.managed != null && container.pid == null &&
            (action == GuestAction.SAVE || image > 0 && (action == GuestAction.BACKUP || saved > 0)) &&
            (!needsName(action) || confirm == container.name)
}

internal enum class GuestAction { SAVE, BACKUP, RESTORE, DISCARD }
internal class OptionFailure(val reason: String) : Exception(reason)

/** A root-only temporary copy of the APK's helper, never an executable from the guest. */
internal class GuestController(context: Context, private val guest: Droidspaces.Container, private val share: ProjectsShare?) {
    private val app = context.applicationContext

    suspend fun inspect(): GuestOptions = Json.decodeFromJsonElement(request("inspect"))

    suspend fun apply(action: GuestAction, before: GuestOptions, settings: GuestSettings, confirm: String) {
        require(before.allows(action, confirm, guest))
        if (action == GuestAction.SAVE) require(settings.valid(before))
        withContext(NonCancellable) {
            val result = request(action.name.lowercase(), before.revision, confirm, settings.takeIf { action == GuestAction.SAVE })
            check(result["ok"]?.jsonPrimitive?.booleanOrNull == true)
        }
    }

    private suspend fun request(action: String, revision: String = "", confirm: String = "", settings: GuestSettings? = null) =
        withContext(Dispatchers.IO) {
            val system = requireNotNull(guest.managed)
            val guard = Droidspaces.workspaceGuard(guest, share)
            if (Engine(app).status().projects != share) throw Droidspaces.Failure(Droidspaces.Problem.WORKSPACE)
            val json = buildJsonObject {
                put("action", action)
                put("name", guest.name)
                put("profile", system.key)
                put("pid", guest.pid ?: 0)
                put("revision", revision)
                put("confirm", confirm)
                if (settings != null) put("settings", Json.encodeToJsonElement(settings))
            }
            val file = File.createTempFile("guestctl-", ".bin", app.cacheDir)
            try {
                val sha = MessageDigest.getInstance("SHA-256")
                app.assets.open("droidspaces/guestctl").use { input ->
                    java.security.DigestInputStream(input, sha).use { verified ->
                        file.outputStream().use { verified.copyTo(it) }
                    }
                }
                val digest = sha.digest().joinToString("") { "%02x".format(it) }
                val script = $$"""
                    set -eu
                    umask 077
                    tool=$(mktemp '$${Droidspaces.BASE}/.guestctl.XXXXXXXX') || exit 46
                    trap 'rm -- "$tool"' EXIT
                    cat $${RunCommand.quote(file.absolutePath)} > "$tool"
                    test "$(sha256sum "$tool" | cut -d ' ' -f1)" = '$$digest' || exit 46
                    chmod 700 "$tool"
                    "$tool" $${RunCommand.quote(json.toString())}
                """.trimIndent()
                val output = rootCommand(guard + script, if (action in listOf("restore", "backup")) 1_800_000 else 45_000)
                val response = Json.parseToJsonElement(output).jsonObject
                response["error"]?.let { throw OptionFailure(it.jsonPrimitive.content) }
                response
            } finally {
                file.delete()
            }
        }
}
