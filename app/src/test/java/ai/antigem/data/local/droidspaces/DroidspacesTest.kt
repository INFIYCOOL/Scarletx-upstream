package ai.antigem.data.local.droidspaces

import ai.antigem.data.ide.QuickCommand
import ai.antigem.data.ide.QuickLibrary
import ai.antigem.data.ide.QuickSlash
import ai.antigem.data.ide.QuickVariable
import ai.antigem.data.local.droidspaces.Droidspaces.Account
import ai.antigem.data.local.droidspaces.Droidspaces.Container
import ai.antigem.data.local.droidspaces.Droidspaces.Failure
import ai.antigem.data.local.droidspaces.Droidspaces.Problem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DroidspacesTest {
    private val guest = Container("My Ubuntu", 2719, "Ubuntu 22.04")
    private val user = Account("dev", 1000, "/bin/bash")
    private val status = """{"name":"My Ubuntu","pid":2719,"os":"Ubuntu 22.04","networking_mode":"NAT"}"""
    private val users = "systemd\nroot:0:/bin/bash\nservice:911:/bin/sh\nnobody:65534:/bin/sh\n" +
        "nixbld1:30001:/bin/bash\nnologin:1001:/usr/sbin/nologin\ndev:1000:/bin/bash\n"

    @Test fun listMergesLiveStatusWithStoppedConfigurationsWithoutStartingAnything() = runBlocking {
        var calls = 0
        val ds = Droidspaces { command, _ ->
            calls++
            assertTrue(command.startsWith("${Droidspaces.BINARY} --json show"))
            assertFalse(command.contains(" start"))
            assertFalse(command.contains("source "))
            """{"total":3,"running":[$status]}""" + "\nname=Zen\nname=My Ubuntu\nname=Alpine\nname=../x\n"
        }
        assertEquals(listOf(guest, Container("Alpine"), Container("Zen")), ds.containers())
        assertEquals(1, calls)
    }

    @Test fun distinguishMissingConfigFromAnEmptyInstallation() {
        assertTrue(Droidspaces.parseInventory("""{"total":0,"running":[]}""").isEmpty())
        val result = runCatching { Droidspaces.parseInventory("""{"total":1,"running":[]}""") }
        assertEquals(Problem.FAILED, (result.exceptionOrNull() as Failure).problem)
    }

    @Test fun detailsWorkWithoutContainerTypeOn75AndFilterNonLoginAccounts() = runBlocking {
        val ds = Droidspaces { command, _ ->
            assertTrue(command.contains("--json info"))
            assertTrue(command.contains("/proc/1/comm"))
            assertFalse(command.contains("/etc/shadow"))
            "$status\n$users"
        }
        val info = ds.details(guest)
        assertEquals("NAT", info.network)
        assertEquals("systemd", info.init)
        assertNull(info.unprivileged)
        assertEquals(listOf(user), info.users)
        val rootOnly = Droidspaces.parseDetails(guest, "$status\ninit\nroot:0:/bin/sh")
        assertTrue(rootOnly.users.isEmpty())
    }

    @Test fun readDevContainerTypeAndHardwareWarningIndependently() {
        fun read(fields: String) = Droidspaces.parseDetails(guest, status.dropLast(1) + ",$fields}\n$users")
        val isolated = read(""""unprivileged":1,"hw_access":"none"""")
        assertEquals(true, isolated.unprivileged)
        assertFalse(isolated.extendedAccess)
        val full = read(""""unprivileged":0,"hw_access":"full"""")
        assertEquals(false, full.unprivileged)
        assertTrue(full.extendedAccess)
        assertTrue(read(""""privileged_mode":"sys_admin"""").extendedAccess)
    }

    @Test fun startUsesSavedSettingsOnlyAndNeverRestartsARunningGuest() = runBlocking {
        val commands = mutableListOf<String>()
        val ds = Droidspaces { command, _ -> commands += command; "" }
        ds.start(Container(guest.name))
        assertTrue(runCatching { ds.start(guest) }.isFailure)
        assertEquals(listOf("exec ${Droidspaces.BINARY} --name='My Ubuntu' start >/dev/null"), commands)
    }

    @Test fun refusalToStartPreservesSpecificPermissionErrors() = runBlocking {
        suspend fun problem(failure: Problem): Problem {
            val client = Droidspaces { _, _ -> throw Failure(failure) }
            val result = runCatching { client.start(Container("stopped")) }
            return (result.exceptionOrNull() as Failure).problem
        }
        assertEquals(Problem.DENIED, problem(Problem.DENIED))
        assertEquals(Problem.START_FAILED, problem(Problem.FAILED))
    }

    @Test fun pidAndIdentityAreCheckedBeforeOpening() = runBlocking {
        for (replacement in listOf(guest.copy(pid = 3777), guest.copy(name = "Other"))) {
            val problem = runCatching { Droidspaces.parseDetails(replacement, "$status\n$users") }.exceptionOrNull()
            assertEquals(Problem.CHANGED, (problem as Failure).problem)
        }
        val ds = Droidspaces { command, _ ->
            assertTrue(command.contains("--name='My Ubuntu' pid"))
            assertTrue(command.contains("--user=dev run -- id -u"))
            "0\n"
        }
        val problem = runCatching { ds.verify(guest, user) }.exceptionOrNull()
        assertEquals(Problem.CHANGED, (problem as Failure).problem)
    }

    @Test fun aLongValidDevNameDoesNotHideTheOtherContainers() {
        val name = "a".repeat(255)
        val output = """{"total":2,"running":[{"name":"$name","pid":88}]}""" + "\nname=second\n"
        assertEquals(listOf(Container(name, 88), Container("second")), Droidspaces.parseInventory(output))
        assertTrue(runCatching { Container(name + "a") }.isFailure)
    }

    @Test fun rejectHostShellSyntaxAndPrivilegedOrInvalidLogins() {
        for (name in listOf("", "a/b", "..", " test", "bad'", "a;id", "$(id)", "x\ny")) {
            assertTrue(runCatching { Container(name) }.isFailure)
        }
        for (name in listOf("root", "-l", "user;", "two names", "x\n", "a=b", "a/b")) {
            assertTrue(runCatching { user.copy(name = name) }.isFailure)
        }
        assertTrue(runCatching { user.copy(uid = 0) }.isFailure)
        assertTrue(runCatching { user.copy(shell = "/bin/sh -c id") }.isFailure)
        assertTrue(runCatching { Droidspaces.terminalArgs(Container("off"), user, "") }.isFailure)
    }

    @Test fun interactiveBashOnlyReattachesWhenTheControllingTerminalIsMissing() {
        val line = Droidspaces.terminalArgs(guest, user, "test_prompt").last()
        assertTrue(line.contains("[ -x /usr/bin/script ] && ! ( : </dev/tty ) 2>/dev/null"))
        assertTrue(line.indexOf("id -un") in 0 until line.indexOf("exec /usr/bin/script -qec"))
        assertTrue(line.indexOf("export PROMPT_COMMAND") in 0 until line.indexOf("exec /usr/bin/script -qec"))
        assertTrue(line.contains("/dev/null; fi; exec /bin/bash -il"))
        val sh = Droidspaces.terminalArgs(guest, user.copy(shell = "/bin/sh"), "").last()
        assertFalse(sh.contains("/usr/bin/script"))
        assertTrue(sh.contains("exec /bin/sh -il"))
    }

    @Test fun guestLoginReceivesGlobalAliasesButNoBodiesValuesOrProjectAliases() {
        val book = QuickLibrary(commands = listOf(
            QuickCommand(name = "NAS", body = "ssh hidden-host", alias = "ssh_nas", direct = true),
            QuickCommand(name = "Private", body = "ls", alias = "private_dir", project = "/personal")
        ), variables = listOf(QuickVariable("TOKEN", value = "secret-value")), searchAlias = "findcmd")
        val tab = DroidspacesTab(guest, user, book)
        assertEquals("droidspaces:My Ubuntu:dev", tab.target)
        assertEquals("DS · dev@My Ubuntu", tab.title)
        val line = tab.args.last()
        for (required in listOf("findcmd", "git", "ssh_nas", "id -un", "id -u", "-t 0", "2719", "--user=dev", "exec /bin/bash -il")) {
            assertTrue(required, line.contains(required))
        }
        for (privateText in listOf("secret-value", "hidden-host", "private_dir", "/personal", " enter ")) {
            assertFalse(privateText, line.contains(privateText))
        }
        assertFalse(DroidspacesTab(guest, user.copy(shell = "/bin/ash"), book).args.last().contains("PROMPT_COMMAND"))
    }

    @Test fun longAliasListsStillLeaveRoomForTheLoginInsideSu() {
        val commands = (1..200).map { QuickCommand(name = "Test", body = "true", alias = "test_command_$it") }
        val prompt = QuickSlash().guestPrompt(QuickLibrary(commands = commands))
        assertTrue(prompt.contains("test_command_1\\n"))
        assertFalse(prompt.contains("test_command_200\\n"))
        assertTrue(Droidspaces.terminalArgs(guest, user, prompt).last().contains("exec /bin/bash -il"))
        assertTrue(runCatching { Droidspaces.terminalArgs(guest, user, "x".repeat(4096)) }.isFailure)
    }
}
