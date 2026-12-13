package ai.antigem.ui.run

import ai.antigem.data.ide.*
import ai.antigem.i18n.L
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Shared by the terminal drawer, Run and the IDE. Never submits a line to the interactive shell. */
@Composable
internal fun QuickCommandsDialog(
    target: String,
    folder: String,
    activeFile: String? = null,
    terminal: String? = null,
    onInsert: ((String) -> Boolean)? = null,
    onRun: ((String, RunCommand) -> Boolean)? = null,
    onClose: () -> Unit
) = key(target, folder, activeFile, terminal) {
    val context = LocalContext.current
    val store = remember { QuickCommandStore(context.noBackupFilesDir) }
    val project = remember { QuickLibrary.scope(target, folder) }
    val scope = rememberCoroutineScope()
    val t = L.quick
    var library by remember { mutableStateOf<QuickLibrary?>(null) }
    var writing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var variables by remember { mutableStateOf(false) }
    var query by remember(variables) { mutableStateOf("") }
    var editor by remember { mutableStateOf<QuickCommand?>(null) }
    var review by remember { mutableStateOf<QuickCommand?>(null) }
    var editVariable by remember { mutableStateOf<QuickVariable?>(null) }
    var remove by remember { mutableStateOf<QuickCommand?>(null) }
    var removeVariable by remember { mutableStateOf<QuickVariable?>(null) }
    var restore by remember { mutableStateOf<QuickCommand?>(null) }

    LaunchedEffect(reload) {
        try {
            library = store.load()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failure = true }
    }
    fun save(after: QuickLibrary, done: () -> Unit = {}) {
        val before = library ?: return
        if (writing || failure) return
        writing = true
        scope.launch {
            try {
                store.save(before, after)
                library = after
                done()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failure = true }
            finally { writing = false }
        }
    }
    fun back() {
        if (writing) return
        when {
            editVariable != null -> editVariable = null
            editor != null -> editor = null
            review != null -> review = null
            else -> onClose()
        }
    }
    val runtime = when {
        target.startsWith("ubuntu:") -> t.runtimeUbuntu
        target.startsWith("remote:") -> t.runtimeRemote
        else -> t.runtimeLocal
    }
    val destination = if (terminal == null) "$runtime · ${folder.ifBlank { t.current }}"
        else listOfNotNull(terminal, folder.takeIf { it.isNotBlank() }?.let { t.folderPresets(it) }).joinToString(" · ")
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 680.dp).fillMaxWidth(.96f).fillMaxHeight(.95f).imePadding(),
            shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val book = library
                val editing = editor
                val preview = review
                val subpage = editing != null || preview != null
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::back, enabled = !writing) {
                        if (subpage) Icon(Icons.AutoMirrored.Filled.ArrowBack, L.common.back)
                        else Icon(Icons.Default.Close, L.common.close)
                    }
                    val title = when {
                        editing != null -> if (book?.commands?.any { it.id == editing.id } == true) t.editCommand else t.newCommand
                        preview != null -> t.review
                        else -> t.title
                    }
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    if (!subpage && book != null) {
                        IconButton(enabled = !writing, onClick = {
                            if (variables) editVariable = QuickVariable("")
                            else editor = QuickCommand(name = "", body = "")
                        }) { Icon(Icons.Default.Add, if (variables) t.newVariable else t.newCommand) }
                    }
                }
                Note(destination)
                if (writing || book == null && !failure) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (book != null) {
                    when {
                        editing != null -> CommandEditor(editing, book, project, writing,
                            onNewVariable = { editVariable = QuickVariable("", project = it) },
                            onSave = { save(book.put(it)) { editor = null } })
                        preview != null -> CommandReview(preview, book, project, folder, activeFile, onInsert, onRun,
                            onEdit = { review = null; editor = preview }, onClose = onClose)
                        else -> {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(!variables, { variables = false }, { Text(t.commands) })
                                FilterChip(variables, { variables = true }, { Text(t.variables) })
                            }
                            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                                placeholder = { Text(L.common.search) }, leadingIcon = { Icon(Icons.Default.Search, null) },
                                trailingIcon = if (query.isEmpty()) null else ({ IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Default.Close, L.common.clear)
                                } }))
                            val matches = book.visible(project).filter { (it.name + "\n" + it.body).contains(query.trim(), true) }
                            val vars = book.variables.filter { (it.project.isEmpty() || it.project == project) &&
                                (it.name + " " + it.description).contains(query.trim(), true) }.sortedBy { it.name }
                            key(variables, query) {
                                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                                    if (variables) {
                                        item { Note(t.local) }
                                        if (vars.isEmpty()) item { Note(t.noItems) }
                                        items(vars, key = { it.project + "/" + it.name }) { item ->
                                            QuickRow("\$${item.name}", item.description.ifBlank { if (item.value.isEmpty()) t.ask else "" },
                                                item.project.isNotEmpty(), false, { editVariable = item }) { close ->
                                                DropdownMenuItem({ Text(L.common.edit) }, { close(); editVariable = item })
                                                DropdownMenuItem({ Text(L.common.delete) }, { close(); removeVariable = item })
                                            }
                                        }
                                    } else {
                                        if (matches.isEmpty()) item { Note(t.noItems) }
                                        items(matches, key = { it.id }) { cmd ->
                                            QuickRow(cmd.name, cmd.body, cmd.project.isNotEmpty(), cmd.pinned, { review = cmd }) { close ->
                                                DropdownMenuItem({ Text(L.common.edit) }, { close(); editor = cmd })
                                                DropdownMenuItem({ Text(if (cmd.pinned) t.unpin else t.pinned) },
                                                    { close(); save(book.put(cmd.copy(pinned = !cmd.pinned))) })
                                                DropdownMenuItem({ Text(t.duplicate) }, {
                                                    close()
                                                    editor = QuickCommand(name = "${cmd.name} · ${t.copySuffix}".take(128),
                                                        body = cmd.body, project = cmd.project)
                                                })
                                                QuickLibrary.defaults.find { it.id == cmd.id && it != cmd }?.let { original ->
                                                    DropdownMenuItem({ Text(t.restoreOne) }, { close(); restore = original })
                                                }
                                                DropdownMenuItem({ Text(L.common.delete) }, { close(); remove = cmd })
                                            }
                                        }
                                        if (query.isEmpty() && book.addMissing() != book) item {
                                            TextButton(onClick = { save(book.addMissing()) }) { Text(t.restore) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    editVariable?.let { item ->
                        VariableEditor(item, book, project, writing, ::back) { value ->
                            save(book.put(value)) { editVariable = null }
                        }
                    }
                    val cmd = remove
                    val variable = removeVariable
                    val original = restore
                    if (cmd != null || variable != null || original != null) {
                        val clear = { remove = null; removeVariable = null; restore = null }
                        AlertDialog(onDismissRequest = { if (!writing) clear() },
                            title = { Text(if (original != null) t.reset else t.remove(cmd?.name ?: variable?.name.orEmpty())) },
                            text = {
                                if (variable != null) {
                                    val refs = book.references(variable, project)
                                    if (refs.isNotEmpty()) Text(t.usedBy + "\n" + refs.joinToString("\n") { it.name },
                                        Modifier.verticalScroll(rememberScrollState()))
                                } else Text(original?.body ?: cmd?.body.orEmpty(), maxLines = 4, overflow = TextOverflow.Ellipsis)
                            },
                            confirmButton = {
                                TextButton(enabled = !writing, onClick = {
                                    val changed = when {
                                        original != null -> book.put(original)
                                        cmd != null -> book.copy(commands = book.commands - cmd)
                                        else -> book.copy(variables = book.variables - checkNotNull(variable))
                                    }
                                    save(changed, clear)
                                }) { Text(if (original != null) t.restoreOne else L.common.delete) }
                            },
                            dismissButton = { TextButton(enabled = !writing, onClick = clear) { Text(L.common.cancel) } })
                    }
                }
                if (failure) AlertDialog(onDismissRequest = onClose, text = { Text(t.storage) },
                    confirmButton = { TextButton(onClick = {
                        failure = false
                        reload++
                        library = null
                        editor = null
                        review = null
                        editVariable = null
                        removeVariable = null
                        remove = null
                        restore = null
                    }) { Text(L.common.reload) } },
                    dismissButton = { TextButton(onClick = onClose) { Text(L.common.close) } })
            }
        }
    }
}

@Composable
private fun QuickRow(
    title: String, summary: String, scoped: Boolean, pinned: Boolean, open: () -> Unit,
    menu: @Composable ColumnScope.(() -> Unit) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (pinned) Icon(Icons.Default.PushPin, L.quick.pinned, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 4.dp))
                Text(if (scoped) L.quick.project else L.common.global, color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelSmall)
            }
            if (summary.isNotEmpty()) Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
        Box {
            IconButton(onClick = { expanded = true }) { Icon(Icons.Default.MoreVert, L.common.more) }
            DropdownMenu(expanded, { expanded = false }) { menu { expanded = false } }
        }
    }
    HorizontalDivider()
}

@Composable
private fun Note(text: String, error: Boolean = false) {
    Text(text, style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ScopeChoice(project: String, current: String, change: (String) -> Unit) {
    if (project.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(current.isEmpty(), { change("") }, { Text(L.common.global) })
        FilterChip(current.isNotEmpty(), { change(project) }, { Text(L.quick.project) })
    }
    Note(L.quick.scopeHelp)
}

@Composable
private fun ColumnScope.CommandEditor(
    item: QuickCommand, book: QuickLibrary, project: String, writing: Boolean,
    onNewVariable: (String) -> Unit, onSave: (QuickCommand) -> Unit
) {
    val t = L.quick
    var name by remember { mutableStateOf(item.name) }
    var body by remember { mutableStateOf(TextFieldValue(item.body, TextRange(item.body.length))) }
    var scope by remember { mutableStateOf(item.project) }
    val parsed = remember(body.text) { QuickTemplate.parse(body.text) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it.take(128) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(L.common.name) })
        ScopeChoice(project, scope) { scope = it }
        OutlinedTextField(body, { if (it.text.length <= 16384) body = it }, Modifier.fillMaxWidth(),
            label = { Text(t.body) }, minLines = 4, maxLines = 10, textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
            isError = parsed == null && body.text.isNotBlank())
        if (parsed == null && body.text.isNotBlank()) Note(t.invalidCommand, true)
        Note(t.selectVariable)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip(onClick = { onNewVariable(scope) }, label = { Text("+ ${t.newVariable}") })
            val known = book.variablesFor(project)
            (known.keys + listOf("MESSAGE", "BRANCH", "PATHSPEC")).forEach { key ->
                val token = QuickVariable(key).token
                AssistChip(onClick = {
                    val before = body.text.take(body.selection.min)
                    val after = body.text.drop(body.selection.max)
                    val inserted = before + (if (before.isNotEmpty() && !before.endsWith(" ")) " " else "") + token
                    body = TextFieldValue(inserted + (if (after.isNotEmpty() && after.first() !in " \n;|&") " " else "") + after,
                        TextRange(inserted.length))
                }, label = { Text(token) })
            }
        }
        Note(t.syntax)
        Note(t.local)
    }
    Button(onClick = { onSave(item.copy(name = name.trim(), body = body.text, project = scope)) },
        enabled = !writing && name.isNotBlank() && name.none { it.isISOControl() } && parsed != null,
        modifier = Modifier.fillMaxWidth()) { Text(L.common.save) }
}

@Composable
private fun VariableEditor(
    item: QuickVariable, book: QuickLibrary, project: String, writing: Boolean,
    onClose: () -> Unit, onSave: (QuickVariable) -> Unit
) {
    val t = L.quick
    val existing = item in book.variables
    var name by remember { mutableStateOf(item.name) }
    var value by remember { mutableStateOf(item.value) }
    var description by remember { mutableStateOf(item.description) }
    var scope by remember { mutableStateOf(item.project) }
    val variable = QuickVariable(name, description, value, scope)
    val duplicate = !existing && book.variables.any { it.name == name && it.project == scope }
    AlertDialog(onDismissRequest = onClose,
        title = { Text(if (existing) t.editVariable else t.newVariable) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!existing) ScopeChoice(project, scope) { scope = it }
                else Note(if (scope.isEmpty()) L.common.global else t.project)
                OutlinedTextField(name, { name = it.removePrefix("$").take(64) }, Modifier.fillMaxWidth(), singleLine = true,
                    readOnly = existing, label = { Text(L.common.name) }, placeholder = { Text("MAIL") },
                    isError = duplicate || name.isNotEmpty() && !QuickTemplate.name.matches(name))
                if (duplicate) Note(t.invalidName, true) else if (!existing) Note(t.variableHelp)
                OutlinedTextField(description, { description = it.take(512) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(t.description) })
                OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t.value) })
                if (value.length > 4096 || value.any { it.isISOControl() }) Note(t.inputLimit, true) else Note(t.prompt)
                Note(t.local)
            }
        },
        confirmButton = { TextButton(enabled = !writing && !duplicate && variable.valid, onClick = { onSave(variable) }) {
            Text(L.common.save)
        } },
        dismissButton = { TextButton(onClick = onClose, enabled = !writing) { Text(L.common.cancel) } })
}

@Composable
private fun ColumnScope.CommandReview(
    item: QuickCommand, book: QuickLibrary, project: String, folder: String, activeFile: String?,
    onInsert: ((String) -> Boolean)?, onRun: ((String, RunCommand) -> Boolean)?,
    onEdit: () -> Unit, onClose: () -> Unit
) {
    val t = L.quick
    val parsed = remember(item) { checkNotNull(QuickTemplate.parse(item.body)) }
    val vars = remember(book, project) { book.variablesFor(project) }
    var values by remember(item) { mutableStateOf(parsed.names.associateWith { vars[it]?.value.orEmpty() }) }
    var changed by remember { mutableStateOf(false) }
    val terminal = onInsert != null
    val profile = RunConfiguration(name = item.name, command = item.body)
    val file = RunCommand.needsFile(profile)
    val insertable = !file && !item.body.contains("\${workspaceFolder}")
    val line = if (terminal && insertable) parsed.line(values) else null
    val command = if (!terminal) parsed.resolve(values, folder, activeFile) else null
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(item.name, style = MaterialTheme.typography.titleMedium)
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
            Text(item.body, Modifier.fillMaxWidth().padding(12.dp), fontFamily = FontFamily.Monospace)
        }
        if (file && activeFile != null) Note("${t.activeFile} · $activeFile")
        parsed.names.forEach { key ->
            val variable = vars[key]
            val value = values.getValue(key)
            val label = when {
                variable == null -> t.ask
                variable.project.isEmpty() -> L.common.global
                else -> t.project
            }
            OutlinedTextField(value, { values = values + (key to it) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("\$$key · $label") }, placeholder = { Text(t.ask) })
            if (value.length > 4096 || value.any { it.isISOControl() }) Note(t.inputLimit, true)
            variable?.description?.takeIf { it.isNotBlank() }?.let { Note(it) }
        }
        Note(if (terminal) t.terminalHint else t.runHint)
        if (terminal && line == null && values.values.none { it.isEmpty() }) Note(t.tooLong, true)
        if (!terminal && file && activeFile == null) Note(L.run.screen.checkRunProfile, true)
        if (!terminal && onRun == null) Note(t.noShell, true)
        if (changed) Note(t.changed, true)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f)) { Text(L.common.edit) }
        Button(onClick = {
            val ok = if (terminal && line != null) onInsert?.invoke(line)
                else if (command != null) onRun?.invoke(item.name, command) else false
            if (ok == true) onClose() else changed = true
        }, enabled = !changed && (line != null || command != null && onRun != null), modifier = Modifier.weight(1f)) {
            Text(if (terminal) t.insert else L.common.run)
        }
    }
}
