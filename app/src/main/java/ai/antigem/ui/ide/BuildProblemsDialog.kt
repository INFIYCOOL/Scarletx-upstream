package ai.antigem.ui.ide

import ai.antigem.data.daemon.FileReadOutcome
import ai.antigem.data.daemon.IdeApiClient
import ai.antigem.data.daemon.IdeDaemonManager
import ai.antigem.data.files.IdeFileLauncher
import ai.antigem.data.ide.BuildDiagnostics
import ai.antigem.data.ide.BuildProblem
import ai.antigem.data.ide.EditorLocation
import ai.antigem.data.ide.RunConfigManager
import ai.antigem.data.run.RunEntry
import ai.antigem.data.run.RunManager
import ai.antigem.i18n.L
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Never reload an edited tab, and recheck the project after any request to the bridge. */
internal suspend fun selectEditorLocation(
    location: EditorLocation,
    root: String,
    target: String,
    openOnly: Boolean,
    workspace: ai.antigem.data.daemon.IdeWorkspace = IdeDaemonManager
): String? {
    fun sameProject() = workspace.activeProject.value?.path == root && workspace.target == target
    if (!sameProject()) return L.ide.diagnostics.sameProject
    val path = location.path
    val name = path.substringAfterLast('/')
    if (BuildDiagnostics.projectPath(root, root, path) != path || IdeFileLauncher.isViewerImage(name))
        return L.ide.diagnostics.failedToOpen
    val existing = workspace.openTabs.value.firstOrNull { it.path == path }
    if (existing != null) {
        if (existing.isDiff || existing.isExternal) return L.ide.diagnostics.failedToOpen
        workspace.setActiveTabPath(path)
        return null
    }
    if (openOnly) return L.ide.diagnostics.failedToOpen
    val result = workspace.api.readFileLimited(path, IdeFileLauncher.MAX_TEXT_BYTES)
    if (!sameProject()) return L.ide.diagnostics.sameProject
    if (result !is FileReadOutcome.Ok || result.result.category != "text") return L.ide.diagnostics.failedToOpen
    workspace.openOrSelectTab(path, name, result.result.content)
    return null
}

/** Snapshot only on demand. Live terminal output is neither logged nor persisted by this dialog. */
@Composable
internal fun BuildProblemsDialog(
    entry: RunEntry,
    root: String,
    dismiss: () -> Unit,
    select: (EditorLocation) -> Unit
) {
    val t = L.ide.diagnostics
    var tick by remember { mutableIntStateOf(0) }
    var problems by remember(entry.session, root, tick) { mutableStateOf<List<BuildProblem>?>(null) }
    LaunchedEffect(entry.session, root, tick) {
        val text = RunManager.diagnosticOutput(entry)
        problems = withContext(Dispatchers.Default) { BuildDiagnostics.parse(text, root, entry.folder) }
    }
    val rows = problems
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(t.problems + (rows?.let { " (${it.size})" } ?: "")) },
        text = {
            when {
                rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                rows.isEmpty() -> Text(t.noProblems)
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                    item { Text(t.problemsHint, style = MaterialTheme.typography.bodySmall) }
                    items(rows) { problem ->
                        val loc = problem.location
                        val path = loc.path.removePrefix(root.trimEnd('/') + "/")
                        Column(Modifier.fillMaxWidth().clickable { select(loc) }.padding(vertical = 10.dp)) {
                            Text(if (problem.warning) t.warning else t.error, style = MaterialTheme.typography.labelMedium,
                                color = if (problem.warning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                            Text("$path:${loc.line}:${loc.column}", fontWeight = FontWeight.SemiBold)
                            if (problem.message.isNotBlank()) Text(problem.message, style = MaterialTheme.typography.bodySmall)
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(L.common.close) } },
        dismissButton = { TextButton(onClick = { tick++ }, enabled = rows != null) { Text(L.common.refresh) } }
    )
}
