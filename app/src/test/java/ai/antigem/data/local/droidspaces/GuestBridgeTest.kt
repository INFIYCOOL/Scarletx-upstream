package ai.antigem.data.local.droidspaces

import ai.antigem.data.daemon.DaemonStatus
import ai.antigem.data.daemon.EditorApi
import ai.antigem.data.daemon.IdeWorkspace
import ai.antigem.data.daemon.WorkspaceGit
import ai.antigem.data.ide.RunCommand
import ai.antigem.data.local.LinuxRuntime
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class GuestBridgeTest {
    private val share = ProjectsShare("/data/local/antigem/ubuntu-26.04", "ubuntu", 10459)
    private val challenge = "abcdef01".repeat(4)
    private val guest = Droidspaces.Container("ubuntu-2404", 172)

    @Test fun terminalFromProjectUsesThePinnedGuestAndAnAbsoluteQuotedPath() {
        fun command(directory: String) = Droidspaces.terminalArgs(guest, UbuntuGuest.account, "", directory).last()
        val directory = "/home/ubuntu/projects/a b'c; echo hello"
        val cmd = command(directory)
        // Peel off the host sh, su and guest sh quoting one layer at a time.
        fun unquote(line: String): String {
            require(line.startsWith("'") && line.endsWith("'"))
            return line.drop(1).dropLast(1).replace("'\\''", "'").also {
                assertEquals(line, RunCommand.quote(it))
            }
        }
        val host = unquote(cmd.removePrefix("exec su -c "))
        assertTrue("--name='ubuntu-2404' pid" in host)
        val script = unquote(host.substringAfter("--user=ubuntu run -- "))
        val login = unquote(script.removePrefix("/bin/sh -c "))
        assertTrue("cd ${RunCommand.quote(directory)} || exit 45;" in login && directory !in login)
        for (invalid in listOf("relative/path", "/tmp/bad\nname", "/tmp/\u0000", "/" + "x".repeat(4096)))
            assertTrue(runCatching { command(invalid) }.isFailure)
    }

    @Test fun samePathHasSeparateEditsAndStampsAndSurvivesDisconnect() {
        fun open(name: String) = IdeWorkspace(
            LinuxRuntime.Guest(guest.copy(name = name), UbuntuGuest.account),
            EditorApi { error("unexpected network call") }, WorkspaceGit { error("unexpected Git call") }
        )
        val a = open("ubuntu-2404")
        val b = open("ubuntu-2404-2")
        val path = "/home/ubuntu/projects/demo/file.txt"
        try {
            for (session in listOf(a, b)) {
                session.guestState(true)
                session.openOrSelectTab(path, "file.txt", "original")
                assertFalse(session.files.isLocallyReadable(path))
                assertEquals(GuestPipe.URL, session.api.baseUrl)
                assertEquals(GuestPipe.URL, session.git.baseUrl)
            }
            a.updateTabContent(path, "pending")
            a.setDiskStamp(path, 3, 10)
            a.guestState(false)
            assertEquals(DaemonStatus.ERROR, a.status.value)
            assertEquals(DaemonStatus.RUNNING, b.status.value)
            assertNull(b.diskStamp(path))
            assertNotEquals(a.target, b.target)
            assertEquals("original", b.openTabs.value.single().content)
            a.guestState(true)
            assertTrue(a.openTabs.value.single().isModified)
            assertEquals("pending", a.openTabs.value.single().content)
        } finally {
            a.disposeGuest()
            b.disposeGuest()
        }
    }

    @Test fun staleOrWrongGuestCannotPass() {
        val reply = """{"challenge":"$challenge","uid":1000,"version":"2.0.9","directory":"/home/ubuntu/projects"}"""
        fun matches(value: String) = GuestBridge.matches(value, challenge, "2.0.9", UbuntuGuest.account)
        assertTrue(matches(reply))
        for (invalid in listOf("", "garbage", reply.replace(challenge, "old"), reply.replace("1000", "0"),
            reply.replace("2.0.9", "2.0.8"), reply.replace("projects", "other"))) assertFalse(matches(invalid))
    }

    @Test fun liveChannelStreamsOnlyTheDeclaredBinaryAndKeepsCredentialsOutOfArguments() {
        val binary = File.createTempFile("session", ".test")
        try {
            binary.writeBytes(byteArrayOf(1, 0, 3, 10, 4))
            val cmd = GuestBridge.command(guest, UbuntuGuest.account, share, binary)
            assertTrue("head -c 5" in cmd && "--guest-ide" in cmd && "sha256sum" in cmd)
            assertTrue("--name='ubuntu-2404' pid" in cmd && "--user=ubuntu --stdin run" in cmd)
            assertFalse(listOf("token", "Bearer", "--port", "sudo", binary.absolutePath).any { it in cmd })
        } finally { binary.delete() }
    }

    @Test fun pipeChecksIdentityAndDigestWithoutStartingServices() {
        val binary = File.createTempFile("guest bridge", ".test")
        try {
            binary.writeText("abc")
            val command = GuestBridge.command(guest, UbuntuGuest.account, share, binary, challenge)
            assertEquals(2, command.split("--name='ubuntu-2404' pid").size - 1)
            assertTrue(command.contains("--user=ubuntu --stdin run"))
            assertTrue(command.contains("ba7816bf8f01cfea414140de5dae2223"))
            assertTrue(command.contains("--guest-probe"))
            assertFalse(command.contains(" start "))
            assertFalse(command.contains("--bind"))
            assertFalse(command.contains("sudo"))
            assertTrue(runCatching { GuestBridge.command(guest.copy(pid = null), UbuntuGuest.account, share, binary, challenge) }.isFailure)
        } finally {
            binary.delete()
        }
    }
}
