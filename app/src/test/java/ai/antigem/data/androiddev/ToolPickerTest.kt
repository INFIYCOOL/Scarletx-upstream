package ai.antigem.data.androiddev

import org.junit.Assert.*
import org.junit.Test

class ToolPickerTest {
    private val target = ToolTarget("ubuntu", "/sdk", true)
    private fun picker(
        vararg groups: ToolGroup,
        ready: Boolean = true,
        experimental: Boolean = false,
        unsupported: Boolean = false,
        filter: PackageFilter = PackageFilter.ALL,
        query: String = ""
    ): ToolPicker {
        val records = mutableListOf("META\tarch\taarch64", "META\tsdk\t/sdk", "APT\t17",
            "PKG\tndk;28.2.1\t28\t/sdk/ndk/28.2.1\t/bin/clang\tadapter")
        if (ready) records += listOf("PKG\tjdk;21\t21\t/jdk\t/bin/javac\tpresent", "META\tcommandLine\tready")
        val env = requireNotNull(ToolEnvironment.parse((records + "END").map { "AGV\t$it" }))
        val catalog = AndroidCatalog(listOf(ToolPackage("ndk;28.2.1"), ToolPackage("ndk;29.0.2"),
            ToolPackage("ndk;30.0.2"), ToolPackage("ndk;29.0.4", preview = true), ToolPackage("platforms;android-36"),
            ToolPackage("build-tools;36.0.0"), ToolPackage("cmdline-tools;21.0"), ToolPackage("platform-tools"),
            ToolPackage("cmake;3.31.6")).associateBy { it.id })
        return ToolPicker(ToolInventory(target, env, catalog, null), groups.toSet(), filter, query,
            experimental, obsolete = false, unsupported = unsupported)
    }

    @Test fun directNdkEntryShowsOnlyNdkAndKeepsRepairableInstall() {
        val p = picker(ToolGroup.NDK)
        assertEquals(listOf(ToolGroup.NDK), p.categories)
        val rows = p.rowsFor(null)
        assertEquals(listOf("ndk;29.0.2", "ndk;28.2.1"), rows.map { it.id })
        assertTrue(rows.last().selectable(true, false))
        assertEquals(1, p.hiddenCount(null))
    }

    @Test fun freshSetupOnlyOffersMissingPrerequisites() {
        assertEquals(listOf(ToolGroup.NDK, ToolGroup.COMMAND_LINE, ToolGroup.JDK),
            picker(ToolGroup.NDK, ready = false).categories)
        assertEquals(listOf(ToolGroup.JDK), picker(ToolGroup.JDK, ready = false).categories)
        assertEquals(setOf(ToolGroup.PLATFORM, ToolGroup.BUILD_TOOLS),
            picker(ToolGroup.PLATFORM, ToolGroup.BUILD_TOOLS).rowsFor(null).map { it.group }.toSet())
    }

    @Test fun optionalFiltersStayInsideCategory() {
        assertEquals(2, picker(ToolGroup.NDK, experimental = true, filter = PackageFilter.AVAILABLE).rowsFor(null).size)
        val all = picker(ToolGroup.NDK, experimental = true, unsupported = true)
        assertEquals(4, all.rowsFor(null).size)
        assertFalse(all.rowsFor(null).first().selectable(true, false))
        assertTrue(picker(ToolGroup.NDK, query = "cmake").rowsFor(null).isEmpty())
        assertEquals(2, picker().rowsFor(ToolGroup.COMMAND_LINE).size)
        assertEquals(1, picker(query = "cmake").rowsFor(null).size)
    }
}
