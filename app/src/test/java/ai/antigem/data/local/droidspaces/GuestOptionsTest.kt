package ai.antigem.data.local.droidspaces

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class GuestOptionsTest {
    private val guest = Droidspaces.Container("debian-13", profile = GuestSystem.TRIXIE)
    private val settings = GuestSettings("debian-13", "", 0, listOf("sdcard"))
    private val before = GuestOptions("revision", settings, true, listOf("sdcard", "Download", "Pictures"),
        true, 16L shl 30, 1L shl 30, 64L shl 30, 0, 0)
    private val running = guest.copy(pid = 42)

    @Test fun folderSelectionExcludesWiderStorage() {
        val partial = settings.withFolder("Download", true).withFolder("Pictures", true)
        assertEquals(listOf("Download", "Pictures"), partial.shares)
        assertTrue(partial.valid(before))
        assertEquals(settings, partial.withFolder("sdcard", true))
        assertFalse(partial.withFolder("Movies", true).valid(before))
        assertTrue(settings.withFolder("sdcard", false).valid(before))
        assertTrue(runCatching { settings.withFolder("../etc", true) }.isFailure)
        assertFalse(settings.copy(shares = listOf("sdcard", "Download")).valid(before))
    }

    @Test fun onlyOfflineImagesAcceptDestructiveActionsWithExactName() {
        val saved = before.copy(saved = 1)
        for (action in GuestAction.entries) assertFalse(saved.allows(action, guest.name, running))
        assertTrue(before.allows(GuestAction.BACKUP, "", guest))
        assertFalse(before.allows(GuestAction.RESTORE, guest.name, guest))
        for (action in listOf(GuestAction.RESTORE, GuestAction.DISCARD, GuestAction.BACKUP)) {
            assertFalse(saved.allows(action, "debian-12", guest))
            assertTrue(saved.allows(action, guest.name, guest))
            assertFalse(saved.copy(image = 0).allows(action, guest.name, guest))
        }
    }

    @Test fun dnsMemoryAndHostnameInputsAreBounded() {
        for (value in listOf("a", "1.1.1.1,", "256.0.0.1", "1.1.1.1\nkey=1", "0.0.0.0", "224.1.1.1", "01.2.3.4"))
            assertFalse(settings.copy(dns = value).valid(before))
        assertTrue(settings.copy(dns = "192.168.1.20,1.1.1.1").valid(before))
        for (value in listOf("", "not valid", "hi-", "-no", "x\nname=k", "a".repeat(64)))
            assertFalse(settings.copy(hostname = value).valid(before))
        assertTrue(settings.copy(memoryMiB = 768).valid(before))
        assertFalse(settings.copy(memoryMiB = 768).valid(before.copy(hasMemory = false)))
        assertFalse(settings.copy(memoryMiB = 255).valid(before))
        assertFalse(settings.copy(memoryMiB = 65537).valid(before))
    }

    @Test fun statusUsesExpectedPidAndOnlyTheNormalGuestAccount() = runBlocking {
        val output = """{"name":"debian-13","pid":42,"uptime":"1m","ip":"172.29.2.15","ram_limit_kb":786432}
disk 16382888 15463296
init running
access /home/debian/projects rw
access /sdcard denied
pid    1 systemd
pid   33 sh
"""
        val share = ProjectsShare("/data/local/antigem/ubuntu-26.04", "ubuntu", 10459)
        val info = Droidspaces.Details(running, "NAT", "systemd", true, false, listOf(GuestSystem.TRIXIE.account))
        val ds = Droidspaces { cmd, _ ->
            assertTrue(cmd.contains("--user=debian run") && cmd.contains("= '42'"))
            assertFalse(cmd.contains("sudo") || cmd.contains(" start") || cmd.contains("args="))
            output
        }
        val stats = ds.vitals(info, share, before)
        assertEquals("denied", stats.access["/sdcard"])
        assertEquals("rw", stats.access["/home/debian/projects"])
        assertEquals(15463296L, stats.freeKb)
        assertEquals(786432L, stats.limitKb)
        assertEquals(listOf("1 systemd", "33 sh"), stats.processes)
        assertTrue(runCatching { GuestVitals.parse(running.copy(pid = 43), output) }.isFailure)
        assertTrue(runCatching { ds.vitals(info.copy(users = emptyList()), share, before) }.isFailure)
    }

    @Test fun managedStartAndImageChangesUseTheSameLock() = runBlocking {
        val ds = Droidspaces { command, _ ->
            assertTrue(command.contains("flock -n 9 || exit 48"))
            assertTrue(command.contains("start >/dev/null 9<&-"))
            assertTrue(command.endsWith("9<'${Droidspaces.BASE}/Containers/debian-13'"))
            ""
        }
        ds.start(guest, ProjectsShare("/data/local/antigem/ubuntu-26.04", "ubuntu", 10459))
    }

    @Test fun readImageAndDirectoryReports() {
        val json = """{"revision":"r","settings":{"hostname":"debian-13","dns":"","memoryMiB":0,"shares":["sdcard"]},"hasMemory":true,"available":["sdcard","Download","Pictures"],"isolated":true,"image":17179869184,"allocated":1073741824,"free":68719476736,"backup":0,"saved":0}"""
        assertEquals(before.copy(revision = "r"), Json.decodeFromString<GuestOptions>(json))
        assertEquals(0L, Json.decodeFromString<GuestOptions>(json.replace("17179869184", "0")).image)
    }
}
