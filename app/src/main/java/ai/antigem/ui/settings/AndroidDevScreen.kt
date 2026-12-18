package ai.antigem.ui.settings

import ai.antigem.data.clipboard.SafeClipboard
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.adb.AdbConnectManager
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.droidspaces.GuestIde
import ai.antigem.data.local.droidspaces.GuestTools
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.data.local.chroot.ChrootInstall
import ai.antigem.data.local.chroot.ChrootSetup
import ai.antigem.data.androiddev.AndroidDevManager
import ai.antigem.data.androiddev.AndroidToolInspector
import ai.antigem.ui.settings.search.SettingsSearchNav
import ai.antigem.data.androiddev.AndroidDevManager.Component
import ai.antigem.data.androiddev.AndroidDevManager.Framework
import ai.antigem.theme.QuotaGreen
import ai.antigem.ui.components.bouncyVerticalScroll
import ai.antigem.ui.components.mergedIntoRow
import kotlinx.coroutines.delay
import ai.antigem.i18n.L
import ai.antigem.ui.settings.search.SearchableSetting
import ai.antigem.ui.settings.search.searchableSetting

/**
 * Settings → Android Development: installs what is needed to build Android apps on the phone (Kotlin / Java /
 * Compose, Flutter, React Native) in the proot-distro Ubuntu container, part by part or per framework, builds a
 * hello world to check it, and installs the skill that teaches agents to use it. Agent-neutral: every agent uses
 * the same `adev` command in the terminal.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AndroidDevScreen(
    cardBg: Color,
    cardBorder: BorderStroke,
    onOpenAdbConnect: () -> Unit,
    onOpenPlugins: () -> Unit,
    manageOnly: ChrootInstall? = null
) {
    val context = LocalContext.current
    val current = ChrootSetup.install()
    val session by GuestIde.active.collectAsState()
    val workspace = session?.takeIf { manageOnly == null && !AuthPreferences.currentRemoteMode }
    var phone by remember(workspace, current) { mutableStateOf(false) }
    if (workspace != null && !phone) {
        val t = L.droidspaces
        val guest = workspace.target
        var show by remember(workspace) { mutableStateOf(false) }
        var inspect by remember(workspace) { mutableStateOf(false) }
        val supported = guest.container.managed?.id == "ubuntu"
        if (show && supported) GuestToolsDialog(GuestTools(guest, workspace.share)) { show = false }
        if (inspect) BuildEnvironmentDialog(guest) { inspect = false }
        Column(Modifier.fillMaxSize().bouncyVerticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DetailLine(L.androiddev.tools.active, "${workspace.label} · PID ${guest.container.pid}")
            if (supported) Button(onClick = { show = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(t.androidTools)
            } else ToolNote(t.guestAndroid)
            OutlinedButton(onClick = { inspect = true }, modifier = Modifier.fillMaxWidth()) {
                Text(L.androiddev.tools.environment)
            }
            HorizontalDivider()
            ToolNote(t.toolSwitch)
            OutlinedButton(onClick = { phone = true }, modifier = Modifier.fillMaxWidth()) {
                Text("${t.toolLocal} · ${current?.name ?: L.common.termux}")
            }
        }
        return
    }
    if (manageOnly != null && manageOnly != current) {
        ToolNote(L.droidspaces.activeOnly, true)
        return
    }
    val managed = current != null && manageOnly == null
    var packages by remember(current) { mutableStateOf(false) }
    if (packages && current != null) LinuxPackagesDialog(LinuxRuntime.Ubuntu(current), startAndroid = true) {
        packages = false
    }
    LaunchedEffect(Unit) {
        AndroidDevManager.init(context)
        if (manageOnly == null) {
            AdbConnectManager.init(context)
            AdbConnectManager.refresh(quiet = true)
        }
        AndroidDevManager.refresh()
        AndroidDevManager.checkForUpdate()
        // The terminal (or an agent) changes things while the user is away; keep the page live
        while (true) {
            delay(2000)
            if (!AndroidDevManager.state.value.busy) AndroidDevManager.refresh()
        }
    }
    val state by AndroidDevManager.state.collectAsState()
    val adb by AdbConnectManager.state.collectAsState()
    val busy = state.busy

    // Installs and first builds take minutes: keep the screen on while one runs (the manager also holds a wake lock)
    val view = LocalView.current
    DisposableEffect(busy) {
        view.keepScreenOn = busy
        onDispose { view.keepScreenOn = false }
    }

    var confirm by remember { mutableStateOf<String?>(null) }
    val target = AndroidToolInspector.target()
    var environment by remember { mutableStateOf(false) }
    var requested by remember(target) { mutableStateOf<List<Component>?>(null) }
    var test by remember(target) { mutableStateOf<Framework?>(null) }
    var importSetup by remember(target) { mutableStateOf(false) }
    val search = SettingsSearchNav.target
    LaunchedEffect(search?.token, state.ready) {
        if (manageOnly != null || !state.ready || search?.section != SettingsSection.ANDROID_DEV) return@LaunchedEffect
        val t = L.androiddev.tools
        val title = search.title
        // Navigation can choose a view or filter. Never change runtime, package selection or consent.
        if (environmentTab(title) != null || title in listOf(
                t.envSearch, t.shell, t.bridge, t.container, t.adev, L.common.termux, L.common.refresh
            )) {
            environment = true
        } else if (target != null && (packageSearchGroup(title) != null || title in listOf(
                t.load, t.reload, t.preview, t.obsolete, t.repair, t.migration, t.missing, L.common.search,
                t.clear, t.plan, t.prepare, t.install, t.confirmMigration, t.licenseText, t.license,
                t.all, t.required, t.offered, L.common.installed, t.filters, t.catalogInfo, t.showUnsupported, t.categories
            ))) requested = emptyList()
    }
    if (environment) BuildEnvironmentDialog(forceLocal = manageOnly != null || phone) { environment = false }
    requested?.let { parts ->
        if (parts.isEmpty() || parts.any { it.versioned }) {
            PackageDialog(parts, state) { requested = null }
        } else if (target != null) {
            SetupConfirmation(target, parts, state, onClose = { requested = null })
        }
    }
    if (importSetup) AlertDialog(
        onDismissRequest = { importSetup = false },
        title = { Text(L.androiddev.tools.importScripts) },
        text = { Text(L.androiddev.tools.importDetail + "\n\n" + target?.runtime.orEmpty()) },
        confirmButton = { Button(enabled = !busy && target != null, onClick = {
            importSetup = false
            AndroidDevManager.importBundledSetup()
        }) { Text(L.common.ok) } },
        dismissButton = { TextButton(onClick = { importSetup = false }) { Text(L.common.cancel) } }
    )
    test?.let { framework ->
        AlertDialog(onDismissRequest = { test = null }, title = { Text(L.androiddev.tools.confirmBuild) },
            text = { Text(buildString {
                appendLine(framework.label)
                appendLine(target?.runtime.orEmpty())
                appendLine(L.androiddev.tools.buildHint)
                if (framework == Framework.KOTLIN) appendLine(L.androiddev.tools.sample)
                if (state.packageApi != 2) appendLine(L.androiddev.tools.oldSetup)
            }) },
            confirmButton = { Button(enabled = !busy && state.packageApi == 2 && target != null, onClick = {
                test = null
                if (target != null) AndroidDevManager.testBuild(framework, target)
            }) { Text(L.settings.androidDev.build) } },
            dismissButton = { TextButton(onClick = { test = null }) { Text(L.common.cancel) } })
    }

    Column(
        Modifier.fillMaxSize().bouncyVerticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (workspace != null) {
            Text("${L.droidspaces.toolLocal} · ${current?.name ?: L.common.termux}", style = MaterialTheme.typography.titleSmall)
            OutlinedButton(onClick = { phone = false }, modifier = Modifier.fillMaxWidth()) { Text(workspace.label) }
        }
        if (isInstallTask(state.task)) {
            InstallationProgress(state, cardBg, cardBorder)
            return@Column
        }
        if (manageOnly == null) IntroCard(state, cardBg, cardBorder)

        state.message?.let { msg ->
            Surface(shape = RoundedCornerShape(12.dp), color = (if (state.isError) MaterialTheme.colorScheme.error else QuotaGreen).copy(alpha = 0.1f)) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(msg, fontSize = 12.5.sp, color = if (state.isError) MaterialTheme.colorScheme.error else QuotaGreen, modifier = Modifier.weight(1f))
                    IconButton(onClick = AndroidDevManager::clearMessage) { Icon(Icons.Default.Close, L.common.dismiss, Modifier.size(18.dp)) }
                }
            }
        }

        if (!state.ready) {
            Hint(L.common.checking)
            return@Column
        }
        SearchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.environment, hint = L.androiddev.tools.environmentHint,
            keywords = "PATH JAVA_HOME ANDROID_HOME ANDROID_SDK_ROOT Gradle variables shell bridge") {
            OutlinedButton(onClick = { environment = true }, modifier = Modifier.fillMaxWidth()) {
                Text(L.androiddev.tools.environment)
            }
        }
        if (target == null) {
            Hint(L.androiddev.tools.noRemote)
            return@Column
        }
        if (!state.bootstrapInstalled) {
            DevInfoCard(L.settings.androidDev.installTheTerminalFirst, cardBg, cardBorder) {
                Hint(L.settings.androidDev.theToolsInstallIntoAntigemsTerminal)
            }
            return@Column
        }

        if (managed) {
            SearchableSetting(SettingsSection.ANDROID_DEV, L.droidspaces.packages,
                keywords = "Check tools SDK NDK setup doctor Flutter versions install") {
                OutlinedButton(onClick = { packages = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                    Text(L.droidspaces.managePackages)
                }
                Hint(L.droidspaces.manageHint)
            }
        } else {
            SearchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.versions, hint = L.androiddev.tools.versionsHint,
                keywords = "SDK NDK CMake JDK packages build tools version install") {
                Column {
                    Button(enabled = !busy, onClick = { requested = emptyList() }, modifier = Modifier.fillMaxWidth()) {
                        Text(L.androiddev.tools.versions)
                    }
                    Hint(L.androiddev.tools.versionsHint)
                }
            }

            // Step 1: import the debug snapshot or download from the configured repository.
            SearchableSetting(SettingsSection.ANDROID_DEV, L.settings.androidDev.setupFiles, hint = L.settings.androidDev.theSetupScriptAndroidSetupSh, keywords = "download scripts update source") {
                StepCard(
                    1, L.settings.androidDev.setupFiles,
                    when {
                        state.filesUpdate != null -> L.common.update
                        state.filesVersion != null -> "v${state.filesVersion}"
                        else -> null
                    },
                    cardBg, cardBorder,
                    badgeColor = if (state.filesUpdate != null) Amber else QuotaGreen
                ) {
                    Hint(L.settings.androidDev.theSetupScriptAndroidSetupSh)
                    DevSourceRow(state.source, enabled = !busy)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when {
                            state.filesVersion == null -> Button(enabled = !busy, onClick = AndroidDevManager::downloadSetupFiles) {
                                Icon(Icons.Outlined.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(L.settings.androidDev.getSetupFiles)
                            }
                            state.filesUpdate != null -> Button(enabled = !busy, onClick = AndroidDevManager::downloadSetupFiles) {
                                Icon(Icons.Outlined.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(L.settings.androidDev.updateToVFilesupdate(state.filesUpdate))
                            }
                            else -> OutlinedButton(enabled = !busy, onClick = AndroidDevManager::downloadSetupFiles) { Text(L.settings.androidDev.downloadAgain) }
                        }
                        if (state.filesVersion != null && state.filesUpdate == null) {
                            TextButton(enabled = !busy, onClick = AndroidDevManager::checkForUpdate) { Text(L.common.checkForUpdate) }
                        }
                    }
                    state.bundledVersion?.let { version ->
                        OutlinedButton(onClick = { importSetup = true }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth().searchableSetting(SettingsSection.ANDROID_DEV,
                                L.androiddev.tools.importScripts, hint = L.androiddev.tools.importDetail, keywords = "debug plugin")) {
                            Text("${L.androiddev.tools.importScripts} · v$version")
                        }
                    }
                    if (state.packageApi != 2) Hint(L.androiddev.tools.oldSetup)
                    TaskOutput(state, "files")
                }
            }

            // Step 2: what to build → the parts it needs
            SearchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.setupGuide, hint = L.androiddev.tools.setupGuideHint,
                keywords = "install sdk kotlin flutter react native compose") {
                InstallStep(state, cardBg, cardBorder) { requested = it }
            }

            // Check
            SearchableSetting(SettingsSection.ANDROID_DEV, L.settings.androidDev.checkTheTools, hint = L.settings.androidDev.printsTheVersionOfEveryTool, keywords = "doctor health versions") {
                DevInfoCard(L.settings.androidDev.checkTheTools, cardBg, cardBorder) {
                    Hint(L.settings.androidDev.printsTheVersionOfEveryTool)
                    OutlinedButton(enabled = !busy && Component.CONTAINER in state.installed && state.filesReady, onClick = AndroidDevManager::runDoctor) {
                        Icon(Icons.Outlined.HealthAndSafety, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(L.common.check)
                    }
                    TaskOutput(state, "doctor")
                }
            }
        }
        if (manageOnly != null) return@Column

        // Step 3: a hello world per framework proves the setup works
        SearchableSetting(SettingsSection.ANDROID_DEV, L.settings.androidDev.buildATestApp, keywords = "hello world test apk") {
            StepCard(3, L.settings.androidDev.buildATestApp, if (state.testApks.isNotEmpty()) "${state.testApks.size} built" else null, cardBg, cardBorder) {
                Hint(L.settings.androidDev.createsAHelloWorldAppIn(AndroidDevManager.PROJECTS_DIR))
                Framework.entries.forEach { f -> TestBuildRow(f, state, busy) { test = f } }
                if (state.task?.startsWith("test-") == true || state.logTask?.startsWith("test-") == true) {
                    TaskOutput(state, state.task ?: state.logTask!!)
                }
            }
        }

        // Step 4: agents use it from the terminal, the same way whatever the agent
        SearchableSetting(SettingsSection.ANDROID_DEV, L.settings.androidDev.useIt, keywords = "agents terminal guide") {
            StepCard(4, L.settings.androidDev.useIt, null, cardBg, cardBorder) {
                UseGuide(state)
            }
        }

        SearchableSetting(SettingsSection.ANDROID_DEV, L.settings.androidDev.androidDevelopmentSkillForAgents, hint = L.settings.androidDev.aSkillsOnlyPluginFromThe, keywords = "plugin skill install") {
            SkillCard(state, busy, cardBg, cardBorder, onOpenPlugins)
        }

        SearchableSetting(SettingsSection.ANDROID_DEV, L.settings.androidDev.installOnThisPhone, hint = L.settings.androidDev.theInstallButtonsAboveOpenAndroids, keywords = "adb apk device") {
            DevInfoCard(L.settings.androidDev.installOnThisPhone, cardBg, cardBorder, pill = if (adb.connectedDevice != null) "adb connected" to QuotaGreen else L.common.optional to MaterialTheme.colorScheme.primary) {
                Hint(L.settings.androidDev.theInstallButtonsAboveOpenAndroids)
                val device = adb.connectedDevice
                if (device != null) Mono("adb connected: ${device.serial}") else OutlinedButton(onClick = onOpenAdbConnect) { Text(L.common.setUpAdbConnect) }
            }
        }

        SearchableSetting(SettingsSection.ANDROID_DEV, L.settings.androidDev.setUpInTheTerminal, hint = L.settings.androidDev.preferTheTerminalTheseAreThe, keywords = "manual commands shell") {
            TerminalCard(state, cardBg, cardBorder)
        }

        RemoveCard(state, busy, cardBg, cardBorder) { confirm = it }
    }

    confirm?.let { what ->
        val (title, text, action) = when (what) {
            "uninstall-flutter" -> Triple(L.settings.androidDev.removeFlutter, L.settings.androidDev.deletesFlutterAndItsPackageCache, { AndroidDevManager.uninstallFlutter() })
            "clean-cache" -> Triple(L.settings.androidDev.deleteGradlesCaches, L.settings.androidDev.freesTheSpaceGradlesDownloadsUse, { AndroidDevManager.cleanCache() })
            else -> Triple(
                L.settings.androidDev.removeTheAndroidTools,
                if (state.chroot) L.settings.androidDev.deletesTheAndroidSdkFlutterGradles
                else L.settings.androidDev.deletesTheAndroidSdkFlutterGradles2,
                { AndroidDevManager.uninstall() }
            )
        }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(title) },
            text = { Text(text) },
            confirmButton = {
                TextButton(onClick = { action(); confirm = null }) { Text(L.common.delete, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(L.common.cancel) } }
        )
    }
}

@Composable
private fun IntroCard(state: AndroidDevManager.State, cardBg: Color, cardBorder: BorderStroke) {
    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = cardBg), border = cardBorder) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Android, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(L.settings.androidDev.buildAndroidAppsOnThisPhone, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                when {
                    state.anyReady -> Pill(L.common.ready, QuotaGreen)
                    state.installed.isNotEmpty() -> Pill(L.common.partlySetUp, Amber)
                    else -> Pill(L.settings.androidDev.notSetUp, MaterialTheme.colorScheme.primary)
                }
            }
            Hint(if (state.chroot) L.settings.androidDev.letAgentsAndYouCreateBuild else L.settings.androidDev.letAgentsAndYouCreateBuild2)
            Hint(L.settings.androidDev.installOnlyWhatYouNeedKotlin)
        }
    }
}

@Composable
private fun DevSourceRow(source: String, enabled: Boolean) {
    var editing by remember { mutableStateOf(false) }
    var text by remember(source) { mutableStateOf(source) }
    var error by remember { mutableStateOf<String?>(null) }
    if (!editing) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(L.settings.androidDev.fromSource(source), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.weight(1f))
            TextButton(enabled = enabled, onClick = { editing = true }) { Text(L.common.change, fontSize = 12.sp) }
        }
        return
    }
    OutlinedTextField(
        value = text, onValueChange = { text = it; error = null }, singleLine = true,
        label = { Text("owner/repo@branch") }, isError = error != null,
        supportingText = { Text(error ?: L.settings.androidDev.aForkOfTheAntigemPlugins) },
        modifier = Modifier.fillMaxWidth()
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            runCatching { AndroidDevManager.setSource(text) }
                .onSuccess { editing = false; AndroidDevManager.checkForUpdate() }
                .onFailure { error = it.message }
        }) { Text(L.common.save) }
        TextButton(onClick = { text = AndroidDevManager.DEFAULT_SOURCE }) { Text(L.common.default) }
        TextButton(onClick = { editing = false; text = source }) { Text(L.common.cancel) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstallStep(state: AndroidDevManager.State, cardBg: Color, cardBorder: BorderStroke, onPlan: (List<Component>) -> Unit) {
    val busy = state.busy
    // What the user wants to build; starts with Kotlin / Java (everything needs it)
    val frameworks = remember { mutableStateListOf(Framework.KOTLIN) }
    val extras = remember { mutableStateListOf<Component>() }
    val wanted = (frameworks.flatMap { AndroidDevManager.componentsFor(it) } + extras).distinct()
    val plan = AndroidDevManager.plan(wanted)
    val readyCount = Framework.entries.count { state.ready(it) }

    StepCard(
        2, L.androiddev.tools.setupGuide,
        if (readyCount > 0) L.settings.androidDev.readycountOfEntriescountReady(readyCount, Framework.entries.size) else null,
        cardBg, cardBorder,
        badgeColor = if (readyCount > 0) QuotaGreen else Amber
    ) {
        Hint(L.androiddev.tools.setupGuideHint)
        val facts = listOfNotNull(
            state.containerName?.let { if (state.chroot) L.settings.androidDev.ubuntuChrootValue(it) else L.settings.androidDev.containerValue(it) },
            state.platforms.takeIf { it.isNotEmpty() }?.let { L.settings.androidDev.sdkPlatformsJointostring(it.joinToString()) },
            state.flutterVersion?.let { L.settings.androidDev.flutterValue(it) },
            state.nodeVersion?.let { "Node.js $it" }
        )
        if (facts.isNotEmpty()) Mono(facts.joinToString("\n"))

        Text(L.settings.androidDev.whatWillYouBuild, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Framework.entries.forEach { f ->
            FrameworkRow(f, state, f in frameworks, busy) { on ->
                if (on) frameworks.add(f) else frameworks.remove(f)
            }
        }
        Text(L.settings.androidDev.extras, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
        listOf(Component.ADB, Component.NDK).forEach { c ->
            PartRow(c, state, checked = c in extras, busy = busy, onPlan = onPlan) { on -> if (on) extras.add(c) else extras.remove(c) }
        }

        if (isInstallTask(state.logTask)) BatchProgress(state)
        if (!busy) {
            if (plan.isNotEmpty()) Hint(L.settings.androidDev.installsParts(plan.size, plan.joinToString(", ") { it.label }))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(enabled = plan.isNotEmpty(), onClick = { onPlan(plan) }) {
                    Icon(Icons.Outlined.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(if (plan.isEmpty()) L.settings.androidDev.nothingToInstall else "${L.androiddev.tools.reviewBatch} (${plan.size})")
                }
            }
            if (!state.filesReady) Hint(L.settings.androidDev.theSetupFilesAreDownloadedFirst)
        }

        var showParts by remember { mutableStateOf(false) }
        TextButton(onClick = { showParts = !showParts }, contentPadding = PaddingValues(0.dp)) {
            Text(if (showParts) L.settings.androidDev.hideTheParts else L.settings.androidDev.allPartsInstallRepairOrUpdate, fontSize = 12.5.sp)
        }
        if (showParts) {
            Component.entries.forEach { c -> PartRow(c, state, checked = false, busy = busy, onPlan = onPlan, onCheck = null) }
        }
    }
}

@Composable
private fun FrameworkRow(f: Framework, state: AndroidDevManager.State, checked: Boolean, busy: Boolean, onCheck: (Boolean) -> Unit) {
    val ready = state.ready(f)
    val missing = AndroidDevManager.componentsFor(f).filter { it !in state.installed }
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.03f)) {
        Row(Modifier.fillMaxWidth().clickable(enabled = !busy && !ready) { onCheck(!checked) }.semantics { if (!ready) { role = Role.Checkbox; toggleableState = ToggleableState(checked) } }.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
            if (ready) Icon(Icons.Outlined.CheckCircle, L.common.ready, tint = QuotaGreen, modifier = Modifier.padding(12.dp).size(22.dp))
            else Checkbox(checked = checked, enabled = !busy, onCheckedChange = onCheck, modifier = Modifier.mergedIntoRow())
            Column(Modifier.weight(1f).padding(top = 10.dp, end = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(f.label, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                Text(
                    if (ready) L.common.ready else "${f.size} · needs ${missing.joinToString(", ") { it.label }}",
                    fontSize = 11.5.sp, color = if (ready) QuotaGreen else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                )
                Text(f.description, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            }
        }
    }
}

/** One part: a checkbox when [onCheck] is set (extras), else install / reinstall only. */
@Composable
private fun PartRow(c: Component, state: AndroidDevManager.State, checked: Boolean, busy: Boolean, onPlan: (List<Component>) -> Unit, onCheck: ((Boolean) -> Unit)?) {
    val installed = c in state.installed
    val running = state.installing == c
    var expanded by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (running) 0.08f else 0.03f)) {
        Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 6.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    installed -> Icon(Icons.Outlined.CheckCircle, L.common.installed, tint = QuotaGreen, modifier = Modifier.padding(12.dp).size(22.dp))
                    onCheck != null -> Checkbox(checked = checked, enabled = !busy, onCheckedChange = onCheck)
                    else -> Icon(Icons.Outlined.RadioButtonUnchecked, L.common.notInstalled, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f), modifier = Modifier.padding(12.dp).size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(c.label, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    Text(
                        if (state.chroot && c == Component.CONTAINER) L.settings.androidDev.thisPhonesRuntime else c.size + when {
                            running -> " · installing…"
                            installed -> " · installed"
                            else -> ""
                        },
                        fontSize = 11.5.sp,
                        color = if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    )
                }
                if (running) {
                    CircularProgressIndicator(Modifier.padding(end = 12.dp).size(18.dp), strokeWidth = 2.dp)
                } else if (!(state.chroot && c == Component.CONTAINER)) {
                    // the Ubuntu chroot is the phone's runtime: nothing to install or reinstall here
                    TextButton(enabled = !busy, onClick = { onPlan(AndroidDevManager.plan(listOf(c), reinstall = true)) }) {
                        Text(if (c.versioned) L.androiddev.tools.versions else if (installed) (if (c == Component.FLUTTER) L.common.update else L.common.reinstall) else L.common.install, fontSize = 12.5.sp)
                    }
                }
            }
            if (expanded || running) {
                Text(c.description, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f), modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
                val missing = c.needs.filter { it !in state.installed }
                if (missing.isNotEmpty() && !installed) {
                    Text(L.settings.androidDev.alsoInstallsValue(missing.joinToString(", ") { it.label }), fontSize = 11.5.sp, color = Amber, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun TestBuildRow(f: Framework, state: AndroidDevManager.State, busy: Boolean, onTest: () -> Unit) {
    val running = state.task == "test-${f.key}"
    val apk = state.testApks[f.key]
    val ready = state.ready(f)
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (running) 0.08f else 0.03f)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(f.label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(
                    when {
                        running -> L.settings.androidDev.building
                        apk != null -> "~/${AndroidDevManager.PROJECTS_DIR}/hello-${f.key} · APK built"
                        !ready -> L.settings.androidDev.installItFirst
                        else -> "~/${AndroidDevManager.PROJECTS_DIR}/hello-${f.key}"
                    },
                    fontSize = 11.5.sp, color = if (apk != null && !running) QuotaGreen else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                )
            }
            if (running) {
                CircularProgressIndicator(Modifier.padding(end = 12.dp).size(18.dp), strokeWidth = 2.dp)
            } else {
                if (apk != null) TextButton(onClick = { AndroidDevManager.installApk(apk) }) { Text(L.common.install, fontSize = 12.5.sp) }
                TextButton(enabled = !busy && ready, onClick = onTest) { Text(if (apk != null) L.settings.androidDev.rebuild else L.settings.androidDev.build, fontSize = 12.5.sp) }
            }
        }
    }
}

private fun isInstallTask(key: String?): Boolean = key == "batch" || Component.entries.any { it.step == key }

@Composable
internal fun InstallationProgress(
    state: AndroidDevManager.State, cardBg: Color, cardBorder: BorderStroke,
    onStop: () -> Unit = AndroidDevManager::stop
) {
    val t = L.androiddev.tools
    val current = state.batchIndex
    val count = state.batch.size
    StepCard(2, t.activeTask, if (count > 0) "${current + 1} / $count" else null, cardBg, cardBorder) {
        state.batch.forEachIndexed { index, component ->
            val selected = if (component.versioned) state.reviewedPackages +
                listOfNotNull(t.migration.takeIf { state.migrating }) else listOf(component.label)
            selected.forEach { label ->
                val marker = when {
                    index < current -> "✓"
                    index == current -> "›"
                    else -> "·"
                }
                Text("$marker  $label", fontWeight = if (index == current) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (index == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        BatchProgress(state)
        Hint(L.settings.androidDev.keepAntigemOpenTheScreenStays)
        OutlinedButton(onClick = onStop, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.common.stop, keywords = "android installation")) {
            Icon(Icons.Outlined.StopCircle, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(L.common.stop)
        }
    }
}

@Composable
private fun BatchProgress(state: AndroidDevManager.State) {
    if (isInstallTask(state.task)) {
        val n = state.batch.size
        if (n > 1) {
            LinearProgressIndicator(
                progress = { (state.batchIndex.toFloat() / n).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().clip(CircleShape)
            )
        } else LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
        Hint(state.progress ?: state.log.lastOrNull { !it.startsWith("$") } ?: L.common.starting)
    }
    if (isInstallTask(state.logTask) && state.log.isNotEmpty()) LogBox(state.log)
}

/** Progress and the log of [task], shown while it runs and after it finishes. */
@Composable
private fun TaskOutput(state: AndroidDevManager.State, task: String) {
    if (state.task == task) {
        LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
        Hint(state.progress ?: state.log.lastOrNull { !it.startsWith("$") } ?: L.common.starting)
        OutlinedButton(onClick = AndroidDevManager::stop) { Text(L.common.stop) }
    }
    if (state.logTask == task && state.log.isNotEmpty()) LogBox(state.log)
}

/** How agents (any agent) and the user build: the adev commands in the terminal. */
@Composable
private fun UseGuide(state: AndroidDevManager.State) {
    Hint(L.settings.androidDev.anyAgentThatCanRunTerminal)
    if (Component.LAUNCHER !in state.installed) Hint(L.settings.androidDev.installKotlinJavaAboveFirst)
    DevCopyLine(L.settings.androidDev.adevNewComposeProjectsDirMy(AndroidDevManager.PROJECTS_DIR), mono = true)
    DevCopyLine("cd ~/${AndroidDevManager.PROJECTS_DIR}/my-app && adev ./gradlew assembleDebug", mono = true)
    Hint(L.settings.androidDev.adevRunsACommandWithJava)
    Text(L.settings.androidDev.tryInChat, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    listOf(
        L.settings.androidDev.createAJetpackComposeAppCalled,
        L.settings.androidDev.makeAFlutterCounterAppIn,
        L.settings.androidDev.createAReactNativeAppIn
    ).forEach { DevCopyLine(it) }
}

@Composable
private fun SkillCard(state: AndroidDevManager.State, busy: Boolean, cardBg: Color, cardBorder: BorderStroke, onOpenPlugins: () -> Unit) {
    DevInfoCard(
        L.settings.androidDev.androidDevelopmentSkillForAgents, cardBg, cardBorder,
        pill = if (state.pluginInstalled) "v${state.pluginVersion ?: "?"}" to QuotaGreen else L.common.recommended to MaterialTheme.colorScheme.primary
    ) {
        Hint(L.settings.androidDev.aSkillsOnlyPluginFromThe)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = AndroidDevManager::installSkillPlugin) {
                Icon(Icons.Outlined.Extension, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(if (state.pluginInstalled) L.settings.androidDev.updateSkill else L.settings.androidDev.installSkill)
            }
            TextButton(onClick = onOpenPlugins) { Text(L.common.plugins) }
        }
        TaskOutput(state, "plugin")
        if (state.pluginInstalled) {
            Hint(L.settings.androidDev.toGiveAnAgentTheSkill)
        }
    }
}

@Composable
private fun TerminalCard(state: AndroidDevManager.State, cardBg: Color, cardBorder: BorderStroke) {
    var open by remember { mutableStateOf(false) }
    val repo = runCatching { ai.antigem.ui.browser.PluginRepositories.parse(state.source) }.getOrNull()
    val raw = "https://raw.githubusercontent.com/${repo?.slug ?: "antigem/antigem_plugins"}/${repo?.ref?.ifBlank { "main" } ?: "main"}/android-dev/skills/android-dev/scripts"
    val s = "\$PREFIX/share/antigem-android/android-setup.sh"
    // In the Ubuntu chroot the script runs inside it, as root (AntiGem copies the files to /opt/antigem/share/antigem-android)
    val c = "sudo env ANTIGEM_RUNTIME=chroot ANTIGEM_USER=\"\$(id -un)\" bash /opt/antigem/share/antigem-android/android-setup.sh"
    val steps = if (state.chroot) listOf(
        L.settings.androidDev.n1TheSetupFilesAreIn to "$c help",
        L.settings.androidDev.n2KotlinJavaComposeBaseJava to "$c base\n$c help",
        L.settings.androidDev.n3FlutterWithReleaseBuildsAnd to "$c flutter flutter-release node",
        L.settings.androidDev.n4CheckItAndBuildA to "$c doctor && $c test compose --confirm-build"
    ) else listOf(
        L.settings.androidDev.n1DownloadTheSetupFiles to
            "mkdir -p \$PREFIX/share/antigem-android && cd \$PREFIX/share/antigem-android && for f in files.json android-setup.sh android-toolchain.sh adev adev-new adev-chroot; do curl -fsSLO $raw/\$f; done",
        L.settings.androidDev.n2SeeEveryStep to "bash $s help",
        L.settings.androidDev.n3KotlinJavaComposeContainerBase to "bash $s container base\nbash $s help",
        L.settings.androidDev.n4FlutterWithReleaseBuildsAnd to "bash $s flutter flutter-release node",
        L.settings.androidDev.n5CheckItAndBuildA to "bash $s doctor && bash $s test compose --confirm-build"
    )
    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = cardBg), border = cardBorder) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L.settings.androidDev.setUpInTheTerminal, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { open = !open }) { Text(if (open) L.common.hide else L.common.show, fontSize = 12.5.sp) }
            }
            if (!open) {
                Hint(L.settings.androidDev.preferTheTerminalTheseAreThe)
                return@Column
            }
            Hint(L.androiddev.tools.manualVersions)
            steps.forEach { (label, command) ->
                Hint(label)
                DevCopyLine(command, mono = true)
            }
            Hint(L.settings.androidDev.eachStepCanBeRunAgain)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemoveCard(state: AndroidDevManager.State, busy: Boolean, cardBg: Color, cardBorder: BorderStroke, onConfirm: (String) -> Unit) {
    if (state.installed.none { it == Component.SDK || it == Component.FLUTTER || it == Component.LAUNCHER }) return
    var open by remember { mutableStateOf(false) }
    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = cardBg), border = cardBorder) {
        Column(Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.settings.androidDev.freeSpaceRemove, keywords = "uninstall delete storage")
            .fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L.settings.androidDev.freeSpaceRemove, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { open = !open }) { Text(if (open) L.common.hide else L.common.show, fontSize = 12.5.sp) }
            }
            if (!open) return@Column
            Hint(if (state.chroot) L.settings.androidDev.yourProjectsAreNeverDeletedThe
                else L.settings.androidDev.yourProjectsAreNeverDeletedThe2)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(enabled = !busy && state.filesReady, onClick = { onConfirm("clean-cache") }) { Text(L.settings.androidDev.cleanGradleCache) }
                if (Component.FLUTTER in state.installed) OutlinedButton(enabled = !busy && state.filesReady, onClick = { onConfirm("uninstall-flutter") }) { Text(L.settings.androidDev.removeFlutter2) }
                OutlinedButton(
                    enabled = !busy && state.filesReady,
                    onClick = { onConfirm("uninstall") },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(L.settings.androidDev.removeAll) }
            }
            TaskOutput(state, "clean-cache")
            TaskOutput(state, "uninstall-flutter")
            TaskOutput(state, "uninstall")
        }
    }
}

@Composable
private fun DevInfoCard(
    title: String,
    cardBg: Color,
    cardBorder: BorderStroke,
    pill: Pair<String, Color>? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = cardBg), border = cardBorder) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                pill?.let { Pill(it.first, it.second) }
            }
            content()
        }
    }
}

@Composable
private fun DevCopyLine(text: String, mono: Boolean = false) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (mono) Mono(text) else Text(text, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
        }
        IconButton(onClick = { SafeClipboard.copy(context, "Text", text) }) { Icon(Icons.Outlined.ContentCopy, L.common.copy, Modifier.size(18.dp)) }
    }
}
