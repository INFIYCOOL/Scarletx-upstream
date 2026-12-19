package ai.antigem.ui.run

import ai.antigem.data.ide.*
import ai.antigem.i18n.L
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.text.selection.SelectionContainer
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shared by the terminal drawer, Run and the IDE. Never submits a line to the interactive shell. */
@Composable
internal fun QuickCommandsDialog(
    target: String,
    folder: String,
    activeFile: String? = null,
    terminal: String? = null,
    onInsert: ((String) -> Boolean)? = null,
    onRun: ((String, RunCommand) -> Boolean)? = null,
    startFavorites: Boolean = false,
    sessionFolder: (() -> String?)? = null,
    startSearch: String? = null,
    allowGitChoices: Boolean = true,
    onClose: () -> Unit
) = key(target, folder, activeFile) {
    val context = LocalContext.current
    val store = remember { QuickCommandStore(context.noBackupFilesDir) }
    val project = remember { QuickLibrary.scope(target, folder) }
    val scope = rememberCoroutineScope()
    val t = L.quick
    var library by remember { mutableStateOf<QuickLibrary?>(null) }
    var writing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val nav = remember(reload) { QuickNav(startFavorites) }
    val guest = target.startsWith("droidspaces:")

    LaunchedEffect(reload) {
        try {
            val loaded = store.load()
            if (startSearch != null) {
                val route = QuickSearch.parse(startSearch, loaded)
                if (route != null && route.category.isNotEmpty()) nav.open(QuickPage.Category, route.category)
                if (route != null && route.command.isNotEmpty() && route.query.isEmpty()) {
                    nav.review = loaded.visible(project).find { it.id == route.command }
                }
                nav.query = if (route == null || route.command.isNotEmpty()) startSearch.trim() else route.query
            }
            library = loaded
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failure = true }
    }
    fun save(after: QuickLibrary, replace: Boolean = false, done: () -> Unit = {}) {
        val before = library ?: return
        if (writing || failure) return
        writing = true
        scope.launch {
            try {
                library = store.save(before, after, replace)
                done()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failure = true }
            finally { writing = false }
        }
    }
    fun used(item: QuickCommand) {
        library = library?.used(item)
        // Finish only this short local write if inserting closes the dialog.
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                try { store.recordUse(item) } catch (_: Exception) { /* A successful paste must never be retried. */ }
            }
        }
    }
    fun back() {
        if (writing) return
        when {
            nav.editVariable != null -> nav.editVariable = null
            nav.editCategory != null -> nav.editCategory = null
            nav.editor != null -> nav.editor = null
            nav.review != null -> nav.review = null
            nav.page != QuickPage.Home -> nav.open(QuickPage.Home)
            nav.query.isNotEmpty() -> nav.query = ""
            else -> onClose()
        }
    }
    val runtime = when {
        guest -> L.droidspaces.title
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
                val editing = nav.editor
                val preview = nav.review
                val page = nav.page
                val listing = editing == null && preview == null
                val category = book?.categories?.find { it.id == nav.category }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::back, enabled = !writing) {
                        if (!listing || page != QuickPage.Home || nav.query.isNotEmpty())
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, L.common.back)
                        else Icon(Icons.Default.Close, L.common.close)
                    }
                    val title = when {
                        editing != null -> if (book?.commands?.any { it.id == editing.id } == true) t.editCommand else t.newCommand
                        preview != null -> t.review
                        page == QuickPage.Settings -> L.common.settings
                        page == QuickPage.Favorites -> t.favorites
                        page == QuickPage.Recent -> t.recent
                        page == QuickPage.All -> t.allCommands
                        page == QuickPage.Variables -> t.variables
                        category != null -> category.title
                        else -> t.title
                    }
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (listing && book != null && page != QuickPage.Settings) {
                        IconButton(enabled = !writing, onClick = nav::add) {
                            Icon(Icons.Default.Add, if (page == QuickPage.Variables) t.newVariable else t.newCommand)
                        }
                        if (page == QuickPage.Home) IconButton(enabled = !writing,
                            onClick = { nav.open(QuickPage.Settings) }) { Icon(Icons.Default.Settings, L.common.settings) }
                        if (category != null) IconButton(enabled = !writing,
                            onClick = { nav.editCategory = category }) { Icon(Icons.Default.Edit, t.editCategory) }
                    }
                }
                if (!listing || page != QuickPage.Home && page != QuickPage.Settings) Note(destination)
                if (writing || book == null && !failure) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (book != null) {
                    when {
                        editing != null -> CommandEditor(editing, book, project, writing,
                            onNewVariable = { nav.editVariable = QuickVariable("", project = it) },
                            onSave = { save(book.put(it)) { nav.editor = null } })
                        preview != null -> CommandReview(preview, book, project, folder, activeFile, onInsert, onRun, guest, allowGitChoices,
                            sessionFolder, writing, persist = { next, done -> save(next, done = done) },
                            onDirectChange = { enabled ->
                                val updated = preview.copy(direct = enabled)
                                save(book.put(updated)) {
                                    nav.review = updated
                                    Toast.makeText(context, t.aliasSaved, Toast.LENGTH_SHORT).show()
                                }
                            },
                            onEdit = { nav.review = null; nav.editor = preview },
                            onUsed = { used(preview) }, onClose = onClose)
                        page == QuickPage.Settings -> QuickMenuSettings(book, writing, { save(it) }) { newBook ->
                            save(newBook, replace = true) {
                                nav.open(QuickPage.Home)
                                Toast.makeText(context, t.importDone, Toast.LENGTH_SHORT).show()
                            }
                        }
                        else -> QuickMenu(book, project, nav, writing) { save(it) }
                    }
                    nav.editVariable?.let { item ->
                        VariableEditor(item, book, project, writing, ::back) { changed ->
                            save(changed) { nav.editVariable = null }
                        }
                    }
                    nav.editCategory?.let { category ->
                        CategoryEditor(category, book, writing, ::back, { changed ->
                            save(book.put(changed)) { nav.editCategory = null }
                        }, {
                            save(book.remove(category)) {
                                nav.editCategory = null
                                nav.open(QuickPage.Home)
                            }
                        })
                    }
                    nav.peek?.let { item ->
                        AlertDialog(onDismissRequest = { nav.peek = null }, title = { Text(L.common.preview) },
                            text = {
                                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(item.name, fontWeight = FontWeight.SemiBold)
                                    if (item.subtitle.isNotBlank()) Note(item.subtitle)
                                    SelectionContainer { Text(item.body, fontFamily = FontFamily.Monospace) }
                                }
                            },
                            confirmButton = { TextButton(onClick = { nav.peek = null; nav.review = item }) { Text(t.review) } },
                            dismissButton = { TextButton(onClick = { nav.peek = null }) { Text(L.common.close) } })
                    }
                    val cmd = nav.remove
                    val variable = nav.removeVariable
                    val original = nav.restore
                    if (cmd != null || variable != null || original != null) {
                        val clear = { nav.remove = null; nav.removeVariable = null; nav.restore = null }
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
                                        cmd != null -> book.remove(cmd)
                                        else -> book.copy(variables = book.variables - checkNotNull(variable))
                                    }
                                    save(changed, done = clear)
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
                    }) { Text(L.common.reload) } },
                    dismissButton = { TextButton(onClick = onClose) { Text(L.common.close) } })
            }
        }
    }
}

@Composable
internal fun QuickRow(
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
internal fun Note(text: String, error: Boolean = false) {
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
    var description by remember { mutableStateOf(item.subtitle) }
    var category by remember { mutableStateOf(item.category) }
    var icon by remember { mutableStateOf(item.icon) }
    var body by remember { mutableStateOf(TextFieldValue(item.body, TextRange(item.body.length))) }
    var scope by remember { mutableStateOf(item.project) }
    var alias by remember(item) { mutableStateOf(item.alias) }
    val available = QuickAliases.available(book, alias, commandId = item.id)
    val canRun = QuickAliases.canRun(item.copy(alias = alias, project = scope, body = body.text, category = category))
    // A changed target or command needs an explicit opt-in again.
    var direct by remember(item, alias, scope, body.text) {
        mutableStateOf(item.direct && alias == item.alias && scope == item.project && body.text == item.body)
    }
    val parsed = remember(body.text) { QuickTemplate.parse(body.text) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it.take(128) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(L.common.name) })
        OutlinedTextField(description, { description = it.take(512) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(t.description) })
        ScopeChoice(project, scope) { scope = it }
        OutlinedTextField(body, { if (it.text.length <= 16384) body = it }, Modifier.fillMaxWidth(),
            label = { Text(t.body) }, minLines = 4, maxLines = 10, textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
            isError = parsed == null && body.text.isNotBlank())
        if (parsed == null && body.text.isNotBlank()) Note(t.invalidCommand, true)
        AliasField(t.commandAlias, alias, available) { alias = it }
        if (alias.isNotEmpty() && available) {
            if (canRun) {
                Row(Modifier.fillMaxWidth().toggleable(direct, enabled = !writing, role = Role.Switch) { direct = it }
                    .heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t.aliasDirect, Modifier.weight(1f))
                    Switch(direct, onCheckedChange = null)
                }
                Note(if (direct) t.aliasWarning else t.aliasReview)
            } else Note(t.aliasLimited)
        }
        if (item.alias != alias || direct != item.direct) Note(t.aliasTabs)
        VariablePicker(book, project, onNew = { onNewVariable(scope) }) { variable ->
            val before = body.text.take(body.selection.min)
            val after = body.text.drop(body.selection.max)
            val inserted = before + (if (before.isNotEmpty() && !before.endsWith(" ")) " " else "") + variable.token
            body = TextFieldValue(inserted + (if (after.isNotEmpty() && after.first() !in " \n;|&") " " else "") + after,
                TextRange(inserted.length))
        }
        Note(t.syntax)
        val current = book.categories.first { it.id == category }
        var expanded by remember { mutableStateOf(false) }
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(current.icon.image, null)
                Text("${t.category} · ${current.title}", Modifier.weight(1f).padding(horizontal = 10.dp))
                Icon(Icons.Default.ArrowDropDown, null)
            }
            DropdownMenu(expanded, { expanded = false }) {
                book.categories.forEach { option ->
                    DropdownMenuItem({ Text(option.title) }, { expanded = false; category = option.id },
                        leadingIcon = { Icon(option.icon.image, null) })
                }
            }
        }
        IconPicker(icon) { icon = it }
        TextButton(onClick = { icon = null }, enabled = icon != null) { Text(t.inheritIcon) }
        Note(t.local)
    }
    Button(onClick = { onSave(item.copy(name = name.trim(), body = body.text, project = scope,
        description = if (description == item.subtitle) item.description else description.trim(),
        category = category, icon = icon, alias = alias, direct = canRun && direct)) },
        enabled = available && !writing && name.isNotBlank() && name.none { it.isISOControl() } && description.none { it.isISOControl() } && parsed != null,
        modifier = Modifier.fillMaxWidth()) { Text(L.common.save) }
}

@Composable
private fun VariableEditor(
    item: QuickVariable, book: QuickLibrary, project: String, writing: Boolean,
    onClose: () -> Unit, onSave: (QuickLibrary) -> Unit
) {
    val t = L.quick
    val existing = item in book.variables
    var name by remember { mutableStateOf(item.name) }
    var value by remember { mutableStateOf(item.value) }
    var description by remember { mutableStateOf(item.description) }
    var scope by remember { mutableStateOf(item.project) }
    val variable = QuickVariable(name, description, value, scope)
    val duplicate = book.variables.any { it != item && it.name == name && it.project == scope }
    val renamed = existing && name != item.name
    val result = remember(book, variable) {
        when {
            duplicate || !variable.valid -> null
            existing -> book.editVariable(item, variable)
            else -> book.put(variable)
        }
    }
    AlertDialog(onDismissRequest = onClose,
        title = { Text(if (existing) t.editVariable else t.newVariable) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!existing) ScopeChoice(project, scope) { scope = it }
                else Note(if (scope.isEmpty()) L.common.global else t.project)
                OutlinedTextField(name, { name = it.removePrefix("$").take(64) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(L.common.name) }, placeholder = { Text("MAIL") },
                    isError = duplicate || name.isNotEmpty() && !QuickTemplate.name.matches(name))
                if (duplicate) Note(t.invalidName, true) else if (!existing || renamed) Note(t.variableHelp)
                if (renamed && result != null) {
                    val count = book.commands.indices.count { book.commands[it] != result.commands[it] }
                    Note(t.renameCount(count.toString()))
                    if (book.commands.any { it.project.isEmpty() && item.token in it.body } &&
                        book.variables.any { it.project.isNotEmpty() && (it.name == item.name || it.name == name) }) {
                        Note(t.renameOverrides)
                    }
                } else if (renamed && !duplicate && variable.valid) Note(t.invalidCommand, true)
                OutlinedTextField(description, { description = it.take(512) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(t.description) })
                OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(t.value) })
                if (value.length > 4096 || value.any { it.isISOControl() }) Note(t.inputLimit, true) else Note(t.prompt)
                Note(t.local)
            }
        },
        confirmButton = { TextButton(enabled = !writing && result != null, onClick = { result?.let(onSave) }) {
            Text(L.common.save)
        } },
        dismissButton = { TextButton(onClick = onClose, enabled = !writing) { Text(L.common.cancel) } })
}

@Composable
private fun ColumnScope.CommandReview(
    item: QuickCommand, book: QuickLibrary, project: String, folder: String, activeFile: String?,
    onInsert: ((String) -> Boolean)?, onRun: ((String, RunCommand) -> Boolean)?,
    guest: Boolean, allowGitChoices: Boolean,
    sessionFolder: (() -> String?)?, writing: Boolean, persist: (QuickLibrary, () -> Unit) -> Unit,
    onDirectChange: (Boolean) -> Unit, onEdit: () -> Unit, onUsed: () -> Unit, onClose: () -> Unit
) {
    val context = LocalContext.current
    val t = L.quick
    val parsed = remember(item) { checkNotNull(QuickTemplate.parse(item.body)) }
    val vars = remember(book, project) { book.variablesFor(project) }
    var values by remember(item) { mutableStateOf(parsed.names.associateWith { vars[it]?.value.orEmpty() }) }
    var saving by remember(item) { mutableStateOf(emptyMap<String, String>()) }
    fun withDefaults(action: () -> Unit) {
        if (writing) return
        if (saving.isEmpty()) action() else {
            persist(book.rememberValues(project, values, saving)) {
                saving = emptyMap()
                action()
            }
        }
    }
    var changed by remember { mutableStateOf(false) }
    val terminal = onInsert != null
    val profile = RunConfiguration(name = item.name, command = item.body)
    val file = RunCommand.needsFile(profile)
    val insertable = !file && !item.body.contains("\${workspaceFolder}")
    val line = if ((terminal || item.chatOnly) && insertable) parsed.line(values) else null
    val command = if (!terminal && !item.chatOnly) parsed.resolve(values, folder, activeFile) else null
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(item.name, style = MaterialTheme.typography.titleMedium)
        if (item.subtitle.isNotBlank()) Note(item.subtitle)
        if (file && activeFile != null) Note("${t.activeFile} · $activeFile")
        if (allowGitChoices && (!guest || !terminal) && parsed.names.any { it in QuickGitRefs.keys }) {
            QuickGitChoices(folder, sessionFolder, parsed.names, values) { key, value ->
                values = values + (key to value)
            }
        }
        if (parsed.names.isNotEmpty()) Note(t.saveHint)
        parsed.names.forEach { key ->
            val variable = vars[key]
            val value = values.getValue(key)
            val label = when {
                variable == null -> t.ask
                variable.project.isEmpty() -> L.common.global
                else -> t.project
            }
            OutlinedTextField(value, { values = values + (key to it) }, Modifier.fillMaxWidth(), enabled = !writing, singleLine = true,
                label = { Text("\$$key · $label") }, placeholder = { Text(t.ask) })
            if (value.length > 4096 || value.any { it.isISOControl() }) Note(t.inputLimit, true)
            variable?.description?.takeIf { it.isNotBlank() }?.let { Note(it) }
                ?: variableHint(key)?.let { Note(it) }
            val destination = saving[key]
            val selected = destination != null
            val canChoose = project.isNotEmpty() && variable?.project.isNullOrEmpty()
            val replacing = variable != null && variable.value.isNotEmpty() &&
                (destination == null || destination == variable.project)
            Row(Modifier.fillMaxWidth().toggleable(selected, enabled = !writing, role = Role.Checkbox) {
                saving = if (it) saving + (key to (variable?.project ?: project)) else saving - key
            }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(selected, onCheckedChange = null, modifier = Modifier.padding(end = 10.dp))
                Text(if (replacing) t.replaceValue else t.rememberValue, style = MaterialTheme.typography.bodyMedium)
            }
            if (destination != null) {
                if (canChoose) ScopeChoice(project, destination) { saving = saving + (key to it) }
                else Note(if (destination.isEmpty()) L.common.global else t.project)
            }
        }
        Text(L.common.preview, style = MaterialTheme.typography.labelLarge)
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
            SelectionContainer {
                Text(line ?: command?.let { it.exports + it.executable } ?: item.body,
                    Modifier.fillMaxWidth().padding(12.dp), fontFamily = FontFamily.Monospace)
            }
        }
        // Only a deliberate tap can change future Bash tabs. Never submit the preview to the live shell.
        if (item.chatOnly) Note(if (terminal) t.codexChatHint else t.codexChatCopyHint)
        else if (guest && terminal) Note(L.droidspaces.preview)
        else if (terminal && item.alias.isNotEmpty()) {
            if (QuickAliases.canRun(item)) {
                Row(Modifier.fillMaxWidth().toggleable(item.direct, enabled = !writing, role = Role.Checkbox,
                    onValueChange = onDirectChange).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(item.direct, onCheckedChange = null, enabled = !writing, modifier = Modifier.padding(end = 10.dp))
                    Text(t.aliasSkipPrompt("/${item.alias}"), style = MaterialTheme.typography.bodyMedium)
                }
            } else Note(t.aliasLimited)
        }
        if (!item.chatOnly) Note(if (terminal) t.terminalHint else t.runHint)
        if (terminal && line == null && values.values.none { it.isEmpty() }) Note(t.tooLong, true)
        if (!terminal && file && activeFile == null) Note(L.run.screen.checkRunProfile, true)
        if (!terminal && !item.chatOnly && onRun == null) Note(t.noShell, true)
        if (changed) Note(t.changed, true)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(onClick = onEdit, enabled = !writing) { Icon(Icons.Default.Edit, L.common.edit) }
        val copy = line ?: command?.let { it.exports + it.executable }
        OutlinedButton(onClick = {
            if (copy != null) {
                val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return@OutlinedButton
                withDefaults {
                    clipboard.setPrimaryClip(ClipData.newPlainText(t.title, copy))
                    onUsed()
                    Toast.makeText(context, t.copied, Toast.LENGTH_SHORT).show()
                }
            }
        }, enabled = !writing && copy != null, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
            Text(L.common.copy)
        }
        if (terminal || !item.chatOnly) Button(onClick = {
            withDefaults {
                val ok = if (onInsert != null && line != null) onInsert(line)
                    else if (command != null) onRun?.invoke(item.name, command) else false
                if (ok == true) {
                    onUsed()
                    onClose()
                } else changed = true
            }
        }, enabled = !writing && !changed && (line != null || command != null && onRun != null),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
            Text(if (terminal) t.insert else L.common.run)
        }
    }
}
