package ai.antigem.data.local

import ai.antigem.data.daemon.IdeApiClient
import ai.antigem.data.local.chroot.ChrootInstall
import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.local.droidspaces.Droidspaces
import ai.antigem.data.preferences.AuthPreferences
import android.content.Context

/** A snapshot. Persisted run profiles, open PTYs and quick commands keep their original keys. */
internal sealed class LinuxRuntime(val key: String) {
    data object Termux : LinuxRuntime("local")
    data class Ubuntu(val install: ChrootInstall) : LinuxRuntime("ubuntu:${install.path}")
    data class Remote(val url: String) : LinuxRuntime("remote:$url")
    data class Guest(val container: Droidspaces.Container, val user: Droidspaces.Account) :
        LinuxRuntime("droidspaces:${container.name}:${user.name}")

    /** A shell or Codex can change the window title, but never the environment it was opened in. */
    fun tabLabel(title: String): String = when (this) {
        is Ubuntu -> "Chroot · ${install.name} · $title"
        is Guest -> if (title == "DS · ${user.name}@${container.name}") title else "DS · ${container.name} · $title"
        else -> title
    }

    companion object {
        /** A remote IDE connection does not change the local phone's environment. */
        fun phone(context: Context): LinuxRuntime {
            ChrootManager.init(context)
            return device()
        }

        private fun device(): LinuxRuntime {
            val ubuntu = if (ChrootManager.isActiveNow()) ChrootManager.activeInstallNow() else null
            return if (ubuntu == null) Termux else Ubuntu(ubuntu)
        }

        /** Only route tools to a guest after the guest's own IDE transport is available. */
        fun current(): LinuxRuntime = if (AuthPreferences.currentRemoteMode) Remote(IdeApiClient.baseUrl) else device()
    }
}
