package ai.antigem.data.androiddev

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ToolEnvironmentTest {
    private val target = ToolTarget("chroot:test", "/sdk", true)
    private fun snapshot(vararg lines: String) = requireNotNull(ToolEnvironment.parse(
        (listOf("META\tarch\taarch64", "META\tsdk\t/sdk") + lines + "END").map { "AGV\t$it" }
    ))

    @Test fun sanitizesUnexpectedRecordsAndDistinguishesPathStates() {
        val env = snapshot("NAME\tTOKEN", "NAME\tJAVA_HOME", "VAR\tTOKEN\tdir\t/secret",
            "VAR\tANDROID_HOME\tunset", "VAR\tJAVA_HOME\tempty", "VAR\tANDROID_SDK_ROOT\tabsent\t/gone",
            "PATH\tdir\t/usr/bin", "PATH\tabsent\t/invalid", "PATH\tdir\t/usr/bin",
            "TOOL\tjavac\t/usr/bin/javac\t/real", "PROP\tmy.password\tsecret")
        assertEquals(listOf("JAVA_HOME", "TOKEN"), env.names)
        assertFalse("TOKEN" in env.variables)
        assertEquals("unset", env.variables.getValue("ANDROID_HOME").state)
        assertEquals("empty", env.variables.getValue("JAVA_HOME").state)
        assertEquals("/gone", env.variables.getValue("ANDROID_SDK_ROOT").value)
        assertEquals(listOf(false, false, true), env.paths.map { it.duplicate })
        assertFalse(env.paths[1].exists)
        assertTrue(env.gradleProperties.isEmpty())
        assertNull(ToolEnvironment.parse(listOf("AGV\tMETA\tarch\tarm64")))
    }

    @Test fun refusesIncompleteSetupAndMissingLicenses() {
        val ids = setOf("platforms;android-37.1", ToolGroup.BOOTSTRAP)
        val catalog = AndroidCatalog(ids.associateWith { ToolPackage(it, license = "sdk") })
        val inv = ToolInventory(target, snapshot("APT\t17"), catalog, null)
        assertNull(inv.plan(emptySet(), false, false))
        assertEquals(PlanIssue.BOOTSTRAP, inv.issue(inv.plan(setOf(ids.first()), false, false)!!))
        assertEquals(PlanIssue.JAVA, inv.issue(inv.plan(ids, false, false)!!))
        assertEquals(PlanIssue.LICENSE, inv.issue(inv.plan(ids + "jdk;17", false, false)!!))
        val javaOnly = inv.plan(setOf("jdk;17"), false, false)!!
        assertNull(inv.issue(javaOnly))
    }

    @Test fun missingSelectionIsConservativeWhileOtherVersionsRemainVisible() {
        val ids = setOf("platforms;android-37.1", "platforms;android-37.0", "ndk;27.1.12297006", "ndk;29.0.1234")
        val env = snapshot("META\tpolicy\tlegacy", "META\tcommandLine\tready",
            "PKG\tjdk;21\t21\t/jdk\t/bin/javac\tpresent", "PKG\tplatforms;android-37.0\t2\t/p\t\tpresent",
            "PKG\tndk;28.2.13676358\t28\t/ndk\t/bin/clang\tpresent")
        val catalog = AndroidCatalog(ids.associateWith { ToolPackage(it, license = "sdk", bytes = 123) }, mapOf("sdk" to "license"))
        val project = AndroidProject("/", emptyMap(), ids.map { ToolRequirement(":app", it) }, emptyMap(), emptySet())
        val inv = ToolInventory(target, env, catalog, project)
        val selected = inv.missingProjectSelection(false, false)
        assertEquals(setOf("platforms;android-37.1", "ndk;27.1.12297006"), selected)
        assertTrue(inv.rows.any { it.id == "ndk;28.2.13676358" && it.installed != null && it.offer == null })
        assertEquals(PlanIssue.MIGRATE, inv.issue(inv.plan(selected, false, false)!!))
        val reviewed = inv.plan(selected, true, false)!!
        assertNull(inv.issue(reviewed))
        assertEquals(246L, reviewed.knownBytes)
        val other = project.copy(settings = mapOf("local.properties · sdk.dir" to "/different"))
        assertTrue(ToolInventory(target, env, catalog, other).missingProjectSelection(false, false).isEmpty())
    }

    @Test fun realShellProbeDoesNotPrintSecretsOrExecuteProjectTools() {
        val file = listOf(File("src/main/assets/android-tools/inspect.sh"), File("app/src/main/assets/android-tools/inspect.sh"))
            .firstOrNull { it.isFile } ?: error("No shell probe")
        val temp = java.nio.file.Files.createTempDirectory("android-probe").toFile()
        try {
            val sdk = temp.resolve("sdk")
            sdk.resolve("platforms/android-36").mkdirs()
            sdk.resolve("platforms/android-36/android.jar").writeText("fixture")
            sdk.resolve("platforms/android-36/package.xml").writeText("<package/>")
            temp.resolve(".gradle/init.d").mkdirs()
            temp.resolve(".gradle/init.d/antigem-arm64.gradle").writeText("// AntiGem (android-setup.sh sdk)\next.ndkVersion = legacy")
            temp.resolve(".gradle/gradle.properties").writeText("secret=HIDDEN_VALUE\nandroid.builder.sdkDownload=false")
            val proc = ProcessBuilder("bash", file.path, sdk.absolutePath, temp.resolve("jvm").absolutePath)
            proc.environment().putAll(mapOf("HOME" to temp.path, "GRADLE_USER_HOME" to temp.resolve(".gradle").path,
                "ANTIGEM_SECRET" to "HIDDEN_VALUE", "ANDROID_HOME" to sdk.absolutePath, "ANDROID_NDK_ROOT" to ""))
            val running = proc.start()
            val output = running.inputStream.bufferedReader().readLines()
            assertEquals(0, running.waitFor())
            assertFalse(output.any { "HIDDEN_VALUE" in it })
            val env = requireNotNull(ToolEnvironment.parse(output))
            assertTrue("ANTIGEM_SECRET" in env.names)
            assertTrue("platforms;android-36" in env.ready)
            assertTrue(env.legacyOverride)
            assertEquals("false", env.gradleProperties["android.builder.sdkDownload"])
            assertEquals("empty", env.variables.getValue("ANDROID_NDK_ROOT").state)
            assertEquals("dir", env.variables.getValue("ANDROID_HOME").state)
        } finally { temp.deleteRecursively() }
    }
}
