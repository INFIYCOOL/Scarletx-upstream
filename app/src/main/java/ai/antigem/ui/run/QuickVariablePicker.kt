package ai.antigem.ui.run

import ai.antigem.data.ide.QuickLibrary
import ai.antigem.data.ide.QuickVariable
import ai.antigem.i18n.L
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal fun variableHint(name: String): String? = when (name) {
    "CODEX_PROMPT" -> L.quick.codexPrompt
    "REMOTE" -> L.quick.varRemote
    "BRANCH" -> L.quick.varBranch
    "REMOTE_BRANCH" -> L.quick.varTracking
    "PATHSPEC" -> L.quick.varPath
    "MESSAGE" -> L.quick.varMessage
    "HOST" -> L.quick.varHost
    "FILE" -> L.quick.varFile
    "DIRECTORY" -> L.quick.varDirectory
    "URL" -> L.quick.varUrl
    "NAME" -> L.quick.varName
    "CONTAINER" -> L.quick.varContainer
    "PACKAGE" -> L.quick.varPackage
    "TEXT" -> L.quick.varText
    "DEVICE" -> L.quick.varDevice
    "NEW_BRANCH" -> L.quick.varNewBranch
    "SERVICE" -> L.quick.varService
    else -> null
}

private val QuickVariable.hint get() = description.ifBlank { variableHint(name) ?: L.quick.ask }

@Composable
internal fun VariablePicker(book: QuickLibrary, project: String, onNew: () -> Unit, onPick: (QuickVariable) -> Unit) {
    val t = L.quick
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
            Icon(Icons.Default.Search, null)
            Spacer(Modifier.width(6.dp))
            Text(t.selectVariable)
        }
        IconButton(onClick = onNew) { Icon(Icons.Default.Add, t.newVariable) }
    }
    if (!open) return
    var query by remember { mutableStateOf("") }
    var details by remember { mutableStateOf<QuickVariable?>(null) }
    val known = remember(book, project) { book.variablesFor(project) }
    val inputs = remember {
        QuickLibrary.defaults.flatMap { ai.antigem.data.ide.QuickTemplate.parse(it.body)?.names.orEmpty() }
            .distinct().sorted().map { QuickVariable(it) }
    }
    fun matches(v: QuickVariable) = v.name.contains(query.trim().removePrefix("$"), true) || v.hint.contains(query.trim(), true)
    val saved = book.variables.filter { known[it.name] == it && matches(it) }
    val prompts = inputs.filter { it.name !in known && matches(it) }
    fun pick(item: QuickVariable) {
        open = false
        onPick(item)
    }
    Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 600.dp).fillMaxWidth(.96f).fillMaxHeight(.88f).imePadding(),
            shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.variables, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = { open = false; onNew() }) { Icon(Icons.Default.Add, t.newVariable) }
                    IconButton(onClick = { open = false }) { Icon(Icons.Default.Close, L.common.close) }
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text(t.searchVariable) }, leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = if (query.isBlank()) null else ({ IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, L.common.clear)
                    } }))
                Note(t.holdVariable)
                key(query) {
                    LazyColumn(Modifier.weight(1f)) {
                        if (saved.isEmpty() && prompts.isEmpty()) item { Note(t.noItems) }
                        for ((title, rows) in listOf(t.savedVariables to saved, t.prompts to prompts)) {
                            if (rows.isEmpty()) continue
                            item { Text(title, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary) }
                            items(rows, key = { it.name }) { variable ->
                                val showDetails = { details = variable }
                                Row(Modifier.fillMaxWidth().heightIn(min = if (book.largeTargets) 80.dp else 64.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).combinedClickable(role = Role.Button, onClickLabel = t.insert,
                                        onClick = { pick(variable) }, onLongClickLabel = L.common.details,
                                        onLongClick = showDetails).heightIn(min = 56.dp).padding(vertical = 8.dp)) {
                                        Text(variable.token, fontFamily = FontFamily.Monospace)
                                        Text(variable.hint, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                                            overflow = TextOverflow.Ellipsis)
                                        if (variable.name in known) Note(if (variable.project.isEmpty()) L.common.global else t.project)
                                    }
                                    IconButton(onClick = showDetails) { Icon(Icons.Default.Info, L.common.details) }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
        details?.let { variable ->
            AlertDialog(onDismissRequest = { details = null }, title = { Text(variable.token) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(variable.hint)
                        Note(t.value)
                        SelectionContainer { Text(variable.value.ifEmpty { t.ask }, fontFamily = FontFamily.Monospace) }
                    }
                },
                confirmButton = { TextButton(onClick = { pick(variable) }) { Text(t.insert) } },
                dismissButton = { TextButton(onClick = { details = null }) { Text(L.common.close) } })
        }
    }
}
