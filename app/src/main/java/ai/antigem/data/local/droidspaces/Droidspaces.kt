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

/** Only these literal programs may be launched by the guest IDE's agent menu. */
internal enum class GuestAgent(val binary: String) {
    CODEX("codex"), CLAUDE("claude"), OPENCODE("opencode"), AGY("agy"), DSH("dsh")
}

/** An open PTY keeps its original target across workspace changes. */
class DroidspacesTab internal constructor(
    container: Droidspaces.Container, account: Droidspaces.Account, book: QuickLibrary,
    directory: String? = null, agent: GuestAgent? = null, share: ProjectsShare? = null
) {
    val title = "DS · ${account.name}@${container.name}" + (agent?.let { " · ${it.binary}" } ?: "")
    internal val runtime = LinuxRuntime.Guest(container, account)
    val target = runtime.key
    internal val slash = QuickSlash()
    internal val args = Droidspaces.terminalArgs(container, account, slash.guestPrompt(book), directory, agent, share)
}

/** Host metadata and the guest login are separate. No config is sourced and no image is mounted here. */
internal class Droidspaces(
    private val execute: suspend (String, Long) -> String = { command, timeout ->
        rootCommand("[ -x $BINARY ] || exit 44; $command", timeout)
    }
) {
    enum class Problem {
        UNBUNDLED, MISSING, OUTDATED, CONFLICT, IN_USE, DENIED, TIMEOUT, FAILED, CHANGED, START_FAILED,
        WORKSPACE, ARCHIVE, DOWNLOAD, SPACE, IMAGE, EXTRACT, SHIFT
    }
    class Failure(val problem: Problem) : Exception(problem.name)

    data class Container(val name: String, val pid: Int? = null, val os: String = "", val profile: GuestSystem? = null) {
        // The first Canary installer had exactly one fixed name and no profile file.
        val managed get() = profile ?: GuestSystem.NOBLE.takeIf { name == UbuntuGuest.NAME }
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

    suspend fun start(container: Container, share: ProjectsShare? = null) {
        require(container.pid == null)
        // The user explicitly chose Start. Let Droidspaces load its stored settings.
        try {
            val start = "${named(container)} start >/dev/null"
            val command = if (container.managed == null) "exec $start" else {
                val check = workspaceGuard(container, share)
                // guestctl locks the same directory throughout an offline edit or snapshot.
                // Keep the lock in this shell only, never in the long-lived monitor.
                check + "{ if [ -x /system/bin/flock ]; then /system/bin/flock -n 9 || exit 48; fi; " +
                    "$start 9<&-; } 9<'$BASE/Containers/${container.name}'"
            }
            execute(command, 60_000)
        } catch (e: Failure) {
            if (e.problem == Problem.FAILED) throw Failure(Problem.START_FAILED)
            throw e
        }
    }

    suspend fun stop(container: Container) {
        execute("${guard(container)}; exec ${named(container)} stop >/dev/null", 90_000)
    }

    /** A plain bind fallback can succeed without actually giving the mapped user write access. */
    suspend fun checkProjects(container: Container, share: ProjectsShare?, unprivileged: Boolean = true) {
        val account = requireNotNull(container.managed).account
        val preflight = workspaceGuard(container, share)
        val projects = requireNotNull(share).source
        val uid = if (unprivileged) account.uid else share.owner
        val token = ".antigem-write-" + java.util.UUID.randomUUID()
        val guest = "${named(container)} --user=${account.name} run -- /bin/sh -c "
        val create = """
            set -eu
            [ "$(id -u)" = $uid ] && [ "$(cat /proc/1/comm)" = systemd ] || exit 1
            cd /home/${account.name}/projects
            umask 077
            set -C
            printf '%s' '$token' > '$token.tmp'
            mv '$token.tmp' '$token'
        """.trimIndent()
        val remove = "cd /home/${account.name}/projects && rm -f '$token' '$token.tmp'"
        val cmd = buildString {
            append(preflight)
            append("${guard(container)}; ")
            append("ok=0; ")
            append("$guest${RunCommand.quote(create)} && ")
            append("[ -f '$projects/$token' ] && [ ! -L '$projects/$token' ] && ")
            append("[ \"\$(stat -c %u '$projects/$token')\" = '${share.owner}' ] && ")
            append("[ \"\$(stat -c %s '$projects/$token')\" = '${token.length}' ] && ok=1; ")
            append("${guard(container)}; $guest${RunCommand.quote(remove)} || exit 49; ")
            append("[ \"\$ok\" = 1 ] && [ ! -e '$projects/$token' ] || exit 49")
        }
        execute(cmd, 20_000)
    }

    suspend fun details(container: Container): Details {
        requireNotNull(container.pid)
        val command = named(container)
        val guest = "cat /proc/1/comm && cut -d: -f1,3,7 /etc/passwd"
        val output = execute("$command --json info && exec $command run -- /bin/sh -c ${RunCommand.quote(guest)}", 12_000)
        return parseDetails(container, output)
    }

    suspend fun vitals(details: Details, share: ProjectsShare?, options: GuestOptions): GuestVitals =
        GuestVitals.parse(details.container, execute(GuestVitals.command(details, share, options), 15_000))

    /** Verify the selected identity again after a potentially long pause on the picker. */
    suspend fun verify(container: Container, account: Account) {
        val probe = "${guard(container)}; exec ${named(container)} --user=${account.name} run -- id -u"
        if (execute(probe, 12_000).trim() != account.uid.toString()) throw Failure(Problem.CHANGED)
    }

    /** A fast liveness check only. The PTY repeats the PID and account checks at exec. */
    suspend fun stillRunning(container: Container): Boolean = container.pid != null &&
        execute("${named(container)} pid", 5_000).trim().toIntOrNull() == container.pid

    /** A settings query can also select the managed Ubuntu without an open terminal. Never start it. */
    suspend fun runningUbuntu(): LinuxRuntime.Guest? {
        val container = containers().singleOrNull { it.managed != null && it.pid != null } ?: return null
        return login(container)
    }

    suspend fun login(container: Container): LinuxRuntime.Guest {
        val account = requireNotNull(container.managed).account
        val user = details(container).users.singleOrNull { it.name == account.name && it.shell == account.shell }
            ?: throw Failure(Problem.CHANGED)
        return LinuxRuntime.Guest(container, user)
    }

    /** Only the APK's inspector goes to stdin. The guest su command has a 4096-byte limit. */
    suspend fun inspectEnvironment(guest: LinuxRuntime.Guest, inspector: String): List<String> {
        val (container, user) = guest
        val check = guard(container)
        val login = "[ \"\$(id -u)\" = '${user.uid}' ] && [ \"\$(id -un)\" = '${user.name}' ] && " +
            "cd \"\$HOME\" || exit 45; exec /bin/bash -s -- /opt/antigem/android-sdk /usr/lib/jvm"
        val run = "${named(container)} --user=${user.name} --stdin run -- /bin/sh -c ${RunCommand.quote(login)}"
        val command = "$check; printf '%s' ${RunCommand.quote(inspector)} | $run || exit \$?; $check"
        return execute(command, 30_000).lines()
    }

    companion object {
        const val BASE = "/data/local/antigem/droidspaces"
        const val BINARY = "$BASE/bin/droidspaces"
        internal fun workspaceGuard(container: Container, share: ProjectsShare?): String {
            if (share == null) throw Failure(Problem.WORKSPACE)
            require(container.managed != null && GuestSystem.validName(container.name))
            val dir = "$BASE/Containers/${container.name}"
            val marker = "$dir/.antigem-projects"
            val path = RunCommand.quote(share.source)
            val profile = container.profile?.let {
                "[ -f '$dir/.antigem-system' ] && [ ! -L '$dir/.antigem-system' ] && " +
                    "[ \"\$(cat '$dir/.antigem-system')\" = '${it.key}' ] && " +
                    "grep -Fxq 'name=${container.name}' '$dir/container.config' && "
            }.orEmpty()
            return "[ ! -L '$dir' ] && [ -f '$marker' ] && [ ! -L '$marker' ] && " +
                "[ \"\$(sed -n '1p' '$marker')\" = $path ] && " +
                "[ \"\$(sed -n '2p' '$marker')\" = '${share.owner}' ] && " +
                "[ -f '$dir/container.config' ] && [ ! -L '$dir/container.config' ] && " +
                profile +
                "grep -qx \"unprivileged=\$(sed -n '3p' '$marker')\" '$dir/container.config' && " +
                "[ -d $path ] && [ \"\$(readlink -f $path)\" = $path ] && " +
                "[ \"\$(stat -c %u $path)\" = '${share.owner}' ] || exit 49; "
        }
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
                if [ -e "$dir/.antigem-system" ] || [ -L "$dir/.antigem-system" ]; then
                    [ -f "$dir/.antigem-system" ] && [ ! -L "$dir/.antigem-system" ] || exit 49
                    printf 'profile=%s:%s\n' "${dir##*/}" "$(cat "$dir/.antigem-system")"
                elif [ -f "$dir/.antigem-projects" ] && [ "${dir##*/}" != ubuntu-2404 ]; then
                    exit 49
                fi
            done
            exit 0
        """.trimIndent()

        internal fun named(c: Container) = "$BINARY --name=${RunCommand.quote(c.name)}"

        internal fun guard(c: Container) =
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
            val rows = lines.asSequence().toList()
            val profiles = rows.filter { it.startsWith("profile=") }.associate { row ->
                val name = row.removePrefix("profile=").substringBefore(':')
                if (!GuestSystem.validName(name)) throw Failure(Problem.WORKSPACE)
                name to (GuestSystem.entries.singleOrNull { it.key == row.substringAfter(':') }
                    ?: throw Failure(Problem.WORKSPACE))
            }
            val installed = rows.filter { it.startsWith("name=") }.mapNotNull { line ->
                runCatching { Container(line.removePrefix("name=")) }.getOrNull()
            }
            val guests = (running + installed).distinctBy { it.name }.map { it.copy(profile = profiles[it.name]) }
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

        /** Only the account created by AntiGem, with the UID expected for this installation. */
        fun setupAccount(details: Details, share: ProjectsShare?): Account? {
            val account = details.container.managed?.account ?: return null
            if (details.container.pid == null ||
                details.init != "systemd" || share == null) return null
            val uid = when (details.unprivileged) {
                true -> account.uid
                false -> share.owner.takeIf { it in 10000..65533 } ?: return null
                null -> return null
            }
            return details.users.singleOrNull { it == account.copy(uid = uid) }
        }

        /** This is a fixed, one-shot task in the guest. Only passwd reads the new password, on the PTY. */
        fun setupSudoArgs(details: Details, share: ProjectsShare?): Array<String> {
            val account = requireNotNull(setupAccount(details, share))
            val container = details.container
            val line = workspaceGuard(container, share) + "${guard(container)}; exec ${named(container)} run -- /bin/sh -c " +
                RunCommand.quote(sudoSetup(account.uid, requireNotNull(container.managed)))
            return arrayOf("sh", "-c", "exec su -c ${RunCommand.quote(line)}")
        }

        internal fun sudoSetup(uid: Int, system: GuestSystem = GuestSystem.NOBLE) = $$"""
                set -eu
                export PATH=/usr/sbin:/usr/bin:/sbin:/bin
                [ -t 0 ] && [ -t 1 ] && [ "$(id -u)" = 0 ] && [ "$(cat /proc/1/comm)" = systemd ] || exit 45
                [ "$(id -u ubuntu)" = '$$uid' ] || exit 45
                stty -echo
                getent group sudo >/dev/null
                test -x /usr/bin/sudo
                test -x /usr/sbin/usermod
                /usr/sbin/visudo -cq
                if ( : </dev/tty ) 2>/dev/null; then
                    /usr/bin/passwd ubuntu
                else
                    SHELL=/bin/sh /usr/bin/script -qec '/usr/bin/passwd ubuntu' /dev/null
                fi
                case "$(LC_ALL=C /usr/bin/passwd -S ubuntu)" in 'ubuntu P '*) ;; *) exit 45 ;; esac
                [ "$(id -u ubuntu)" = '$$uid' ] || exit 45
                /usr/sbin/usermod -aG sudo ubuntu
                id -nG ubuntu | tr ' ' '\n' | grep -qx sudo
            """.trimIndent().replace("ubuntu", system.id)

        fun terminalArgs(
            container: Container, account: Account, bashPrompt: String, directory: String? = null,
            agent: GuestAgent? = null, share: ProjectsShare? = null
        ): Array<String> {
            // 'enter' has a shell fallback if su is missing. 'run --user' fails closed.
            val login = buildString {
                append("[ -t 0 ] && [ -t 1 ] && [ \"\$(id -u)\" = '${account.uid}' ] && ")
                append("[ \"\$(id -un)\" = '${account.name}' ] && cd \"\$HOME\" || exit 45; ")
                if (directory != null) {
                    require(directory.startsWith('/') && directory.none(Char::isISOControl))
                    append("cd ${RunCommand.quote(directory)} || exit 45; ")
                }
                val shell = if (agent == null) "exec ${account.shell} -il" else {
                    require(directory != null && account.shell.endsWith("/bash") && share != null)
                    val program = agent.binary
                    // A missing guest tool leaves an interactive guest prompt. Never try the phone.
                    val run = "command -v $program >/dev/null && exec $program; " +
                        "echo '$program: command not found in ${container.name}' >&2; exec /bin/bash -il"
                    "exec /bin/bash -ilc ${RunCommand.quote(run)}"
                }
                if (account.shell.endsWith("/bash")) {
                    append("export PROMPT_COMMAND=${RunCommand.quote(bashPrompt)}; ")
                    // su -c can leave the PTY fds open but detach the controlling terminal.
                    // Give Bash its own PTY only in that case. No session transcript is kept.
                    append("if [ -x /usr/bin/script ] && ! ( : </dev/tty ) 2>/dev/null; then ")
                    append("exec /usr/bin/script -qec ${RunCommand.quote(shell)} /dev/null; fi; ")
                }
                append(shell)
            }
            // Droidspaces builds a 4096-byte su -c line. Keep the whole login in one argument.
            val script = "/bin/sh -c " + RunCommand.quote(login)
            require(script.toByteArray().size < 4096)
            val workspace = share?.let { workspaceGuard(container, it) }.orEmpty()
            val line = "$workspace${guard(container)}; exec ${named(container)} --user=${account.name} run -- ${RunCommand.quote(script)}"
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
            49 -> throw Droidspaces.Failure(Droidspaces.Problem.WORKSPACE)
            50 -> throw Droidspaces.Failure(Droidspaces.Problem.ARCHIVE)
            51 -> throw Droidspaces.Failure(Droidspaces.Problem.IMAGE)
            52 -> throw Droidspaces.Failure(Droidspaces.Problem.EXTRACT)
            53 -> throw Droidspaces.Failure(Droidspaces.Problem.SHIFT)
            else -> throw Droidspaces.Failure(if (result.contains("denied", true))
                Droidspaces.Problem.DENIED else Droidspaces.Problem.FAILED)
        }
    } finally {
        process.destroyForciblyCompat()
    }
}
