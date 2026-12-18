package ai.antigem.ui.components

import ai.antigem.data.local.droidspaces.*
import ai.antigem.i18n.L
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

@Composable
internal fun RootfsCatalogDialog(status: EngineStatus, installed: Set<String>, onClose: () -> Unit,
                                onInstall: (RootfsImage, String, Int, Boolean) -> Unit) {
    val context = LocalContext.current
    val t = L.droidspaces
    val store = remember(context) { RootfsSources(context) }
    var sources by remember { mutableStateOf(store.all()) }
    var editing by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<RootfsImage?>(null) }
    var active by remember { mutableStateOf<RootfsSource?>(null) }
    var query by remember { mutableStateOf("") }
    var compatible by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    val results = remember(sources, refresh) { mutableStateMapOf<RootfsSource, List<RootfsImage>?>() }
    // Never block a working source on another network request.
    LaunchedEffect(sources, refresh) {
        for (source in sources) launch { results[source] = RootfsCatalog.fetch(source) }
    }
    if (editing) RepositoryManager(sources, onClose = { editing = false }) { updated ->
        store.save(updated)
        sources = updated
        if (active !in updated) active = null
    }
    chosen?.let { image ->
        UbuntuSetupDialog(status, image, installed, onClose = { chosen = null }) { name, size, privileged ->
            onInstall(image, name, size, privileged)
        }
    }
    val visible = sources.filter { active == null || active == it }
    val pending = visible.any { !results.containsKey(it) }
    val failures = visible.filter { results.containsKey(it) && results[it] == null }
    val all = visible.flatMap { results[it].orEmpty() }
    val images = all.filter { image ->
        (!compatible || image.supported) && listOf(image.name, image.description, image.source.name, image.date,
            image.system?.label.orEmpty()).any { it.contains(query.trim(), true) }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 600.dp).fillMaxWidth(.96f).fillMaxHeight(.92f), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, L.common.back) }
                    Text(t.createGuest, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = { refresh++ }) { Icon(Icons.Outlined.Refresh, t.refresh) }
                }
                OutlinedTextField(query, { query = it }, singleLine = true, label = { Text(t.searchImages) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = active == null, onClick = { active = null }, label = { Text(t.allSources) })
                    for (source in sources) FilterChip(selected = active == source, onClick = { active = source },
                        label = { Text(source.name) })
                }
                if (pending) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(compatible, role = Role.Checkbox) { compatible = it },
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(compatible, onCheckedChange = null)
                            Text(t.onlyCompatible, Modifier.padding(horizontal = 8.dp).weight(1f))
                            Text("${images.size} / ${all.size}", style = MaterialTheme.typography.labelLarge)
                        }
                        Text(t.supportedSystems, style = MaterialTheme.typography.bodySmall)
                    }
                    items(failures) { source ->
                        Text("${source.name} · ${t.sourceFailed}", color = MaterialTheme.colorScheme.error)
                    }
                    if (images.isEmpty() && !pending) item { Text(t.noImages) }
                    if (RootfsSource.official in failures) item {
                        OutlinedButton(onClick = { chosen = RootfsImage.fallback }, modifier = Modifier.fillMaxWidth()) {
                            Text(t.fallbackImage)
                        }
                    }
                    items(images, key = { "${it.source.url}\n${it.url}" }) { image ->
                        OutlinedCard(enabled = image.supported, onClick = { chosen = image },
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(image.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                    if (image.supported) Icon(Icons.Outlined.ChevronRight, null)
                                }
                                Text(image.summary(), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary)
                                if (image.description.isNotBlank()) Text(image.description, maxLines = 3,
                                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                if (!image.supported) Text(if (!image.verifiedMetadata) t.noDigest else t.unsupportedSystem,
                                    style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                OutlinedButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                    Icon(Icons.Outlined.Settings, null)
                    Text(t.repositories, Modifier.padding(start = 10.dp))
                }
            }
        }
    }
}

internal fun RootfsImage.summary() = listOf(source.name, "ARM64", date,
    if (bytes > 0) "${(bytes - 1) / 1_048_576 + 1} MiB" else "").filter { it.isNotBlank() }.joinToString(" · ")

@Composable
private fun RepositoryManager(sources: List<RootfsSource>, onClose: () -> Unit, update: (List<RootfsSource>) -> Unit) {
    val t = L.droidspaces
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val candidate = runCatching { RootfsSource(name.trim(), url.trim()) }.getOrNull()
    val duplicate = candidate != null && sources.any { it.name.equals(candidate.name, true) || it.url == candidate.url }
    AlertDialog(onDismissRequest = onClose, title = { Text(t.repositories) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (source in sources) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(source.name, style = MaterialTheme.typography.titleSmall)
                        SelectionContainer { Text(source.url, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (source !in RootfsSource.defaults) IconButton(onClick = { update(sources - source) }) {
                        Icon(Icons.Outlined.DeleteOutline, "${t.removeSource} · ${source.name}")
                    }
                }
                HorizontalDivider()
            }
            Text(t.repositoryHint, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(t.repositoryName) })
            OutlinedTextField(url, { url = it }, singleLine = true, label = { Text("https://…/rootfs.json") },
                isError = url.isNotBlank() && !RootfsSource.https(url.trim()))
            if (duplicate) Text(t.duplicateSource, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        Button(enabled = candidate != null && !duplicate, onClick = {
            update(sources + requireNotNull(candidate))
            onClose()
        }) { Text(t.addSource) }
    }, dismissButton = { TextButton(onClick = onClose) { Text(L.common.close) } })
}
