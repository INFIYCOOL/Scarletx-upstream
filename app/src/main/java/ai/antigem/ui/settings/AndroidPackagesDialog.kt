package ai.antigem.ui.settings

import ai.antigem.data.androiddev.*
import ai.antigem.data.androiddev.AndroidDevManager.Component
import ai.antigem.data.daemon.IdeDaemonManager
import ai.antigem.data.local.StorageSpace
import ai.antigem.i18n.L
import ai.antigem.ui.settings.search.SettingsSearchNav
import ai.antigem.ui.settings.search.searchableSetting
import androidx.compose.foundation.layout.*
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

private enum class PackageFilter { ALL, PROJECT, INSTALLED, AVAILABLE }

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

@Composable
private fun PackageItem(row: PackageRow, arm64: Boolean, repair: Boolean, selected: Boolean, allowed: Boolean, onSelect: (Boolean) -> Unit) {
    val t = L.androiddev.tools
    val offered = row.offer
    val enabled = allowed && row.selectable(arm64, repair)
    val existing = row.installed
    Row(Modifier.fillMaxWidth().toggleable(selected, enabled = enabled, role = Role.Checkbox, onValueChange = onSelect)
        .padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(selected, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(row.id, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            val facts = buildList {
                if (existing != null) {
                    add(L.common.installed + " " + existing.revision)
                    if (!existing.ready) add(toolState(existing.state))
                }
                if (offered != null) {
                    if (offered.revision.isNotBlank() && offered.revision != existing?.revision) add("r${offered.revision}")
                    if (offered.preview) add(t.preview)
                    if (offered.obsolete) add(t.obsolete)
                    offered.bytes?.let { add(StorageSpace.format(it)) }
                } else if (existing == null) add(t.noOffer)
            }
            if (facts.isNotEmpty()) ToolNote(facts.joinToString(" · "), existing?.ready == false)
            if (row.requested.isNotEmpty()) ToolNote(row.requested.joinToString {
                it.module + if (it.inferred) " (${t.defaults})" else ""
            })
            if (offered != null && !offered.supported(arm64)) ToolNote(t.unverified, true)
            if (existing != null && existing.reported.isNotBlank() && !existing.ready)
                ToolNote("${t.reported} ${existing.reported} · ${existing.binary}", true)
        }
    }
    HorizontalDivider()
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

/** A null package plan is valid only for ordinary steps (e.g. preparing an empty PRoot). */
@Composable
internal fun SetupConfirmation(
    target: ToolTarget,
    steps: List<Component>,
    state: AndroidDevManager.State,
    onClose: () -> Unit,
    onBack: () -> Unit = onClose,
    plan: PackagePlan? = null,
    inventory: ToolInventory? = null
) {
    val t = L.androiddev.tools
    var accepted by remember(plan, target, steps) { mutableStateOf(false) }
    var readLicenses by remember(plan) { mutableStateOf(false) }
    val licenses = plan?.androidPackages.orEmpty().mapNotNull { it.license }.distinct()
    val eligible = AndroidToolInspector.target() == target && !state.busy &&
        (plan == null || (state.packageApi == 2 && inventory != null && inventory.issue(plan) == null))
    ToolDialog(t.plan, onBack) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DetailLine(t.active, target.runtime)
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
                if (plan.androidPackages.isNotEmpty()) host += if (state.chroot) "aapt (Ubuntu)" else "aapt2 (Termux)"
                if (host.isNotEmpty()) DetailLine(t.dependencies, host.joinToString())
                DetailLine(t.download, StorageSpace.format(plan.knownBytes))
                DetailLine(t.free, inventory.environment.freeBytes?.let(StorageSpace::format) ?: t.unknown)
                ToolNote(t.sizeWarning)
            } else ToolNote(t.reviewExtra)
            val extra = steps.filterNot { it.versioned }
            if (extra.isNotEmpty()) DetailLine(t.steps, extra.joinToString("\n") { "${it.label} · ${it.size}" })
            if (!state.filesReady) DetailLine(L.settings.androidDev.setupFiles, state.source)
            if (licenses.isNotEmpty()) {
                OutlinedButton(onClick = { readLicenses = !readLicenses }, modifier = Modifier.searchableSetting(
                    SettingsSection.ANDROID_DEV, L.androiddev.tools.licenseText)) { Text(t.licenseText) }
                if (readLicenses) for (ref in licenses) DetailLine(ref, inventory?.catalog?.licenses?.get(ref).orEmpty())
                Option(t.license, accepted, Modifier.searchableSetting(
                    SettingsSection.ANDROID_DEV, L.androiddev.tools.license)) { accepted = it }
            }
            if (!eligible) ToolNote(t.changed, true)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onBack) { Text(if (plan == null) L.common.cancel else L.common.back) }
            Button(onClick = {
                AndroidDevManager.installReviewed(target, steps, plan, inventory, accepted)
                onClose()
            }, enabled = eligible && (licenses.isEmpty() || accepted), modifier = if (plan != null && plan.packages.isEmpty())
                Modifier.weight(1f).searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.confirmMigration)
            else Modifier.weight(1f).searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.install)) {
                Text(if (plan != null && plan.packages.isEmpty()) t.confirmMigration else t.install)
            }
        }
    }
}

@Composable
internal fun PackageDialog(parts: List<Component>, state: AndroidDevManager.State, projectFolder: String? = null, onClose: () -> Unit) {
    val t = L.androiddev.tools
    val context = LocalContext.current
    val project by IdeDaemonManager.activeProject.collectAsState()
    val folder = projectFolder ?: project?.path
    val target = AndroidToolInspector.target()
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
    var group by remember { mutableStateOf<ToolGroup?>(when (parts.lastOrNull()) {
        Component.NDK -> ToolGroup.NDK
        Component.JAVA -> ToolGroup.JDK
        else -> packageSearchGroup(search)
    }) }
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
            catalog = AndroidToolInspector.cachedCatalog(context)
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
    if (prepare) {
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
        val steps = remember(plan) { AndroidDevManager.installationSteps(parts, plan) }
        SetupConfirmation(target, steps, state, onClose, { reviewing = false }, plan, inventory)
        return
    }
    val visible = remember(inventory, filter, group, query, preview, obsolete) {
        inventory.rows.filter { row ->
            val g = if (row.group == ToolGroup.PLATFORM_TOOLS) ToolGroup.COMMAND_LINE else row.group
            (group == null || group == g) &&
                (row.id.contains(query.trim(), true) || row.requested.any { it.module.contains(query.trim(), true) }) &&
                (row.installed != null || row.requested.isNotEmpty() ||
                    ((preview || row.offer?.preview != true) && (obsolete || row.offer?.obsolete != true))) &&
                when (filter) {
                    PackageFilter.ALL -> true
                    PackageFilter.PROJECT -> row.requested.isNotEmpty()
                    PackageFilter.INSTALLED -> row.installed != null
                    PackageFilter.AVAILABLE -> row.offer != null
                }
        }
    }
    ToolDialog(t.versions, onClose) {
        Text(target.runtime, style = MaterialTheme.typography.labelLarge)
        if (state.packageApi != 2) ToolNote(t.oldSetup, true)
        val missing = remember(inventory, preview, obsolete) { inventory.missingProjectSelection(preview, obsolete) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                ToolNote(target.sdk)
                if (inventory.sdkConflict) ToolNote(t.conflict, true)
                if (inventory.explicitNdkPath) ToolNote(t.ndkPath, true)
                if (snapshot.legacyOverride) {
                    ToolNote(t.legacy, true)
                    Option(t.migration, migrate, Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.migration,
                        keywords = "NDK Gradle override")) { migrate = it }
                }
                if (snapshot.availableJdks.isEmpty()) ToolNote(t.noApt)
                if (!snapshot.hasCommandLine) ToolNote(t.bootstrap)
                if (!snapshot.hasJava) ToolNote(t.javaNeeded)
                if (model == null) ToolNote(t.noProject)
                else {
                    TextButton(onClick = { details = !details }) { Text(t.gradle + " · " + (model?.root?.substringAfterLast('/') ?: "")) }
                    if (details) ToolProjectDetails(model, snapshot)
                }
                if (catalog.timestamp == 0L) ToolNote(t.noCatalog)
                else ToolNote("${t.cache} · ${DateFormat.getDateTimeInstance().format(Date(catalog.timestamp))}")
                if (offline) ToolNote(t.offline, true)
                if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(modifier = Modifier.weight(1f).searchableSetting(SettingsSection.ANDROID_DEV,
                        L.androiddev.tools.load, keywords = "Android SDK repository catalog sdkmanager"), enabled = !refreshing,
                        onClick = {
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
                        }) { Text(t.load) }
                    TextButton(onClick = { tick++ }, enabled = !refreshing, modifier = Modifier.searchableSetting(
                        SettingsSection.ANDROID_DEV, L.androiddev.tools.reload)) { Text(t.reload) }
                }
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
                if (model != null) OutlinedButton(onClick = {
                    ids = ids + missing
                    group = null
                    filter = PackageFilter.PROJECT
                    query = ""
                }, enabled = missing.isNotEmpty(), modifier = Modifier.fillMaxWidth().searchableSetting(
                    SettingsSection.ANDROID_DEV, L.androiddev.tools.missing)) { Text("${t.missing} (${missing.size})") }
                ToolNote(t.separate)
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
                ToolChips(listOf(null) + ToolGroup.entries.filterNot { it == ToolGroup.PLATFORM_TOOLS }, group,
                    ::groupLabel, tag = { when (it) {
                        ToolGroup.PLATFORM -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.platform)
                        ToolGroup.BUILD_TOOLS -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.buildTools)
                        ToolGroup.NDK -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.ndk)
                        ToolGroup.CMAKE -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.cmake)
                        ToolGroup.JDK -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.jdk)
                        ToolGroup.COMMAND_LINE, ToolGroup.PLATFORM_TOOLS ->
                            Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.utility)
                        null -> Modifier
                    } }) { group = it }
                OutlinedTextField(query, { query = it }, singleLine = true, label = { Text(L.common.search) },
                    modifier = Modifier.fillMaxWidth().searchableSetting(SettingsSection.ANDROID_DEV, L.common.search,
                        keywords = "Android package version module"))
                if (visible.isEmpty()) ToolNote(t.none)
            }
            items(visible, key = { it.id }) { row ->
                val allowed = (preview || row.offer?.preview != true) && (obsolete || row.offer?.obsolete != true)
                PackageItem(row, target.arm64, repair, row.id in ids, allowed) { selected ->
                    ids = if (selected) ids + row.id else ids - row.id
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
