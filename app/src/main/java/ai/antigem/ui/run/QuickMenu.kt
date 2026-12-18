package ai.antigem.ui.run

import ai.antigem.data.ide.*
import ai.antigem.i18n.L
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal enum class QuickPage { Home, Favorites, Recent, Category, All, Variables, Settings }

internal class QuickNav(favorites: Boolean) {
    var page by mutableStateOf(if (favorites) QuickPage.Favorites else QuickPage.Home)
    var category by mutableStateOf("")
    var query by mutableStateOf("")
    var editor by mutableStateOf<QuickCommand?>(null)
    var review by mutableStateOf<QuickCommand?>(null)
    var peek by mutableStateOf<QuickCommand?>(null)
    var editVariable by mutableStateOf<QuickVariable?>(null)
    var editCategory by mutableStateOf<QuickCategory?>(null)
    var remove by mutableStateOf<QuickCommand?>(null)
    var removeVariable by mutableStateOf<QuickVariable?>(null)
    var restore by mutableStateOf<QuickCommand?>(null)

    fun open(next: QuickPage, id: String = "") {
        query = ""
        category = id
        page = next
    }

    fun add() {
        if (page == QuickPage.Variables) editVariable = QuickVariable("")
        else editor = QuickCommand(name = "", body = "", category = category.ifEmpty { "personal" },
            pinned = page == QuickPage.Favorites)
    }
}

internal val QuickIcon.image: ImageVector
    get() = when (this) {
        QuickIcon.Git -> Icons.Default.AccountTree
        QuickIcon.Server -> Icons.Default.Storage
        QuickIcon.Key -> Icons.Default.Key
        QuickIcon.Android -> Icons.Default.Android
        QuickIcon.Terminal -> Icons.Default.Terminal
        QuickIcon.Folder -> Icons.Default.Folder
        QuickIcon.Code -> Icons.Default.Code
        QuickIcon.Build -> Icons.Default.Build
        QuickIcon.Cloud -> Icons.Default.Cloud
        QuickIcon.Star -> Icons.Default.Star
    }

internal val QuickCategory.title: String
    get() = name.ifEmpty {
        when (id) {
            "git" -> L.quick.gitCategory
            "gitea" -> L.quick.giteaCategory
            "ssh" -> L.quick.sshCategory
            "android" -> L.quick.androidCategory
            "linux" -> L.quick.linuxCategory
            "files" -> L.quick.fileCategory
            "qnap" -> "QNAP"
            "docker" -> "Docker"
            "codex" -> "Codex CLI"
            "codex-chat" -> "Codex Chat"
            else -> L.quick.personalCategory
        }
    }

internal val QuickCommand.subtitle: String
    get() {
        description?.let { return it }
        if (QuickLibrary.examplesById[id]?.body != body) return ""
        val t = L.quick
        return when (id) {
            "status" -> t.descStatus
            "log" -> t.descLog
            "diff" -> t.descDiff
            "staged" -> t.descStaged
            "branches" -> t.descBranches
            "switch" -> t.descSwitch
            "add" -> t.descAdd
            "commit" -> t.descCommit
            "fetch" -> t.descFetch
            "pull" -> t.descPull
            "push" -> t.descPush
            "upstream" -> t.descUpstream
            "gradle" -> t.descGradle
            "pwd" -> t.descPwd
            "ls" -> t.descLs
            "remote-fetch" -> t.descFetchFrom
            "merge" -> t.descMerge
            "mirror-refs" -> t.descMirror
            "agent" -> t.descAgent
            "login" -> t.descLogin
            else -> exampleDescription(id)
        }
    }

@Composable
internal fun ColumnScope.QuickMenu(book: QuickLibrary, project: String, nav: QuickNav, writing: Boolean, save: (QuickLibrary) -> Unit) {
    val t = L.quick
    val page = nav.page
    val raw = nav.query.trim()
    val slash = if (page == QuickPage.Home || page == QuickPage.All)
        QuickSearch.parse(raw, book) else null
    val query = slash?.query ?: raw
    val commands = remember(book, project) { book.visible(project) }
    val recent = remember(book, project) { book.recentFor(project) }
    val categories = remember(book.categories) { book.categories.associateBy { it.id } }
    val favorites = commands.filter { it.pinned }
    val variables = book.variables.filter { (it.project.isEmpty() || it.project == project) &&
        (it.name + " " + it.description).contains(query, true) }
    val home = page == QuickPage.Home && query.isEmpty() && slash?.category.isNullOrEmpty() &&
        slash?.command.isNullOrEmpty()
    val matches = when (page) {
        QuickPage.Favorites -> favorites
        QuickPage.Recent -> recent
        QuickPage.Category -> commands.filter { it.category == nav.category }
        QuickPage.Variables -> emptyList()
        else -> when {
            slash == null -> commands
            slash.command.isNotEmpty() -> commands.filter { it.id == slash.command }
            slash.category.isNotEmpty() -> commands.filter { it.category == slash.category }
            else -> commands
        }
    }.let { source ->
        if (query.isEmpty()) source else source.filter { cmd ->
            listOf(cmd.name, cmd.body, cmd.subtitle, categories.getValue(cmd.category).title,
                cmd.alias.takeIf(String::isNotEmpty)?.let { "/$it" }.orEmpty()).any { it.contains(query, true) }
        }
    }
    var sorting by remember(page, nav.category, raw) { mutableStateOf(false) }
    val count = when {
        home -> book.categories.size
        page == QuickPage.Variables -> variables.size
        else -> matches.size
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(nav.query, { nav.query = it }, Modifier.weight(1f), singleLine = true,
            shape = RoundedCornerShape(16.dp),
            placeholder = { Text(L.common.search) }, leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = if (nav.query.isEmpty()) null else ({ IconButton(onClick = { nav.query = "" }) {
                Icon(Icons.Default.Close, L.common.clear)
            } }))
        if (page != QuickPage.Recent) TextButton(onClick = { sorting = true }, enabled = !writing && count > 1,
            modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.AutoMirrored.Filled.Sort, null)
            Spacer(Modifier.width(4.dp))
            Text(t.sortList)
        }
    }
    if (sorting) {
        fun applyOrder(next: QuickLibrary) {
            sorting = false
            save(next)
        }
        when {
            home -> QuickOrderDialog(t.categories, book.categories, { it.title }, { "" }, { sorting = false }) {
                applyOrder(book.copy(categories = book.categories.reorderVisible(it)))
            }
            page == QuickPage.Variables -> QuickOrderDialog(t.variables, variables, { it.name },
                { if (it.project.isEmpty()) L.common.global else t.project }, { sorting = false }) {
                applyOrder(book.copy(variables = book.variables.reorderVisible(it)))
            }
            else -> QuickOrderDialog(categories[nav.category]?.title ?: t.title, matches, { it.name },
                { it.body }, { sorting = false }) { applyOrder(book.orderCommands(it)) }
        }
    }
    key(page, nav.category, raw) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (book.largeTargets) 10.dp else 5.dp)) {
            if (home) {
                item { MenuEntry(Icons.Default.Star, t.favorites, favorites.size, book.largeTargets,
                    open = { nav.open(QuickPage.Favorites) }) }
                item { MenuEntry(Icons.Default.History, t.recent, recent.size, book.largeTargets,
                    open = { nav.open(QuickPage.Recent) }) }
                item { MenuEntry(Icons.AutoMirrored.Filled.List, t.allCommands, commands.size, book.largeTargets,
                    open = { nav.open(QuickPage.All) }) }
                item { MenuEntry(Icons.Default.DataObject, t.variables, variables.size, book.largeTargets,
                    open = { nav.open(QuickPage.Variables) }) }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.categories, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { nav.editCategory = QuickCategory(name = "", icon = QuickIcon.Folder) }) {
                            Icon(Icons.Default.Add, null)
                            Text(t.newCategory)
                        }
                    }
                    Note(t.holdCategory)
                    Note(t.aliasExample("/${book.searchAlias} push"))
                    book.categories.firstOrNull { it.shortcut.isEmpty() && it.name.isNotEmpty() }?.let {
                        Note(t.aliasCustom("/${book.searchAlias} " + RunCommand.quote("@" + it.name)))
                    }
                }
                items(book.categories, key = { it.id }) { category ->
                    MenuEntry(category.icon.image, category.title, commands.count { it.category == category.id },
                        book.largeTargets, open = { nav.open(QuickPage.Category, category.id) },
                        edit = { nav.editCategory = category },
                        shortcut = when {
                            category.shortcut.isNotEmpty() -> "/${category.shortcut}"
                            category.name.isNotEmpty() -> "/${book.searchAlias} " + RunCommand.quote("@" + category.name)
                            else -> null
                        })
                }
                item {
                    OutlinedButton(onClick = nav::add, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Default.Add, null)
                        Text(t.newCommand)
                    }
                }
            } else if (page == QuickPage.Variables) {
                item { Note(t.local) }
                if (variables.isEmpty()) item { Note(t.noItems) }
                items(variables, key = { it.project + "/" + it.name }) { item ->
                    QuickRow("\$${item.name}", item.description.ifBlank { if (item.value.isEmpty()) t.ask else "" },
                        item.project.isNotEmpty(), false, { nav.editVariable = item }) { close ->
                        DropdownMenuItem({ Text(L.common.edit) }, { close(); nav.editVariable = item })
                        DropdownMenuItem({ Text(L.common.delete) }, { close(); nav.removeVariable = item })
                    }
                }
            } else {
                item {
                    Note(when {
                        matches.isNotEmpty() -> t.holdCommand
                        query.isNotEmpty() -> t.noItems
                        page == QuickPage.Favorites -> t.addFavorite
                        page == QuickPage.Recent -> t.recentHint
                        else -> t.noItems
                    })
                }
                items(matches, key = { it.id }) { cmd ->
                    CommandRow(cmd, categories.getValue(cmd.category), book.largeTargets, nav) { close ->
                        DropdownMenuItem({ Text(L.common.edit) }, { close(); nav.editor = cmd })
                        DropdownMenuItem({ Text(if (cmd.pinned) t.unpin else t.pinned) },
                            { close(); save(book.put(cmd.copy(pinned = !cmd.pinned))) },
                            leadingIcon = { Icon(Icons.Default.Star, null) })
                        DropdownMenuItem({ Text(t.duplicate) }, {
                            close()
                            nav.editor = QuickCommand(name = "${cmd.name} · ${t.copySuffix}".take(128),
                                body = cmd.body, project = cmd.project, icon = cmd.icon,
                                category = cmd.category, description = cmd.subtitle)
                        })
                        QuickLibrary.examplesById[cmd.id]?.takeIf { it != cmd }?.let { original ->
                            DropdownMenuItem({ Text(t.restoreOne) }, { close(); nav.restore = original })
                        }
                        DropdownMenuItem({ Text(L.common.delete) }, { close(); nav.remove = cmd })
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuEntry(image: ImageVector, title: String, count: Int, large: Boolean, open: () -> Unit,
                      edit: (() -> Unit)? = null, shortcut: String? = null) {
    val shape = RoundedCornerShape(16.dp)
    val color = MaterialTheme.colorScheme
    Surface(color = if (edit == null) color.secondaryContainer else color.surfaceVariant, shape = shape) {
        Row(Modifier.fillMaxWidth().clip(shape).combinedClickable(role = Role.Button, onClick = open,
            onLongClick = edit, onLongClickLabel = if (edit == null) null else L.quick.editCategory)
            .heightIn(min = if (large) 68.dp else 56.dp).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(image, null, tint = color.primary)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (shortcut != null) Text(shortcut, style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace, color = color.primary)
            }
            Text(count.toString(), style = MaterialTheme.typography.labelLarge)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

@Composable
private fun CommandRow(
    item: QuickCommand, category: QuickCategory, large: Boolean, nav: QuickNav,
    menu: @Composable ColumnScope.(() -> Unit) -> Unit
) {
    val t = L.quick
    var expanded by remember { mutableStateOf(false) }
    val size = if (large) 60.dp else 48.dp
    val open = { nav.review = item }
    val edit = { nav.editor = item }
    val editable = Modifier.combinedClickable(role = Role.Button, onClick = open, onClickLabel = t.review,
        onLongClick = edit, onLongClickLabel = t.editCommand)
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.padding(vertical = 4.dp)) {
            Box(Modifier.size(size).then(editable), contentAlignment = Alignment.Center) {
                Icon((item.icon ?: category.icon).image, t.icon, tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().combinedClickable(role = Role.Button, onClick = open, onClickLabel = t.review,
                    onLongClickLabel = L.common.preview, onLongClick = { nav.peek = item })
                    .heightIn(min = size).padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (item.pinned) Icon(Icons.Default.Star, t.favorites, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(item.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        if (item.project.isNotEmpty()) Icon(Icons.Default.Folder, t.project, Modifier.size(18.dp))
                    }
                    if (item.alias.isNotEmpty()) Text("/${item.alias}" + if (item.direct) " · ${t.aliasDirectLabel}" else "",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        fontFamily = FontFamily.Monospace)
                    Text(item.body, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                val subtitle = item.subtitle
                if (subtitle.isNotBlank()) Box(Modifier.fillMaxWidth().then(editable).heightIn(min = size)
                    .padding(vertical = 4.dp), contentAlignment = Alignment.CenterStart) {
                    Text(subtitle, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Box {
                IconButton(modifier = Modifier.size(size), onClick = { expanded = true }) {
                    Icon(Icons.Default.MoreVert, L.common.more)
                }
                DropdownMenu(expanded, { expanded = false }) { menu { expanded = false } }
            }
        }
    }
}

@Composable
internal fun IconPicker(icon: QuickIcon?, update: (QuickIcon) -> Unit) {
    Text(L.quick.icon, style = MaterialTheme.typography.labelLarge)
    FlowRow {
        QuickIcon.entries.forEach { option ->
            IconToggleButton(checked = icon == option, onCheckedChange = { update(option) }) {
                Icon(option.image, option.name)
            }
        }
    }
}

@Composable
internal fun AliasField(label: String, alias: String, available: Boolean, change: (String) -> Unit) {
    val t = L.quick
    OutlinedTextField(alias, { change(it.removePrefix("/").lowercase()) }, modifier = Modifier.fillMaxWidth(),
        singleLine = true, label = { Text(label) }, prefix = { Text("/") },
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false),
        isError = !available)
    if (!available) Note(if (QuickAliases.valid(alias)) t.aliasTaken else t.aliasInvalid, true)
}

@Composable
internal fun CategoryEditor(
    item: QuickCategory, book: QuickLibrary, writing: Boolean, close: () -> Unit,
    save: (QuickCategory) -> Unit, delete: () -> Unit
) {
    val t = L.quick
    val existing = item in book.categories
    val initial = if (existing) item.title else ""
    var name by remember(item) { mutableStateOf(initial) }
    var icon by remember(item) { mutableStateOf(item.icon) }
    var custom by remember(item) { mutableStateOf(if (existing) item.shortcut else null) }
    val shortcut = custom ?: QuickAliases.suggest(name)
    val available = QuickAliases.available(book, shortcut, categoryId = item.id)
    val duplicate = book.categories.any { it.id != item.id && it.title.equals(name.trim(), true) }
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        AlertDialog(onDismissRequest = { confirm = false }, title = { Text(t.remove(item.title)) },
            text = { Text(t.moveOnDelete) },
            confirmButton = { TextButton(enabled = !writing, onClick = delete) { Text(L.common.delete) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(L.common.cancel) } })
        return
    }
    AlertDialog(onDismissRequest = close,
        title = { Text(if (existing) t.editCategory else t.newCategory) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it.take(64) }, singleLine = true, label = { Text(L.common.name) },
                    isError = duplicate)
                if (duplicate) Note(t.categoryTaken, true)
                AliasField(t.slashCategory, shortcut, available) { custom = it }
                if (available) Note(t.aliasFormat)
                if (shortcut != item.shortcut) Note(t.aliasTabs)
                IconPicker(icon) { icon = it }
                if (existing && QuickCategory.defaults.none { it.id == item.id }) {
                    TextButton(onClick = { confirm = true }) { Text(L.common.delete, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !writing && available && !duplicate && name.isNotBlank() && name.none { it.isISOControl() },
                onClick = { save(item.copy(name = if (name == initial) item.name else name.trim(), icon = icon,
                    shortcut = shortcut)) }) {
                Text(L.common.save)
            }
        },
        dismissButton = { TextButton(enabled = !writing, onClick = close) { Text(L.common.cancel) } })
}
