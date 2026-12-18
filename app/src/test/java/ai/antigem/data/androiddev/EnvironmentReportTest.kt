package ai.antigem.data.androiddev

import ai.antigem.data.androiddev.EnvironmentReport.Problem
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.droidspaces.Droidspaces
import ai.antigem.data.local.droidspaces.UbuntuGuest
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class EnvironmentReportTest {
    private val opened = LinuxRuntime.Guest(Droidspaces.Container(UbuntuGuest.NAME, 73), UbuntuGuest.account)
    private val records = listOf("AGV\tMETA\tarch\taarch64", "AGV\tMETA\tuser\tubuntu",
        "AGV\tMETA\tos\tUbuntu 24.04.5 LTS", "AGV\tVAR\tANDROID_HOME\tunset", "AGV\tEND")

    @Test fun anEmptyGuestIsNotAProbeFailure() {
        val result = EnvironmentReport.parse(records, opened) as EnvironmentReport.Ready
        assertEquals(opened, result.guest)
        assertTrue(result.environment.packages.isEmpty())
        assertEquals("unset", result.environment.variables["ANDROID_HOME"]?.state)
        assertEquals(Problem.INCOMPLETE, EnvironmentReport.parse(records.dropLast(1), opened))
        assertEquals(Problem.CHANGED, EnvironmentReport.parse(records.map { it.replace("ubuntu", "other") }, opened))
    }

    @Test fun aStoppedGuestNeverStartsOrFallsBack() = runBlocking {
        var calls = 0
        val client = Droidspaces { cmd, _ ->
            calls++
            assertTrue(cmd.startsWith("${Droidspaces.BINARY} --json show"))
            """{"total":1,"running":[]}""" + "\nname=ubuntu-2404\n"
        }
        assertEquals(Problem.GUEST_STOPPED, EnvironmentReport.guest(client, null, "exit 1"))
        assertEquals(1, calls)
    }

    @Test fun explicitGuestChoiceCanInspectRunningUbuntuWithoutATab() = runBlocking {
        val info = """{"name":"ubuntu-2404","pid":73,"os":"Ubuntu 24.04.5 LTS"}"""
        val client = Droidspaces { cmd, _ ->
            when {
                "--json show" in cmd -> """{"total":1,"running":[$info]}"""
                "--json info" in cmd -> "$info\nsystemd\nroot:0:/bin/bash\nubuntu:1000:/bin/bash\n"
                "--user=ubuntu --stdin run" in cmd -> records.joinToString("\n")
                else -> error("unexpected guest command")
            }
        }
        val report = EnvironmentReport.guest(client, null, "true") as EnvironmentReport.Ready
        assertEquals(73, report.guest?.container?.pid)
        assertEquals("ubuntu", report.guest?.user?.name)
        assertEquals("Ubuntu 24.04.5 LTS", report.environment.meta["os"])
    }

    @Test fun longProbeRunsOnlyAsSelectedUserAndChecksThePidAtBothEnds() = runBlocking {
        val tmp = Files.createTempDirectory("guest-env").toFile()
        try {
            val cli = tmp.resolve("ds")
            cli.writeText($$"""#!/bin/sh
                [ "$1" = "--name=ubuntu-2404" ] || exit 90
                if [ "$2" = pid ]; then cat "$HOME/pid"; exit; fi
                [ "$2" = --user=ubuntu ] && [ "$3" = --stdin ] && [ "$4" = run ] && [ "$5" = -- ] || exit 91
                shift 5
                exec "$@"
            """.trimIndent())
            cli.setExecutable(true)
            val pid = tmp.resolve("pid")
            var uid = 1000
            val client = Droidspaces { command, _ ->
                val local = command.replace(Droidspaces.BINARY, cli.absolutePath)
                    .replace("\$(id -u)", uid.toString()).replace("\$(id -un)", "ubuntu")
                val process = ProcessBuilder("/bin/sh", "-c", local)
                process.environment()["HOME"] = tmp.absolutePath
                val child = process.start()
                val output = child.inputStream.bufferedReader().readText()
                val code = child.waitFor()
                if (code != 0) throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
                output
            }
            val script = "# " + "x".repeat(12_000) + "\n" +
                "test \"\$1\" = /opt/antigem/android-sdk || exit 92\n" +
                "printf '%s\\n' '" + records.joinToString("\n") + "'\n"
            pid.writeText("73")
            assertTrue(EnvironmentReport.guest(client, opened, script) is EnvironmentReport.Ready)
            suspend fun rejected(body: String) {
                val error = runCatching { EnvironmentReport.guest(client, opened, body) }.exceptionOrNull()
                assertEquals(Droidspaces.Problem.CHANGED, (error as Droidspaces.Failure).problem)
            }
            uid = 0
            rejected(script)
            uid = 1000
            rejected(script + "echo 74 > pid\n")
            rejected("echo 75 > pid\n")
            assertEquals("74", pid.readText().trim())
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test fun chrootDiagnosticsOnlyDisplaySafeCategories() {
        assertEquals(Problem.STOPPED, EnvironmentReport.chrootFailure(1, "ERROR: the chroot is not started"))
        assertEquals(Problem.DENIED, EnvironmentReport.chrootFailure(1, "Permission denied"))
        assertEquals(Problem.TIMEOUT, EnvironmentReport.chrootFailure(-2, ""))
        assertEquals(Problem.UNAVAILABLE, EnvironmentReport.chrootFailure(1, "other private output"))
    }
}
