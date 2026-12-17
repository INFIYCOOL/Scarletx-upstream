package ai.antigem.data.local

import ai.antigem.data.local.chroot.ChrootInstall
import ai.antigem.data.local.droidspaces.Droidspaces
import org.junit.Assert.*
import org.junit.Test

class SessionTargetsTest {
    private val install = ChrootInstall("/data/local/antigem/ubuntu-26.04", "ubuntu-26.04", "Ubuntu", "aarch64",
        "ubuntu", 10459, "", 1, legacy = false)
    private val chroot = LinuxRuntime.Ubuntu(install)
    private val guest = LinuxRuntime.Guest(Droidspaces.Container("ubuntu-2404", 100),
        Droidspaces.Account("ubuntu", 1000, "/bin/bash"))
    private val local = SessionTarget.Local(chroot)
    private val termux = SessionTarget.Local(LinuxRuntime.Termux)
    private val ds = SessionTarget.Container(guest)

    @Test fun eitherWorkspaceOffersBothUbuntusExactlyOnce() {
        for (workspace in listOf(chroot, guest)) {
            val choices = sessionChoices(listOf(install), false, workspace, guest, false)
            assertEquals(listOf(local, ds), choices.filter { it.available }.map { it.target })
            assertEquals(if (workspace == chroot) local else ds, choices.single { it.workspace }.target)
            assertFalse(choices.single { it.target == termux }.available)
        }
    }

    @Test fun noKnownContainerKeepsDiscoveryAndTermuxSeparate() {
        val choices = sessionChoices(emptyList(), true, LinuxRuntime.Termux, null, false)
        assertEquals(listOf(SessionTarget.Container(null), termux), choices.map { it.target })
        assertEquals(termux, choices.single { it.workspace }.target)
        assertTrue(choices.all { it.available })
    }

    @Test fun selectingAnotherGuestDoesNotReplaceThePinnedWorkspace() {
        val other = guest.copy(container = Droidspaces.Container("debian", 211))
        val choices = sessionChoices(listOf(install), true, guest, other, false)
        assertEquals(ds, choices.single { it.workspace }.target)
        assertEquals(listOf(ds, SessionTarget.Container(other)), choices.map { it.target }.filterIsInstance<SessionTarget.Container>())
        val stale = guest.copy(container = guest.container.copy(pid = 90))
        val sameName = sessionChoices(listOf(install), true, guest, stale, false)
        assertEquals(listOf(ds), sameName.map { it.target }.filterIsInstance<SessionTarget.Container>())
    }

    @Test fun changedOrMissingLocalTargetDoesNotFallBack() {
        assertTrue(local.available(listOf(install), false))
        assertFalse(local.available(emptyList(), true))
        assertFalse(local.available(listOf(install.copy(user = "different")), true))
        assertFalse(local.available(listOf(install.copy(path = "/data/local/antigem/other")), true))
        assertFalse(termux.available(listOf(install), false))
        assertTrue(runCatching { SessionTarget.Local(guest) }.isFailure)
        assertTrue(runCatching { SessionTarget.Local(LinuxRuntime.Remote("remote")) }.isFailure)
    }

    @Test fun sshAndMultipleChrootsKeepTheirOwnDestination() {
        val second = install.copy(name = "ubuntu-22.04", path = "/data/local/antigem/ubuntu-22.04")
        val choices = sessionChoices(listOf(install, second, install), true, LinuxRuntime.Remote("server"), guest, true)
        assertEquals(listOf(local, SessionTarget.Local(LinuxRuntime.Ubuntu(second)), ds, termux, SessionTarget.Ssh),
            choices.map { it.target })
        assertEquals(SessionTarget.Ssh, choices.single { it.workspace }.target)
        val connected = sessionChoices(listOf(install), true, guest, null, true)
        assertEquals(ds, connected.single { it.workspace }.target)
        assertTrue(connected.any { it.target == SessionTarget.Ssh && it.available })
    }
}
