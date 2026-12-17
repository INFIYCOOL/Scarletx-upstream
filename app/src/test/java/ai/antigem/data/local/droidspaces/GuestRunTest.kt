package ai.antigem.data.local.droidspaces

import ai.antigem.data.ide.RunCommand
import ai.antigem.data.ide.RunConfiguration
import ai.antigem.data.local.LinuxRuntime
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class GuestRunTest {
    private val guest = LinuxRuntime.Guest(
        Droidspaces.Container("test-guest", 5683, "Ubuntu 24.04", GuestSystem.NOBLE),
        GuestSystem.NOBLE.account
    )
    private val share = ProjectsShare("/data/local/antigem/ubuntu-26.04", "ubuntu", 10459)
    private val ticket = ".antigem-jobs-4567890123/run-987654321"

    @Test fun argumentsPinGuestWithoutPassingScriptOrValuesThroughSu() {
        val secret = "unpublished-value"
        val body = "echo $secret".toByteArray()
        val args = GuestRun.args(guest, share, ticket, body)
        assertEquals(listOf("sh", "-c"), args.take(2))
        for (text in listOf("test-guest", "5683", "--user=ubuntu", "id -u", "1000", "systemd",
                "sha256sum", "10459", ticket)) assertTrue(text, args.last().contains(text))
        assertFalse(args.last().contains(secret))
        assertNotEquals(args.last(), GuestRun.args(guest, share, ticket, byteArrayOf(27)).last())
        for (bad in listOf("", "/$ticket", "../$ticket", "$ticket\n", "$ticket; echo x", "run-1", "$ticket/..")) {
            assertTrue(runCatching { GuestRun.args(guest, share, bad, body) }.isFailure)
        }
    }

    @Test fun scriptUsesQuotedWorkingDirectoryAndDeletesItselfBeforeRunning() {
        val root = Files.createTempDirectory("guest-run").toFile()
        try {
            val path = root.resolve("a b'c; false").apply { mkdir() }
            val script = root.resolve("job")
            val profile = RunConfiguration(name = "test", command = "test ! -e \"\$0\" && printf '%s\\n' \"\$PWD\" \"\$KEY\"; exit 17",
                env = mapOf("KEY" to "quoted ' \$(false)"))
            script.writeText(GuestRun.script(requireNotNull(RunCommand.resolve(profile, path.path))))
            val proc = ProcessBuilder("/bin/bash", script.path).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            assertEquals(17, proc.waitFor())
            assertTrue(out, out.endsWith("$path\nquoted ' \$(false)\n"))
            assertFalse(script.exists())
            val quick = RunCommand.quick("display", "printf ok", "", path.path, null)!!
            script.writeText(GuestRun.script(quick))
            path.delete()
            assertEquals(45, ProcessBuilder("/bin/bash", script.path).start().waitFor())
            assertFalse(script.exists())
            assertTrue(runCatching { GuestRun.script(RunCommand.quick("display", "x".repeat(262144), "", "/", null)!!) }.isFailure)
        } finally { root.deleteRecursively() }
    }

    @Test fun agentNeedsAnExplicitProjectAndShareAndKeepsTheGuestPty() {
        fun login(folder: String?, mount: ProjectsShare?) = Droidspaces.terminalArgs(
            guest.container, guest.user, "", folder, GuestAgent.CODEX, mount).last()
        assertTrue(runCatching { login(null, share) }.isFailure)
        assertTrue(runCatching { login("/home/ubuntu/projects", null) }.isFailure)
        val command = login("/home/ubuntu/projects/a b'c", share)
        for (text in listOf("id -un", "5683", "--user=ubuntu", "exec codex", "command -v codex", "/usr/bin/script -qec"))
            assertTrue(text, command.contains(text))
    }
}
