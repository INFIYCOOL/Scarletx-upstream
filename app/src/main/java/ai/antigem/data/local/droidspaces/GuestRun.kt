package ai.antigem.data.local.droidspaces

import ai.antigem.data.ide.RunCommand
import ai.antigem.data.local.LinuxRuntime
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** A job's stdin remains a PTY. Only an opaque filename and a digest pass through Android su. */
internal object GuestRun {
    private val job = Regex("""\.antigem-jobs-[0-9]{1,10}/run-[0-9]{1,10}""")

    fun script(profile: RunCommand): String {
        val path = profile.folder
        val directory = when {
            path.isBlank() || path == "~" -> "\"\$HOME\""
            path.startsWith("~/") -> "\"\$HOME\"/" + RunCommand.quote(path.drop(2))
            path.startsWith('/') -> RunCommand.quote(path)
            else -> "\"\$HOME\"/" + RunCommand.quote(path)
        }
        val text = buildString {
            append("/bin/rm -- \"\$0\" || exit 45\n")
            append("cd -- $directory || exit 45\n")
            append("printf '\\033[1;32m▶ %s\\033[0m\\n' ${RunCommand.quote(profile.command)}\n")
            append(profile.exports)
            append(profile.executable)
            append('\n')
        }
        require('\u0000' !in text && text.toByteArray().size <= 256 * 1024)
        return text
    }

    fun args(guest: LinuxRuntime.Guest, share: ProjectsShare, ticket: String, data: ByteArray): Array<String> {
        require(job.matches(ticket))
        val digest = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        val user = guest.user
        val checks = $$"""
            set -eu
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
            [ "$(id -u)" = '$${user.uid}' ] && [ "$(id -un)" = '$${user.name}' ] || exit 45
            [ "$(cat /proc/1/comm)" = systemd ] && [ "$HOME" = '/home/$${user.name}' ] || exit 45
            file="$HOME/$$ticket"
            [ -f "$file" ] && [ ! -L "$file" ] || exit 45
            hash=$(sha256sum "$file")
            [ "${hash%% *}" = '$$digest' ] || exit 45
            exec /bin/bash -l "$file"
        """.trimIndent()
        val entry = Droidspaces.named(guest.container)
        val guard = Droidspaces.workspaceGuard(guest.container, share) + Droidspaces.guard(guest.container)
        val login = "/bin/sh -c " + RunCommand.quote(checks)
        val host = "$guard; exec $entry --user=${user.name} run -- ${RunCommand.quote(login)}"
        return arrayOf("sh", "-c", "exec su -c ${RunCommand.quote(host)}")
    }

    suspend fun prepare(session: GuestIdeSession, profile: RunCommand): Array<String> = withContext(Dispatchers.IO) {
        check(session.online && GuestIde.active.value === session)
        val body = script(profile).toByteArray()
        val request = Request.Builder().url("${GuestPipe.URL}/api/workspace/prepare")
            .post(body.toRequestBody()).build()
        val ticket = session.workspace.api.okHttpClient.newCall(request).execute().use { reply ->
            val source = checkNotNull(reply.body).source()
            check(reply.isSuccessful && !source.request(96))
            source.readUtf8()
        }
        args(session.target, session.share, ticket, body)
    }
}
