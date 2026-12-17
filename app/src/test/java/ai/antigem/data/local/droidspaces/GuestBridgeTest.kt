package ai.antigem.data.local.droidspaces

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
        assertTrue("--name='ubuntu-2404' pid" in cmd && "--user=ubuntu run" in cmd)
        assertTrue("a b" in cmd && "c; echo hello" in cmd && directory !in cmd)
        for (invalid in listOf("relative/path", "/tmp/bad\nname", "/tmp/\u0000", "/" + "x".repeat(4096)))
            assertTrue(runCatching { command(invalid) }.isFailure)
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
