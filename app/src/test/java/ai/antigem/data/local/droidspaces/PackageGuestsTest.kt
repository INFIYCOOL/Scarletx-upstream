package ai.antigem.data.local.droidspaces

import ai.antigem.data.local.LinuxRuntime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PackageGuestsTest {
    private val share = ProjectsShare("/data/local/antigem/ubuntu-26.04", "ubuntu", 10459)
    private val row = Droidspaces.Container("book", 205, "Debian 12", GuestSystem.BOOKWORM)
    private var running = true
    private var starts = 0
    private var current = share
    private val picker = PackageGuests(Droidspaces { command, _ ->
        when {
            command.startsWith("${Droidspaces.BINARY} --json show") -> {
                val rows = if (running) """{"name":"book","pid":205,"os":"Debian 12"}""" else ""
                """{"running":[$rows]}""" + "\nname=book\nprofile=book:debian-12\n"
            }
            "--json info" in command -> """{"name":"book","pid":205,"unprivileged":1}""" +
                "\nsystemd\ndebian:1000:/bin/bash\n"
            " start >" in command -> {
                assertTrue(command.contains("debian-12") && command.contains(share.source))
                starts++
                running = true
                ""
            }
            else -> error("Unexpected command")
        }
    }) { current }

    @Test fun startHasToBeConfirmedForTheExactStoppedRow() = runBlocking {
        running = false
        val stopped = row.copy(pid = null, os = "")
        assertTrue(runCatching { picker.open(stopped, false, share) }.isFailure)
        assertTrue(runCatching { picker.open(row, true, share) }.isFailure)
        assertTrue(runCatching { picker.open(stopped.copy(profile = GuestSystem.TRIXIE), true, share) }.isFailure)
        assertEquals(0, starts)
        val tools = picker.open(stopped, true, share)
        assertEquals(LinuxRuntime.Guest(row, GuestSystem.BOOKWORM.account), tools.guest)
        assertTrue(runCatching { picker.open(stopped, true, share) }.isFailure)
        assertEquals(1, starts)
    }

    @Test fun neverRedirectsToAnotherGuestOrDefaultWhenIdentityChanges() = runBlocking {
        val tools = picker.open(row, false, share)
        val apt = LinuxPackages(listOf("git"))
        val args = picker.prepare(tools, apt).last()
        assertTrue("--user=debian" in args && "book" in args && "205" in args)
        assertFalse("chrootctl" in args || "--user=ubuntu" in args)
        assertTrue(runCatching { picker.open(row.copy(pid = 407), false, share) }.isFailure)
        assertTrue(runCatching { picker.open(row.copy(name = "other"), false, share) }.isFailure)
        current = share.copy(root = "/data/local/other")
        assertTrue(runCatching { picker.prepare(tools, apt) }.isFailure)
        assertTrue(runCatching { picker.open(row, false, share) }.isFailure)
        assertEquals(0, starts)
    }
}
