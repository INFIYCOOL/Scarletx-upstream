package ai.antigem.ui.settings

import ai.antigem.data.androiddev.BuildProfile
import ai.antigem.data.androiddev.BuildProfileWriter
import ai.antigem.data.androiddev.ToolEnvironment
import ai.antigem.i18n.L
import ai.antigem.ui.settings.search.searchableSetting
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ProfileEditor(
    profile: BuildProfile,
    env: ToolEnvironment,
    onSaved: (Boolean) -> Unit,
    readOnly: Boolean = false,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val t = L.androiddev.tools
    val available = profile.options.map { it.id }.toSet()
    var ids by remember(profile) { mutableStateOf(profile.saved) }
    var review by remember(ids) { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val missing = ids - available
    val clear = ids.isEmpty()
    val back = { if (!writing) { if (review) review = false else onClose() } }
    ToolDialog(if (review) t.profileReview else t.profile, back) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                ToolNote(profile.target.runtime)
                if (review) {
                    DetailLine("~/${profile.login}", "${profile.home}/.antigem-build-env.sh")
                    ToolNote(t.profileNote)
                    if (clear) ToolNote(t.profileReset)
                } else ToolNote(t.profileHint)
                if (ids.any { it.startsWith("ndk;") }) ToolNote(t.profileNdk)
            }
            if (!review && profile.options.isEmpty()) item { ToolNote(t.profileEmpty) }
            items(missing.toList()) { id ->
                TextButton(onClick = { ids = ids - id }) { Text("× $id · ${t.profileMissing}") }
            }
            items(profile.options.filter { !review || it.id in ids }, key = { it.id }) { tool ->
                val selected = tool.id in ids
                Surface(shape = RoundedCornerShape(14.dp), color = if (selected)
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)) {
                    Row((if (review) Modifier else Modifier.toggleable(selected, role = Role.Checkbox,
                        onValueChange = { ids = profile.toggle(ids, tool.id) })).fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!review) Checkbox(selected, onCheckedChange = null)
                        Column(Modifier.weight(1f)) {
                            val title = if (tool.id == "sdk") t.setupTarget else tool.id.replace(';', ' ')
                            Text(title, fontWeight = FontWeight.SemiBold)
                            ToolNote(tool.preview)
                            if (!review && tool.bin != null && env.paths.any { it.path == tool.bin }) ToolNote(t.profileCurrent)
                        }
                    }
                }
            }
            if (review && !clear) items((profile.saved - ids).toList()) { id -> ToolNote("− $id") }
        }
        if (failed) ToolNote(t.profileProblem, true)
        if (writing) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!review) {
            if (profile.saved.isNotEmpty()) TextButton(
                onClick = { ids = emptySet() },
                modifier = Modifier.searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.profileReset)
            ) { Text(t.profileReset) }
            Button(onClick = { review = true; failed = false }, enabled = ids != profile.saved && missing.isEmpty(),
                modifier = Modifier.fillMaxWidth().searchableSetting(SettingsSection.ANDROID_DEV, L.androiddev.tools.profileReview)) {
                Text(t.profileReview)
            }
        } else {
            Button(onClick = {
                writing = true
                scope.launch {
                    try {
                        val ok = BuildProfileWriter.apply(context, profile, ids)
                        if (ok) onSaved(clear) else failed = true
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                    finally { writing = false }
                }
            }, enabled = !readOnly && !writing, modifier = Modifier.fillMaxWidth().searchableSetting(
                SettingsSection.ANDROID_DEV, L.androiddev.tools.profileApply)) { Text(t.profileApply) }
            TextButton(onClick = back, enabled = !writing) { Text(L.common.cancel) }
        }
    }
}
