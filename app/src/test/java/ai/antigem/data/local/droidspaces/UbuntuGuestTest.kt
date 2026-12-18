package ai.antigem.data.local.droidspaces

import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class UbuntuGuestTest {
    private val share = ProjectsShare("/data/local/antigem/ubuntu-26.04", "ubuntu", 10459)
    private val guest = Droidspaces.Container(UbuntuGuest.NAME, 84)
    private val expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test fun downloadIsBoundedAndVerifiedBeforeSetup() = runBlocking {
        val bytes = ByteArrayOutputStream()
        val updates = mutableListOf<Int>()
        UbuntuGuest.copyVerified("abc".byteInputStream(), bytes, 3, expected) { updates += it }
        assertEquals("abc", bytes.toString("UTF-8"))
        assertEquals(100, updates.last())
        for (invalid in listOf("ab", "abcx", "abd")) {
            val failure = runCatching {
                UbuntuGuest.copyVerified(invalid.byteInputStream(), ByteArrayOutputStream(), 3, expected) {}
            }.exceptionOrNull()
            assertEquals(Droidspaces.Problem.ARCHIVE, (failure as Droidspaces.Failure).problem)
        }
    }

    @Test fun installerRunsInItsOwnMountNamespaceAndPassesTheFullShareAsOneArgument() {
        val archive = File("/app/cache/a file's name")
        val cmd = UbuntuGuest.Install(archive, share, 64).command("echo 'test'")
        assertTrue(cmd.contains("unshare -m -f -- /system/bin/sh -c"))
        assertTrue(cmd.contains("'/app/cache/a file'\\''s name'"))
        assertTrue(cmd.contains("'${share.source}:/home/ubuntu/projects:rw:owner=1000'"))
        assertTrue(cmd.contains(UbuntuGuest.SHA256))
        assertTrue(cmd.contains("'isolated'"))
        val privileged = UbuntuGuest.Install(archive, share, 64, true).command("true")
        assertTrue(privileged.contains("'/data/local/antigem/ubuntu-26.04/home/ubuntu/projects:/home/ubuntu/projects:rw' 'privileged'"))
        assertTrue(runCatching { UbuntuGuest.Install(archive, share.copy(owner = 1000), 64, true) }.isFailure)
        assertTrue(runCatching { UbuntuGuest.Install(archive, share, -1) }.isFailure)
        assertTrue(runCatching { UbuntuGuest.Install(archive, share, 99) }.isFailure)
    }

    @Test fun startRequiresTheSameSelectedSourceAndStopRequiresTheSamePid() = runBlocking {
        val commands = mutableListOf<String>()
        val client = Droidspaces { cmd, _ -> commands += cmd; "" }
        val stopped = guest.copy(pid = null)
        val missing = runCatching { client.start(stopped, null) }.exceptionOrNull()
        assertEquals(Droidspaces.Problem.WORKSPACE, (missing as Droidspaces.Failure).problem)
        assertTrue(commands.isEmpty())
        client.start(stopped, share)
        client.stop(guest)
        assertTrue(commands[0].contains(".antigem-projects"))
        assertTrue(commands[0].contains(share.source))
        assertTrue(commands[0].contains("10459"))
        assertTrue(commands[1].contains("= '84'"))
        assertTrue(commands[1].contains("--name='ubuntu-2404' stop"))
    }

    @Test fun writeCheckWorksAcrossTwoViewsAndRejectsAnUnrelatedDirectory() = runBlocking {
        val tmp = java.nio.file.Files.createTempDirectory("guest-share").toFile()
        try {
            val home = File(tmp, "home").apply { mkdir() }
            val projects = File(home, "projects").apply { mkdir() }
            val original = File(projects, "original").apply { writeText("unchanged") }
            val account = ProcessBuilder("id", "-u").start().inputStream.bufferedReader().readText().trim()
            val command = File(tmp, "cli")
            command.writeText("""#!/bin/sh
                shift
                if [ "$1" = pid ]; then echo 84; exit; fi
                [ "$1" = --user=ubuntu ] && [ "$2" = run ] && [ "$3" = -- ] || exit 1
                shift 3
                exec "$@"
            """.trimIndent())
            command.setExecutable(true)
            val marker = File(tmp, ".antigem-projects")
            marker.writeText("${projects.absolutePath}\n$account\n1\n")
            val config = File(tmp, "container.config").apply { writeText("unprivileged=1\n") }
            var path = projects
            val client = Droidspaces { script, _ ->
                val local = script.replace("${Droidspaces.BASE}/Containers/ubuntu-2404", tmp.absolutePath)
                    .replace(Droidspaces.BINARY, command.absolutePath)
                    .replace("cd /home/ubuntu/projects", "cd ${path.absolutePath}")
                    .replace(share.source, projects.absolutePath)
                    .replace("10459", account)
                    .replace("$(id -u)", "1000")
                    .replace("$(cat /proc/1/comm)", "systemd")
                val process = ProcessBuilder("/bin/sh", "-c", local).redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().readText()
                if (process.waitFor() != 0) throw Droidspaces.Failure(Droidspaces.Problem.WORKSPACE)
                output
            }
            client.checkProjects(guest, share)
            config.writeText("unprivileged=0\n")
            assertTrue(runCatching { client.checkProjects(guest, share) }.isFailure)
            config.writeText("unprivileged=1\n")
            path = File(tmp, "guest-only").apply { mkdir() }
            assertTrue(runCatching { client.checkProjects(guest, share) }.isFailure)
            assertTrue(path.list()!!.isEmpty())
            assertArrayEquals(arrayOf("original"), projects.list())
            assertEquals("unchanged", original.readText())
        } finally {
            tmp.deleteRecursively()
        }
    }
}
