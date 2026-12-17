package ai.antigem.data.local

import ai.antigem.data.local.chroot.ChrootFound
import ai.antigem.data.local.chroot.ChrootInstall
import ai.antigem.data.local.droidspaces.Droidspaces
import org.junit.Assert.*
import org.junit.Test

class WorkspaceSelectionTest {
    private val first = ChrootInstall("/data/local/antigem/ubuntu-26.04", "ubuntu", "Ubuntu 26.04", "aarch64",
        "ubuntu", 10459, "Ubuntu Base", 10L, legacy = false)
    private val other = first.copy(path = "/data/local/antigem/ubuntu-24.04", os = "Ubuntu 24.04", user = "alex")
    private val phone = WorkspaceSelection(first, false, null)
    private val guest = LinuxRuntime.Guest(Droidspaces.Container("ubuntu-2404", 1234),
        Droidspaces.Account("ubuntu", 1000, "/bin/bash"))
    private val change = ChrootChange(phone, other)
    private val installs = listOf(first, other)

    private fun found(install: ChrootInstall) = ChrootFound(install.path, install.os, install.arch,
        install.toManifest().trim().lines().associate { it.substringBefore('=') to it.substringAfter('=') },
        legacyUser = null, running = false)

    @Test fun sameDisplayNameDoesNotSelectTheWrongPath() {
        assertFalse(phone.canChoose(first))
        assertTrue(phone.canChoose(other))
        assertTrue(change.valid(phone, installs, installs.map(::found)))
        assertFalse(change.valid(phone, installs, listOf(found(first))))
        assertFalse(change.valid(phone, listOf(first), listOf(found(other))))
        assertFalse(ChrootChange(phone, first).valid(phone, installs, installs.map(::found)))
    }

    @Test fun guestAndServerProtectTheLocalDefault() {
        for (blocked in listOf(phone.copy(guest = guest), phone.copy(remote = true))) {
            assertEquals(first, blocked.local)
            assertFalse(blocked.canChoose(other))
            assertFalse(change.valid(blocked, installs, installs.map(::found)))
            assertFalse(ChrootChange(blocked, other).valid(blocked, installs, installs.map(::found)))
        }
    }

    @Test fun onlyMatchingLiveGuestGetsTheWorkspaceBadge() {
        val container = guest.container
        assertTrue(WorkspaceSelection.isActive(guest, container.copy(os = "Ubuntu")))
        assertFalse(WorkspaceSelection.isActive(null, container))
        assertFalse(WorkspaceSelection.isActive(guest, container.copy(pid = 4321)))
        assertFalse(WorkspaceSelection.isActive(guest, container.copy(pid = null)))
        assertFalse(WorkspaceSelection.isActive(guest, container.copy(name = "debian-13")))
    }

    @Test fun changesAfterReviewAndAmbiguousScansAreRejected() {
        assertFalse(change.valid(phone.copy(local = null), installs, installs.map(::found)))
        for (changed in listOf(other.copy(uid = 10001), other.copy(createdAt = 18L), other.copy(user = "different"))) {
            assertFalse(change.valid(phone, installs, listOf(found(changed))))
        }
        assertFalse(change.valid(phone, installs, listOf(found(other), found(other))))
        assertFalse(change.valid(phone, installs, emptyList()))
    }

    @Test fun phoneWithoutActiveChrootCanChooseARegisteredSystem() {
        val termux = phone.copy(local = null)
        assertTrue(ChrootChange(termux, first).valid(termux, listOf(first), listOf(found(first))))
        val old = first.copy(legacy = true)
        val legacy = found(first).copy(manifest = emptyMap(), legacyUser = first.user)
        assertTrue(ChrootChange(termux, old).valid(termux, listOf(old), listOf(legacy)))
        assertFalse(ChrootChange(termux, first).valid(termux, installs, listOf(legacy)))
        assertFalse(ChrootChange(termux, old).valid(termux, listOf(old), listOf(legacy.copy(legacyUser = "other"))))
    }
}
