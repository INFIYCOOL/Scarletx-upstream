package ai.antigem.data.local.droidspaces

import ai.antigem.data.local.LinuxRuntime

/** Keep only the verified destination in memory. A new PTY always gets new aliases and its own shell. */
internal class GuestShortcut {
    @Volatile private var last: LinuxRuntime.Guest? = null

    fun forget() { last = null }

    fun known(activeTab: LinuxRuntime.Guest?) = activeTab ?: last

    fun remember(target: LinuxRuntime.Guest) {
        require(target.container.pid != null)
        last = target
    }

    /** Null opens the manager. Never start, switch to another account, or fall back to the chroot here. */
    suspend fun resolve(client: Droidspaces, activeTab: LinuxRuntime.Guest? = null,
                        verifyEngine: suspend () -> Unit): LinuxRuntime.Guest? {
        // A tab switch does not open a new PTY, so the last opened guest may be a different one.
        val known = known(activeTab)
        if (known != null) {
            if (client.stillRunning(known.container)) return known
            forget()
            return null
        }
        verifyEngine()
        val container = client.containers().singleOrNull() ?: return null
        if (container.pid == null || container.managed == null) return null
        val user = client.details(container).users.singleOrNull() ?: return null
        if (user.name != container.managed?.id) return null
        client.verify(container, user)
        return LinuxRuntime.Guest(container, user)
    }

    companion object {
        val terminal = GuestShortcut()
    }
}
