package ai.antigem.data.ide

import ai.antigem.data.daemon.FileReadOutcome
import ai.antigem.data.daemon.FileSaveResult
import ai.antigem.data.daemon.IdeApiClient
import ai.antigem.data.daemon.computeSha256
import ai.antigem.data.local.LocalEnvironmentManager
import ai.antigem.data.local.LinuxRuntime
import android.content.Context
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object RunConfigManager : WorkspaceProfiles(null) {
    const val PROJECT_FILE = ".antigem/run.json"
    const val LEGACY_FILE = ".ide/launch.json"
    const val GLOBAL_FILE = ".antigem/global-run.json"
}

open class WorkspaceProfiles internal constructor(private val workspace: ai.antigem.data.daemon.IdeWorkspace?) {
    private val api get() = workspace?.api ?: IdeApiClient
    private val MAX_PROFILE_BYTES = 2L * 1024 * 1024

    val target: String get() = workspace?.guest?.key ?: LinuxRuntime.current().key

    private fun readLocal(path: String): ProfileRead {
        val file = File(path)
        return try {
            Os.lstat(path)
            if (file.isFile && file.length() <= MAX_PROFILE_BYTES) ProfileRead.Text(file.readText())
            else ProfileRead.Unavailable
        } catch (e: ErrnoException) {
            if (e.errno == OsConstants.ENOENT) ProfileRead.Missing else ProfileRead.Unavailable
        } catch (_: Exception) {
            ProfileRead.Unavailable
        }
    }

    private fun writeLocal(path: String, content: String, previous: String?): Boolean = runCatching {
        val file = File(path)
        val parent = file.parentFile ?: return false
        if (!parent.isDirectory && !parent.mkdirs()) return false
        val tmp = File.createTempFile(".run-", ".json", parent)
        try {
            tmp.writeText(content)
            if (previous == null) {
                // A concurrent creator wins. Never truncate their file.
                Os.link(tmp.path, path)
            } else {
                val stat = Os.lstat(path)
                if (!OsConstants.S_ISREG(stat.st_mode) || readLocal(path) != ProfileRead.Text(previous)) return false
                Os.chmod(tmp.path, stat.st_mode and 0x1ff)
                Os.rename(tmp.path, path)
            }
            true
        } finally {
            tmp.delete()
        }
    }.getOrDefault(false)

    private suspend fun readProjectFile(path: String): ProfileRead {
        if (target == "local") return readLocal(path)
        return when (val r = api.readFileLimited(path, MAX_PROFILE_BYTES)) {
            is FileReadOutcome.Ok -> if (r.result.category == "text") ProfileRead.Text(r.result.content) else ProfileRead.Unavailable
            is FileReadOutcome.Failed -> if (r.missing) ProfileRead.Missing else ProfileRead.Unavailable
            is FileReadOutcome.TooLarge -> ProfileRead.Unavailable
        }
    }

    private val projects = RunProfileStore({ target }, ::readProjectFile) { path, content, previous ->
        if (target == "local") writeLocal(path, content, previous)
        else {
            // The bridge creates parent directories. A non-hash sentinel conflicts with ANY existing file.
            api.saveFileDetailed(path, content,
                expectedHash = previous?.let(::computeSha256) ?: "NEW") is FileSaveResult.Success
        }
    }
    private val globals = RunProfileStore({ "global" }, { readLocal(it) }) { p, text, old -> writeLocal(p, text, old) }

    suspend fun readText(path: String): String? = withContext(Dispatchers.IO) {
        (readProjectFile(path) as? ProfileRead.Text)?.content
    }

    internal suspend fun loadProject(folder: String): RunProfiles = withContext(Dispatchers.IO) {
        val root = folder.trimEnd('/')
        projects.load("$root/${RunConfigManager.PROJECT_FILE}", "$root/${RunConfigManager.LEGACY_FILE}")
    }

    internal suspend fun loadGlobal(context: Context): RunProfiles = withContext(Dispatchers.IO) {
        val guest = workspace?.guest
        if (guest != null) projects.load("/home/${guest.user.name}/${RunConfigManager.GLOBAL_FILE}")
        else globals.load(File(LocalEnvironmentManager.getHomeDir(context), RunConfigManager.GLOBAL_FILE).path)
    }

    internal suspend fun save(snapshot: RunProfiles?, commands: List<RunConfiguration>): Boolean = withContext(Dispatchers.IO) {
        if (workspace != null && (!workspace.canRun || snapshot?.target != target)) return@withContext false
        val store = if (snapshot?.target == "global") globals else projects
        store.save(snapshot, commands)
    }

    internal suspend fun openProfileFile(folder: String, activeFilePath: String?): Pair<String, String>? =
        withContext(Dispatchers.IO) {
            val sample = activeFilePath?.let { getDefaultRunnerForFile(it, folder) } ?: RunConfiguration(
                name = "Run Active File", command = "python3 \"\${file}\"", cwd = "\${fileDirname}"
            )
            projects.open(loadProject(folder), sample)
        }

    private val SUPPORTED_EXTENSIONS = setOf(
        "c", "cpp", "cc", "cxx", "c++",
        "py", "pyw",
        "js", "mjs", "cjs",
        "ts", "mts", "cts",
        "php",
        "sh", "bash", "zsh",
        "rs",
        "go",
        "java",
        "kts",
        "rb",
        "lua",
        "r"
    )

    fun hasDefaultRunnerForFile(filePath: String?): Boolean {
        if (filePath.isNullOrBlank()) return false
        val ext = File(filePath).extension.lowercase()
        return ext in SUPPORTED_EXTENSIONS
    }

    fun getDefaultRunnerForFile(filePath: String, projectPath: String?): RunConfiguration? {
        val file = File(filePath)
        val ext = file.extension.lowercase()

        return when (ext) {
            "c" -> RunConfiguration(
                name = "Compile & Run C (${file.name})",
                type = "terminal",
                command = "mkdir -p \"\${TMPDIR:-\$PREFIX/tmp}\" && gcc -Wall -O2 \"\${file}\" -o \"\${TMPDIR:-\$PREFIX/tmp}/\${fileBasenameNoExtension}\" && \"\${TMPDIR:-\$PREFIX/tmp}/\${fileBasenameNoExtension}\"",
                cwd = "\${fileDirname}"
            )
            "cpp", "cc", "cxx", "c++" -> RunConfiguration(
                name = "Compile & Run C++ (${file.name})",
                type = "terminal",
                command = "mkdir -p \"\${TMPDIR:-\$PREFIX/tmp}\" && g++ -Wall -O2 \"\${file}\" -o \"\${TMPDIR:-\$PREFIX/tmp}/\${fileBasenameNoExtension}\" && \"\${TMPDIR:-\$PREFIX/tmp}/\${fileBasenameNoExtension}\"",
                cwd = "\${fileDirname}"
            )
            "py", "pyw" -> RunConfiguration(
                name = "Run Python (${file.name})",
                type = "terminal",
                command = "python3 \"\${file}\"",
                cwd = "\${fileDirname}"
            )
            "js", "mjs", "cjs" -> RunConfiguration(
                name = "Run Node.js (${file.name})",
                type = "terminal",
                command = "node \"\${file}\"",
                cwd = "\${fileDirname}"
            )
            "ts", "mts", "cts" -> RunConfiguration(
                name = "Run TypeScript (${file.name})",
                type = "terminal",
                command = "npx tsx \"\${file}\"",
                cwd = "\${fileDirname}"
            )
            "php" -> RunConfiguration(
                name = "Run PHP CLI (${file.name})",
                type = "terminal",
                command = "php \"\${file}\"",
                cwd = "\${fileDirname}"
            )
            "sh", "bash", "zsh" -> RunConfiguration(
                name = "Execute Shell Script (${file.name})",
                type = "terminal",
                command = "bash \"\${file}\"",
                cwd = "\${fileDirname}"
            )
            "rs" -> RunConfiguration(
                name = "Compile & Run Rust (${file.name})",
                type = "terminal",
                command = "mkdir -p \"\${TMPDIR:-\$PREFIX/tmp}\" && rustc \"\${file}\" -o \"\${TMPDIR:-\$PREFIX/tmp}/\${fileBasenameNoExtension}\" && \"\${TMPDIR:-\$PREFIX/tmp}/\${fileBasenameNoExtension}\"",
                cwd = "\${fileDirname}"
            )
            "go" -> RunConfiguration(
                name = "Run Go (${file.name})",
                type = "terminal",
                command = "go run \"\${file}\"",
                cwd = "\${fileDirname}"
            )
            "java" -> RunConfiguration(
                name = "Compile & Run Java (${file.name})",
                type = "terminal",
                command = "mkdir -p \"\${TMPDIR:-\$PREFIX/tmp}\" && javac -d \"\${TMPDIR:-\$PREFIX/tmp}\" \"\${file}\" && java -cp \"\${TMPDIR:-\$PREFIX/tmp}\" \"\${fileBasenameNoExtension}\"",
                cwd = "\${fileDirname}"
            )
            "kts" -> RunConfiguration(
                name = "Run Kotlin Script (${file.name})",
                type = "terminal",
                command = "kotlinc -script \"\${file}\"",
                cwd = "\${fileDirname}"
            )
            "rb" -> RunConfiguration(
                name = "Run Ruby (${file.name})",
                type = "terminal",
                command = "ruby \"\${file}\"",
                cwd = "\${fileDirname}"
            )
            "lua" -> RunConfiguration(
                name = "Run Lua (${file.name})",
                type = "terminal",
                command = "lua \"\${file}\"",
                cwd = "\${fileDirname}"
            )
            "r" -> RunConfiguration(
                name = "Run R Script (${file.name})",
                type = "terminal",
                command = "Rscript \"\${file}\"",
                cwd = "\${fileDirname}"
            )
            else -> null
        }
    }
}
