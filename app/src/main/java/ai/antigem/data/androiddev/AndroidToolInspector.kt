package ai.antigem.data.androiddev

import ai.antigem.data.daemon.IdeApiClient
import ai.antigem.data.ide.RunConfigManager
import ai.antigem.data.local.LocalEnvironmentManager
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.chroot.ChrootSetup
import ai.antigem.data.local.droidspaces.Droidspaces
import ai.antigem.data.local.droidspaces.Engine
import ai.antigem.data.preferences.AuthPreferences
import android.content.Context
import android.os.Build
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Read-only operations. Neither a project scan nor a local inventory initiates catalog or package downloads. */
internal object AndroidToolInspector {
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).callTimeout(35, TimeUnit.SECONDS).build()
    }

    fun target(): ToolTarget? {
        val install = when (val current = LinuxRuntime.current()) {
            is LinuxRuntime.Ubuntu -> current.install
            LinuxRuntime.Termux -> null
            else -> return null
        }
        val runtime = if (install == null) "PRoot · ${AndroidDevManager.CONTAINER}"
            else "${install.name} · ${install.user} · ${install.path}"
        return ToolTarget(runtime, if (install != null) "${ChrootSetup.OPT}/android-sdk" else "/root/android-sdk",
            Build.SUPPORTED_ABIS.firstOrNull() != "x86_64")
    }

    fun managedSource() = if (ChrootSetup.install() == null) EnvironmentSource.PROOT else EnvironmentSource.SHELL

    suspend fun hasContainer(context: Context): Boolean =
        ChrootSetup.install() != null || withContext(Dispatchers.IO) { hasLocalContainer(context) }

    private fun hasLocalContainer(context: Context): Boolean {
        val root = File(LocalEnvironmentManager.getPrefixDir(context),
            "var/lib/proot-distro/containers/${AndroidDevManager.CONTAINER}/rootfs")
        return File(root, "usr/bin/apt-get").isFile
    }

    /** Discover installed runtimes and saved profile names without connecting or returning credentials. */
    suspend fun localRuntimes(context: Context) = withContext(Dispatchers.IO) {
        val saved = AuthPreferences(context).listProfiles(remote = true)
            .map { it.optString("name") }.filter(String::isNotBlank).distinct()
        LocalRuntimes(LocalEnvironmentManager.isTermuxInstalled(context), hasLocalContainer(context), saved)
    }

    data class LocalRuntimes(val termux: Boolean, val proot: Boolean, val remoteProfiles: List<String>)

    suspend fun project(folder: String?, profiles: ai.antigem.data.ide.WorkspaceProfiles = RunConfigManager): AndroidProject? = withContext(Dispatchers.IO) {
        if (folder.isNullOrBlank()) return@withContext null
        val runtime = profiles.target
        AndroidProjectInspector.inspect(folder) { path ->
            ensureActive()
            if (runtime == profiles.target) profiles.readText(path) else null
        }?.takeIf { runtime == profiles.target }
    }

    internal fun inspector(context: Context) =
        context.assets.open("android-tools/inspect.sh").bufferedReader().use { it.readText() }

    suspend fun guestEnvironment(context: Context, opened: LinuxRuntime.Guest?): EnvironmentReport =
        withContext(Dispatchers.IO) {
            if (AuthPreferences.currentRemoteMode) return@withContext EnvironmentReport.Problem.CHANGED
            try {
                Engine(context).status()
                EnvironmentReport.guest(Droidspaces(), opened, inspector(context))
            } catch (e: Droidspaces.Failure) {
                EnvironmentReport.guestFailure(e.problem)
            }
        }

    /** Package changes and build reviews are always tied to the IDE runtime. */
    suspend fun environment(context: Context, source: EnvironmentSource, wrapper: String? = null): ToolEnvironment? =
        (inspect(context, source, wrapper) as? EnvironmentReport.Ready)?.environment

    suspend fun inspect(context: Context, source: EnvironmentSource, wrapper: String? = null): EnvironmentReport =
        withContext(Dispatchers.IO) {
            val runtime = RunConfigManager.target
            val unavailable = EnvironmentReport.Problem.UNAVAILABLE
            val changed = EnvironmentReport.Problem.CHANGED
            if (source == EnvironmentSource.BRIDGE) {
                val records = IdeApiClient.toolEnvironment() ?: return@withContext unavailable
                return@withContext if (runtime == RunConfigManager.target) EnvironmentReport.parse(records) else changed
            }
            val expected = target() ?: return@withContext unavailable
            val chroot = ChrootSetup.install()
            if (source == EnvironmentSource.PROOT && (chroot != null || !hasContainer(context))) return@withContext unavailable
            if (chroot == null && !LocalEnvironmentManager.isInstalled(context)) return@withContext unavailable
            val body = inspector(context)
            val sdk = expected.sdk.takeIf { chroot != null || source != EnvironmentSource.SHELL }.orEmpty()
            val version = wrapper?.takeIf { it.matches(Regex("[0-9][0-9a-z.-]{0,80}")) }.orEmpty()
            val args = "${ChrootSetup.quote(sdk)} /usr/lib/jvm ${ChrootSetup.quote(version)}"
            // Avoid sending a large base64-encoded program in the root manager's command line.
            val probe = if (chroot != null) "/bin/bash -s -- $args" else "bash -c ${ChrootSetup.quote(body)} _ $args"
            val command = when (source) {
                EnvironmentSource.SHELL -> "exec $probe"
                EnvironmentSource.PROOT -> "exec proot-distro login ${ChrootSetup.quote(AndroidDevManager.CONTAINER)} -- /bin/bash -lc ${ChrootSetup.quote(probe)}"
                // A single quoted argument works with old and new adev launchers.
                EnvironmentSource.ADEV -> "exec adev ${ChrootSetup.quote(probe)}"
                EnvironmentSource.BRIDGE -> return@withContext unavailable
            }
            if (expected != target()) return@withContext changed
            val lines = if (chroot != null) {
                val result = ChrootSetup.asRunningUser(context, chroot, command, stdin = body.toByteArray())
                if (!result.ok) return@withContext EnvironmentReport.chrootFailure(result.exitCode, result.err)
                result.out
            } else {
                val result = LocalEnvironmentManager.executeCommand(command, context, timeoutSeconds = 30)
                if (result.exitCode != 0) return@withContext unavailable
                result.output.lines()
            }
            if (expected != target() || runtime != RunConfigManager.target) changed else EnvironmentReport.parse(lines)
        }

    private fun cache(context: Context) = File(context.cacheDir, "android-sdk-repository2-4.xml")

    suspend fun cachedCatalog(context: Context): AndroidCatalog = withContext(Dispatchers.IO) {
        val file = cache(context)
        if (!file.isFile || file.length() > AndroidCatalog.MAX_BYTES) return@withContext AndroidCatalog()
        runCatching { AndroidCatalog.parse(file.readText(), file.lastModified()) }.getOrElse { AndroidCatalog() }
    }

    /** Explicit refresh only. Validate before replacing a usable offline catalog. */
    suspend fun downloadCatalog(context: Context): AndroidCatalog = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(AndroidCatalog.URL).build()
        val xml = http.newCall(request).execute().use { response ->
            check(response.isSuccessful)
            val source = requireNotNull(response.body).source()
            check(!source.request(AndroidCatalog.MAX_BYTES.toLong() + 1))
            source.readUtf8()
        }
        val catalog = AndroidCatalog.parse(xml, System.currentTimeMillis())
        ensureActive()
        val partial = File.createTempFile("sdk-index-", ".tmp", context.cacheDir)
        try {
            partial.writeText(xml)
            check(partial.renameTo(cache(context)))
        } finally { partial.delete() }
        catalog
    }
}
