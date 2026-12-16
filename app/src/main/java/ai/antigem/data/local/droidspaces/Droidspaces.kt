package ai.antigem.data.local.droidspaces

import ai.antigem.data.ide.QuickLibrary
import ai.antigem.data.ide.QuickSlash
import ai.antigem.data.ide.RunCommand
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.destroyForciblyCompat
import ai.antigem.data.local.waitForCompat
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Belongs to one PTY only. The IDE and agent runtime selections are independent. */
class DroidspacesTab internal constructor(
    container: Droidspaces.Container, account: Droidspaces.Account, book: QuickLibrary
) {
    val title = "DS · ${account.name}@${container.name}"
    val target = LinuxRuntime.Guest(container, account).key
    internal val slash = QuickSlash()
    internal val args = Droidspaces.terminalArgs(container, account, slash.guestPrompt(book))
}

/** Host metadata and the guest login are separate. No config is sourced and no image is mounted here. */
internal class Droidspaces(
    private val execute: suspend (String, Long) -> String = { command, timeout ->
        rootCommand("[ -x $BINARY ] || exit 44; $command", timeout)
    }
) {
    enum class Problem { UNBUNDLED, MISSING, OUTDATED, CONFLICT, IN_USE, DENIED, TIMEOUT, FAILED, CHANGED, START_FAILED }
    class Failure(val problem: Problem) : Exception(problem.name)

    data class Container(val name: String, val pid: Int? = null, val os: String = "") {
        init {
            require(containerName.matches(name) && name == name.trim() && name != "." && name != "..")
            require(pid == null || pid > 1)
        }
    }

    data class Account(val name: String, val uid: Int, val shell: String) {
        init {
            require(username.matches(name) && name != "root" && !name.startsWith("nixbld"))
            require(uid in 1000..65533 && shellPath.matches(shell))
        }
    }

    data class Details(
        val container: Container, val network: String, val init: String, val unprivileged: Boolean?,
        val extendedAccess: Boolean, val users: List<Account>
    )

    suspend fun containers(): List<Container> = parseInventory(execute(inventory, 30_000))

    suspend fun start(container: Container) {
        require(container.pid == null)
        // The user explicitly chose Start. Let Droidspaces load its stored settings.
        try {
            execute("exec ${named(container)} start >/dev/null", 60_000)
        } catch (e: Failure) {
            if (e.problem == Problem.FAILED) throw Failure(Problem.START_FAILED)
            throw e
        }
    }

    suspend fun details(container: Container): Details {
        requireNotNull(container.pid)
        val command = named(container)
        val guest = "cat /proc/1/comm && cut -d: -f1,3,7 /etc/passwd"
        val output = execute("$command --json info && exec $command run -- /bin/sh -c ${RunCommand.quote(guest)}", 12_000)
        return parseDetails(container, output)
    }

    /** Verify the selected identity again after a potentially long pause on the picker. */
    suspend fun verify(container: Container, account: Account) {
        val probe = "${guard(container)}; exec ${named(container)} --user=${account.name} run -- id -u"
        if (execute(probe, 12_000).trim() != account.uid.toString()) throw Failure(Problem.CHANGED)
    }

    companion object {
        const val BASE = "/data/local/antigem/droidspaces"
        const val BINARY = "$BASE/bin/droidspaces"
        // Droidspaces dev validate_container_name() uses a 256-byte buffer including the final NUL.
        private val containerName = Regex("[A-Za-z0-9._ -]{1,255}")
        private val username = Regex("[a-zA-Z_][a-zA-Z0-9_.-]{0,63}")
        private val shellPath = Regex("/(?:usr/)?(?:local/)?bin/(?:ba|da|a|z|fi|k|tc|c)?sh")
        private val inventory = $$"""
            $$BINARY --json show || exit 1
            for dir in $$BASE/Containers/*; do
                [ -d "$dir" ] && [ ! -L "$dir" ] || continue
                cfg="$dir/container.config"
                [ -f "$cfg" ] && [ ! -L "$cfg" ] || continue
                sed -n '/^name=/{p;q;}' "$cfg" || exit 1
            done
            exit 0
        """.trimIndent()

        private fun named(c: Container) = "$BINARY --name=${RunCommand.quote(c.name)}"

        private fun guard(c: Container) =
            "[ \"\$(${named(c)} pid)\" = '${requireNotNull(c.pid)}' ] || exit 45"

        private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.content.orEmpty()
            .filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }.take(160)

        internal fun parseInventory(output: String): List<Container> {
            val lines = output.lineSequence().iterator()
            val status = Json.parseToJsonElement(lines.next()).jsonObject
            val running = status.getValue("running").jsonArray.map { row ->
                val guest = row.jsonObject
                Container(guest.getValue("name").jsonPrimitive.content,
                    requireNotNull(guest["pid"]?.jsonPrimitive?.intOrNull), guest.text("os"))
            }
            val installed = lines.asSequence().filter { it.startsWith("name=") }.mapNotNull { line ->
                runCatching { Container(line.removePrefix("name=")) }.getOrNull()
            }
            val guests = (running + installed).distinctBy { it.name }
            if (guests.isEmpty() && (status["total"]?.jsonPrimitive?.intOrNull ?: 0) > 0) throw Failure(Problem.FAILED)
            return guests.sortedWith(compareBy<Container> { it.pid == null }.thenBy { it.name.lowercase() })
        }

        internal fun parseDetails(expected: Container, output: String): Details {
            val lines = output.lineSequence().iterator()
            val info = Json.parseToJsonElement(lines.next()).jsonObject
            if (info["name"]?.jsonPrimitive?.content != expected.name || expected.pid == null ||
                info["pid"]?.jsonPrimitive?.intOrNull != expected.pid) throw Failure(Problem.CHANGED)
            val init = lines.next().takeIf { it.matches(Regex("[a-zA-Z0-9._-]{1,32}")) }.orEmpty()
            val accounts = lines.asSequence().mapNotNull { line ->
                val fields = line.split(':')
                if (fields.size != 3) null else runCatching {
                    Account(fields[0], fields[1].toInt(), fields[2])
                }.getOrNull()
            }.distinctBy { it.name }.sortedBy { it.name }.toList()
            // Older releases omit unprivileged. Never assume missing data means isolation.
            val unprivileged = when (info["unprivileged"]?.jsonPrimitive?.intOrNull) {
                1 -> true
                0 -> false
                else -> null
            }
            val extended = info.text("privileged_mode") !in listOf("", "none", "0") ||
                info.text("hw_access").equals("full", ignoreCase = true)
            return Details(expected, info.text("networking_mode"), init, unprivileged, extended, accounts)
        }

        fun terminalArgs(container: Container, account: Account, bashPrompt: String): Array<String> {
            // 'enter' has a shell fallback if su is missing. 'run --user' fails closed.
            val login = buildString {
                append("[ -t 0 ] && [ -t 1 ] && [ \"\$(id -u)\" = '${account.uid}' ] && ")
                append("[ \"\$(id -un)\" = '${account.name}' ] && cd \"\$HOME\" || exit 45; ")
                if (account.shell.endsWith("/bash")) {
                    append("export PROMPT_COMMAND=${RunCommand.quote(bashPrompt)}; ")
                }
                append("exec ${account.shell} -il")
            }
            // Droidspaces builds a 4096-byte su -c line. Keep the whole login in one argument.
            val script = "/bin/sh -c " + RunCommand.quote(login)
            require(script.toByteArray().size < 4096)
            val line = "${guard(container)}; exec ${named(container)} --user=${account.name} run -- ${RunCommand.quote(script)}"
            return arrayOf("sh", "-c", "exec su -c ${RunCommand.quote(line)}")
        }
    }
}

internal suspend fun rootCommand(command: String, timeout: Long): String = runInterruptible(Dispatchers.IO) {
    // Keep su denials visible to the classifier, but keep CLI diagnostics out of structured stdout.
    val script = "[ \"\$(id -u)\" = 0 ] || exit 43; exec 2>/dev/null; $command"
    val process = try {
        ProcessBuilder("su", "-c", script).redirectErrorStream(true).start()
    } catch (_: IOException) {
        throw Droidspaces.Failure(Droidspaces.Problem.DENIED)
    }
    val output = ByteArrayOutputStream()
    val reader = thread(isDaemon = true, name = "Droidspaces status") {
        try {
            process.inputStream.use { input ->
                val chunk = ByteArray(4096)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    output.write(chunk, 0, n)
                    if (output.size() > 262144) {
                        process.destroy()
                        break
                    }
                }
            }
        } catch (_: IOException) {
            // The timeout path closes the pipe. Discard partial data.
            output.reset()
        }
    }
    try {
        process.outputStream.close()
        if (!process.waitForCompat(timeout, TimeUnit.MILLISECONDS)) throw Droidspaces.Failure(Droidspaces.Problem.TIMEOUT)
        reader.join(1000)
        if (reader.isAlive || output.size() > 262144) throw Droidspaces.Failure(Droidspaces.Problem.FAILED)
        val result = output.toString("UTF-8")
        when (process.exitValue()) {
            0 -> result
            43 -> throw Droidspaces.Failure(Droidspaces.Problem.DENIED)
            44 -> throw Droidspaces.Failure(Droidspaces.Problem.MISSING)
            45 -> throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
            46 -> throw Droidspaces.Failure(Droidspaces.Problem.CONFLICT)
            47 -> throw Droidspaces.Failure(Droidspaces.Problem.OUTDATED)
            48 -> throw Droidspaces.Failure(Droidspaces.Problem.IN_USE)
            else -> throw Droidspaces.Failure(if (result.contains("denied", true))
                Droidspaces.Problem.DENIED else Droidspaces.Problem.FAILED)
        }
    } finally {
        process.destroyForciblyCompat()
    }
}
