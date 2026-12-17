package ai.antigem.data.local.droidspaces

import ai.antigem.BuildConfig
import ai.antigem.data.ide.RunCommand
import ai.antigem.data.local.chroot.ChrootManager
import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The short diagnostic and the IDE both run the APK's verified binary as the selected guest user. */
internal object GuestBridge {
    suspend fun check(context: Context, details: Droidspaces.Details, share: ProjectsShare?) =
        withContext(Dispatchers.IO) {
            val current = Engine(context).status()
            if (current.projects != share || share == null) throw Droidspaces.Failure(Droidspaces.Problem.WORKSPACE)
            val user = Droidspaces.setupAccount(details, share) ?: throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
            val file = ChrootManager.linuxBridgeFile(context) ?: throw Droidspaces.Failure(Droidspaces.Problem.UNBUNDLED)
            val challenge = UUID.randomUUID().toString().replace("-", "")
            val request = command(details.container, user, share, file, challenge)
            val result = rootCommand(request, 60_000)
            if (!matches(result, challenge, BuildConfig.VERSION_NAME, user)) throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
        }

    internal fun matches(reply: String, challenge: String, version: String, user: Droidspaces.Account) =
        runCatching {
            val json = Json.parseToJsonElement(reply).jsonObject
            json["challenge"]?.jsonPrimitive?.content == challenge &&
                json["version"]?.jsonPrimitive?.content == version &&
                json["uid"]?.jsonPrimitive?.intOrNull == user.uid &&
                json["directory"]?.jsonPrimitive?.content == "/home/${user.name}/projects"
        }.getOrDefault(false)

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val block = ByteArray(65536)
            while (true) {
                val count = input.read(block)
                if (count < 0) break
                digest.update(block, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    internal fun command(container: Droidspaces.Container, user: Droidspaces.Account, share: ProjectsShare,
                         file: File, challenge: String? = null): String {
        require(challenge == null || challenge.matches(Regex("[a-f0-9]{32}")))
        val hash = sha256(file)
        val transfer = if (challenge == null) "head -c ${file.length()}" else "IFS= read -r challenge; cat"
        val launch = if (challenge == null) "\"\$dir/bridge\" --guest-ide"
            else "printf '%s' \"\$challenge\" | \"\$dir/bridge\" --guest-probe"
        val probe = $$"""
            set -eu
            export PATH=/usr/bin:/bin
            [ "$(id -u)" = '$${user.uid}' ] && [ "$(id -un)" = '$${user.name}' ] || exit 45
            [ "$(cat /proc/1/comm)" = systemd ] && cd -P /home/$${user.name}/projects || exit 45
            umask 077
            dir=$(mktemp -d /home/$${user.name}/.antigem-check.XXXXXXXX)
            trap 'rm -f "$dir/bridge"; rmdir "$dir"' EXIT
            $$transfer > "$dir/bridge"
            hash=$(sha256sum "$dir/bridge")
            [ "${hash%% *}" = '$$hash' ] || exit 45
            chmod 700 "$dir/bridge"
            $$launch
        """.trimIndent()
        val check = Droidspaces.guard(container)
        val run = "${Droidspaces.named(container)} --user=${user.name} --stdin run -- /bin/sh -c ${RunCommand.quote(probe)}"
        val guard = Droidspaces.workspaceGuard(container, share) + "$check; "
        if (challenge == null) return guard + "exec $run"
        val send = "{ printf '%s\\n' '$challenge'; cat ${RunCommand.quote(file.absolutePath)}; }"
        return guard + "$send | $run || exit 45; $check"
    }
}
