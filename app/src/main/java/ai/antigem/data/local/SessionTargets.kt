package ai.antigem.data.local

import ai.antigem.data.local.chroot.ChrootInstall

/** A one-off destination. Choosing a row must never change the IDE or the phone's default. */
internal sealed interface SessionTarget {
    data class Local(val runtime: LinuxRuntime) : SessionTarget {
        init { require(runtime is LinuxRuntime.Ubuntu || runtime === LinuxRuntime.Termux) }

        fun available(installs: List<ChrootInstall>, termuxReady: Boolean): Boolean = when (runtime) {
            is LinuxRuntime.Ubuntu -> runtime.install in installs
            else -> termuxReady
        }
    }

    /** Null means discover a unique guest or open the manager. A named guest is always pinned. */
    data class Container(val guest: LinuxRuntime.Guest?) : SessionTarget
    data object Ssh : SessionTarget
}

internal data class SessionChoice(val target: SessionTarget, val workspace: Boolean, val available: Boolean)

/** A menu snapshot uses only in-memory targets and the local bootstrap status. No su or guest probes. */
internal fun sessionChoices(
    installs: List<ChrootInstall>,
    termuxReady: Boolean,
    workspace: LinuxRuntime,
    shortcut: LinuxRuntime.Guest?,
    ssh: Boolean
): List<SessionChoice> = buildList {
    fun local(runtime: LinuxRuntime) {
        val target = SessionTarget.Local(runtime)
        add(SessionChoice(target, workspace == runtime, target.available(installs, termuxReady)))
    }
    installs.distinctBy { it.path }.forEach { local(LinuxRuntime.Ubuntu(it)) }
    val guest = workspace as? LinuxRuntime.Guest
    add(SessionChoice(SessionTarget.Container(guest ?: shortcut), guest != null, true))
    if (guest != null && shortcut != null && shortcut.container.name != guest.container.name) {
        add(SessionChoice(SessionTarget.Container(shortcut), false, true))
    }
    local(LinuxRuntime.Termux)
    if (ssh) add(SessionChoice(SessionTarget.Ssh, workspace is LinuxRuntime.Remote, true))
}
