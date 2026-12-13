package ai.antigem.data.androiddev

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AndroidProjectInspectorTest {
    private fun inspect(vararg files: Pair<String, String>): AndroidProject = runBlocking {
        val fs = files.toMap()
        requireNotNull(AndroidProjectInspector.inspect("/project") { path ->
            assertTrue(path.startsWith("/project/") && ".." !in path)
            fs[path.removePrefix("/project/")]
        })
    }

    @Test fun resolvesNestedModulesVersionsAndMinorPlatforms() {
        val snapshot = inspect(
            "settings.gradle.kts" to """
                include(":phone", ":lib:native")
                project(":lib:native").projectDir = file("native-build")
            """,
            "gradle/libs.versions.toml" to """[versions]
                native-release = "27.1.12297006"
                sdkMinor = "1"
            """,
            "phone/build.gradle.kts" to """
                android {
                    // compileSdk = 9
                    compileSdk = 37
                    compileSdkMinor = libs.versions.sdkMinor.get()
                    minSdk = 24
                    targetSdk = 36
                    buildToolsVersion = "36.0.0"
                }
                kotlin { jvmToolchain(21) }
            """,
            "native-build/build.gradle" to """
                android {
                    compileSdkVersion 36
                    ndkVersion = libs.versions.native.release.get()
                    externalNativeBuild { cmake { version '3.22.1' } }
                }
            """,
            "local.properties" to "sdk.dir=/opt/sdk\nkeyPassword=DO_NOT_SHOW",
            "gradle.properties" to "android.builder.sdkDownload=false\ntoken=DO_NOT_SHOW",
            "gradle/wrapper/gradle-wrapper.properties" to "distributionUrl=https\\://example.com/gradle-9.6.1-bin.zip"
        )
        assertEquals(setOf("platforms;android-37.1", "build-tools;36.0.0", "jdk;21",
            "platforms;android-36", "ndk;27.1.12297006", "cmake;3.22.1"), snapshot.requested(emptySet()).keys)
        assertEquals(":lib:native", snapshot.requirements.single { it.id.startsWith("ndk;") }.module)
        assertEquals("9.6.1", snapshot.settings["Gradle"])
        assertFalse("DO_NOT_SHOW" in snapshot.toString())
        assertFalse("platforms;android-37.0" in snapshot.requested(setOf("platforms;android-37.0")))
    }

    @Test fun flagsDynamicFieldsAndSkipsDirectoriesOutsideProject() {
        val snapshot = inspect(
            "android/settings.gradle" to "include ':app', ':external'\nproject(':external').projectDir = file('../secrets')",
            "android/app/build.gradle" to """
                android {
                    compileSdk = 36
                    compileSdkMinor = provider.get()
                    ndkVersion flutter.ndkVersion
                    /* buildToolsVersion = "1.0.0" */
                    ndkPath "/opt/ndk"
                    externalNativeBuild { ndkBuild { path 'jni/Android.mk' } }
                }
            """
        )
        assertEquals("/project/android", snapshot.root)
        assertTrue(snapshot.requirements.isEmpty())
        assertTrue(snapshot.unresolved.containsAll(listOf(":app · compileSdk", ":app · ndkVersion", ":external · projectDir")))
        assertEquals("/opt/ndk", snapshot.settings[":app · ndkPath"])
        assertFalse(snapshot.unresolved.any { it.contains("cmake") })
    }

    @Test fun projectsKeepIndependentRequirements() {
        for (version in listOf("27.1.12297006", "28.2.13676358", "27.1.12297006")) {
            val p = inspect("build.gradle" to "android { compileSdk 37; ndkVersion '$version' }")
            assertEquals(setOf("platforms;android-37.0", "ndk;$version"), p.requested(setOf("platforms;android-37.0")).keys)
        }
    }

    @Test fun currentCheckoutWhenSupplied() = runBlocking {
        val folder = System.getenv("ANTIGEM_TEST_PROJECT") ?: return@runBlocking
        val p = requireNotNull(AndroidProjectInspector.inspect(folder) { File(it).takeIf(File::isFile)?.readText() })
        val requested = p.requested(setOf("platforms;android-37.0"))
        println(requested)
        assertTrue(requested.keys.containsAll(listOf("platforms;android-36", "platforms;android-37.0", "platforms;android-37.1",
            "build-tools;36.0.0", "ndk;27.1.12297006", "jdk;21")))
        assertEquals(setOf(":app", ":termux-terminal-emulator"), requested.getValue("ndk;27.1.12297006").map { it.module }.toSet())
        assertEquals("9.5.1", p.settings["AGP"])
        assertEquals("9.6.1", p.settings["Gradle"])
    }
}
