package ai.antigem.data.local

import ai.antigem.data.local.chroot.ChrootFound
import ai.antigem.data.local.chroot.ChrootInstall
import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.local.droidspaces.Droidspaces
import ai.antigem.data.local.droidspaces.GuestIde
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.data.daemon.IdeDaemonManager
import android.content.Context
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** The phone default is retained underneath a guest workspace or a remote connection. */
internal data class WorkspaceSelection(
    val local: ChrootInstall?,
    val remote: Boolean,
    val guest: LinuxRuntime.Guest?
) {
    val canChangeLocal get() = !remote && guest == null

    fun canChoose(install: ChrootInstall) = canChangeLocal && local?.path != install.path

    companion object {
        fun isActive(guest: LinuxRuntime.Guest?, container: Droidspaces.Container): Boolean =
            guest != null && container.pid != null && guest.container.name == container.name &&
                guest.container.pid == container.pid

        fun current(context: Context) = WorkspaceSelection(
            (LinuxRuntime.phone(context) as? LinuxRuntime.Ubuntu)?.install,
            AuthPreferences.currentRemoteMode, GuestIde.active.value?.target
        )
    }
}

/** Only the explicit switch-and-reopen confirmation in the workspace manager reaches this operation. */
internal data class ChrootChange(val before: WorkspaceSelection, val target: ChrootInstall) {
    fun valid(current: WorkspaceSelection, installs: List<ChrootInstall>, found: List<ChrootFound>): Boolean {
        if (current != before || !current.canChoose(target) || target !in installs) return false
        val actual = found.singleOrNull { it.path == target.path } ?: return false
        return if (actual.hasManifest) actual.toInstall() == target
        else target.legacy && actual.legacyUser == target.user
    }

    suspend fun applyConfirmed(context: Context) = GuestIde.whileDisconnected {
        val app = context.applicationContext
        val found = ChrootManager.scan(app, target.path)
        fun verify() {
            check(valid(WorkspaceSelection.current(app), ChrootManager.installs.value, found))
            check(IdeDaemonManager.openTabs.value.none { it.isModified })
        }
        check(app.packageManager.getLaunchIntentForPackage(app.packageName)?.component != null)
        verify()
        // A window rotation must not interrupt the handoff after the previous bridge releases its ports.
        withContext(NonCancellable) {
            before.local?.let { previous ->
                check(ChrootManager.stopBridge(app, previous).ok)
                verify()
            }
            ChrootManager.activate(app, target)
            ChrootManager.reopenApp(app)
        }
    }
}
