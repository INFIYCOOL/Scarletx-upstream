package ai.antigem.data.local.droidspaces

import ai.antigem.data.ide.RunCommand
import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.local.droidspaces.Droidspaces.Failure
import ai.antigem.data.local.droidspaces.Droidspaces.Problem
import android.content.Context
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Host paths come from the selected Ubuntu installation, never an Android shell's HOME. */
internal data class ProjectsShare(val root: String, val user: String, val owner: Int) {
    init {
        require(root.matches(Regex("/data/(?:[A-Za-z0-9._-]+/)+[A-Za-z0-9._-]+")))
        require(root.split('/').none { it == ".." || it == "." })
        require(root != Droidspaces.BASE && !root.startsWith("${Droidspaces.BASE}/"))
        require(user.matches(Regex("[a-z_][a-z0-9_-]{0,30}")) && user != "root" && owner > 0)
    }
    val source = "$root/home/$user/projects"

    /** The guest UID can differ from the Android UID of the original chroot user. */
    fun bind(account: Droidspaces.Account) =
        "--bind=$source:/home/${account.name}/projects:rw:owner=${account.uid}"
}

internal data class EngineChecks(val passed: Set<String>) {
    val missing = required - passed
    val supported get() = missing.isEmpty()
    val nat get() = passed.containsAll(listOf("net_ns", "veth"))
    val isolated get() = passed.containsAll(listOf("user_ns", "seccomp", "cgroup2"))
    val systemd get() = passed.containsAll(listOf("cgroup2", "cgroup_ns"))
    val image get() = passed.containsAll(listOf("loop", "ext4"))
    val terminal get() = passed.containsAll(listOf("pty", "devpts"))
    val mapping get() = "idmapped_binds" in passed
    val ubuntuBase get() = supported && nat && systemd && terminal
    val ubuntuReady get() = ubuntuBase && isolated && mapping

    companion object {
        // The CLI returns success even if a MUST probe failed.
        private val required = setOf("requirements_met", "root", "kernel_version", "pid_ns", "mnt_ns",
            "uts_ns", "ipc_ns", "pivot_root", "procfs", "sysfs", "seccomp")

        fun parse(json: String): EngineChecks {
            val report = Json.parseToJsonElement(json).jsonObject
            require(report["version"]?.jsonPrimitive?.content == Engine.VERSION)
            return EngineChecks(report.filterValues { it.jsonPrimitive.intOrNull == 1 }.keys)
        }
    }
}

internal data class EngineStatus(
    val daemon: Boolean,
    val module: Module,
    val projects: ProjectsShare?,
    val checks: EngineChecks?
) {
    enum class Module { ABSENT, INSTALLED, DISABLED, UNAVAILABLE, CONFLICT }

    companion object {
        fun parse(output: String, projects: ProjectsShare?, probe: Boolean): EngineStatus {
            val rows = output.trimEnd().lines()
            require(rows.size == if (probe) 5 else 4)
            require(rows[0] == "v${Engine.VERSION}" && rows[1] in listOf("daemon", "direct"))
            require(rows[3] in listOf("projects", "unavailable"))
            return EngineStatus(rows[1] == "daemon", Module.valueOf(rows[2].uppercase()),
                projects?.takeIf { rows[3] == "projects" }, if (probe) EngineChecks.parse(rows[4]) else null)
        }
    }
}

/** Only an explicit UI action may deploy files or install the separate boot module. */
internal class Engine(context: Context) {
    private val app = context.applicationContext

    suspend fun status() = execute("status")
    suspend fun deploy() = execute("deploy")
    suspend fun check() = execute("probe")
    suspend fun installConfirmedModule() = execute("module")

    suspend fun installGuest(share: ProjectsShare, size: Int, privileged: Boolean, name: String,
                             image: RootfsImage, progress: suspend (Int) -> Unit) {
        require(GuestSystem.validName(name) && image.supported)
        val before = check()
        val checks = before.checks ?: throw Failure(Problem.FAILED)
        if (before.projects != share || !checks.ubuntuBase ||
            (if (privileged) share.owner !in 10000..65533 else !checks.ubuntuReady) ||
            (size != 0 && !checks.image))
            throw Failure(Problem.WORKSPACE)
        if (Droidspaces().containers().any { it.name.equals(name, true) }) throw Failure(Problem.CONFLICT)
        val file = File.createTempFile("guest-", ".tar.${image.format}", app.cacheDir)
        try {
            UbuntuGuest.download(file, image, progress)
            progress(-1)
            // A configuration change can cancel the screen. Finish publication or cleanup first.
            withContext(NonCancellable) {
                execute("status", UbuntuGuest.Install(file, share, size, privileged, name, image))
            }
        } finally {
            file.delete()
        }
    }

    private suspend fun execute(action: String, install: UbuntuGuest.Install? = null): EngineStatus = mutex.withLock {
        withContext(Dispatchers.IO) {
            val manifest = try {
                app.assets.open("droidspaces/SHA256SUMS").use { it.readBytes() }
            } catch (_: FileNotFoundException) {
                throw Failure(Problem.UNBUNDLED)
            }
            val digest = verifyManifest(manifest)
            val share = ChrootManager.activeInstall(app)?.let {
                runCatching { ProjectsShare(it.path.trimEnd('/'), it.user, it.uid) }.getOrNull()
            }
            val staging = if (action == "deploy") File(app.cacheDir, "engine-${UUID.randomUUID()}") else null
            try {
                if (staging != null) {
                    check(staging.mkdir())
                    for (name in files + "SHA256SUMS") {
                        app.assets.open("droidspaces/$name").use { input ->
                            File(staging, name).outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                }
                val args = listOf(action, digest, staging?.absolutePath.orEmpty(), share?.source.orEmpty(),
                    share?.owner?.toString().orEmpty()).joinToString(" ") { RunCommand.quote(it) }
                val control = app.assets.open("droidspaces/control.sh").bufferedReader().use { it.readText() }
                val extra = if (install == null) "" else {
                    if (install.share != share) throw Failure(Problem.CHANGED)
                    val script = app.assets.open("droidspaces/ubuntu.sh").bufferedReader().use { it.readText() }
                    "\n" + install.command(script)
                }
                val result = rootCommand("set -- $args\n$control$extra", if (install != null) 900_000 else 45_000)
                EngineStatus.parse(result, share, action == "deploy" || action == "probe")
            } finally {
                staging?.deleteRecursively()
            }
        }
    }

    companion object {
        const val VERSION = "7.6.0"
        private val mutex = Mutex()
        private val files = setOf("droidspaces", "busybox", "service.sh", "module.prop", "rootfs_jail.sh",
            "post_extract_fixes.sh", "validate_rootfs.sh", "sparsemgr.sh")
        private val item = Regex("([a-f0-9]{64})  ([a-z0-9_.]+)")

        internal fun verifyManifest(bytes: ByteArray): String {
            val names = bytes.toString(Charsets.UTF_8).trimEnd('\n').lines().map {
                item.matchEntire(it)?.groupValues?.get(2) ?: throw Failure(Problem.CONFLICT)
            }
            if (names.size != files.size || names.toSet() != files) throw Failure(Problem.CONFLICT)
            return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        }
    }
}
