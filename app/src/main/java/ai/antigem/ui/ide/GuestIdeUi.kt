package ai.antigem.ui.ide

import ai.antigem.data.daemon.DaemonStatus
import ai.antigem.data.daemon.IdeDaemonManager
import ai.antigem.data.daemon.IdeWorkspace
import ai.antigem.data.daemon.ProjectItem
import ai.antigem.data.files.ExplorerEntry
import ai.antigem.data.files.ExplorerListing
import ai.antigem.data.local.LocalTerminalManager
import ai.antigem.data.local.droidspaces.GuestAgent
import ai.antigem.data.local.droidspaces.GuestIde
import ai.antigem.data.local.droidspaces.GuestIdeSession
import ai.antigem.i18n.L
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val LocalIdeWorkspace = staticCompositionLocalOf<IdeWorkspace> { IdeDaemonManager }

/** Key all remembered paths, in-flight requests and dialogs to the selected connection. */
@Composable
internal fun WorkspaceSurface(content: @Composable (IdeWorkspace) -> Unit) {
    val active by GuestIde.active.collectAsState()
    val session = active
    val workspace = session?.workspace ?: IdeDaemonManager
    key(session) {
        CompositionLocalProvider(LocalIdeWorkspace provides workspace) {
            if (session == null) content(workspace)
            else Column(Modifier.fillMaxSize().statusBarsPadding()) {
                GuestIdeBar(session)
                Box(Modifier.weight(1f).fillMaxWidth()) { content(workspace) }
            }
        }
    }
}

@Composable
internal fun GuestIdeBar(session: GuestIdeSession, onNavigateToTerminal: (() -> Unit)? = null, showDisconnectLabel: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val t = L.droidspaces
    val status by session.workspace.status.collectAsState()
    val online = status == DaemonStatus.RUNNING
    var closing by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var failed by remember(status) { mutableStateOf(false) }
    Surface(color = if (online) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(session.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!online) Text(when {
                    connecting -> t.ideConnecting
                    failed -> t.ideRetryFailed
                    else -> t.ideOffline
                }, style = MaterialTheme.typography.bodySmall)
            }
            if (online && onNavigateToTerminal != null) {
                val project by session.workspace.activeProject.collectAsState()
                val path = project?.path
                var choosing by remember(path) { mutableStateOf(false) }
                var starting by remember { mutableStateOf(false) }
                TextButton(enabled = !path.isNullOrBlank() && !starting, onClick = { choosing = true }) {
                    Text(t.agents)
                }
                if (choosing && path != null) AlertDialog(
                    onDismissRequest = { choosing = false },
                    title = { Text(t.agentStart) },
                    text = {
                        LazyColumn {
                            item { Text(path, style = MaterialTheme.typography.titleSmall) }
                            item { Text(t.agentHint, modifier = Modifier.padding(vertical = 8.dp)) }
                            items(GuestAgent.entries) { agent ->
                                OutlinedButton(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
                                    choosing = false
                                    starting = true
                                    scope.launch {
                                        try {
                                            if (LocalTerminalManager.openGuestProject(context, session, path, agent))
                                                onNavigateToTerminal()
                                        } finally { starting = false }
                                    }
                                }) { Text(agent.binary) }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { choosing = false }) { Text(L.common.cancel) } }
                )
            }
            if (!online) TextButton(enabled = !connecting, onClick = {
                connecting = true
                scope.launch {
                    try {
                        GuestIde.connect(context, session.target, session.share)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                    finally { connecting = false }
                }
            }) { Text(t.ideRetry) }
            if (showDisconnectLabel) TextButton(onClick = { closing = true }, enabled = !connecting) {
                Text(L.common.disconnect)
            } else IconButton(onClick = { closing = true }, enabled = !connecting) {
                Icon(Icons.Outlined.Close, t.ideDisconnect)
            }
        }
    }
    if (closing) {
        val tabs by session.workspace.openTabs.collectAsState()
        val dirty = tabs.any { it.isModified }
        AlertDialog(
            onDismissRequest = { closing = false },
            title = { Text(t.ideDisconnect) },
            text = { Text(if (dirty) t.ideDiscard else t.ideCloseQuestion) },
            confirmButton = {
                TextButton(onClick = { GuestIde.disconnect(session) }) {
                    Text(if (dirty) t.ideDiscardConfirm else t.ideDisconnect)
                }
            },
            dismissButton = { TextButton(onClick = { closing = false }) { Text(L.common.cancel) } }
        )
    }
}

/** Browse through the same guest connection as the editor. An inaccessible folder can always be left. */
@Composable
internal fun GuestProjectPicker(
    workspace: IdeWorkspace,
    initial: String?,
    onDismiss: () -> Unit,
    onProject: (ProjectItem) -> Unit,
    onFile: (ExplorerEntry) -> Unit,
    folderOnly: Boolean = false
) {
    val home = "/home/${requireNotNull(workspace.guest).user.name}/projects"
    var path by remember { mutableStateOf(initial ?: home) }
    var listing by remember(path) { mutableStateOf<ExplorerListing?>(null) }
    var failed by remember(path) { mutableStateOf(false) }
    val status by workspace.status.collectAsState()
    val scroll = rememberLazyListState()
    LaunchedEffect(path, status) {
        listing = null
        failed = false
        val result = workspace.files.list(path)
        listing = result.getOrNull()
        failed = result.isFailure
        scroll.scrollToItem(0)
    }
    val current = listing
    val parent = current?.parent?.takeIf { it.isNotBlank() } ?: java.io.File(path).parent
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L.ide.screen.openAProjectOrFile) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { parent?.let { path = it } }, enabled = parent != null && parent != path) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, L.common.back)
                    }
                    Text(current?.path ?: path, style = MaterialTheme.typography.bodyMedium)
                }
                when {
                    failed -> Text(L.droidspaces.ideDirectoryError, color = MaterialTheme.colorScheme.error)
                    current == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    else -> LazyColumn(Modifier.heightIn(max = 440.dp), state = scroll) {
                        items(if (folderOnly) current.entries.filter { it.isDir } else current.entries, key = { it.path }) { entry ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                                if (entry.isDir) path = entry.path else onFile(entry)
                            }, verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (entry.isDir) Icons.Outlined.Folder else Icons.Outlined.InsertDriveFile, null)
                                Text(entry.name, Modifier.padding(start = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = current != null && current.path != "/" && status == DaemonStatus.RUNNING, onClick = {
                current?.path?.let { onProject(ProjectItem(it.substringAfterLast('/').ifBlank { it }, it)) }
            }) { Text(L.ide.screen.openAsProject) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L.common.cancel) } }
    )
}
