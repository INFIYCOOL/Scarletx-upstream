package ai.antigem.ui.ide

import ai.antigem.data.daemon.IdeApiClient
import ai.antigem.data.daemon.IdeDaemonManager
import ai.antigem.data.daemon.OpenTab
import ai.antigem.data.ide.EditorLocation
import ai.antigem.data.ide.FindResults
import ai.antigem.data.ide.ProjectFind
import ai.antigem.data.ide.RunConfigManager
import ai.antigem.i18n.L
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ProjectFindDialog(
    root: String, target: String, tabs: List<OpenTab>, dismiss: () -> Unit,
    select: (EditorLocation, Boolean) -> Unit
) {
    val workspace = LocalIdeWorkspace.current
    val t = L.ide.workspace
    var query by remember { mutableStateOf("") }
    var files by remember { mutableStateOf(false) }
    var matchCase by remember { mutableStateOf(false) }
    val input = ProjectFind(root, query, files, matchCase)
    var request by remember(input) { mutableIntStateOf(0) }
    var results by remember(input, request) { mutableStateOf<FindResults?>(null) }
    val searching = request > 0 && results == null
    LaunchedEffect(input, request) {
        if (request == 0 || !input.valid) return@LaunchedEffect
        val buffers = tabs.filterNot { it.isExternal || it.isDiff }.map { it.path to it.content }
        val disk = workspace.api.projectFind(input)
        val hits = withContext(Dispatchers.Default) { input.withBuffers(disk, buffers) }
        if (target == workspace.target && root == workspace.activeProject.value?.path) results = hits
        else dismiss()
    }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val focus = LocalFocusManager.current
        fun search() {
            if (input.valid && !searching) {
                focus.clearFocus()
                request++
            }
        }
        Surface(modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(.96f).fillMaxHeight(.95f).imePadding(),
            shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.find, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = dismiss) { Text(L.common.close) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!files, { files = false }, { Text(t.text) })
                    FilterChip(files, { files = true }, { Text(t.paths) })
                    FilterChip(matchCase, { matchCase = !matchCase }, { Text(t.matchCase) })
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    isError = query.isNotBlank() && !input.valid,
                    label = { Text(if (files) t.paths else t.text) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    trailingIcon = { TextButton(enabled = input.valid && !searching, onClick = ::search) { Text(L.common.search) } })
                if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                val data = results
                if (data == null) {
                    Text(if (query.isNotBlank() && !input.valid) t.tooLong else t.hint,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    if (data.openOnly) Text(t.openOnly, style = MaterialTheme.typography.bodySmall)
                    if (data.partial) Text(t.partial, style = MaterialTheme.typography.bodySmall)
                    if (data.hits.isEmpty()) Text(t.noMatches)
                    LazyColumn(Modifier.weight(1f)) {
                        items(data.hits) { hit ->
                            val path = hit.location.path.removePrefix(root.trimEnd('/') + "/")
                            Column(Modifier.fillMaxWidth().clickable { select(hit.location, hit.inEditor) }.padding(vertical = 12.dp)) {
                                val line = if (files) "" else ":${hit.location.line}"
                                val source = if (hit.inEditor) " · ${t.editor}" else ""
                                Text(path + line + source, style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary)
                                if (!files) Text(hit.preview, fontFamily = FontFamily.Monospace, maxLines = 3,
                                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}
