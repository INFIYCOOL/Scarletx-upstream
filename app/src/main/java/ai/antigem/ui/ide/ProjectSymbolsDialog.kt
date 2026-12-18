package ai.antigem.ui.ide

import ai.antigem.data.daemon.IdeApiClient
import ai.antigem.data.daemon.IdeDaemonManager
import ai.antigem.data.daemon.OpenTab
import ai.antigem.data.ide.EditorLocation
import ai.antigem.data.ide.ProjectSymbols
import ai.antigem.data.ide.RunConfigManager
import ai.antigem.data.ide.SymbolIndex
import ai.antigem.i18n.L
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val SUGGESTIONS = "ide_symbol_suggestions"

@Stable
internal class EditorSymbols(enabled: Boolean) {
    var enabled by mutableStateOf(enabled)
        private set
    var visible by mutableStateOf(false)
    var disk by mutableStateOf<SymbolIndex?>(null)
    var buffers by mutableStateOf(SymbolIndex(emptyList()))
    var paths by mutableStateOf(emptySet<String>())
    val index by derivedStateOf { disk?.withBuffers(buffers, paths) ?: buffers }

    fun toggle(context: Context) {
        enabled = !enabled
        context.getSharedPreferences("anti_gem_sync_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean(SUGGESTIONS, enabled).apply()
    }
}

/** No automatic filesystem search. Only open text buffers are indexed until the user requests a scan. */
@Composable
internal fun rememberEditorSymbols(
    root: String?, target: String, tabs: List<OpenTab>, active: String?, isVisible: Boolean
): EditorSymbols {
    val workspace = LocalIdeWorkspace.current
    val context = LocalContext.current
    val state = remember(root, target) {
        EditorSymbols(context.getSharedPreferences("anti_gem_sync_prefs", Context.MODE_PRIVATE).getBoolean(SUGGESTIONS, false))
    }
    val collect = isVisible && !root.isNullOrBlank() && (state.enabled || state.visible)
    val grammar = remember(context) { lazy {
        context.assets.open(ProjectSymbols.ASSET).bufferedReader().use { ProjectSymbols.load(it.readText()) }
    } }
    LaunchedEffect(state, collect, state.visible, if (collect) tabs else emptyList<OpenTab>(), active) {
        if (!collect) {
            state.buffers = SymbolIndex(emptyList())
            state.paths = emptySet()
            return@LaunchedEffect
        }
        // Avoid rescanning on every keystroke. Explicit navigation can use the current contents immediately.
        if (!state.visible) delay(300)
        val inputs = tabs.filterNot { it.isExternal || it.isDiff }.map { it.path to it.content }
        val fresh = withContext(Dispatchers.Default) { grammar.value.openBuffers(root, inputs, active) }
        if (target == workspace.target && root == workspace.activeProject.value?.path) {
            state.paths = inputs.mapTo(mutableSetOf()) { it.first }
            state.buffers = fresh
        }
    }
    return state
}

@Composable
internal fun ProjectSymbolsDialog(
    state: EditorSymbols,
    root: String,
    target: String,
    select: (EditorLocation, Boolean) -> Unit
) {
    val workspace = LocalIdeWorkspace.current
    val t = L.ide.diagnostics
    var query by remember(state) { mutableStateOf("") }
    var scan by remember(state) { mutableIntStateOf(0) }
    var loading by remember(state) { mutableStateOf(false) }
    var failed by remember(state) { mutableStateOf(false) }
    LaunchedEffect(state, scan) {
        if (scan == 0) return@LaunchedEffect
        loading = true
        failed = false
        try {
            val result = workspace.api.projectSymbols(root)
            if (target == workspace.target && root == workspace.activeProject.value?.path) {
                if (result != null) state.disk = result else failed = true
            }
        } finally { loading = false }
    }
    val index = state.index
    val visible = remember(index, query) {
        val token = query.trim()
        index.symbols.filter { it.name.contains(token, true) || it.location.path.substringAfterLast('/').contains(token, true) }
    }
    AlertDialog(
        onDismissRequest = { state.visible = false },
        title = { Text(t.symbols + " (${visible.size})") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 470.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Text(if (state.disk == null) t.openHint else t.indexed, style = MaterialTheme.typography.bodySmall)
                    if (index.partial) Text(t.partial, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if (failed) Text(t.failed, color = MaterialTheme.colorScheme.error)
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    OutlinedTextField(query, { query = it }, singleLine = true,
                        label = { Text(t.symbolSearch) }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                }
                items(visible) { symbol ->
                    val location = symbol.location
                    Column(Modifier.fillMaxWidth().clickable {
                        select(location, location.path in state.paths)
                    }.padding(vertical = 6.dp)) {
                        Text(symbol.name, fontWeight = FontWeight.SemiBold)
                        Text(location.path.removePrefix(root.trimEnd('/') + "/") + ":${location.line}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = { state.visible = false }) { Text(L.common.close) } },
        dismissButton = {
            TextButton(onClick = { scan++ }, enabled = !loading) {
                Text(if (state.disk == null) t.scan else t.rescan)
            }
        }
    )
}
