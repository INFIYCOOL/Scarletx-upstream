package ai.antigem.data.local.droidspaces

import ai.antigem.data.local.LinuxRuntime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GuestShortcutTest {
    private val info = """{"name":"ubuntu-2404","pid":211,"unprivileged":1}"""
    private val inventory = """{"total":1,"running":[$info]}"""
    private val accounts = "systemd\nroot:0:/bin/bash\nubuntu:1000:/bin/bash"

    @Test fun firstTabChecksOnceAndLaterTabsReuseOnlyTheDestination() = runBlocking {
        val calls = mutableListOf<String>()
        val client = Droidspaces { command, _ ->
            calls += command
            when {
                "--json show" in command -> inventory
                "--json info" in command -> "$info\n$accounts"
                "--user=ubuntu run -- id -u" in command -> "1000"
                command.endsWith(" pid") -> "211\n"
                else -> error(command)
            }
        }
        val shortcut = GuestShortcut()
        var checks = 0
        val target = requireNotNull(shortcut.resolve(client) { checks++ })
        assertEquals(211, target.container.pid)
        assertEquals("ubuntu", target.user.name)
        assertEquals(3, calls.size)
        shortcut.remember(target)
        calls.clear()
        assertEquals(target, shortcut.resolve(client) { checks++ })
        assertEquals(1, checks)
        assertEquals(listOf("${Droidspaces.BINARY} --name='ubuntu-2404' pid"), calls)
        shortcut.forget()
        assertEquals(target, shortcut.resolve(client) { checks++ })
        assertEquals(2, checks)
    }

    @Test fun stoppedGuestOrAmbiguousLoginReturnsToManagementWithoutStarting() = runBlocking {
        val stopped = """{"total":0,"running":[]}""" + "\nname=ubuntu-2404"
        for ((list, users) in listOf(stopped to accounts, (inventory + "\nname=second") to accounts,
            inventory to "$accounts\nsecond:1001:/bin/bash", inventory to accounts.replace("ubuntu:", "someone:"))) {
            val client = Droidspaces { command, _ ->
                when {
                    "--json show" in command -> list
                    "--json info" in command -> "$info\n$users"
                    else -> error(command)
                }
            }
            assertNull(GuestShortcut().resolve(client) {})
        }
    }

    @Test fun selectedGuestTabTakesPrecedenceAndNeverFallsBackAfterRestart() = runBlocking {
        val shortcut = GuestShortcut()
        val first = LinuxRuntime.Guest(Droidspaces.Container(UbuntuGuest.NAME, 211), UbuntuGuest.account)
        val second = LinuxRuntime.Guest(Droidspaces.Container("lab", 303, profile = GuestSystem.TRIXIE),
            GuestSystem.TRIXIE.account)
        shortcut.remember(second)
        var pid = "211"
        val client = Droidspaces { command, _ ->
            assertEquals("${Droidspaces.BINARY} --name='ubuntu-2404' pid", command)
            pid
        }
        assertEquals(first, shortcut.resolve(client, first) { fail() })
        pid = "222"
        assertNull(shortcut.resolve(client, first) { fail() })
    }

    @Test fun newPidDoesNotReusePreviouslyVerifiedUser() = runBlocking {
        val shortcut = GuestShortcut()
        shortcut.remember(LinuxRuntime.Guest(Droidspaces.Container(UbuntuGuest.NAME, 211), UbuntuGuest.account))
        val client = Droidspaces { command, _ -> assertTrue(command.endsWith(" pid")); "212" }
        assertNull(shortcut.resolve(client) { fail() })
        val result = runCatching { shortcut.resolve(client) { throw Droidspaces.Failure(Droidspaces.Problem.DENIED) } }
        assertEquals(Droidspaces.Problem.DENIED, (result.exceptionOrNull() as Droidspaces.Failure).problem)
    }
}
