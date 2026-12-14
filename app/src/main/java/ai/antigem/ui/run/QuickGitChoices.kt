package ai.antigem.ui.run

import ai.antigem.data.daemon.GitApiClient
import ai.antigem.data.daemon.IdeDaemonManager
import ai.antigem.data.ide.QuickGitRefs
import ai.antigem.i18n.L
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun QuickChoice(title: String, choices: List<String>, current: String, select: (String) -> Unit) {
    if (choices.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(title, Modifier.weight(1f))
        Icon(Icons.Default.ArrowDropDown, null)
    }
    if (open) {
        var query by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { open = false }, title = { Text(title) },
            text = {
                Column {
                    if (choices.size > 6) OutlinedTextField(query, { query = it }, singleLine = true,
                        label = { Text(L.common.search) })
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        val matches = choices.filter { it.contains(query.trim(), true) }
                        if (matches.isEmpty()) item { Note(L.quick.noItems) }
                        items(matches) { choice ->
                            Row(Modifier.fillMaxWidth().clickable { open = false; select(choice) }.heightIn(min = 52.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(choice == current, onClick = null)
                                Text(choice, Modifier.padding(start = 10.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(L.common.cancel) } })
    }
}

/** Only composed on review of a Git placeholder. Never change cwd or start the bridge. */
@Composable
internal fun QuickGitChoices(
    folder: String, sessionFolder: (() -> String?)?, names: List<String>, values: Map<String, String>,
    change: (String, String) -> Unit
) {
    val t = L.quick
    val projects by IdeDaemonManager.projects.collectAsState()
    var path by remember { mutableStateOf(folder) }
    var requested by remember { mutableStateOf<String?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var edited by remember { mutableStateOf(false) }
    var refs by remember { mutableStateOf<QuickGitRefs?>(null) }
    var loading by remember { mutableStateOf(false) }
    var remote by remember { mutableStateOf("") }
    fun select(next: String, read: Boolean) {
        edited = true
        path = next
        remote = ""
        refs = null
        loading = false
        requested = if (read) path.trim().takeIf { it.isNotEmpty() } else null
        generation++
    }
    LaunchedEffect(Unit) {
        val cwd = withContext(Dispatchers.IO) { runCatching { sessionFolder?.invoke() }.getOrNull() }
        if (!edited) select(cwd?.takeIf { it.isNotBlank() } ?: folder, true)
    }
    LaunchedEffect(generation) {
        val dir = requested ?: return@LaunchedEffect
        loading = true
        refs = GitApiClient.quickRefs(dir)
        loading = false
    }
    Note(t.gitSourceHint)
    OutlinedTextField(path, { select(it, false) }, label = { Text(t.gitSource) },
        modifier = Modifier.fillMaxWidth(), singleLine = true)
    val options = (listOf(folder) + projects.map { it.path }).filter { it.isNotBlank() }.distinct()
    QuickChoice(t.chooseFolder, options, path) { select(it, true) }
    if (requested == null || refs == null && !loading) {
        TextButton(onClick = { select(path, true) }, enabled = path.isNotBlank()) { Text(t.loadRefs) }
    }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    else if (requested != null && refs == null) Note(t.gitMissing)
    refs?.let { git ->
        if ("BRANCH" in names) QuickChoice(t.selectBranch, git.local, values["BRANCH"].orEmpty()) {
            change("BRANCH", it)
        }
        if ("REMOTE" in names || "REMOTE_BRANCH" in names) {
            val current = values["REMOTE"] ?: remote
            QuickChoice(t.selectRemote, git.remotes, current) {
                if (current != it && "REMOTE_BRANCH" in names) change("REMOTE_BRANCH", "")
                if ("REMOTE" in names) change("REMOTE", it) else remote = it
            }
            if ("REMOTE_BRANCH" in names) {
                val choices = git.choices("REMOTE_BRANCH", current)
                QuickChoice(t.selectBranch, choices, values["REMOTE_BRANCH"].orEmpty()) {
                    change("REMOTE_BRANCH", it)
                }
                if (choices.isEmpty()) Note(t.noItems)
            }
        }
    }
}
