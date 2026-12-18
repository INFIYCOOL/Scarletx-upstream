package ai.antigem.data.androiddev

internal enum class PackageFilter { ALL, PROJECT, INSTALLED, AVAILABLE }

internal val ToolGroup.category: ToolGroup
    get() = if (this == ToolGroup.PLATFORM_TOOLS) ToolGroup.COMMAND_LINE else this

/** An entry point can narrow the list. Never add a package just because it is a prerequisite. */
internal class ToolPicker(
    private val inventory: ToolInventory,
    requested: Set<ToolGroup>,
    val filter: PackageFilter,
    val query: String,
    val previews: Boolean,
    val obsolete: Boolean,
    val unsupported: Boolean
) {
    private val environment = inventory.environment
    val categories = if (requested.isEmpty()) ToolGroup.entries.map { it.category }.distinct() else buildSet {
        addAll(requested.map { it.category })
        if (requested.any { it != ToolGroup.JDK }) {
            if (!environment.hasCommandLine) add(ToolGroup.COMMAND_LINE)
            if (!environment.hasJava) add(ToolGroup.JDK)
        }
    }.toList()

    private val rows = inventory.rows.filter { row ->
        row.group.category in categories &&
            (row.id.contains(query.trim(), true) || row.requested.any { it.module.contains(query.trim(), true) }) &&
            (row.installed != null || row.requested.isNotEmpty() ||
                ((previews || row.offer?.preview != true) && (obsolete || row.offer?.obsolete != true))) &&
            when (filter) {
                PackageFilter.ALL -> true
                PackageFilter.PROJECT -> row.requested.isNotEmpty()
                PackageFilter.INSTALLED -> row.installed != null
                PackageFilter.AVAILABLE -> row.offer != null && row.installed == null
            }
    }
    fun rowsFor(group: ToolGroup?): List<PackageRow> = rows.filter { row ->
        (group == null || group == row.group.category) &&
            (unsupported || row.installed != null || row.requested.isNotEmpty() ||
                row.offer?.supported(inventory.target.arm64) != false)
    }

    fun hiddenCount(group: ToolGroup?): Int =
        rows.count { group == null || group == it.group.category } - rowsFor(group).size

    val missing = inventory.missingProjectSelection(previews, obsolete)
        .filterTo(linkedSetOf()) { ToolGroup.parse(it)?.category in categories }
}
