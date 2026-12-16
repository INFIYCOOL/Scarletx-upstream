package ai.antigem.ui.run

import ai.antigem.data.ide.*
import ai.antigem.i18n.L
import ai.antigem.ui.components.rememberFilePickerLauncher
import android.net.Uri
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ColumnScope.QuickMenuSettings(
    book: QuickLibrary, writing: Boolean, save: (QuickLibrary) -> Unit, replace: (QuickLibrary) -> Unit
) {
    val context = LocalContext.current
    val t = L.quick
    val scope = rememberCoroutineScope()
    var includeValues by remember { mutableStateOf(false) }
    var candidate by remember { mutableStateOf<QuickLibrary?>(null) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val enabled = !working && !writing
    var searchAlias by remember(book.searchAlias) { mutableStateOf(book.searchAlias) }
    val available = QuickAliases.available(book, searchAlias, search = true)

    fun transfer(uri: Uri?, format: QuickFormat?) {
        if (uri == null || !enabled) return
        val withValues = includeValues
        includeValues = false
        error = null
        working = true
        scope.launch {
            try {
                val resolver = context.contentResolver
                if (format == null) {
                    candidate = withContext(Dispatchers.IO) {
                        checkNotNull(resolver.openInputStream(uri)).use(QuickArchive::read)
                    }
                } else {
                    withContext(Dispatchers.IO) {
                        val bytes = QuickArchive.export(book, format, withValues)
                        checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                    }
                    Toast.makeText(context, t.exportDone, Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = if (format == null) t.fileError else t.exportError
            } finally {
                working = false
            }
        }
    }

    val picker = rememberFilePickerLauncher(ActivityResultContracts.OpenDocument()) { transfer(it, null) }
    val json = rememberFilePickerLauncher(ActivityResultContracts.CreateDocument(QuickFormat.JSON.mime)) {
        transfer(it, QuickFormat.JSON)
    }
    val xml = rememberFilePickerLauncher(ActivityResultContracts.CreateDocument(QuickFormat.XML.mime)) {
        transfer(it, QuickFormat.XML)
    }

    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().toggleable(book.largeTargets, enabled, Role.Switch) {
            save(book.copy(largeTargets = it))
        }.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(t.larger, style = MaterialTheme.typography.titleMedium)
                Note(t.largerHint)
            }
            Switch(checked = book.largeTargets, onCheckedChange = null, enabled = enabled)
        }
        HorizontalDivider()
        AliasField(t.slashSearch, searchAlias, available) { searchAlias = it }
        Note(t.aliasTabs)
        if (searchAlias != book.searchAlias) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ searchAlias = book.searchAlias }, enabled = enabled) { Text(L.common.cancel) }
                Button({ save(book.copy(searchAlias = searchAlias)) }, enabled = enabled && available) { Text(L.common.save) }
            }
        }
        HorizontalDivider()
        Text(t.backup, style = MaterialTheme.typography.titleMedium)
        Note(t.exportHint)
        Row(Modifier.fillMaxWidth().toggleable(includeValues, enabled, Role.Checkbox) {
            includeValues = it
        }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = includeValues, onCheckedChange = null, enabled = enabled)
            Text(t.includeValues, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { json.launch("AntiGem-Commands.json") }, enabled = enabled,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("JSON · ${t.exportMenu}") }
            OutlinedButton(onClick = { xml.launch("AntiGem-Commands.xml") }, enabled = enabled,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("XML · ${t.exportMenu}") }
        }
        Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t.importMenu) }
        if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Note(it, true) }
        HorizontalDivider()
        TextButton(onClick = { save(book.copy(recent = emptyList())) }, enabled = enabled && book.recent.isNotEmpty()) {
            Text(t.clearHistory)
        }
        val restored = remember(book) { book.addMissing() }
        TextButton(onClick = { save(restored) }, enabled = enabled && restored != book) { Text(t.restore) }
    }

    candidate?.let { menu ->
        AlertDialog(onDismissRequest = { if (!writing) candidate = null },
            title = { Text(t.importReview) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${t.categories} · ${menu.categories.size}")
                    Text("${t.commands} · ${menu.commands.size}")
                    Text("${t.variables} · ${menu.variables.size}")
                    Text(t.replaceHint)
                    Text(t.aliasImport)
                }
            },
            confirmButton = { TextButton(onClick = { replace(menu) }, enabled = enabled) { Text(t.replaceMenu) } },
            dismissButton = { TextButton(onClick = { candidate = null }, enabled = enabled) { Text(L.common.cancel) } })
    }
}
