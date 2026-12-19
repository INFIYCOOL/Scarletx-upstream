package ai.antigem.ui.settings

import ai.antigem.data.androiddev.*
import ai.antigem.data.androiddev.AndroidDevManager.Component
import ai.antigem.data.daemon.IdeDaemonManager
import ai.antigem.data.local.StorageSpace
import ai.antigem.data.local.droidspaces.GuestToolOrder
import ai.antigem.data.local.droidspaces.PackageTools
import ai.antigem.data.local.droidspaces.ChrootTools
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.i18n.L
import ai.antigem.ui.settings.search.SettingsSearchNav
import ai.antigem.ui.settings.search.searchableSetting
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch


private fun groupLabel(group: ToolGroup?) = when (group) {
    ToolGroup.PLATFORM -> L.androiddev.tools.platform
    ToolGroup.BUILD_TOOLS -> L.androiddev.tools.buildTools
    ToolGroup.NDK -> L.androiddev.tools.ndk
    ToolGroup.CMAKE -> L.androiddev.tools.cmake
    ToolGroup.JDK -> L.androiddev.tools.jdk
    ToolGroup.COMMAND_LINE, ToolGroup.PLATFORM_TOOLS -> L.androiddev.tools.utility
    null -> L.androiddev.tools.all
}

internal fun packageSearchGroup(title: String?) = ToolGroup.entries.firstOrNull {
    it != ToolGroup.PLATFORM_TOOLS && groupLabel(it) == title
}

private fun issueLabel(issue: PlanIssue) = when (issue) {
    PlanIssue.TARGET -> L.androiddev.tools.changed
    PlanIssue.SPACE -> L.androiddev.tools.noSpace
    PlanIssue.COMMAND_CONFLICT -> L.androiddev.tools.commandConflict
    PlanIssue.BOOTSTRAP -> L.androiddev.tools.bootstrap
    PlanIssue.JAVA -> L.androiddev.tools.javaNeeded
    PlanIssue.MIGRATE -> L.androiddev.tools.legacy
    PlanIssue.CUSTOM -> L.androiddev.tools.customPolicy
    PlanIssue.LICENSE -> L.androiddev.tools.licenseMissing
}

@Composable
private fun Option(label: String, checked: Boolean, modifier: Modifier = Modifier, change: (Boolean) -> Unit) {
    Row(modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = change)
        .heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null)
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

private fun categoryTag(group: ToolGroup) = when (group) {
    ToolGroup.PLATFORM -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.platform)
    ToolGroup.BUILD_TOOLS -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.buildTools)
    ToolGroup.NDK -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.ndk)
    ToolGroup.CMAKE -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.cmake)
    ToolGroup.JDK -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.jdk)
    ToolGroup.COMMAND_LINE, ToolGroup.PLATFORM_TOOLS ->
        Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.utility)
}

@Composable
private fun CategoryRow(group: ToolGroup, rows: List<PackageRow>, ids: Set<String>, open: () -> Unit) {
    val t = L.androiddev.tools
    val installed = rows.mapNotNull { it.installed }
    val selected = rows.count { it.id in ids }
    val problems = installed.count { !it.ready }
    val colors = MaterialTheme.colorScheme
    Surface(onClick = open, modifier = categoryTag(group).fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        color = if (selected > 0) colors.primaryContainer.copy(alpha = 0.4f) else colors.surfaceVariant.copy(alpha = 0.5f)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(groupLabel(group), fontWeight = FontWeight.SemiBold)
                ToolNote(listOfNotNull("${L.common.installed} · ${installed.size}",
                    if (problems > 0) "${t.needsRepair} · $problems" else null,
                    if (selected > 0) "${t.selectCount} · $selected" else null).joinToString("    "))
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = colors.primary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun PackageItem(row: PackageRow, arm64: Boolean, repair: Boolean, selected: Boolean, allowed: Boolean, onSelect: (Boolean) -> Unit) {
    val t = L.androiddev.tools
    val offered = row.offer
    val enabled = allowed && row.selectable(arm64, repair)
    val existing = row.installed
    val colors = MaterialTheme.colorScheme
    val version = row.id.substringAfter(';', offered?.revision ?: existing?.revision.orEmpty())
    val title = when (row.group) {
        ToolGroup.PLATFORM -> "Android " + version.removePrefix("android-")
        ToolGroup.PLATFORM_TOOLS -> "platform-tools $version"
        ToolGroup.COMMAND_LINE -> "cmdline-tools $version"
        else -> "${groupLabel(row.group)} $version"
    }
    Surface(shape = RoundedCornerShape(14.dp),
        color = if (selected) colors.primaryContainer.copy(alpha = 0.45f) else colors.surfaceVariant.copy(alpha = 0.38f),
        border = if (selected) androidx.compose.foundation.BorderStroke(1.dp, colors.primary) else null) {
        Row(Modifier.fillMaxWidth().toggleable(selected, enabled = enabled, role = Role.Checkbox, onValueChange = onSelect)
            .padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                    color = if (enabled || existing != null) colors.onSurface else colors.onSurfaceVariant)
                val facts = buildList {
                    if (existing != null) {
                        add(L.common.installed)
                        if (!existing.ready) add(toolState(existing.state))
                    }
                    if (offered != null) {
                        if (offered.preview) add(t.preview)
                        if (offered.obsolete) add(t.obsolete)
                        if (existing?.ready != true || repair) offered.bytes?.let { add(StorageSpace.format(it)) }
                    } else if (existing == null) add(t.noOffer)
                }
                if (facts.isNotEmpty()) ToolNote(facts.joinToString(" · "))
                if (row.requested.isNotEmpty()) ToolNote(row.requested.joinToString {
                    it.module + if (it.inferred) " (${t.defaults})" else ""
                })
                if (offered != null && !offered.supported(arm64)) ToolNote(t.unverified)
                row.missingLlvm?.let { ToolNote("${L.droidspaces.aptMissing} · clang-$it, lld-$it, llvm-$it", true) }
                if (existing?.state == "adapter") ToolNote(t.adapterHint)
                if (existing?.state == "mismatch") ToolNote("${t.reported} ${existing.reported} · ${existing.binary}", true)
            }
            if (!repair && existing?.ready == true) Icon(Icons.Default.CheckCircle, L.common.installed, tint = colors.primary)
            else Checkbox(selected, onCheckedChange = null, enabled = enabled)
        }
    }
}

private fun setupIssue(parts: List<Component>, inventory: ToolInventory, plan: PackagePlan): String? {
    val groups = (inventory.environment.ready + plan.packages.map { it.id }).mapNotNull(ToolGroup::parse).toSet()
    return when {
        inventory.issue(plan) != null -> issueLabel(requireNotNull(inventory.issue(plan)))
        Component.SDK in parts && (ToolGroup.PLATFORM !in groups || ToolGroup.BUILD_TOOLS !in groups) -> L.androiddev.tools.selectSdk
        Component.NDK in parts && ToolGroup.NDK !in groups -> L.androiddev.tools.selectNdk
        else -> null
    }
}

internal class GuestToolAction(val tools: PackageTools, val submit: (GuestToolOrder, Boolean) -> Unit)

/** A null package plan is valid only for ordinary steps (e.g. preparing an empty PRoot). */
@Composable
internal fun SetupConfirmation(
    target: ToolTarget,
    steps: List<Component>,
    state: AndroidDevManager.State,
    onClose: () -> Unit,
    onBack: () -> Unit = onClose,
    plan: PackagePlan? = null,
    inventory: ToolInventory? = null,
    readOnly: Boolean = false,
    guest: GuestToolAction? = null,
    guestOrder: GuestToolOrder? = null
) {
    require((guest == null) == (guestOrder == null))
    if (guestOrder != null) require(guest?.tools == guestOrder.tools && guestOrder.tools.target == target &&
        guestOrder.steps == steps && guestOrder.plan == plan && guestOrder.inventory === inventory)
    val t = L.androiddev.tools
    var accepted by remember(plan, target, steps) { mutableStateOf(false) }
    var readLicenses by remember(plan) { mutableStateOf(false) }
    val licenses = plan?.androidPackages.orEmpty().mapNotNull { it.license }.distinct()
    val guestIssue = guestOrder?.let { it.issue(it.inventory.environment) }
    val sameTarget = if (guest != null) !AuthPreferences.currentRemoteMode && guestIssue == null
        else AndroidToolInspector.target() == target
    val eligible = sameTarget && !state.busy &&
        (plan == null || (state.packageApi == 2 && inventory != null && inventory.issue(plan) == null))
    ToolDialog(t.plan, onBack) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(target.runtime, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            if (guestOrder != null) {
                ToolNote(if (guestOrder.tools is ChrootTools) L.droidspaces.toolRoot else L.droidspaces.toolSudo)
                DetailLine(L.droidspaces.toolSpace, StorageSpace.format(guestOrder.requiredBytes) +
                    " / " + (guestOrder.inventory.environment.freeBytes?.let(StorageSpace::format) ?: t.unknown))
                if (Component.NODE in steps) ToolNote(L.droidspaces.toolNode)
                if (Component.FLUTTER in steps) ToolNote(L.droidspaces.toolFlutter)
            }
            if (plan != null && inventory != null) {
                DetailLine(t.setupTarget, target.sdk)
                if (plan.packages.isNotEmpty()) DetailLine(t.selectCount + " · " + plan.packages.size,
                    plan.packages.joinToString("\n") { it.id })
                if (plan.repair) ToolNote(t.repairHint)
                if (plan.migrate) ToolNote(t.migrationHint)
                if (plan.packages.any { it.id == ToolGroup.BOOTSTRAP }) ToolNote(t.setupEffects)
                if (plan.packages.any { it.id == "platform-tools" }) ToolNote(t.platformShared)
                if (inventory.sdkConflict) ToolNote(t.conflict, true)
                if (plan.androidPackages.isNotEmpty()) DetailLine(t.channel, plan.channel.toString())
                val host = plan.dependencies.toMutableList()
                if (plan.androidPackages.isNotEmpty()) host += if (state.chroot) "aapt (APT)" else "aapt2 (Termux)"
                if (host.isNotEmpty()) DetailLine(t.dependencies, host.joinToString())
                DetailLine(t.download, StorageSpace.format(plan.knownBytes))
                DetailLine(t.free, inventory.environment.freeBytes?.let(StorageSpace::format) ?: t.unknown)
                ToolNote(t.sizeWarning)
            } else if (guest == null) ToolNote(t.reviewExtra)
            val extra = steps.filterNot { it.versioned }
            if (extra.isNotEmpty()) DetailLine(t.steps, extra.joinToString("\n") {
                "${if (guest != null) it.guestLabel() else it.label} · ${it.size}"
            })
            if (guest == null && !state.filesReady) DetailLine(L.settings.androidDev.setupFiles, state.source)
            if (licenses.isNotEmpty()) {
                OutlinedButton(onClick = { readLicenses = !readLicenses }, modifier = Modifier.searchableSetting(
                    SettingsSection.ANDROID_DEV, L.androiddev.tools.licenseText)) { Text(t.licenseText) }
                if (readLicenses) for (ref in licenses) DetailLine(ref, inventory?.catalog?.licenses?.get(ref).orEmpty())
                Option(t.license, accepted, Modifier.searchableSetting(
                    SettingsSection.ANDROID_DEV, L.androiddev.tools.license)) { accepted = it }
            }
            if (!eligible && !readOnly) ToolNote(guestIssue?.let(::issueLabel) ?: t.changed, true)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onBack) { Text(if (plan == null) L.common.cancel else L.common.back) }
            Button(onClick = {
                if (guest != null) guest.submit(requireNotNull(guestOrder), accepted)
                else AndroidDevManager.installReviewed(target, steps, plan, inventory, accepted)
                onClose()
            }, enabled = !readOnly && eligible && (licenses.isEmpty() || accepted), modifier = if (plan != null && plan.packages.isEmpty())
                Modifier.weight(1f).searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.confirmMigration)
            else Modifier.weight(1f).searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.install)) {
                Text(if (plan != null && plan.packages.isEmpty()) t.confirmMigration else t.install)
            }
        }
    }
}

@Composable
internal fun PackageDialog(
    parts: List<Component>, state: AndroidDevManager.State, projectFolder: String? = null,
    readOnly: ToolInventory? = null, guest: GuestToolAction? = null, onClose: () -> Unit
) {
    val t = L.androiddev.tools
    val context = LocalContext.current
    val folder = if (guest != null) null else projectFolder ?: IdeDaemonManager.activeProject.collectAsState().value?.path
    val target = readOnly?.target ?: guest?.tools?.target ?: AndroidToolInspector.target()
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var env by remember(target, folder, tick) { mutableStateOf<ToolEnvironment?>(null) }
    var model by remember(target, folder, tick) { mutableStateOf<AndroidProject?>(null) }
    var catalog by remember { mutableStateOf(AndroidCatalog()) }
    var pending by remember(target, folder, tick) { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var offline by remember { mutableStateOf(false) }
    var ids by remember(target, folder, tick) { mutableStateOf(emptySet<String>()) }
    var repair by remember(target, folder, tick) { mutableStateOf(false) }
    var migrate by remember(target, folder, tick) { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var obsolete by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val search = SettingsSearchNav.target?.takeIf { it.section == SettingsSection.ANDROID_DEV }?.title
    val requestedGroups = remember(parts) {
        buildSet {
            if (Component.NDK in parts) add(ToolGroup.NDK)
            if (Component.SDK in parts) {
                add(ToolGroup.PLATFORM)
                add(ToolGroup.BUILD_TOOLS)
            }
            if (Component.JAVA in parts) add(ToolGroup.JDK)
        }
    }
    var group by remember(parts, search) { mutableStateOf(requestedGroups.firstOrNull() ?: packageSearchGroup(search)) }
    var unsupported by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(search in listOf(
        t.filters, t.preview, t.obsolete, t.repair, t.showUnsupported, t.required, t.offered, L.common.installed, t.all)) }
    var importSetup by remember(target) { mutableStateOf(false) }
    var filter by remember { mutableStateOf(when (search) {
        t.required -> PackageFilter.PROJECT
        t.offered -> PackageFilter.AVAILABLE
        L.common.installed -> PackageFilter.INSTALLED
        else -> PackageFilter.ALL
    }) }
    var reviewing by remember(target, folder, tick, catalog, ids, repair, migrate) { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var prepare by remember(target) { mutableStateOf(false) }
    var container by remember(target) { mutableStateOf(true) }
    LaunchedEffect(target, folder, tick) {
        try {
            if (readOnly != null) {
                catalog = readOnly.catalog
                model = readOnly.project
                env = readOnly.environment
                return@LaunchedEffect
            }
            catalog = AndroidToolInspector.cachedCatalog(context)
            if (guest != null) {
                env = guest.tools.inspect(context)
                model = guest.tools.project()
                return@LaunchedEffect
            }
            if (target == null) return@LaunchedEffect
            container = AndroidToolInspector.hasContainer(context)
            if (!container) return@LaunchedEffect
            model = AndroidToolInspector.project(folder)
            env = AndroidToolInspector.environment(context, AndroidToolInspector.managedSource(), model?.settings?.get("Gradle"))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { env = null }
        finally { pending = false }
    }
    if (target == null) {
        ToolDialog(t.versions, onClose) { ToolNote(t.noRemote) }
        return
    }
    if (prepare && guest == null) {
        val steps = remember(target) { AndroidDevManager.plan(listOf(Component.BASE), reinstall = true) }
        SetupConfirmation(target, steps, state, onClose, { prepare = false })
        return
    }
    val snapshot = env
    if (pending || snapshot == null) {
        ToolDialog(t.versions, onClose) {
            ToolNote(target.runtime)
            when {
                pending -> LinearProgressIndicator(Modifier.fillMaxWidth())
                !container -> {
                    ToolNote(t.prepareHint)
                    Button(onClick = { prepare = true }, modifier = Modifier.searchableSetting(
                        SettingsSection.ANDROID_DEV, L.androiddev.tools.prepare)) { Text(t.prepare) }
                }
                else -> {
                    ToolNote(t.unavailable, true)
                    OutlinedButton(onClick = { tick++ }) { Text(L.common.retry) }
                }
            }
        }
        return
    }
    val inventory = remember(target, snapshot, catalog, model) { ToolInventory(target, snapshot, catalog, model) }
    val plan = remember(inventory, ids, migrate, repair) { inventory.plan(ids, migrate, repair) }
    val issue = plan?.let { setupIssue(parts, inventory, it) }
    if (reviewing && plan != null && issue == null) {
        val order = remember(guest, plan, inventory) { guest?.let { GuestToolOrder(it.tools, inventory, plan) } }
        val steps = order?.steps ?: remember(plan) { AndroidDevManager.installationSteps(parts, plan) }
        SetupConfirmation(target, steps, state, onClose, { reviewing = false }, plan, inventory,
            readOnly = readOnly != null, guest = guest, guestOrder = order)
        return
    }
    val picker = remember(inventory, requestedGroups, filter, query, preview, obsolete, unsupported) {
        ToolPicker(inventory, requestedGroups, filter, query, preview, obsolete, unsupported)
    }
    val only = picker.categories.singleOrNull()
    val category = only ?: group
    val overview = category == null && filter == PackageFilter.ALL && query.isBlank()
    val visible = remember(picker, category) { picker.rowsFor(category) }
    val missing = picker.missing
    val canImport = guest == null && readOnly == null && state.bundledVersion != null && (state.packageApi != 2 ||
        AndroidCatalog.compareVersions(state.bundledVersion, state.filesVersion.orEmpty()) > 0)
    val title = if (category != null) groupLabel(category) else t.manageTools
    fun selectCategory(next: ToolGroup?) {
        group = next
        query = ""
        filter = PackageFilter.ALL
        showOptions = false
        details = false
    }
    fun refreshCatalog() {
        refreshing = true
        scope.launch {
            try {
                val fresh = AndroidToolInspector.downloadCatalog(context)
                catalog = fresh
                ids = ids.filterTo(linkedSetOf()) { it in fresh.packages || it in snapshot.availableJdks }
                offline = false
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { offline = true }
            finally { refreshing = false }
        }
    }
    if (importSetup && guest == null) {
        AlertDialog(onDismissRequest = { importSetup = false },
            title = { Text(t.importScripts) },
            text = { Text(t.importDetail + "\n\n" + target.runtime) },
            confirmButton = { Button(enabled = !state.busy && target == AndroidToolInspector.target(), onClick = {
                importSetup = false
                AndroidDevManager.importBundledSetup()
            }) { Text(L.common.ok) } },
            dismissButton = { TextButton(onClick = { importSetup = false }) { Text(L.common.cancel) } })
    }
    ToolDialog(title, onClose) {
        if (guest != null) ToolNote(target.runtime)
        if (state.busy && state.task == "files") LinearProgressIndicator(Modifier.fillMaxWidth())
        if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
        val scroll = remember(category, overview) { androidx.compose.foundation.lazy.LazyListState() }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (category != null && only == null && parts.isEmpty()) {
                        TextButton(onClick = { selectCategory(null) }, modifier = Modifier.weight(1f).searchableSetting(
                            SettingsSection.ANDROID_DEV, L.androiddev.tools.categories)) { Text(t.categories) }
                    } else {
                        Text(if (guest == null) target.runtime.substringBefore(" · ") else t.versions, modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge)
                    }
                    if (category != ToolGroup.JDK && catalog.timestamp > 0L) {
                        IconButton(onClick = ::refreshCatalog, enabled = readOnly == null && !refreshing,
                            modifier = Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.load,
                                keywords = "Android SDK repository catalog sdkmanager")) {
                            Icon(Icons.Default.Refresh, t.load)
                        }
                    }
                    IconButton(onClick = { showOptions = !showOptions }, modifier = Modifier.searchableSetting(
                        SettingsSection.ANDROID_DEV, L.androiddev.tools.filters, hint = L.androiddev.tools.filterHint)) {
                        Icon(Icons.Default.Tune, t.filters, tint = if (showOptions || preview || obsolete || repair ||
                            unsupported || filter != PackageFilter.ALL) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = { details = !details }, modifier = Modifier.searchableSetting(
                        SettingsSection.ANDROID_DEV, L.androiddev.tools.catalogInfo)) { Icon(Icons.Default.MoreVert, t.catalogInfo) }
                }
                if (details) {
                    Text(target.runtime, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    DetailLine(t.setupTarget, target.sdk)
                    if (catalog.timestamp > 0L) ToolNote("${t.cache} · ${DateFormat.getDateTimeInstance().format(Date(catalog.timestamp))}")
                    ToolNote(t.separate)
                    ToolProjectDetails(model, snapshot)
                    OutlinedButton(onClick = { tick++ }, enabled = !refreshing, modifier = Modifier.searchableSetting(
                        SettingsSection.ANDROID_DEV, L.androiddev.tools.reload)) { Text(t.reload) }
                }
                if (state.packageApi != 2) ToolNote(t.oldSetup, true)
                if (canImport) {
                    if (state.packageApi == 2) ToolNote(t.scriptsNew)
                    OutlinedButton(onClick = { importSetup = true }, enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().searchableSetting(SettingsSection.ANDROID_DEV,
                            L.androiddev.tools.importScripts, hint = L.androiddev.tools.importDetail)) {
                        Text("${t.importScripts} · v${state.bundledVersion}")
                    }
                }
                if (state.isError) state.message?.let { ToolNote(it, true) }
                if (inventory.sdkConflict) ToolNote(t.conflict, true)
                if (inventory.explicitNdkPath && category == ToolGroup.NDK) ToolNote(t.ndkPath)
                if (snapshot.legacyOverride && (category != ToolGroup.JDK || ids.any { ToolGroup.parse(it) != ToolGroup.JDK })) {
                    ToolNote(t.legacy)
                    Option(t.migration, migrate, Modifier.searchableSetting(SettingsSection.ANDROID_DEV,
                        L.androiddev.tools.migration, keywords = "NDK Gradle override")) { migrate = it }
                }
                if (offline) ToolNote(t.offline, true)
                if (catalog.timestamp == 0L && category != ToolGroup.JDK) {
                    ToolNote(t.noCatalog)
                    Button(onClick = ::refreshCatalog, enabled = readOnly == null && !refreshing, modifier = Modifier.fillMaxWidth()
                        .searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.load,
                            keywords = "Android SDK repository catalog sdkmanager")) { Text(t.load) }
                }
                if (category == ToolGroup.JDK && snapshot.availableJdks.isEmpty()) ToolNote(t.noApt)
                if (category == ToolGroup.CMAKE) snapshot.meta["systemCmake"]?.let {
                    ToolNote("${t.systemCmake} $it · /usr/bin/cmake")
                    ToolNote(t.systemHint)
                }
                if (showOptions) {
                    ToolChips(PackageFilter.entries, filter, { when (it) {
                        PackageFilter.ALL -> t.all
                        PackageFilter.PROJECT -> t.required
                        PackageFilter.INSTALLED -> L.common.installed
                        PackageFilter.AVAILABLE -> t.offered
                    } }, tag = { when (it) {
                        PackageFilter.ALL -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.all)
                        PackageFilter.PROJECT -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.required)
                        PackageFilter.INSTALLED -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.common.installed)
                        PackageFilter.AVAILABLE -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.offered)
                    } }) { filter = it }
                    Option(t.preview, preview, Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.preview,
                        keywords = "beta rc canary")) { value ->
                        preview = value
                        if (!value) ids = ids.filterTo(linkedSetOf()) { inventory.offers[it]?.preview != true }
                    }
                    Option(t.obsolete, obsolete, Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.obsolete)) { value ->
                        obsolete = value
                        if (!value) ids = ids.filterTo(linkedSetOf()) { inventory.offers[it]?.obsolete != true }
                    }
                    Option(t.repair, repair, Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.repair)) { value ->
                        repair = value
                        if (!value) ids = ids - snapshot.ready
                    }
                    if (repair) ToolNote(t.repairHint)
                    Option(t.showUnsupported, unsupported, Modifier.searchableSetting(SettingsSection.ANDROID_DEV,
                        L.androiddev.tools.showUnsupported)) { unsupported = it }
                    if (unsupported) ToolNote(t.unsupportedHint)
                }
                if (model != null && missing.isNotEmpty()) OutlinedButton(onClick = {
                    ids = ids + missing
                    group = null
                    filter = PackageFilter.PROJECT
                    query = ""
                }, modifier = Modifier.fillMaxWidth().searchableSetting(
                    SettingsSection.ANDROID_DEV, L.androiddev.tools.missing)) { Text("${t.missing} (${missing.size})") }
                if (only == null && (parts.isNotEmpty() || !snapshot.hasJava || !snapshot.hasCommandLine) && !overview) {
                    val related = if (parts.isNotEmpty()) picker.categories else buildList {
                        category?.let { add(it) }
                        if (!snapshot.hasJava) add(ToolGroup.JDK)
                        if (!snapshot.hasCommandLine) add(ToolGroup.COMMAND_LINE)
                    }.distinct()
                    ToolChips(related, category, ::groupLabel, tag = { it?.let(::categoryTag) ?: Modifier }) { selectCategory(it) }
                }
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(L.common.search) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = if (query.isBlank()) null else { { IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, t.clear) } } },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().searchableSetting(SettingsSection.ANDROID_DEV, L.common.search,
                        keywords = "Android package version module"))
                if (overview) ToolNote(t.scopeInfo)
                else if (visible.isEmpty()) ToolNote(t.none)
            }
            if (overview) items(picker.categories, key = { it.key }) { g ->
                CategoryRow(g, picker.rowsFor(g), ids) { selectCategory(g) }
            }
            if (!overview) items(visible, key = { it.id }) { row ->
                val allowed = (preview || row.offer?.preview != true) && (obsolete || row.offer?.obsolete != true)
                PackageItem(row, target.arm64, repair, row.id in ids, allowed) { selected ->
                    ids = if (selected) ids + row.id else ids - row.id
                }
            }
            if (!overview && picker.hiddenCount(category) > 0) item {
                TextButton(onClick = { unsupported = true }, modifier = Modifier.searchableSetting(
                    SettingsSection.ANDROID_DEV, L.androiddev.tools.showUnsupported)) {
                    Text("${t.showUnsupported} (${picker.hiddenCount(category)})")
                }
            }
        }
        HorizontalDivider()
        if (issue != null) ToolNote(issue, true)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { ids = emptySet(); migrate = false }, enabled = ids.isNotEmpty() || migrate,
                modifier = Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.clear)) { Text(t.clear) }
            Button(onClick = { reviewing = true }, modifier = Modifier.weight(1f).searchableSetting(
                SettingsSection.ANDROID_DEV, L.androiddev.tools.plan),
                enabled = plan != null && issue == null && state.packageApi == 2 && !refreshing && !state.busy) {
                Text("${t.plan} (${ids.size})")
            }
        }
    }
}
