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
        val ids = setOf("platforms;android-37.1", "platforms;android-37.0", "ndk;27.1.12297006", "ndk;30.0.1234")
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
            val buildTools = sdk.resolve("build-tools/36.0.0").apply { mkdirs() }
            buildTools.resolve("package.xml").writeText("<package/>")
            buildTools.resolve("aapt2").apply { writeText("#!/bin/sh\nexit 1\n"); setExecutable(true) }
            val zipalign = buildTools.resolve("zipalign")
            val opposite = if (System.getProperty("os.arch") in listOf("arm64", "aarch64")) 62 else 183
            zipalign.writeBytes(ByteArray(20).apply {
                byteArrayOf(127, 69, 76, 70).copyInto(this)
                this[18] = opposite.toByte()
            })
            zipalign.setExecutable(true)
            temp.resolve(".gradle/init.d").mkdirs()
            temp.resolve(".gradle/init.d/antigem-arm64.gradle").writeText("// AntiGem (android-setup.sh sdk)\next.ndkVersion = legacy")
            temp.resolve(".gradle/gradle.properties").writeText("secret=HIDDEN_VALUE\nandroid.builder.sdkDownload=false")
            val proc = ProcessBuilder("bash", file.path, sdk.absolutePath, temp.resolve("jvm").absolutePath)
            proc.environment().putAll(mapOf("HOME" to temp.path, "GRADLE_USER_HOME" to temp.resolve(".gradle").path,
                "ANTIGEM_SECRET" to "HIDDEN_VALUE", "ANDROID_HOME" to sdk.absolutePath, "ANDROID_NDK_ROOT" to "",
                "DISPLAY" to ":1.0", "GRADLE_OPTS" to "-Dsecret=HIDDEN_VALUE -Dorg.gradle.java.installations.auto-download=false"))
            val running = proc.start()
            val output = running.inputStream.bufferedReader().readLines()
            assertEquals(0, running.waitFor())
            assertFalse(output.any { "HIDDEN_VALUE" in it })
            val env = requireNotNull(ToolEnvironment.parse(output))
            assertTrue("ANTIGEM_SECRET" in env.names)
            assertTrue("platforms;android-36" in env.ready)
            val tools = env.packages.getValue("build-tools;36.0.0")
            assertEquals("wrong_host", tools.state)
            assertEquals(zipalign.canonicalPath, tools.binary)
            assertTrue(env.legacyOverride)
            assertEquals("false", env.gradleProperties["android.builder.sdkDownload"])
            assertEquals("empty", env.variables.getValue("ANDROID_NDK_ROOT").state)
            assertEquals("dir", env.variables.getValue("ANDROID_HOME").state)
            assertEquals(PathVariable("present", ":1.0"), env.variables["DISPLAY"])
            assertEquals("false", env.meta["javaDownload"])
        } finally { temp.deleteRecursively() }
    }

    @Test fun buildCheckNeedsExactRevisionsAndNoImplicitSdkDownload() {
        val cmd = "adev ./gradlew assembleDebug"
        assertTrue(AndroidBuildCheck.managed(cmd))
        assertTrue(AndroidBuildCheck.managed("adev flutter build apk --debug"))
        assertFalse(AndroidBuildCheck.managed("adev flutter pub get"))
        assertFalse(AndroidBuildCheck.managed("echo adev ./gradlew"))
        val installed = snapshot("META\tcommandLine\tready",
            "PKG\tplatforms;android-37.0\t2\t/p\t\tpresent",
            "PKG\tndk;28.2.13676358\t28\t/ndk\t/bin/clang\tpresent")
        val project = AndroidProject("/", emptyMap(), listOf(
            ToolRequirement(":app", "platforms;android-37.1"), ToolRequirement(":other", "platforms;android-37"),
            ToolRequirement(":app", "ndk;27.1.12297006")
        ), emptyMap(), emptySet())
        assertEquals(listOf("platforms;android-37.1", "ndk;27.1.12297006"), AndroidBuildCheck.missing(project, installed))
        assertFalse(AndroidBuildCheck.downloadDisabled(cmd, installed))
        val guarded = snapshot("META\tsdkDownload\tfalse", "META\tjavaDownload\tfalse")
        val sdkOnly = "$cmd -Pandroid.builder.sdkDownload=false"
        assertFalse(AndroidBuildCheck.downloadDisabled(sdkOnly, installed))
        assertTrue(AndroidBuildCheck.downloadDisabled("$sdkOnly -Dorg.gradle.java.installations.auto-download=false", installed))
        assertTrue(AndroidBuildCheck.downloadDisabled(cmd, guarded))
        assertFalse(AndroidBuildCheck.downloadDisabled("$cmd '-Pandroid.builder.sdkDownload=true'", guarded))
        assertFalse(AndroidBuildCheck.downloadDisabled("$sdkOnly -Pandroid.builder.sdkDownload=true", guarded))
        assertFalse(AndroidBuildCheck.downloadDisabled("$cmd -Dorg.gradle.java.installations.auto-download=true", guarded))
        assertTrue(AndroidBuildCheck.managed("adev './gradlew assembleDebug'"))
        val unsafe = project.copy(settings = mapOf("gradle.properties · android.builder.sdkDownload" to "true"))
        assertFalse(AndroidBuildCheck.downloadDisabled(cmd, guarded, unsafe))
    }

    @Test fun customPathsAffectOnlyTheirOwnModuleAndTool() {
        val one = "ndk;27.1.12297006"
        val two = "ndk;28.2.13676358"
        val cmake = "cmake;3.22.1"
        val env = snapshot("META\tcommandLine\tready")
        val catalog = AndroidCatalog(listOf(one, two, cmake).associateWith { ToolPackage(it) })
        val project = AndroidProject("/", emptyMap(), listOf(
            ToolRequirement(":app", one), ToolRequirement(":lib", two), ToolRequirement(":other", cmake)
        ), mapOf(":app · ndkPath" to "/local/ndk", "local.properties · cmake.dir" to "/local/cmake"), emptySet())
        val inventory = ToolInventory(target, env, catalog, project)
        assertEquals(setOf(two), inventory.missingProjectSelection(false, false))
        assertEquals(listOf(two), AndroidBuildCheck.missing(project, env))
        val shared = project.copy(requirements = project.requirements + ToolRequirement(":lib", one))
        assertEquals(setOf(one, two), AndroidBuildCheck.missing(shared, env).toSet())
        val global = shared.copy(settings = shared.settings + ("local.properties · ndk.dir" to "/ndk"))
        assertTrue(AndroidBuildCheck.missing(global, env).isEmpty())
    }

    @Test fun warnOnlyForConfiguredDebianResourceToolOnNewPlatforms() {
        val key = "android.aapt2FromMavenOverride"
        val version = "META\tsystemAapt2\t2.19-debian"
        val project = AndroidProject("/", emptyMap(), listOf(ToolRequirement(":app", "platforms;android-37.1")),
            mapOf("gradle.properties · $key" to "/usr/bin/aapt2"), emptySet())
        val system = snapshot(version)
        assertTrue(system.warnSystemAapt2(project))
        assertFalse(system.warnSystemAapt2(null))
        assertFalse(system.warnSystemAapt2(project.copy(settings = emptyMap())))
        assertFalse(system.warnSystemAapt2(project.copy(requirements = listOf(ToolRequirement(":app", "platforms;android-35")))))
        assertFalse(snapshot(version, "PROP\t$key\t/custom/aapt2").warnSystemAapt2(project))
        assertFalse(snapshot("META\tsystemAapt2\t2.20-13193326").warnSystemAapt2(project))
    }

    @Test fun bootstrapNeverReplacesAnExistingDifferentCommandLineVersion() {
        val env = snapshot("META\tcommandLine\tready", "META\tcliRevision\t19.0",
            "PKG\tjdk;21\t21\t/jdk\t/bin/javac\tpresent")
        val ids = setOf(ToolGroup.BOOTSTRAP, "platforms;android-36")
        val catalog = AndroidCatalog(ids.associateWith { ToolPackage(it, license = "sdk") }, mapOf("sdk" to "license"))
        val inventory = ToolInventory(target, env, catalog, null)
        assertEquals(PlanIssue.COMMAND_CONFLICT, inventory.issue(inventory.plan(ids, false, false)!!))
        assertNull(inventory.issue(inventory.plan(ids - ToolGroup.BOOTSTRAP, false, false)!!))
    }
}
