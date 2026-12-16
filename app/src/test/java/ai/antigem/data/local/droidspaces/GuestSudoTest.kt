package ai.antigem.data.local.droidspaces

import org.junit.Assert.*
import org.junit.Test

class GuestSudoTest {
    private val share = ProjectsShare("/data/local/antigem/ubuntu-26.04", "ubuntu", 10459)
    private val container = Droidspaces.Container(UbuntuGuest.NAME, 211)
    private val user = UbuntuGuest.account
    private val guest = Droidspaces.Details(container, "NAT", "systemd", true, false, listOf(user))

    @Test fun onlyTheManagedUbuntuLoginCanBeConfigured() {
        for (invalid in listOf(
            guest.copy(container = container.copy(pid = null)),
            guest.copy(container = container.copy(name = "other")),
            guest.copy(init = "init"), guest.copy(unprivileged = null), guest.copy(unprivileged = false),
            guest.copy(users = listOf(user.copy(uid = 1001))), guest.copy(users = listOf(user.copy(name = "dev")))
        )) assertTrue(runCatching { Droidspaces.setupSudoArgs(invalid, share) }.isFailure)
        assertNull(Droidspaces.setupAccount(guest, null))
        val privileged = guest.copy(unprivileged = false, users = listOf(user.copy(uid = share.owner)))
        assertEquals(share.owner, Droidspaces.setupAccount(privileged, share)?.uid)
    }

    @Test fun fixedCommandChecksTheHostAndRunsOnlyInTheChosenGuest() {
        val line = Droidspaces.setupSudoArgs(guest, share).last()
        for (required in listOf(".antigem-projects", "ubuntu-2404", "211", " run -- /bin/sh -c ",
                "stty -echo", "/usr/bin/passwd ubuntu", "/usr/sbin/usermod -aG sudo ubuntu")) {
            assertTrue(required, line.contains(required))
        }
        for (forbidden in listOf("NOPASSWD", "chpasswd", "/etc/shadow", "passwd root", " enter ", " start ")) {
            assertFalse(forbidden, line.contains(forbidden))
        }
    }

    @Test fun passwordCancellationOrLockedAccountNeverAddsTheSudoGroup() {
        // Use shell functions only, with no PTY, root, account changes or real password input.
        val fake = Droidspaces.sudoSetup(1000)
            .replace("[ -t 0 ] && [ -t 1 ]", "true")
            .replace("$(cat /proc/1/comm)", "systemd")
            .replace("stty -echo", ":")
            .replace("test -x /usr/bin/sudo", ":")
            .replace("test -x /usr/sbin/usermod", ":")
            .replace("/usr/sbin/visudo -cq", ":")
            .replace("( : </dev/tty ) 2>/dev/null", "true")
            .replace("/usr/bin/passwd", "fake_passwd")
            .replace("/usr/sbin/usermod", "fake_group")
        assertFalse(fake.contains("/usr/bin/passwd") || fake.contains("/usr/sbin/usermod"))
        val stubs = $$"""
            id() {
                case "$*" in
                    "-u") echo 0 ;;
                    "-u ubuntu") echo "$TEST_UID" ;;
                    "-nG ubuntu") echo 'ubuntu sudo' ;;
                    *) exit 88 ;;
                esac
            }
            getent() { return 0; }
            fake_passwd() {
                if [ "$1" = -S ]; then echo "ubuntu $STATUS today"; else echo prompted; return "$RESULT"; fi
            }
            fake_group() { echo "group $*"; }
        """.trimIndent()
        fun run(uid: Int, result: Int, status: String, ok: Boolean): String {
            val builder = ProcessBuilder("/bin/sh", "-c", stubs + "\n" + fake)
            builder.environment().putAll(mapOf("RESULT" to "$result", "TEST_UID" to "$uid", "STATUS" to status))
            val child = builder.redirectErrorStream(true).start()
            child.outputStream.close()
            val output = child.inputStream.bufferedReader().readText().trim()
            assertEquals(output, ok, child.waitFor() == 0)
            return output
        }
        assertEquals("", run(999, 0, "P", false))
        assertEquals("prompted", run(1000, 1, "P", false))
        assertEquals("prompted", run(1000, 0, "L", false))
        assertEquals("prompted\ngroup -aG sudo ubuntu", run(1000, 0, "P", true))
    }
}
