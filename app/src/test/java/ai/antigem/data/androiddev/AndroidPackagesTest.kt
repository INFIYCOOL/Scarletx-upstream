package ai.antigem.data.androiddev

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AndroidPackagesTest {
    private val target = ToolTarget("ubuntu:/home/ubuntu", "/opt/antigem/android-sdk", true)

    private fun entry(id: String, channel: Int = 0, host: String = "linux", revision: Int = 1, obsolete: Boolean = false) =
        """<remotePackage path="$id" obsolete="$obsolete">
            <uses-license ref="license"/><revision><major>$revision</major></revision>
            <channelRef ref="channel-$channel"/><archives><archive><host-os>$host</host-os>
            <complete><size>1234</size></complete></archive></archives>
        </remotePackage>"""

    private fun xml(vararg items: String) = """<sdk:sdk-repository xmlns:sdk="urn:android">
        <license id="license">Read &amp; accept</license>${items.joinToString("")}
        </sdk:sdk-repository>"""

    @Test fun mergesRevisionsFiltersOtherHostsAndMarksPreviewOnStableChannels() {
        val c = AndroidCatalog.parse(xml(
            entry("platforms;android-37.1"), entry("platforms;android-37.1", revision = 2),
            entry("platforms;android-38.0-beta1"), entry("platforms;android-canary-20261104"),
            entry("platforms;android-14", obsolete = true),
            entry("build-tools;37.0.0-rc2"), entry("platform-tools", channel = 2), entry("platform-tools"),
            entry("ndk;28.2.13676358", host = "windows"), entry("cmdline-tools;latest"), entry("jdk;21")
        ), 44)
        assertEquals(6, c.packages.size)
        assertEquals("2", c.packages.getValue("platforms;android-37.1").revision)
        assertEquals("Read & accept", c.licenses["license"])
        assertEquals(0, c.packages.getValue("platform-tools").channel)
        assertEquals(3, c.packages.values.count { it.preview })
        assertEquals(1, c.packages.values.count { it.obsolete })
        assertEquals(44L, c.timestamp)
        assertTrue(AndroidCatalog.compareVersions("android-37.10", "android-37.2") > 0)
    }

    @Test fun malformedMetadataAndInvalidIdsCannotReachInstaller() {
        listOf("", "platforms;android-1;echo", "platform-tools;", "ndk;../x", "cmake;3.22.1\n", "jdk;17x",
            "build-tools;36.0.0 --repair", "cmdline-tools;22.0", "ndk;1.2.3'").forEach {
            assertNull(it, ToolGroup.parse(it))
        }
        for (invalid in listOf("<html/>", "<!DOCTYPE a>${xml(entry("platform-tools"))}", xml(entry("jdk;8")))) {
            assertTrue(runCatching { AndroidCatalog.parse(invalid, 0) }.isFailure)
        }
    }

    @Test fun emptyOldMismatchedOrUnconfirmedPlansCannotStart() {
        val a = ToolPackage("ndk;27.1.12297006")
        val b = ToolPackage("ndk;28.2.13676358")
        val p = PackagePlan(target, listOf(a, b, ToolPackage("cmake;3.22.1")), migrate = true, repair = false)
        assertTrue(runCatching { PackagePlan(target, emptyList(), false, false) }.isFailure)
        assertTrue(runCatching { PackagePlan(target, listOf(a, a), false, false) }.isFailure)
        assertTrue(runCatching { p.arguments(target.copy(runtime = "termux"), 2, true) }.isFailure)
        assertTrue(runCatching { p.arguments(target.copy(sdk = "/tmp/wrong"), 2, true) }.isFailure)
        assertTrue(runCatching { p.arguments(target, 1, true) }.isFailure)
        assertTrue(runCatching { p.arguments(target, 2, false) }.isFailure)
        assertEquals(listOf("packages", "--confirm", "--accept-licenses", "--migrate", "--channel=0",
            a.id, b.id, "cmake;3.22.1"), p.arguments(target, 2, true))
        assertTrue(p.dependencies.containsAll(listOf("clang-18", "clang-19", "make", "ninja-build")))
        assertFalse(ToolPackage("ndk;30.0.0").supported(true))
        assertTrue(ToolPackage("ndk;30.0.0").supported(false))
        val java = PackagePlan(target, listOf(ToolPackage("jdk;17")), false, false)
        assertFalse("--accept-licenses" in java.arguments(target, 2, false))
    }

    @Test fun termuxX11AndAntiGemUseIndependentCompilers() {
        val x11 = ToolPackage("ndk;29.0.14206865")
        assertTrue(x11.supported(true))
        assertEquals(listOf("clang-21", "lld-21", "llvm-21", "make", "python3"), x11.hostRequirements(true))
        assertTrue(x11.hostRequirements(false).isEmpty())
        val both = PackagePlan(target, listOf(ToolPackage("ndk;27.1.12297006"), x11), false, false)
        assertTrue(both.dependencies.containsAll(listOf("clang-18", "clang-21")))
        assertEquals(1, both.dependencies.count { it == "make" })
        assertEquals(listOf("ndk;27.1.12297006", x11.id), both.arguments(target, 2, true).takeLast(2))
    }

    /** Optional local integration fixture, never fetched by the test. */
    @Test fun sdkManagerCacheWhenSupplied() {
        val path = System.getenv("ANTIGEM_TEST_REPOSITORY_XML") ?: return
        val catalog = AndroidCatalog.parse(File(path).readText(), 100)
        val ndk = catalog.packages.getValue("ndk;27.1.12297006")
        assertEquals(663976775L, ndk.bytes)
        assertFalse(catalog.licenses[ndk.license].isNullOrBlank())
        assertTrue("platforms;android-37.1" in catalog.packages)
        assertTrue(ToolGroup.BOOTSTRAP in catalog.packages)
        assertFalse(catalog.packages.getValue("platform-tools").preview)
        println(catalog.packages.values.groupingBy { it.group }.eachCount())
    }
}
