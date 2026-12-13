package ai.antigem.data.androiddev

import org.junit.Assert.*
import org.junit.Test

class BuildProfileTest {
    private val target = ToolTarget("Ubuntu", "/opt/antigem/android-sdk", true)
    private val env = requireNotNull(ToolEnvironment.parse(listOf(
        "META\tarch\taarch64", "META\tsdk\t${target.sdk}", "META\tsdkDirectory\tpresent",
        "META\tprofile\t.profile", "META\tprofileDigest\tnone", "VAR\tHOME\tdir\t/home/me",
        "PKG\tjdk;21\t21\t/jdk21\t/bin/javac\tpresent",
        "PKG\tjdk;17\t17\t/jdk17\t/bin/javac\tpresent",
        "PKG\tndk;28.2.1\t28\t/ndk\t/bin/clang\tadapter",
        "PKG\tcmake;3.22.1\t3.22.1\t/sdk/cmake\t/usr/bin/cmake\tmismatch\t4.2.3",
        "PKG\tplatforms;android-36\t2\t/sdk/36\t\tpresent",
        "PKG\tbuild-tools;36.0.0\t36\t/sdk/build\t/bin/aapt2\twrong_host",
        "SAVED\tjdk;21", "SAVED\tbad;id", "END"
    ).map { "AGV\t$it" }))

    @Test fun profilesOnlyIncludeReadyBinariesAndOneActiveVersion() {
        val p = requireNotNull(BuildProfile.from(target, env))
        assertEquals(setOf("jdk;21"), p.saved)
        assertEquals(listOf("sdk", "jdk;21", "jdk;17"), p.options.map { it.id })
        val selected = p.toggle(p.toggle(p.saved, "sdk"), "jdk;17")
        assertEquals(setOf("sdk", "jdk;17"), selected)
        assertEquals(listOf(target.sdk, "/home/me", ".profile", "none", "sdk", "jdk;17"), p.arguments(p, selected))
        assertNull(p.arguments(p, selected + "jdk;21"))
        assertNull(p.arguments(p, selected + "ndk;28.2.1"))
        assertNull(p.arguments(p, selected + "evil;echo x"))
        assertEquals(setOf("sdk"), p.toggle(selected, "jdk;17"))
    }

    @Test fun refusesChangedRuntimeAndConflictingProfile() {
        val p = requireNotNull(BuildProfile.from(target, env))
        assertNull(BuildProfile.from(null, env))
        assertNull(BuildProfile.from(target.copy(sdk = "/root/android-sdk"), env))
        assertNull(p.arguments(p.copy(home = "/home/other"), emptySet()))
        assertNull(p.arguments(p.copy(digest = "a".repeat(64)), emptySet()))
        assertNull(p.arguments(null, setOf("sdk")))
    }

    @Test fun selectingBrokenInstallAlwaysRequestsRepair() {
        val offer = ToolPackage("build-tools;36.0.0")
        val inv = ToolInventory(target, env, AndroidCatalog(mapOf(offer.id to offer)), null)
        val plan = requireNotNull(inv.plan(setOf(offer.id), migrate = false, repair = false))
        assertTrue(plan.repair)
        assertEquals(listOf("zipalign"), plan.dependencies)
        assertTrue("--repair" in plan.arguments(target, 2, accepted = true))
    }
}
