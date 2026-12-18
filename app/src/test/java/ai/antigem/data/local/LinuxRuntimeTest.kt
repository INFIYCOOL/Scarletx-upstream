package ai.antigem.data.local

import ai.antigem.data.local.chroot.ChrootInstall
import ai.antigem.data.local.droidspaces.Droidspaces
import org.junit.Assert.*
import org.junit.Test

class LinuxRuntimeTest {
    private val install = ChrootInstall("/data/local/antigem/ubuntu", "linux", "Ubuntu", "aarch64",
        "ubuntu", 10459, "", 1, legacy = false)

    @Test fun existingScopesKeepTheirProfileKeys() {
        assertEquals("local", LinuxRuntime.Termux.key)
        assertEquals("ubuntu:/data/local/antigem/ubuntu", LinuxRuntime.Ubuntu(install).key)
        assertNotEquals(LinuxRuntime.Ubuntu(install).key, LinuxRuntime.Ubuntu(install.copy(path = "/data/local/other")).key)
        assertEquals("remote:https://example.invalid", LinuxRuntime.Remote("https://example.invalid").key)
    }

    @Test fun tabLabelsSurviveAGeneratedChatTitleAndARenamedGuest() {
        val guest = LinuxRuntime.Guest(Droidspaces.Container("ubuntu-2404", 38),
            Droidspaces.Account("ubuntu", 1000, "/bin/bash"))
        assertEquals("Chroot · linux · Codex", LinuxRuntime.Ubuntu(install).tabLabel("Codex"))
        assertEquals("DS · ubuntu-2404 · Project", guest.tabLabel("Project"))
        val initial = "DS · ubuntu@ubuntu-2404"
        assertEquals(initial, guest.tabLabel(initial))
        assertEquals("Project", LinuxRuntime.Termux.tabLabel("Project"))
    }

    @Test fun guestProfilesSurviveRestartButSessionsAndUsersAreDistinct() {
        val guest = Droidspaces.Container("ubuntu", 38)
        val user = Droidspaces.Account("ubuntu", 1000, "/bin/bash")
        val first = LinuxRuntime.Guest(guest, user)
        val restart = LinuxRuntime.Guest(guest.copy(pid = 82), user)
        assertEquals("droidspaces:ubuntu:ubuntu", first.key)
        assertEquals(first.key, restart.key)
        assertNotEquals(first, restart)
        assertNotEquals(first.key, LinuxRuntime.Guest(guest, user.copy(name = "other", uid = 1001)).key)
        assertNotEquals(first.key, LinuxRuntime.Ubuntu(install).key)
    }
}
