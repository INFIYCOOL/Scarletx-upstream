package ai.antigem.data.androiddev

import ai.antigem.data.local.LocalEnvironmentManager
import ai.antigem.data.local.chroot.ChrootSetup
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Only reachable from the confirmed local Ubuntu profile editor. No server, root shell or project input. */
internal object BuildProfileWriter {
    private val lock = Mutex()

    suspend fun apply(context: Context, profile: BuildProfile, ids: Set<String>): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            val chroot = ChrootSetup.install()
            if (AndroidToolInspector.target() != profile.target) return@withLock false
            val env = AndroidToolInspector.environment(context, AndroidToolInspector.managedSource()) ?: return@withLock false
            val args = profile.arguments(BuildProfile.from(AndroidToolInspector.target(), env), ids) ?: return@withLock false
            val script = context.assets.open("android-tools/profile.py").bufferedReader().use { it.readText() }
            val run = "/usr/bin/python3 -I -c " + (listOf(script) + args).joinToString(" ", transform = ChrootSetup::quote)
            ensureActive()
            if (AndroidToolInspector.target() != profile.target || ChrootSetup.install() != chroot) return@withLock false
            if (chroot != null) {
                val result = ChrootSetup.asRunningUser(context, chroot, "exec $run")
                result.ok && "AG_PROFILE_OK" in result.out
            } else {
                val container = ChrootSetup.quote(AndroidDevManager.CONTAINER)
                val result = LocalEnvironmentManager.executeCommand("exec proot-distro login $container -- $run",
                    context, timeoutSeconds = 30)
                result.exitCode == 0 && result.output.lineSequence().any { it == "AG_PROFILE_OK" }
            }
        }
    }
}
