package ai.antigem.ui.run

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ai.antigem.data.ide.RunCommand
import ai.antigem.data.ide.RunProfiles
import ai.antigem.data.ide.ProfileError
import ai.antigem.data.ide.RunConfiguration
import ai.antigem.data.run.RunEntry
import ai.antigem.data.run.RunManager
import ai.antigem.data.run.RunPanel
import ai.antigem.data.run.RunStatus
import ai.antigem.data.run.RunTemplate
import ai.antigem.data.run.RunTemplateGroup
import ai.antigem.data.run.RunTemplates
import ai.antigem.theme.AppColors
import ai.antigem.theme.ClaudeTerracotta
import ai.antigem.ui.components.WorkspaceFolderBrowserDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import kotlin.math.roundToInt
import ai.antigem.i18n.L

/** The last folder the Run panel worked in, and the recent ones, kept across app starts. */
private class RunPanelPrefs(context: Context, guestKey: String?) {
    private val prefs = context.getSharedPreferences(guestKey?.let { "antigem_run_panel_$it" } ?: "antigem_run_panel", Context.MODE_PRIVATE)
    var folder: String?
        get() = prefs.getString("folder", null)
        set(value) { prefs.edit().putString("folder", value).apply() }
    val recent: List<String>
        get() = runCatching { JSONArray(prefs.getString("recent", "[]")).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())

    fun remember(folder: String) {
        val list = (listOf(folder) + recent.filter { it != folder }).take(8)
        prefs.edit().putString("folder", folder).putString("recent", JSONArray(list).toString()).apply()
    }
}

private enum class CommandFilter(private val labelText: () -> String) { PROJECT({ L.run.screen.project }), GLOBAL({ L.common.global }), SUGGESTED({ L.run.screen.suggested }) ;
    val label: String get() = labelText()
}

/**
 * The Run screen, one of the app's screens like Chat, IDE and Terminal (floating switcher → Run): a folder's commands,
 * and the live terminal of each run. Runs keep going when another screen is in front. [onClose] goes back to the
 * previous screen; [onSendToChat] switches to the chat after a run's output was put in its message box.
 */
@Composable
fun RunScreen(isVisible: Boolean, onClose: () -> Unit, onSendToChat: () -> Unit) {
    val runs by RunManager.runs.collectAsState()
    BackHandler(enabled = isVisible) { onClose() }
    // results that finish while the screen is in front are seen already (no bubble for them later)
    LaunchedEffect(isVisible, runs) { if (isVisible) RunPanel.markSeen() }
    ai.antigem.ui.ide.WorkspaceSurface {
        RunScreenContent(isVisible = isVisible, runs = runs, onClose = onClose, onSendToChat = onSendToChat)
    }
}

/**
 * Above every screen: while a command runs the screen stays on, and while another screen is in front a bubble shows
 * the runs (spinner, then ✓ / ✗ until looked at); tapping it opens the Run screen.
 */
@Composable
fun RunBubbleHost(isRunScreen: Boolean) {
    val runs by RunManager.runs.collectAsState()
    val seen by RunPanel.seen.collectAsState()
    val anyRunning = runs.any { it.status == RunStatus.RUNNING }
    // keepScreenOn on any view of the window keeps it on, without touching the flag other screens set
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { android.view.View(it) },
        update = { it.keepScreenOn = anyRunning },
        modifier = Modifier.size(1.dp)
    )
    val showBubble = !isRunScreen && runs.any { it.status == RunStatus.RUNNING || RunPanel.key(it) !in seen }
    if (showBubble) RunBubble(runs, seen)
}

@Composable
private fun RunScreenContent(isVisible: Boolean, runs: List<RunEntry>, onClose: () -> Unit, onSendToChat: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val workspace = ai.antigem.ui.ide.LocalIdeWorkspace.current
    val connection by workspace.status.collectAsState()
    val prefs = remember { RunPanelPrefs(context, workspace.guest?.key) }
    val activeProject by workspace.activeProject.collectAsState()
    val ideProjects by workspace.projects.collectAsState()

    var folder by remember { mutableStateOf(prefs.folder ?: activeProject?.path ?: "") }
    var filter by remember { mutableStateOf(CommandFilter.PROJECT) }
    var refreshKey by remember { mutableIntStateOf(0) }
    val runtime = workspace.target
    var project by remember(folder, runtime) { mutableStateOf<RunProfiles?>(null) }
    var globalFile by remember { mutableStateOf<RunProfiles?>(null) }
    val projectConfigs = project?.commands.orEmpty()
    val globalConfigs = globalFile?.commands.orEmpty()
    var saving by remember { mutableStateOf(false) }
    var suggested by remember { mutableStateOf<List<RunTemplateGroup>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var editing by remember(folder, runtime) { mutableStateOf<CommandEdit?>(null) }
    var showBrowser by remember { mutableStateOf(false) }
    val selectedRunId by RunPanel.selectedRunId.collectAsState()
    val selectedRun = runs.find { it.id == selectedRunId }
    var showRuns by remember { mutableStateOf(selectedRun != null) }
    LaunchedEffect(selectedRunId) { if (selectedRunId != null) showRuns = true }

    // Never use a different local or remote shell when the guest is offline.
    val cannotRun = !workspace.canRun

    LaunchedEffect(folder, runtime, refreshKey, connection.takeIf { workspace.guest != null }) {
        loading = true
        suggested = emptyList()
        project = if (folder.isBlank()) null else workspace.profiles.loadProject(folder)
        globalFile = workspace.profiles.loadGlobal(context)
        if (folder.isNotBlank()) suggested = RunTemplates.detect(context, folder, workspace)
        loading = false
    }
    // Opening a folder with nothing saved yet: show what can be run in it
    LaunchedEffect(folder, loading) {
        if (!loading && project?.error == null && projectConfigs.isEmpty() && suggested.isNotEmpty() && filter == CommandFilter.PROJECT) filter = CommandFilter.SUGGESTED
    }

    fun pickFolder(path: String) {
        folder = path.trimEnd('/').ifBlank { path }
        prefs.remember(folder)
    }
    val requestedFolder by RunPanel.requestedFolder.collectAsState()
    LaunchedEffect(requestedFolder) {
        requestedFolder?.let { request ->
            if (request.first == workspace.guest?.let { workspace.scopeId }) pickFolder(request.second)
            RunPanel.requestedFolder.compareAndSet(request, null)
        }
    }

    val reviewBuild = rememberBuildReview()
    var quick by remember(isVisible, folder, runtime) { mutableStateOf(false) }
    fun runHere(name: String, resolved: RunCommand): Boolean {
        if (runtime != workspace.target || !workspace.canRun) return false
        val path = folder
        reviewBuild(resolved) {
            scope.launch {
                if (folder != path || runtime != workspace.target) return@launch
                val run = RunManager.startIn(context, workspace, name, resolved) ?: return@launch
                if (path.isNotBlank()) prefs.remember(path)
                RunPanel.selectedRunId.value = run.id
                showRuns = true
            }
        }
        return true
    }
    if (quick && isVisible) QuickCommandsDialog(runtime, folder, onRun = if (cannotRun) null else ::runHere) {
        quick = false
    }
    fun start(config: RunConfiguration) {
        if (cannotRun) {
            ai.antigem.ui.components.AppToastHelper.showToast(
                L.run.screen.thisPcDoesntLetThePhone, ai.antigem.ui.components.ChatToastType.ERROR
            )
            return
        }
        val resolved = RunCommand.resolve(config, folder)
        if (resolved == null || runtime != workspace.target) {
            ai.antigem.ui.components.AppToastHelper.showToast(L.run.screen.checkRunProfile, ai.antigem.ui.components.ChatToastType.ERROR)
            return
        }
        runHere(config.name, resolved)
    }

    fun updateProfiles(change: suspend (RunProfiles?, RunProfiles?) -> Boolean) {
        if (saving) return
        val before = project
        val globalBefore = globalFile
        saving = true
        scope.launch {
            try {
                if (change(before, globalBefore)) {
                    editing = null
                    refreshKey++
                } else {
                    ai.antigem.ui.components.AppToastHelper.showToast(
                        L.run.screen.profileSaveFailed, ai.antigem.ui.components.ChatToastType.ERROR
                    )
                }
            } finally {
                saving = false
            }
        }
    }

    fun saveCommand(edit: CommandEdit, config: RunConfiguration, global: Boolean) {
        updateProfiles { local, shared ->
            val to = if (global) shared else local
            val from = if (edit.wasGlobal) shared else local
            val move = edit.originalName != null && edit.wasGlobal != global
            val commands = to?.commands.orEmpty().filterNot {
                (!move && it.name.equals(edit.originalName, ignoreCase = true)) || it.name.equals(config.name, ignoreCase = true)
            }
            if (!workspace.profiles.save(to, commands + config)) return@updateProfiles false
            filter = if (global) CommandFilter.GLOBAL else CommandFilter.PROJECT
            // A failed move leaves a copy in both places rather than losing the original.
            !move || workspace.profiles.save(from, from?.commands.orEmpty().filterNot { it.name == edit.originalName })
        }
    }

    fun deleteCommand(config: RunConfiguration, global: Boolean) {
        updateProfiles { local, shared ->
            val from = if (global) shared else local
            workspace.profiles.save(from, from?.commands.orEmpty().filterNot { it.name == config.name })
        }
    }

    Surface(color = AppColors.editorBg, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                PanelHeader(
                    onClose = onClose,
                    showRuns = showRuns,
                    runCount = runs.size,
                    runningCount = runs.count { it.status == RunStatus.RUNNING },
                    onShowCommands = { showRuns = false },
                    onShowRuns = {
                        showRuns = true
                        if (selectedRun == null) RunPanel.selectedRunId.value = runs.lastOrNull()?.id
                    }
                )
                if (showRuns) {
                    RunsView(
                        runs = runs,
                        selected = selectedRun ?: runs.lastOrNull(),
                        onSelect = { RunPanel.selectedRunId.value = it },
                        onSendToChat = { run ->
                            RunPanel.chatHandoff.value = chatText(run, RunManager.recentOutput(run.id))
                            onSendToChat()
                        },
                        onBackToCommands = { showRuns = false }
                    )
                } else {
                    CommandsView(
                        folder = folder,
                        activeProjectPath = activeProject?.path,
                        ideProjects = ideProjects.map { it.path },
                        recent = prefs.recent,
                        filter = filter,
                        onFilter = { filter = it },
                        loading = loading,
                        cannotRun = cannotRun,
                        projectConfigs = projectConfigs,
                        projectError = project?.error,
                        globalError = globalFile?.error,
                        globalConfigs = globalConfigs,
                        suggested = suggested,
                        onPickFolder = ::pickFolder,
                        onBrowse = { showBrowser = true },
                        onQuick = { quick = true },
                        onRunConfig = ::start,
                        onRunTemplate = { start(it.toConfig()) },
                        onAddTemplate = { t ->
                            updateProfiles { local, _ ->
                                val list = local?.commands.orEmpty().filterNot { it.name.equals(t.name, ignoreCase = true) }
                                val ok = workspace.profiles.save(local, list + t.toConfig())
                                if (ok) ai.antigem.ui.components.AppToastHelper.showToast(L.run.screen.addedNameToTheProject(t.name))
                                ok
                            }
                        },
                        onNew = { editing = CommandEdit(global = filter == CommandFilter.GLOBAL || folder.isBlank()) },
                        onEdit = { cfg, global -> editing = CommandEdit(cfg, cfg.name, global, global) },
                        onDuplicate = { cfg, global -> editing = CommandEdit(cfg.copy(name = cfg.name + " copy"), null, global, global) },
                        onDelete = ::deleteCommand
                    )
                }
            }
    }

    editing?.let { edit ->
        CommandEditorDialog(
            edit = edit,
            canSaveToProject = folder.isNotBlank(),
            saving = saving,
            onDismiss = { if (!saving) { editing = null; refreshKey++ } },
            onSave = { cfg, global -> saveCommand(edit, cfg, global) }
        )
    }
    if (showBrowser) {
        if (workspace.guest != null) ai.antigem.ui.ide.GuestProjectPicker(
            workspace, folder.ifBlank { null }, onDismiss = { showBrowser = false },
            onProject = { pickFolder(it.path); showBrowser = false }, onFile = {}, folderOnly = true
        ) else WorkspaceFolderBrowserDialog(
            initialPath = folder.ifBlank { null },
            onSelectFolder = { pickFolder(it.path); showBrowser = false },
            onDismiss = { showBrowser = false }
        )
    }
}

@Composable
private fun PanelHeader(
    onClose: () -> Unit,
    showRuns: Boolean,
    runCount: Int,
    runningCount: Int,
    onShowCommands: () -> Unit,
    onShowRuns: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AppColors.editorPanel)
            .statusBarsPadding()
            .padding(start = 4.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, L.common.back, tint = AppColors.editorText)
        }
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(ClaudeTerracotta.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.PlayArrow, null, tint = ClaudeTerracotta, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(8.dp))
        Text(L.common.run, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AppColors.editorText, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.width(12.dp))
        Row(
            Modifier.clip(RoundedCornerShape(10.dp)).background(AppColors.editorBg).padding(3.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            SegmentButton(L.run.screen.commands, selected = !showRuns, onClick = onShowCommands)
            SegmentButton(
                if (runningCount > 0) L.run.screen.runsRunningcountRunning(runningCount) else "Runs ($runCount)",
                selected = showRuns,
                enabled = runCount > 0,
                onClick = onShowRuns
            )
        }
    }
    HorizontalDivider(color = AppColors.editorBorder, thickness = 0.5.dp)
}

@Composable
private fun SegmentButton(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) ClaudeTerracotta.copy(alpha = 0.18f) else Color.Transparent,
        modifier = Modifier.semantics { role = Role.Tab; this.selected = selected }
    ) {
        Text(
            label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                selected -> ClaudeTerracotta
                enabled -> AppColors.editorText
                else -> AppColors.editorMuted
            },
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

// ---------------------------------------------------------------- commands

@Composable
private fun CommandsView(
    folder: String,
    activeProjectPath: String?,
    ideProjects: List<String>,
    recent: List<String>,
    filter: CommandFilter,
    onFilter: (CommandFilter) -> Unit,
    loading: Boolean,
    cannotRun: Boolean,
    projectConfigs: List<RunConfiguration>,
    projectError: ProfileError?,
    globalError: ProfileError?,
    globalConfigs: List<RunConfiguration>,
    suggested: List<RunTemplateGroup>,
    onPickFolder: (String) -> Unit,
    onBrowse: () -> Unit,
    onQuick: () -> Unit,
    onRunConfig: (RunConfiguration) -> Unit,
    onRunTemplate: (RunTemplate) -> Unit,
    onAddTemplate: (RunTemplate) -> Unit,
    onNew: () -> Unit,
    onEdit: (RunConfiguration, Boolean) -> Unit,
    onDuplicate: (RunConfiguration, Boolean) -> Unit,
    onDelete: (RunConfiguration, Boolean) -> Unit
) {
    // Commands written for the IDE's open file (${file}…) mean nothing here
    val usableProject = projectConfigs.filterNot { isIdeOnly(it) }
    val hiddenIdeOnly = projectConfigs.size - usableProject.size
    val suggestedCount = suggested.sumOf { it.templates.size }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        FolderRow(folder, activeProjectPath, ideProjects, recent, onPickFolder, onBrowse)

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterPill(L.quick.title, selected = false, role = Role.Button, onClick = onQuick)
            CommandFilter.entries.forEach { f ->
                val count = when (f) {
                    CommandFilter.PROJECT -> usableProject.size
                    CommandFilter.GLOBAL -> globalConfigs.size
                    CommandFilter.SUGGESTED -> suggestedCount
                }
                FilterPill("${f.label} ($count)", selected = filter == f) { onFilter(f) }
            }
        }

        if (cannotRun) {
            Banner(if (ai.antigem.ui.ide.LocalIdeWorkspace.current.guest == null) L.run.screen.thisPcDoesntLetThePhone2 else L.droidspaces.ideOffline, AppColors.warning)
        }

        val profileError = if (filter == CommandFilter.GLOBAL) globalError else projectError
        if (profileError != null) {
            Banner(if (profileError == ProfileError.INVALID) L.run.screen.invalidProfiles else L.run.screen.unavailableProfiles, AppColors.danger)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (loading) {
                item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp).semantics { contentDescription = L.common.loading }, strokeWidth = 2.dp, color = ClaudeTerracotta) } }
            }
            when (filter) {
                CommandFilter.PROJECT -> {
                    if (folder.isBlank()) {
                        item { EmptyHint(L.run.screen.pickAFolderAboveItsCommands) }
                    } else {
                        if (usableProject.isEmpty() && !loading && projectError == null) {
                            item {
                                EmptyHint(
                                    if (suggestedCount > 0) "No commands saved for this folder yet. Add your own, or pick one from Suggested ($suggestedCount)."
                                    else L.run.screen.noCommandsSavedForThisFolder
                                )
                            }
                        }
                        itemsIndexed(usableProject, key = { i, c -> "p:$i:" + c.name }) { _, cfg ->
                            CommandRow(cfg.name, cfg.command.orEmpty(), cfg.cwd, onRun = { onRunConfig(cfg) },
                                onEdit = { onEdit(cfg, false) }, onDuplicate = { onDuplicate(cfg, false) }, onDelete = { onDelete(cfg, false) })
                        }
                        if (hiddenIdeOnly > 0) {
                            item { Text("$hiddenIdeOnly IDE-only command(s) hidden (they use the IDE's open file).", fontSize = 11.5.sp, color = AppColors.editorMuted, modifier = Modifier.padding(4.dp)) }
                        }
                    }
                }
                CommandFilter.GLOBAL -> {
                    if (globalConfigs.isEmpty() && globalError == null) {
                        item { EmptyHint(L.run.screen.globalCommandsWorkInAnyFolder) }
                    }
                    itemsIndexed(globalConfigs, key = { i, c -> "g:$i:" + c.name }) { _, cfg ->
                        CommandRow(cfg.name, cfg.command.orEmpty(), cfg.cwd, onRun = { onRunConfig(cfg) },
                            onEdit = { onEdit(cfg, true) }, onDuplicate = { onDuplicate(cfg, true) }, onDelete = { onDelete(cfg, true) })
                    }
                }
                CommandFilter.SUGGESTED -> {
                    if (suggested.isEmpty() && !loading) {
                        item { EmptyHint(if (folder.isBlank()) L.run.screen.pickAFolderToSeeWhat else L.run.screen.nothingRecognisedInThisFolderFlutter) }
                    }
                    suggested.forEach { group ->
                        item(key = "h:" + group.kind) {
                            Text(group.kind, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ClaudeTerracotta, modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp).semantics { heading() })
                        }
                        if (group.needsAndroidSetup) {
                            item(key = "w:" + group.kind) {
                                Banner(L.run.screen.theseNeedTheAndroidBuildTools, AppColors.warning)
                            }
                        }
                        itemsIndexed(group.templates, key = { i, t -> "s:" + group.kind + ":$i" }) { _, t ->
                            TemplateRow(t, onRun = { onRunTemplate(t) }, onAdd = if (folder.isNotBlank()) ({ onAddTemplate(t) }) else null)
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = AppColors.editorBorder, thickness = 0.5.dp)
        Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.End) {
            Button(onClick = onNew, colors = ButtonDefaults.buttonColors(containerColor = ClaudeTerracotta)) {
                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(L.run.screen.newCommand)
            }
        }
    }
}

@Composable
private fun FolderRow(
    folder: String,
    activeProjectPath: String?,
    ideProjects: List<String>,
    recent: List<String>,
    onPick: (String) -> Unit,
    onBrowse: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp)) {
        Surface(
            onClick = { menu = true },
            shape = RoundedCornerShape(12.dp),
            color = AppColors.editorPanel,
            border = BorderStroke(1.dp, AppColors.editorBorder),
            modifier = Modifier.fillMaxWidth().semantics { role = Role.Button }
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.FolderOpen, null, tint = ClaudeTerracotta, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (folder.isBlank()) L.run.screen.chooseAFolder else folder.substringAfterLast('/').ifBlank { folder },
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AppColors.editorText, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (folder.isNotBlank()) {
                        Text(shortPath(folder), fontSize = 11.sp, color = AppColors.editorMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Monospace)
                    }
                }
                Icon(Icons.Filled.UnfoldMore, L.run.screen.changeFolder, tint = AppColors.editorMuted, modifier = Modifier.size(20.dp))
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            val seen = mutableSetOf<String>()
            val choices = buildList {
                activeProjectPath?.let { add(it to L.run.screen.ideProject) }
                recent.forEach { add(it to L.run.screen.recent) }
                ideProjects.forEach { add(it to L.run.screen.project) }
            }.filter { seen.add(it.first.trimEnd('/')) }.take(14)
            choices.forEach { (path, label) ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(path.substringAfterLast('/').ifBlank { path }, fontSize = 13.5.sp, fontWeight = if (path == folder) FontWeight.Bold else FontWeight.Normal)
                            Text("$label · ${shortPath(path)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    onClick = { menu = false; onPick(path) }
                )
            }
            if (choices.isNotEmpty()) HorizontalDivider()
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                text = { Text(L.run.screen.browse) },
                onClick = { menu = false; onBrowse() }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CommandRow(
    name: String,
    command: String,
    cwd: String?,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = AppColors.editorPanel,
        border = BorderStroke(0.5.dp, AppColors.editorBorder),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onRun, onLongClick = { menu = true }, onClickLabel = L.common.run, onLongClickLabel = L.run.screen.showOptions, role = Role.Button)
    ) {
        Row(Modifier.padding(start = 6.dp, end = 2.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onRun) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(ClaudeTerracotta.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, L.run.screen.runName(name), tint = ClaudeTerracotta, modifier = Modifier.size(20.dp))
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AppColors.editorText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(command, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = AppColors.editorMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!cwd.isNullOrBlank() && cwd != "\${workspaceFolder}") {
                    Text(L.run.screen.inCwd(cwd), fontSize = 10.5.sp, color = AppColors.editorMuted.copy(alpha = 0.8f), maxLines = 1)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, L.common.more, tint = AppColors.editorMuted) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(leadingIcon = { Icon(Icons.Outlined.Edit, null) }, text = { Text(L.common.edit) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) }, text = { Text(L.run.screen.duplicate) }, onClick = { menu = false; onDuplicate() })
                    DropdownMenuItem(leadingIcon = { Icon(Icons.Outlined.Delete, null) }, text = { Text(L.common.delete) }, onClick = { menu = false; confirmDelete = true })
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"$name\"?") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(L.common.delete, color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(L.common.cancel) } }
        )
    }
}

@Composable
private fun TemplateRow(t: RunTemplate, onRun: () -> Unit, onAdd: (() -> Unit)?) {
    Surface(
        onClick = onRun,
        shape = RoundedCornerShape(12.dp),
        color = AppColors.editorPanel,
        border = BorderStroke(0.5.dp, AppColors.editorBorder),
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Button }
    ) {
        Row(Modifier.padding(start = 6.dp, end = 2.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onRun) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(ClaudeTerracotta.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, L.run.screen.runName(t.name), tint = ClaudeTerracotta, modifier = Modifier.size(20.dp))
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(t.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AppColors.editorText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (t.cwd?.let { "cd $it && " } ?: "") + t.command,
                    fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = AppColors.editorMuted, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                t.note?.takeIf { it.isNotBlank() }?.let {
                    Text(it, fontSize = 10.5.sp, color = AppColors.editorMuted.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (onAdd != null) {
                IconButton(onClick = onAdd) { Icon(Icons.Outlined.BookmarkAdd, L.run.screen.saveToThisProject, tint = AppColors.editorMuted) }
            }
        }
    }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, role: Role = Role.Tab, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) ClaudeTerracotta.copy(alpha = 0.18f) else AppColors.editorPanel,
        border = BorderStroke(1.dp, if (selected) ClaudeTerracotta.copy(alpha = 0.6f) else AppColors.editorBorder),
        modifier = Modifier.semantics { this.role = role; this.selected = selected }
    ) {
        Text(
            label, fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) ClaudeTerracotta else AppColors.editorText,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun Banner(text: String, color: Color) {
    Surface(shape = RoundedCornerShape(10.dp), color = color.copy(alpha = 0.12f), border = BorderStroke(1.dp, color.copy(alpha = 0.35f)), modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(text, fontSize = 12.sp, color = color, modifier = Modifier.padding(10.dp))
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(text, fontSize = 12.5.sp, color = AppColors.editorMuted, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 14.dp))
}

// ---------------------------------------------------------------- editor

private data class CommandEdit(
    val config: RunConfiguration? = null,
    /** Name before editing (null = a new command). */
    val originalName: String? = null,
    val global: Boolean = false,
    val wasGlobal: Boolean = false
)

@Composable
private fun CommandEditorDialog(
    edit: CommandEdit,
    canSaveToProject: Boolean,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (RunConfiguration, Boolean) -> Unit
) {
    var name by remember { mutableStateOf(edit.config?.name.orEmpty()) }
    var command by remember { mutableStateOf(edit.config?.command.orEmpty()) }
    var cwd by remember { mutableStateOf(edit.config?.cwd?.takeIf { it != "\${workspaceFolder}" }.orEmpty()) }
    var global by remember { mutableStateOf(edit.global || !canSaveToProject) }
    val canSave = name.isNotBlank() && command.isNotBlank()

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = AppColors.editorBg,
            border = BorderStroke(1.dp, AppColors.editorBorder),
            modifier = Modifier.fillMaxWidth(0.94f).imePadding()
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (edit.originalName == null) L.run.screen.newCommand else L.run.screen.editCommand, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AppColors.editorText, modifier = Modifier.semantics { heading() })
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text(L.common.name) }, placeholder = { Text(L.run.screen.buildDebugApk) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = command, onValueChange = { command = it },
                    label = { Text(L.common.command) }, placeholder = { Text(L.run.screen.adevGradlewAssembledebug) },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                    minLines = 2, maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cwd, onValueChange = { cwd = it }, singleLine = true,
                    label = { Text(L.run.screen.folderOptional) }, placeholder = { Text(L.run.screen.androidEmptyTheProjectFolder) },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(L.run.screen.saveTo, fontSize = 12.sp, color = AppColors.editorMuted)
                Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterPill(L.run.screen.thisProject, selected = !global, role = Role.RadioButton) { if (canSaveToProject) global = false }
                    FilterPill(L.run.screen.globalAnyFolder, selected = global, role = Role.RadioButton) { global = true }
                }
                Text(
                    if (global) "Kept in the app's home (~/.antigem/global-run.json); runs in the folder picked in the panel."
                    else L.run.screen.savedInTheProjectsAntigemRun,
                    fontSize = 11.5.sp, color = AppColors.editorMuted
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(L.common.cancel) }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        enabled = canSave && !saving,
                        colors = ButtonDefaults.buttonColors(containerColor = ClaudeTerracotta),
                        onClick = {
                            val base = edit.config ?: RunConfiguration(name = name.trim())
                            onSave(base.copy(name = name.trim(), type = "terminal", command = command.trim(), cwd = cwd.trim().ifBlank { null }), global)
                        }
                    ) { Text(L.common.save) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- runs

@Composable
private fun RunsView(
    runs: List<RunEntry>,
    selected: RunEntry?,
    onSelect: (String) -> Unit,
    onSendToChat: (RunEntry) -> Unit,
    onBackToCommands: () -> Unit
) {
    val context = LocalContext.current
    val workspace = ai.antigem.ui.ide.LocalIdeWorkspace.current
    val scope = rememberCoroutineScope()
    if (selected == null) {
        Box(Modifier.fillMaxSize().navigationBarsPadding(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(L.run.screen.nothingRunning, color = AppColors.editorMuted)
                TextButton(onClick = onBackToCommands) { Text(L.run.screen.showCommands) }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        // one tab per run (Metro and a build side by side)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            runs.forEach { run ->
                val isSel = run.id == selected.id
                Surface(
                    onClick = { onSelect(run.id) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSel) AppColors.editorPanel else Color.Transparent,
                    border = BorderStroke(1.dp, if (isSel) ClaudeTerracotta.copy(alpha = 0.55f) else AppColors.editorBorder),
                    modifier = Modifier.semantics { role = Role.Tab; this.selected = isSel }
                ) {
                    Row(Modifier.padding(start = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(run.status, Modifier.size(14.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(run.name, fontSize = 12.5.sp, color = AppColors.editorText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
                        IconButton(onClick = { RunManager.remove(run.id) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Filled.Close, if (run.status == RunStatus.RUNNING) L.run.screen.stopAndClose else L.common.close, tint = AppColors.editorMuted, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }

        // the selected run: what, where, how it went
        Row(
            Modifier.fillMaxWidth().background(AppColors.editorPanel).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(selected.command.lineSequence().lastOrNull { it.isNotBlank() && !it.startsWith("export ") } ?: selected.command,
                    fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = AppColors.editorText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(statusLine(selected), fontSize = 11.sp, color = statusColor(selected.status), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (selected.status == RunStatus.RUNNING) {
                TextButton(onClick = { RunManager.stop(selected.id) }) {
                    Icon(Icons.Filled.Stop, null, tint = AppColors.danger, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(L.common.stop, color = AppColors.danger)
                }
            } else {
                IconButton(onClick = { onSendToChat(selected) }) {
                    Icon(Icons.Outlined.ForwardToInbox, L.run.screen.sendOutputToChat, tint = if (selected.status == RunStatus.FAILED) ClaudeTerracotta else AppColors.editorMuted)
                }
            }
            val reviewBuild = rememberBuildReview()
            IconButton(onClick = { reviewBuild(selected.profile) { scope.launch { RunManager.restartIn(context, workspace, selected.id) } } },
                enabled = selected.matches(workspace) && workspace.canRun) {
                Icon(Icons.Filled.Refresh, L.run.screen.runAgain, tint = AppColors.editorText)
            }
        }
        if (selected.status == RunStatus.FAILED) {
            Surface(
                onClick = { onSendToChat(selected) },
                color = AppColors.danger.copy(alpha = 0.12f),
                modifier = Modifier.fillMaxWidth().semantics { role = Role.Button }
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.ForwardToInbox, null, tint = AppColors.danger, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(L.run.screen.failedSendTheOutputToThe, fontSize = 12.sp, color = AppColors.danger)
                }
            }
        }

        // the Terminal screen's own terminal (font size, cursor, colors, the two key rows); Enter after the end closes the tab
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(selected.id, selected.startedAt) {
                ai.antigem.ui.components.LocalTerminalContent(
                    onClose = { RunManager.remove(selected.id) },
                    customSession = selected.session,
                    showFloatingPill = false,
                    showSessionHeader = false,
                    focusScreenMode = null,
                    showKeyboardOnOpen = false
                )
            }
        }
    }
}

@Composable
private fun StatusDot(status: RunStatus, modifier: Modifier = Modifier) {
    when (status) {
        RunStatus.RUNNING -> CircularProgressIndicator(modifier.semantics { contentDescription = L.common.running }, strokeWidth = 2.dp, color = ClaudeTerracotta)
        RunStatus.SUCCEEDED -> Icon(Icons.Filled.CheckCircle, L.common.done, tint = AppColors.success, modifier = modifier)
        RunStatus.FAILED -> Icon(Icons.Filled.Error, L.common.failed, tint = AppColors.danger, modifier = modifier)
        RunStatus.STOPPED -> Icon(Icons.Filled.StopCircle, L.common.stopped, tint = AppColors.editorMuted, modifier = modifier)
    }
}

@Composable
private fun statusLine(run: RunEntry): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (run.status == RunStatus.RUNNING) {
        LaunchedEffect(run.id, run.startedAt) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    }
    val took = duration(((run.finishedAt ?: now) - run.startedAt).coerceAtLeast(0))
    val where = shortPath(run.folder)
    return when (run.status) {
        RunStatus.RUNNING -> "Running · $took · $where"
        RunStatus.SUCCEEDED -> L.run.screen.doneInTookExit0Where(took, where)
        RunStatus.FAILED -> L.run.screen.failedAfterTookValueWhere(took, (run.exitCode?.let { " · exit $it" } ?: ""), where)
        RunStatus.STOPPED -> L.run.screen.stoppedAfterTookWhere(took, where)
    }
}

private fun statusColor(status: RunStatus): Color = when (status) {
    RunStatus.RUNNING -> ClaudeTerracotta
    RunStatus.SUCCEEDED -> AppColors.success
    RunStatus.FAILED -> AppColors.danger
    RunStatus.STOPPED -> AppColors.editorMuted
}

// ---------------------------------------------------------------- bubble

/** Shown while the panel is hidden: a spinner while something runs, then ✓ / ✗ until the result is looked at. */
@Composable
private fun RunBubble(runs: List<RunEntry>, seen: Set<String>) {
    val density = LocalDensity.current
    var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val running = runs.count { it.status == RunStatus.RUNNING }
    val latestUnseen = runs.lastOrNull { it.status != RunStatus.RUNNING && RunPanel.key(it) !in seen }
    val target = runs.lastOrNull { it.status == RunStatus.RUNNING } ?: latestUnseen ?: runs.lastOrNull()
    val failed = running == 0 && runs.any { it.status == RunStatus.FAILED && RunPanel.key(it) !in seen }
    val ring = when {
        running > 0 -> ClaudeTerracotta
        failed -> AppColors.danger
        else -> AppColors.success
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sizePx = with(density) { 56.dp.toPx() }
        val maxX = constraints.maxWidth - sizePx
        val maxY = constraints.maxHeight - sizePx
        val startX = with(density) { 12.dp.toPx() }
        val startY = constraints.maxHeight * 0.62f
        Box(
            Modifier
                .offset { IntOffset((startX + offset.x).coerceIn(0f, maxX).roundToInt(), (startY + offset.y).coerceIn(0f, maxY).roundToInt()) }
                .size(56.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, drag -> change.consume(); offset += drag }
                }
        ) {
            Surface(
                onClick = { RunPanel.show(target?.id) },
                shape = CircleShape,
                color = AppColors.editorPanel,
                border = BorderStroke(2.dp, ring.copy(alpha = 0.85f)),
                shadowElevation = 10.dp,
                modifier = Modifier.fillMaxSize()
            ) {
                Box(contentAlignment = Alignment.Center) {
                    when {
                        running > 0 -> {
                            CircularProgressIndicator(Modifier.size(44.dp), strokeWidth = 2.5.dp, color = ClaudeTerracotta)
                            Icon(Icons.Filled.PlayArrow, L.run.screen.runsRunningcountRunning(running), tint = ClaudeTerracotta, modifier = Modifier.size(22.dp))
                        }
                        failed -> Icon(Icons.Filled.Close, L.run.screen.aRunFailed, tint = AppColors.danger, modifier = Modifier.size(26.dp))
                        else -> Icon(Icons.Filled.Check, L.run.screen.runsFinished, tint = AppColors.success, modifier = Modifier.size(26.dp))
                    }
                }
            }
            if (running > 1) {
                Box(
                    // the count is in the bubble's label already
                    Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(ClaudeTerracotta).clearAndSetSemantics { },
                    contentAlignment = Alignment.Center
                ) { Text("$running", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            }
        }
    }
}

// ---------------------------------------------------------------- helpers

private fun isIdeOnly(cfg: RunConfiguration) = RunCommand.needsFile(cfg)

private fun shortPath(path: String): String =
    path.replace(Regex("^/data/(data|user/0)/[^/]+/files/home"), "~")

private fun duration(ms: Long): String {
    val s = ms / 1000
    return when {
        s < 60 -> "${s}s"
        s < 3600 -> L.run.screen.valueMValue2S(s / 60, s % 60)
        else -> L.run.screen.valueHValue2M(s / 3600, (s % 3600) / 60)
    }
}

/** What "Send to chat" puts in the message box: what ran, where, how it ended, and the end of its output. */
private fun chatText(run: RunEntry, output: String): String {
    val how = when (run.status) {
        RunStatus.FAILED -> "failed" + (run.exitCode?.let { L.run.screen.exitCodeValue(it) } ?: "")
        RunStatus.SUCCEEDED -> L.run.screen.finishedExitCode0
        RunStatus.STOPPED -> L.run.screen.wasStopped
        RunStatus.RUNNING -> L.run.screen.isStillRunning
    }
    val fence = if (output.contains("```")) "````" else "```"
    return buildString {
        append(L.run.screen.theCommandNameHowInValue(run.name, how, shortPath(run.folder).ifBlank { L.run.screen.theHomeFolder }))
        append(fence).append("text\n")
        append("$ ").append(run.command.trim()).append("\n")
        // the run's own "▶ command" header line repeats the line above
        append(output.trim().lines().dropWhile { it.trimStart().startsWith("▶ ") }.joinToString("\n").trim())
        append("\n").append(fence).append("\n")
    }
}
