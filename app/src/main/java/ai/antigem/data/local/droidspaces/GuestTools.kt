package ai.antigem.data.local.droidspaces

import ai.antigem.data.androiddev.*
import ai.antigem.data.androiddev.AndroidDevManager.Component
import ai.antigem.data.ide.RunCommand
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.StorageSpace
import ai.antigem.data.preferences.AuthPreferences
import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream

/** An explicit destination never borrows the default runtime's inventory, scripts or project. */
internal sealed interface PackageTools {
    val target: ToolTarget
    val account: String
    fun accepts(env: ToolEnvironment): Boolean
    suspend fun inspect(context: Context): ToolEnvironment
    suspend fun project(): AndroidProject? = null
}

internal data class GuestTools(val guest: LinuxRuntime.Guest, val share: ProjectsShare) : PackageTools {
    private val system = requireNotNull(guest.container.managed)
    override val account = system.account.name
    init {
        require(guest.container.pid != null && guest.user == system.account.copy(uid = guest.user.uid))
        require(guest.user.uid == system.account.uid || guest.user.uid == share.owner)
    }
    override val target = ToolTarget("DS · ${guest.user.name}@${guest.container.name} · PID ${guest.container.pid}",
        "/opt/antigem/android-sdk", true)

    fun matches(details: Droidspaces.Details, current: ProjectsShare?) =
        share == current && guest.container == details.container && Droidspaces.setupAccount(details, current) == guest.user

    override fun accepts(env: ToolEnvironment) = env.sdk == target.sdk && env.meta["user"] == account &&
        env.meta["arch"] == "aarch64" && env.meta["osId"] == system.id && env.meta["osVersion"] == system.version

    override suspend fun inspect(context: Context): ToolEnvironment = withContext(Dispatchers.IO) {
        check(!AuthPreferences.currentRemoteMode)
        val current = Engine(context).status().projects
        val client = Droidspaces()
        check(matches(client.details(guest.container), current))
        val report = EnvironmentReport.guest(client, guest, AndroidToolInspector.inspector(context))
        check(report is EnvironmentReport.Ready && report.guest == guest && accepts(report.environment))
        report.environment
    }

    override suspend fun project(): AndroidProject? {
        val session = GuestIde.active.value?.takeIf { it.target == guest && it.share == share && it.online } ?: return null
        val path = session.workspace.activeProject.value?.path
        return AndroidToolInspector.project(path, session.workspace.profiles)?.takeIf {
            GuestIde.active.value === session && session.online && path == session.workspace.activeProject.value?.path
        }
    }
}

/** Built from the same immutable inventory and package IDs shown in the confirmation. */
internal class GuestToolOrder(
    val tools: PackageTools, val inventory: ToolInventory, val plan: PackagePlan? = null,
    private val extra: Component? = null
) {
    init {
        require(inventory.target == tools.target && tools.accepts(inventory.environment))
        require((plan == null) == (extra != null))
        require(plan == null || plan.target == tools.target)
    }

    val steps = when (extra) {
        null -> buildList {
            val packages = requireNotNull(plan)
            val android = packages.migrate || packages.androidPackages.isNotEmpty()
            if (android) add(Component.BASE)
            add(if (android) Component.SDK else Component.JAVA)
            if (android) add(Component.LAUNCHER)
            if (packages.packages.any { it.group == ToolGroup.PLATFORM_TOOLS }) add(Component.ADB)
        }
        Component.BASE, Component.LAUNCHER, Component.ADB, Component.FLUTTER_RELEASE -> listOf(extra)
        Component.NODE, Component.FLUTTER -> listOf(Component.BASE, Component.LAUNCHER, extra)
        else -> error("Unsupported guest operation")
    }

    val requiredBytes = StorageSpace.MARGIN_BYTES + steps.filterNot { it.versioned }.sumOf { StorageSpace.parseSize(it.size) } +
        (plan?.knownBytes ?: 0L) + (plan?.packages?.count { it.group == ToolGroup.JDK } ?: 0) * StorageSpace.parseSize(Component.JAVA.size)

    fun issue(env: ToolEnvironment): PlanIssue? {
        if (!tools.accepts(env) || env.meta["policy"] != inventory.environment.meta["policy"]) return PlanIssue.TARGET
        if (requiredBytes < 0L || (env.freeBytes ?: 0L) < requiredBytes) return PlanIssue.SPACE
        if (extra == Component.FLUTTER && (!env.hasCommandLine || !env.hasJava || env.meta["flutter"] == "present"))
            return PlanIssue.TARGET
        if (extra == Component.FLUTTER_RELEASE && env.meta["flutter"] != "present") return PlanIssue.TARGET
        if (plan == null) return null
        val current = ToolInventory(tools.target, env, inventory.catalog, inventory.project)
        val ids = plan.packages.mapTo(linkedSetOf()) { it.id }
        if (current.plan(ids, plan.migrate, plan.repair) != plan) return PlanIssue.TARGET
        return current.issue(plan)
    }

    fun verified(env: ToolEnvironment) = tools.accepts(env) &&
        (plan == null || (plan.packages.all { it.id in env.ready } && !(plan.migrate && env.legacyOverride))) &&
        steps.all { it.versioned || env.meta[it.step] == "present" }

    internal fun script(env: ToolEnvironment, accepted: Boolean): String {
        check(issue(env) == null)
        return buildString {
            appendLine("set -eu")
            appendLine("export ANTIGEM_RUNTIME=chroot ANTIGEM_USER=${RunCommand.quote(tools.account)}")
            for (step in steps) {
                val args = if (step.versioned) requireNotNull(plan).arguments(tools.target, 2, accepted) else listOf(step.step)
                appendLine("echo 'AntiGem · ${if (step.versioned) "packages" else step.step}'")
                appendLine("/bin/bash ./android-setup.sh " + args.joinToString(" ") { RunCommand.quote(it) })
            }
        }
    }

    suspend fun bundle(context: Context, accepted: Boolean, file: File) = withContext(Dispatchers.IO) {
        val commands = script(tools.inspect(context), accepted)
        GuestToolBundle.pack(file, commands) { name ->
            context.assets.open("android-dev-setup/$name").use { it.readBytes() }
        }
    }

    /** The caller owns [file] for the lifetime of the private PTY, including cancellation during staging. */
    suspend fun prepare(context: Context, accepted: Boolean, file: File) = withContext(Dispatchers.IO) {
        require(tools is GuestTools)
        val hash = bundle(context, accepted, file)
        check(!AuthPreferences.currentRemoteMode && Engine(context).status().projects == tools.share)
        GuestToolBundle.args(tools, file, hash)
    }
}

/** Only bundled assets and the reviewed API-2 arguments enter the archive. No project paths. */
internal object GuestToolBundle {
    private val scripts = listOf("android-setup.sh", "android-toolchain.sh", "adev", "adev-chroot", "adev-new")

    fun pack(file: File, commands: String, read: (String) -> ByteArray): String {
        val manifest = read("files.json")
        val data = Json.parseToJsonElement(manifest.decodeToString()).jsonObject
        require(data.getValue("packageApi").jsonPrimitive.int == 2 &&
            data.getValue("files").jsonArray.map { it.jsonPrimitive.content }.toSet() == scripts.toSet())
        TarArchiveOutputStream(GZIPOutputStream(file.outputStream())).use { tar ->
            fun add(name: String, bytes: ByteArray) {
                require(bytes.isNotEmpty())
                tar.putArchiveEntry(TarArchiveEntry(name).apply { size = bytes.size.toLong() })
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
            add("files.json", manifest)
            scripts.forEach { add(it, read(it)) }
            add("install", commands.toByteArray())
        }
        return MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
    }

    // Transfer as the selected user, then enter a real interactive guest PTY. The user opens the input
    // file before sudo. Only extract the bounded, hash-checked copy in a root-owned temporary directory.
    fun args(tools: GuestTools, file: File, hash: String): Array<String> {
        require(hash.matches(Regex("[0-9a-f]{64}")) && file.length() in 1..1_048_576L)
        val (container, user) = tools.guest
        val dir = "/tmp/.antigem-tools-${UUID.randomUUID()}"
        val identity = $$"""
            set -eu
            export PATH=/usr/sbin:/usr/bin:/sbin:/bin
            [ "$(id -u)" = $${user.uid} ] && [ "$(id -un)" = $${user.name} ] && [ "$(cat /proc/1/comm)" = systemd ] || exit 45
        """.trimIndent()
        val receive = $$"""
            $$identity
            umask 077
            mkdir $$dir
            cat > $$dir/setup.tgz
            echo "$$hash  $$dir/setup.tgz" | sha256sum -c - || { rm -f $$dir/setup.tgz; rmdir $$dir; exit 45; }
        """.trimIndent()
        val install = rootInstall(user.name, user.uid, file.length(), hash)
        val command = "sudo -k -- /bin/sh -c ${RunCommand.quote(install)} < $dir/setup.tgz"
        val login = $$"""
            $$identity
            [ -t 0 ] && [ -t 1 ] || exit 45
            trap 'rm -f $$dir/setup.tgz; rmdir $$dir' EXIT
            export SHELL=/bin/sh
            cd /
            /usr/bin/script -qec $${RunCommand.quote(command)} /dev/null
        """.trimIndent()
        val remote = "/bin/sh -c " + RunCommand.quote(login)
        require(remote.toByteArray().size < 4096)
        val run = "${Droidspaces.named(container)} --user=${user.name}"
        val guard = Droidspaces.workspaceGuard(container, tools.share) + "${Droidspaces.guard(container)}; "
        val host = guard + "cat ${RunCommand.quote(file.absolutePath)} | $run --stdin run -- /bin/sh -c " +
            "${RunCommand.quote(receive)} || exit 45; " + guard + "exec $run run -- ${RunCommand.quote(remote)}"
        return arrayOf("sh", "-c", "exec su -c ${RunCommand.quote(host)}")
    }

    fun rootInstall(user: String, uid: Int, bytes: Long, hash: String): String {
        require(uid > 0 && hash.matches(Regex("[0-9a-f]{64}")) && bytes in 1..1_048_576L)
        return $$"""
            set -eu
            export PATH=/usr/sbin:/usr/bin:/sbin:/bin
            [ "$(id -u)" = 0 ] && [ "$(id -u -- $${RunCommand.quote(user)})" = $$uid ] || exit 45
            cd /
            exec 9>/run/antigem-android.lock
            flock -n 9 || { echo "AntiGem setup busy"; exit 46; }
            d=$(mktemp -d /run/antigem-android.XXXXXXXX)
            trap 'rm -rf "$d"' EXIT
            cd "$d"
            head -c $$bytes > setup.tgz
            echo "$$hash  setup.tgz" | sha256sum -c -
            tar -xzf setup.tgz --no-same-owner
            umask 022
            /usr/bin/env -i HOME=/root PATH=$PATH LANG=C.UTF-8 /bin/bash ./install </dev/null
        """.trimIndent()
    }
}
