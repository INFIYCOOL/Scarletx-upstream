package ai.antigem.ui.settings

import ai.antigem.BuildConfig
import ai.antigem.data.androiddev.*
import ai.antigem.data.daemon.IdeDaemonManager
import ai.antigem.data.ide.RunConfigManager
import ai.antigem.data.local.LocalTerminalManager
import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.local.chroot.ChrootSetup
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.i18n.L
import ai.antigem.ui.settings.search.SettingsSearchNav
import ai.antigem.ui.settings.search.searchableSetting
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ToolDialog(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(0.96f).fillMaxHeight(0.95f).imePadding(),
            shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text(L.common.close) }
                }
                content()
            }
        }
    }
}

@Composable
internal fun ToolNote(text: String, warning: Boolean = false) {
    Text(text, fontSize = 13.sp, lineHeight = 18.sp,
        color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun DetailLine(title: String, detail: String, warning: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        SelectionContainer {
            Text(detail, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace,
                color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun <T> ToolChips(
    choices: List<T>, selected: T, label: (T) -> String, tag: (T) -> Modifier = { Modifier }, onClick: (T) -> Unit
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (choice in choices) FilterChip(selected == choice, onClick = { onClick(choice) },
            label = { Text(label(choice)) }, modifier = tag(choice))
    }
}

internal fun toolState(value: String) = when (value) {
    "unset" -> L.androiddev.tools.unset
    "empty" -> L.androiddev.tools.empty
    "dir" -> L.androiddev.tools.directory
    "absent" -> L.androiddev.tools.absent
    "present" -> L.androiddev.tools.present
    "wrong_host" -> L.androiddev.tools.wrongHost
    "mismatch" -> L.androiddev.tools.mismatch
    "incomplete" -> L.androiddev.tools.incomplete
    "unchecked" -> L.androiddev.tools.unchecked
    "adapter" -> L.androiddev.tools.adapter
    else -> L.androiddev.tools.hidden
}

internal fun installedInfo(tool: InstalledTool): String = buildList {
    add(listOf(toolState(tool.state), tool.revision).filter { it.isNotBlank() }.joinToString(" · "))
    if (tool.reported.isNotBlank()) add("${L.androiddev.tools.reported} ${tool.reported}")
    add(tool.path)
    if (tool.binary.isNotBlank()) add("→ ${tool.binary}")
}.joinToString("\n")

@Composable
internal fun ToolProjectDetails(project: AndroidProject?, env: ToolEnvironment?) {
    val t = L.androiddev.tools
    if (project == null) ToolNote(t.noProject) else {
        DetailLine(t.required, project.root)
        for ((key, value) in project.settings) DetailLine(key, value)
        val ready = env?.ready.orEmpty()
        for ((id, claims) in project.requested(env?.packages?.keys.orEmpty())) {
            val external = !project.needsSdkPackage(id, claims)
            val label = when {
                external -> t.customLocation
                env?.sdk == null -> t.unknown
                id in ready -> L.common.installed
                id in env.packages -> toolState(env.packages.getValue(id).state)
                else -> t.absent
            }
            DetailLine(id, "$label · " + claims.joinToString { it.module + if (it.inferred) " (${t.defaults})" else "" },
                !external && env?.sdk != null && id !in ready)
        }
        if (project.unresolved.isNotEmpty()) DetailLine(t.unresolved, project.unresolved.joinToString("\n"))
    }
    env?.meta?.get("gradle")?.let { DetailLine("GRADLE_USER_HOME", it) }
    env?.meta?.get("wrapper")?.let { DetailLine(t.wrapper, toolState(it), it == "absent") }
    env?.meta?.get("systemAapt2")?.let { DetailLine("/usr/bin/aapt2", it) }
    if (env?.warnSystemAapt2(project) == true) ToolNote(t.aaptCompatibility, true)
    if (env?.legacyOverride == true) ToolNote(t.legacy, true)
    if (env?.meta?.get("policy") == "custom") ToolNote(t.customPolicy, true)
    env?.gradleProperties?.forEach { (key, value) -> DetailLine("~/.gradle · $key", value) }
}

internal enum class EnvironmentView { VARIABLES, PATH, COMMANDS, TOOLS, GRADLE }

private fun viewLabel(view: EnvironmentView) = when (view) {
    EnvironmentView.VARIABLES -> L.androiddev.tools.envNames
    EnvironmentView.PATH -> L.androiddev.tools.path
    EnvironmentView.COMMANDS -> L.androiddev.tools.commands
    EnvironmentView.TOOLS -> L.androiddev.tools.tools
    EnvironmentView.GRADLE -> L.androiddev.tools.gradle
}

internal fun environmentTab(title: String?): EnvironmentView? {
    val t = L.androiddev.tools
    return if (title in listOf(t.profile, t.profileApply, t.profileReview, t.profileReset)) EnvironmentView.PATH
        else EnvironmentView.entries.firstOrNull { viewLabel(it) == title }
}

@Composable
internal fun BuildEnvironmentDialog(pinnedGuest: LinuxRuntime.Guest? = null, forceLocal: Boolean = false, onClose: () -> Unit) {
    val context = LocalContext.current
    val current by IdeDaemonManager.activeProject.collectAsState()
    val installs by ChrootManager.installs.collectAsState()
    val active by ChrootManager.activePath.collectAsState()
    val remote = AuthPreferences.currentRemoteMode
    val target = AndroidToolInspector.target()
    val runtime = RunConfigManager.target
    val t = L.androiddev.tools
    val sessions by LocalTerminalManager.sessions.collectAsState()
    val tabId by LocalTerminalManager.activeSessionId.collectAsState()
    val opened = pinnedGuest ?: sessions.firstOrNull { it.id == tabId }?.droidspaces?.runtime?.takeUnless { forceLocal }
    val canInspectGuest = !forceLocal && !remote && BuildConfig.HAS_CHROOT && BuildConfig.TARGET_ABI == "arm64"
    var guest by remember(runtime, active, tabId, opened, canInspectGuest) {
        mutableStateOf(pinnedGuest != null || (canInspectGuest && opened != null))
    }
    val chroot = ChrootSetup.install()
    var source by remember(runtime, active, guest) {
        mutableStateOf(if (remote) EnvironmentSource.BRIDGE else EnvironmentSource.SHELL)
    }
    val search = SettingsSearchNav.target?.takeIf { it.section == SettingsSection.ANDROID_DEV }
    var view by remember { mutableStateOf(environmentTab(search?.title) ?: EnvironmentView.VARIABLES) }
    var query by remember(view, guest, source) { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    val noShell = remote && !AuthPreferences.remoteShell
    // Keep an automatically discovered guest pinned across refreshes, even if a different guest starts.
    var guestTab by remember(runtime, active, guest, tabId, opened) { mutableStateOf(opened.takeIf { guest }) }
    val selection = remember(runtime, active, guest, tabId, opened, source, tick, noShell) { Any() }
    var report by remember(selection) { mutableStateOf<EnvironmentReport?>(null) }
    var checked by remember(selection) { mutableLongStateOf(0L) }
    val ready = report as? EnvironmentReport.Ready
    val probe = ready?.environment
    val loading = report == null && !noShell
    val projectPath = current?.path.takeUnless { guest || noShell }
    var project by remember(selection, projectPath) { mutableStateOf<AndroidProject?>(null) }
    var projectFailed by remember(selection, projectPath) { mutableStateOf(false) }
    var projectEnv by remember(selection, projectPath) { mutableStateOf<ToolEnvironment?>(null) }
    var local by remember { mutableStateOf<AndroidToolInspector.LocalRuntimes?>(null) }
    LaunchedEffect(tick, runtime, guest) { local = if (guest) null else AndroidToolInspector.localRuntimes(context) }

    LaunchedEffect(selection) {
        if (noShell) return@LaunchedEffect
        report = try {
            if (guest) AndroidToolInspector.guestEnvironment(context, guestTab)
            else AndroidToolInspector.inspect(context, source)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { EnvironmentReport.Problem.UNAVAILABLE }
        if (guest && guestTab == null) guestTab = (report as? EnvironmentReport.Ready)?.guest
        checked = System.currentTimeMillis()
    }
    // IDE project reads can fail or wait for the bridge. Neither may hide a successful shell probe.
    val inspectProject = view == EnvironmentView.GRADLE && probe != null && !projectPath.isNullOrBlank()
    LaunchedEffect(selection, projectPath, inspectProject) {
        if (!inspectProject || project != null) return@LaunchedEffect
        try {
            val model = AndroidToolInspector.project(projectPath)
            val wrapper = model?.settings?.get("Gradle")
            if (wrapper != null) projectEnv = AndroidToolInspector.environment(context, source, wrapper)
            project = model
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { projectFailed = true }
    }
    val sources = buildList {
        if (!remote) {
            add(EnvironmentSource.SHELL)
            if (ChrootSetup.install() == null) add(EnvironmentSource.PROOT)
            add(EnvironmentSource.ADEV)
        }
        add(EnvironmentSource.BRIDGE)
    }
    val profile = remember(probe, target, source, guest) {
        if (guest || remote || source != AndroidToolInspector.managedSource()) null else probe?.let { BuildProfile.from(target, it) }
    }
    var editing by remember(profile) { mutableStateOf(false) }
    var saved by remember(runtime, source, guest) { mutableStateOf<Boolean?>(null) }
    val observed = probe
    if (editing && profile != null && observed != null) {
        ProfileEditor(profile, observed, onSaved = { cleared ->
            saved = cleared
            editing = false
            tick++
        }, onClose = { editing = false })
        return
    }
    ToolDialog(t.environment, onClose) {
        val env = probe
        if (canInspectGuest && pinnedGuest == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !guest, onClick = { guest = false }, modifier = if (chroot != null)
                    Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.common.ubuntuChroot, keywords = "build environment")
                else Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.common.termux, keywords = "build environment"),
                    label = { Text(if (chroot != null) L.common.ubuntuChroot else L.common.termux) })
                FilterChip(selected = guest, onClick = { guest = true },
                    modifier = Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.guest,
                        keywords = "Ubuntu systemd container build environment"),
                    label = { Text(t.guest) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val title = when {
                    guest -> {
                        val selected = ready?.guest ?: guestTab
                        if (selected == null) t.guest else "${t.guest} · ${selected.user.name}@${selected.container.name}"
                    }
                    remote -> t.server
                    chroot == null && source != EnvironmentSource.PROOT -> L.common.termux
                    else -> target?.runtime ?: t.noConnection
                }
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                if (env != null) ToolNote(listOfNotNull(env.meta["user"], env.meta["os"], env.meta["arch"],
                    DateFormat.getTimeInstance().format(Date(checked))).joinToString(" · "))
            }
            TextButton(onClick = { tick++ }, enabled = !loading && !noShell, modifier = Modifier.searchableSetting(
                SettingsSection.ANDROID_DEV, L.common.refresh, keywords = "build environment")) { Text(L.common.refresh) }
        }
        if (guest) ToolNote("${t.guestReadOnly} ${chroot?.name ?: L.common.termux}")
        else ToolChips(sources, source, { when (it) {
            EnvironmentSource.SHELL -> if (ChrootSetup.install() == null) L.common.termux else t.shell
            EnvironmentSource.PROOT -> t.container
            EnvironmentSource.ADEV -> t.adev
            EnvironmentSource.BRIDGE -> t.bridge
        } }, tag = { when (it) {
            EnvironmentSource.SHELL -> if (ChrootSetup.install() == null)
                Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.common.termux)
            else Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.shell)
            EnvironmentSource.PROOT -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.container)
            EnvironmentSource.ADEV -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.adev)
            EnvironmentSource.BRIDGE -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.bridge)
        } }) { source = it }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!loading && env == null) ToolNote(when {
            noShell -> t.noShell
            source == EnvironmentSource.BRIDGE -> t.bridgeUnavailable
            else -> when (report) {
                EnvironmentReport.Problem.STOPPED -> t.chrootStopped
                EnvironmentReport.Problem.GUEST_STOPPED -> t.guestStopped
                EnvironmentReport.Problem.DENIED -> L.droidspaces.denied
                EnvironmentReport.Problem.TIMEOUT -> t.probeTimeout
                EnvironmentReport.Problem.INCOMPLETE -> t.probeIncomplete
                EnvironmentReport.Problem.CHANGED -> t.probeChanged
                EnvironmentReport.Problem.NO_ENGINE -> t.guestMissing
                else -> t.unavailable
            }
        }, true)
        if (env != null) {
            ToolChips(EnvironmentView.entries, view, ::viewLabel, tag = { when (it) {
                EnvironmentView.VARIABLES -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.envNames,
                    keywords = "ANDROID_HOME JAVA_HOME ANDROID_SDK_ROOT DISPLAY")
                EnvironmentView.PATH -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.path,
                    keywords = "PATH duplicates search path")
                EnvironmentView.COMMANDS -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.commands,
                    keywords = "java sdkmanager adb aapt2 zipalign apksigner ndk-build cmake gradle adev")
                EnvironmentView.TOOLS -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.tools,
                    keywords = "SDK NDK OpenJDK CMake")
                EnvironmentView.GRADLE -> Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.gradle,
                    keywords = "compileSdk compileSdkMinor ndkVersion buildToolsVersion gradle.properties")
            } }) { view = it }
            if (view != EnvironmentView.GRADLE) OutlinedTextField(
                query, { query = it }, singleLine = true, label = { Text(t.envSearch) },
                modifier = Modifier.fillMaxWidth().searchableSetting(SettingsSection.ANDROID_DEV,
                    L.androiddev.tools.envSearch, keywords = "PATH JAVA_HOME ANDROID_HOME exported variables")
            )
        }
        fun matches(value: String) = value.contains(query.trim(), ignoreCase = true)
        key(view, source, guest) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!guest && env != null && view != EnvironmentView.GRADLE) item {
                    if (profile != null) {
                        OutlinedButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth().searchableSetting(
                            SettingsSection.ANDROID_DEV, L.androiddev.tools.profile,
                            hint = L.androiddev.tools.profileHint, keywords = "PATH JAVA_HOME ANDROID_HOME NDK CMAKE_HOME profile")) {
                            Text(t.profile)
                            if (profile.saved.isNotEmpty()) Text(" · ${profile.saved.size}")
                        }
                        saved?.let { ToolNote(if (it) t.profileCleared else t.profileDone) }
                    } else ToolNote(if (source != AndroidToolInspector.managedSource() || remote) t.profileLimit else t.profileUnavailable)
                }
                if (env != null) when (view) {
                    EnvironmentView.VARIABLES -> {
                        item {
                            ToolNote(t.environmentNote)
                            env.meta["cwd"]?.let { DetailLine("PWD", it) }
                            env.sdk?.let { DetailLine(t.setupTarget, it + if (guest && env.meta["sdkDirectory"] != "present") " · ${t.absent}" else "") }
                            if (matches("PATH")) DetailLine("PATH", env.paths.joinToString(":") { it.path }.ifEmpty { t.unset })
                        }
                        val names = (env.variables.keys + env.names.filter { it != "PATH" && (it != "PWD" || "cwd" !in env.meta) }).filter(::matches)
                        items(names, key = { it }) { name ->
                            val variable = env.variables[name]
                            val detail = if (variable == null) t.hidden else listOfNotNull(variable.value, toolState(variable.state)).joinToString(" · ")
                            DetailLine(name, detail, variable?.state == "absent")
                        }
                    }
                    EnvironmentView.PATH -> items(env.paths.size) { i ->
                        val entry = env.paths[i]
                        if (matches(entry.path)) DetailLine("${i + 1} · ${entry.path}",
                            listOfNotNull(when {
                                entry.exists -> t.directory
                                entry.path == "/snap/bin" || entry.path.endsWith("/tools/adev-bin") ||
                                    entry.path.endsWith("/tools/flutter/bin") || entry.path.endsWith("/tools/node/bin") -> t.pathOptional
                                else -> t.pathMissing
                            }, t.duplicate.takeIf { entry.duplicate }).joinToString(" · "))
                    }
                    EnvironmentView.COMMANDS -> {
                        val commands = env.commands.groupBy { it.name }
                        val names = (listOf("java", "javac", "sdkmanager", "adb", "fastboot", "aapt2", "zipalign",
                            "apksigner", "ndk-build", "clang", "cmake", "ninja", "gradle", "adev", "flutter", "node",
                            "go", "kotlinc", "git") + commands.keys).distinct().filter(::matches)
                        items(names) { name ->
                            val hits = commands[name].orEmpty()
                            DetailLine(name, hits.mapIndexed { i, hit ->
                                (if (i == 0) "${t.first} · " else "") + hit.path +
                                    (if (hit.path == hit.resolved) "" else "\n→ ${hit.resolved}")
                            }.joinToString("\n").ifEmpty { t.absent })
                        }
                    }
                    EnvironmentView.TOOLS -> {
                        item {
                            if (env.sdk == null) ToolNote(if (remote) t.remoteHint else t.sourceHint)
                            else if (guest && env.meta["sdkDirectory"] != "present") ToolNote(t.sdkMissing)
                            else DetailLine(t.setupTarget, env.sdk)
                            env.meta["systemCmake"]?.let { DetailLine(t.systemCmake, "$it · /usr/bin/cmake") }
                            env.meta["cliRevision"]?.let { DetailLine("cmdline-tools/latest", it) }
                        }
                        items(env.packages.values.filter { matches(it.id) }) { tool ->
                            DetailLine(tool.id, installedInfo(tool), tool.state in setOf("incomplete", "mismatch", "wrong_host"))
                            if (tool.state == "adapter") ToolNote(t.adapterHint)
                            if (tool.state == "mismatch" && tool.id.startsWith("cmake;")) ToolNote(t.cmakeHint)
                        }
                        items(env.hostTools.entries.filter { matches(it.key) }) { (file, state) ->
                            DetailLine(file, toolState(state), state != "present")
                        }
                    }
                    EnvironmentView.GRADLE -> item {
                        if (projectFailed) ToolNote(t.projectUnavailable, true)
                        ToolProjectDetails(project, projectEnv ?: env)
                    }
                }
                item {
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))
                    ToolNote(t.sourceHint)
                    val runtimes = buildList {
                        if (local?.termux == true) {
                            val state = if (!remote && ChrootSetup.install() == null) t.active else t.inactive
                            add("Termux · $state")
                        }
                        if (local?.proot == true) add("${t.container} · ${L.common.installed}")
                        for (install in installs) {
                            val state = if (!remote && chroot?.path == install.path) t.active else t.inactive
                            add("${L.common.ubuntuChroot} · ${install.name} · ${install.user} · $state")
                        }
                        ready?.guest?.let { add("${t.guest} · ${it.container.name} · ${it.user.name} · ${t.shell}") }
                    }
                    if (runtimes.isNotEmpty()) DetailLine(t.otherRuntimes, runtimes.joinToString("\n"))
                    local?.remoteProfiles?.takeIf { it.isNotEmpty() }?.let { names ->
                        DetailLine(t.savedServers, names.joinToString("\n"))
                    }
                }
            }
        }
    }
}
