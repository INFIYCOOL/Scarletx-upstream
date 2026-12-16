package ai.antigem.ui.ide

import ai.antigem.data.daemon.ProjectItem
import ai.antigem.data.ide.RunConfigManager
import ai.antigem.data.local.LocalPtySession
import ai.antigem.data.local.LocalTerminalManager
import ai.antigem.i18n.L
import ai.antigem.theme.AppColors
import ai.antigem.ui.components.LocalTerminalContent
import ai.antigem.ui.run.QuickCommandsDialog
import ai.antigem.ui.run.QuickBolt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class WorkspaceAction(val icon: ImageVector) {
    FILES(Icons.Default.FolderOpen),
    GIT(Icons.Default.AccountTree),
    FIND(Icons.Default.ManageSearch),
    TERMINAL(Icons.Default.Terminal),
    COMMANDS(Icons.Default.Bolt),
    RUN(Icons.Default.PlayArrow),
    OUTPUT(Icons.Default.Dvr),
    PROBLEMS(Icons.Default.BugReport),
    SYMBOLS(Icons.Default.Code),
    ENVIRONMENT(Icons.Default.Build),
    PROJECTS(Icons.Default.FolderCopy);

    val title get() = when (this) {
        FILES -> L.common.files
        GIT -> L.ide.projectSidebar.git
        FIND -> L.ide.workspace.find
        TERMINAL -> L.common.terminal
        COMMANDS -> L.quick.title
        RUN -> L.common.run
        OUTPUT -> L.ide.workspace.output
        PROBLEMS -> L.ide.diagnostics.problems
        SYMBOLS -> L.ide.diagnostics.symbols
        ENVIRONMENT -> L.androiddev.tools.environment
        PROJECTS -> L.ide.workspace.switchProject
    }
}

@Composable
internal fun WorkspaceDock(actions: List<WorkspaceAction>, shellOpen: Boolean, select: (WorkspaceAction) -> Unit) {
    HorizontalDivider(color = AppColors.editorBorder)
    LazyRow(Modifier.fillMaxWidth().background(AppColors.editorPanel),
        horizontalArrangement = Arrangement.SpaceEvenly) {
        items(actions, key = { it.name }) { action ->
            val highlighted = action == WorkspaceAction.TERMINAL && shellOpen
            IconButton(onClick = { select(action) }, modifier = Modifier.size(48.dp)) {
                Icon(action.icon, action.title, Modifier.size(22.dp),
                    tint = if (highlighted || action == WorkspaceAction.RUN) MaterialTheme.colorScheme.primary else AppColors.editorText)
            }
        }
    }
}

/** No file open. Every shortcut goes to the same project, runner or settings dialog as its full-sized counterpart. */
@Composable
internal fun WorkspaceHome(
    project: ProjectItem?, actions: List<WorkspaceAction>, select: (WorkspaceAction) -> Unit, modifier: Modifier = Modifier
) {
    val t = L.ide.workspace
    val entries = if (project == null) actions else actions.filterNot { it == WorkspaceAction.PROJECTS }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item {
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(project?.name ?: L.ide.screen.antigemIde, style = MaterialTheme.typography.headlineSmall,
                    color = AppColors.editorText, fontWeight = FontWeight.Bold)
                Text(project?.path ?: t.projectHint, color = AppColors.editorMuted,
                    fontFamily = if (project != null) FontFamily.Monospace else FontFamily.Default, fontSize = 13.sp,
                    lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (project != null) TextButton(onClick = { select(WorkspaceAction.PROJECTS) }) {
                    Text(t.switchProject)
                }
            }
        }
        items(entries.chunked(2)) { pair ->
            Row(Modifier.widthIn(max = 680.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { action ->
                    Surface(Modifier.weight(1f), color = AppColors.editorPanel, shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.clickable(role = Role.Button) { select(action) }
                            .heightIn(min = 88.dp).padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(action.icon, null, tint = MaterialTheme.colorScheme.primary)
                            Text(action.title, color = AppColors.editorText, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** A view of a normal terminal session. Collapsing the pane releases the view only. */
@Composable
internal fun WorkspaceTerminal(
    session: LocalPtySession, root: String, target: String, covered: Boolean, onHide: () -> Unit,
    onFullScreen: () -> Unit, modifier: Modifier = Modifier
) {
    val t = L.ide.workspace
    val exited by session.isExited.collectAsState()
    val title by session.title.collectAsState()
    var quick by remember(session) { mutableStateOf(false) }
    var favorites by remember(session) { mutableStateOf(false) }
    var search by remember(session) { mutableStateOf<ai.antigem.data.ide.QuickSearch?>(null) }
    if (!covered && !quick) LaunchedEffect(session) {
        session.quickRequests.collect {
            if (!quick) {
                favorites = false
                search = it
                quick = true
            }
        }
    }
    if (quick) QuickCommandsDialog(target, root, terminal = title, startFavorites = favorites, startSearch = search, onInsert = { line ->
        val live = !session.isExited.value && RunConfigManager.target == target &&
            LocalTerminalManager.sessions.value.any { it === session }
        if (live) session.paste(line)
        live
    }) { quick = false }
    Column(modifier.fillMaxWidth().background(AppColors.editorPanel)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                color = AppColors.editorText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            QuickBolt(enabled = !exited) {
                search = null
                favorites = it
                quick = true
            }
            IconButton(onClick = onFullScreen) {
                Icon(Icons.Default.OpenInFull, t.fullShell, tint = AppColors.editorText)
            }
            IconButton(onClick = onHide) {
                Icon(Icons.Default.KeyboardArrowDown, t.hideShell, tint = AppColors.editorText)
            }
        }
        Box(Modifier.weight(1f)) {
            LocalTerminalContent(customSession = session, showFloatingPill = false, focusScreenMode = null,
                showSessionHeader = false, onClose = onHide, coveredForA11y = covered)
        }
    }
}
