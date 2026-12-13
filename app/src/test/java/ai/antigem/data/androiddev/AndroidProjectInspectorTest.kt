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

    @Test fun expandedReleaseSelectsTheExactMinorAndExtension() {
        val snapshot = inspect(
            "settings.gradle.kts" to """include(":phone", ":lib", ":old", ":simple")""",
            "gradle/libs.versions.toml" to """[versions]
                api = "37"
                extension = "25"
            """,
            "phone/build.gradle.kts" to """
                android {
                    compileSdk {
                        version = release(libs.versions.api.get()) {
                            minorApiLevel = 2
                            sdkExtension = libs.versions.extension.get()
                        }
                    }
                    defaultConfig { targetSdk = 36 }
                }
            """,
            "lib/build.gradle" to "android { compileSdk { version = release(36) { minorApiLevel = 1 } } }",
            "old/build.gradle" to "android { compileSdkVersion 34; compileSdkExtension 8 }",
            "simple/build.gradle" to "android { compileSdk { version = release(35) } }"
        )
        assertEquals(setOf("platforms;android-37.2-ext25", "platforms;android-36.1", "platforms;android-34-ext8",
            "platforms;android-35"), snapshot.requested(emptySet()).keys)
        assertTrue(snapshot.unresolved.none { it.endsWith(" · compileSdk") })
    }

    @Test fun dynamicReleaseOrExtensionCannotSelectABasePlatform() {
        for (code in listOf(
            "compileSdk { version = release(36) { minorApiLevel = getVersion() } }",
            "compileSdk { version = release(36) { sdkExtension = rootProject.ext.level } }",
            "compileSdk { version = release(api) }",
            "compileSdk { version = release(36) { if (condition) minorApiLevel = 1 } }",
            "compileSdk = 36; compileSdkExtension = level.get()"
        )) {
            val project = inspect("build.gradle.kts" to "android { $code }")
            assertTrue(code, project.requirements.isEmpty())
            assertTrue(code, ": · compileSdk" in project.unresolved)
        }
    }

    @Test fun projectsKeepIndependentRequirements() {
        for (version in listOf("27.1.12297006", "28.2.13676358", "27.1.12297006")) {
            val p = inspect("build.gradle" to "android { compileSdk 37; ndkVersion '$version' }")
            assertEquals(setOf("platforms;android-37.0", "ndk;$version"), p.requested(setOf("platforms;android-37.0")).keys)
        }
    }

    @Test fun termuxModulesShareTheNdkDeclaredInVersionGradle() {
        val snapshot = inspect(
            "settings.gradle" to "include ':lorie'\ninclude ':lorie-app'",
            "lorie/version.gradle" to "ext.termuxX11NdkVersion = \"29.0.14206865\" // shared",
            "lorie/build.gradle" to "apply from: 'version.gradle'\nandroid { ndkVersion termuxX11NdkVersion }",
            "lorie-app/build.gradle" to "apply from: '../lorie/version.gradle'\nandroid { ndkVersion termuxX11NdkVersion }"
        )
        val modules = snapshot.requested(emptySet()).getValue("ndk;29.0.14206865")
        assertEquals(setOf(":lorie", ":lorie-app"), modules.map { it.module }.toSet())
    }

    @Test fun doesNotFollowOutsideImportsOrGuessComputedVersions() {
        for (path in listOf("../../version.gradle", "/version.gradle", "https://example.org/version.gradle",
            "../signing.gradle", "$" + "rootDir/version.gradle", "version.gradle")) {
            val snapshot = inspect(
                "settings.gradle" to "include ':app'",
                "app/build.gradle" to "apply from: '$path'\nandroid { ndkVersion sharedNdk }",
                "signing.gradle" to "ext.sharedNdk = '29.0.14206865'",
                "app/version.gradle" to "ext.sharedNdk = getNdkVersion()"
            )
            assertTrue(path, snapshot.requirements.isEmpty())
            assertTrue(path, ":app · ndkVersion" in snapshot.unresolved)
        }
    }

    @Test fun termuxCheckoutWhenSupplied() = runBlocking {
        val folder = System.getenv("ANTIGEM_TEST_X11_PROJECT") ?: return@runBlocking
        val p = requireNotNull(AndroidProjectInspector.inspect(folder) { File(it).takeIf(File::isFile)?.readText() })
        val requested = p.requested(emptySet())
        assertTrue("platforms;android-34" in requested)
        assertEquals(setOf(":lorie", ":lorie-app"), requested.getValue("ndk;29.0.14206865").map { it.module }.toSet())
        assertEquals("9.3.1", p.settings["AGP"])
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
