package ai.antigem.ui.components

import ai.antigem.data.local.droidspaces.*
import ai.antigem.i18n.L
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun GuestOptionsDialog(
    guest: Droidspaces.Container, details: Droidspaces.Details?, share: ProjectsShare?, onClose: () -> Unit
) {
    val context = LocalContext.current
    val controller = remember(context, guest, share) { GuestController(context, guest, share) }
    GuestOptionsPanel(guest, share?.source, { controller.inspect() }, { opts ->
        if (details == null) null else Droidspaces().vitals(details, share, opts)
    }, controller::apply, onClose)
}

private enum class Section { HOME, SYSTEM, FOLDERS, STORAGE, PROCESSES }

@Composable
internal fun GuestOptionsPanel(
    guest: Droidspaces.Container,
    projects: String?,
    inspect: suspend () -> GuestOptions,
    observe: suspend (GuestOptions) -> GuestVitals?,
    apply: suspend (GuestAction, GuestOptions, GuestSettings, String) -> Unit,
    onClose: () -> Unit
) {
    val t = L.droidspaces
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf(Section.HOME) }
    var state by remember { mutableStateOf<GuestOptions?>(null) }
    var live by remember { mutableStateOf<GuestVitals?>(null) }
    var pending by remember { mutableStateOf<GuestAction?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf<GuestSettings?>(null) }
    val running = guest.pid != null

    fun update(action: GuestAction? = null, name: String = "") {
        if (working != null) return
        val before = state
        val settings = draft
        pending = null
        success = null
        failure = null
        working = when (action) {
            GuestAction.BACKUP, GuestAction.RESTORE -> t.optWorking
            else -> t.loading
        }
        scope.launch {
            try {
                if (action != null) {
                    apply(action, requireNotNull(before), requireNotNull(settings), name)
                    success = when (action) {
                        GuestAction.SAVE -> t.optSaved
                        GuestAction.BACKUP -> t.optBackedUp
                        GuestAction.RESTORE -> t.optRestored
                        GuestAction.DISCARD -> t.optDiscarded
                    }
                }
                val current = inspect()
                state = current
                draft = current.settings
                live = try {
                    observe(current)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A failed refresh must never leave the old confirmation enabled.
                state = null
                live = null
                draft = null
                failure = when ((e as? OptionFailure)?.reason) {
                    "invalid" -> t.optInvalid
                    "changed" -> t.changed
                    "damaged" -> t.optDamaged
                    "busy" -> t.optBusy
                    "space" -> t.optSpace
                    "unsupported" -> t.optUnsupported
                    else -> when ((e as? Droidspaces.Failure)?.problem) {
                        Droidspaces.Problem.WORKSPACE -> t.workspaceFailed
                        Droidspaces.Problem.CHANGED -> t.changed
                        Droidspaces.Problem.TIMEOUT -> t.timeout
                        Droidspaces.Problem.DENIED -> t.denied
                        else -> t.optFailed
                    }
                }
            } finally {
                working = null
            }
        }
    }

    fun navigate(next: Section) {
        draft = state?.settings
        success = null
        section = next
    }

    fun back() {
        if (working != null) return
        if (section == Section.HOME) onClose() else navigate(Section.HOME)
    }

    LaunchedEffect(guest) { update() }
    val current = state
    val edit = draft
    val action = pending
    if (action != null && current != null && edit != null) {
        ConfirmOptions(guest, current, edit, action, { pending = null }) { update(action, it) }
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val limit = LocalConfiguration.current.screenHeightDp.dp * .87f
        Surface(Modifier.widthIn(max = 540.dp).fillMaxWidth(.94f).heightIn(max = limit), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::back, enabled = working == null) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, L.common.back)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(when (section) {
                            Section.HOME -> t.containerOptions
                            Section.SYSTEM -> t.optSystem
                            Section.FOLDERS -> t.optFolders
                            Section.STORAGE -> t.optBackup
                            Section.PROCESSES -> t.optProcesses
                        }, style = MaterialTheme.typography.titleLarge)
                        Text("${guest.name} · ${if (running) t.running else t.stopped}",
                            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { update() }, enabled = working == null && (current == null || current.settings == edit)) {
                        Icon(Icons.Outlined.Refresh, L.common.refresh)
                    }
                }
                HorizontalDivider()
                success?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val task = working
                if (task != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(task)
                } else if (current != null && edit != null) {
                    val editable = !running && section in listOf(Section.SYSTEM, Section.FOLDERS)
                    key(section) {
                        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            when (section) {
                                Section.HOME -> OptionsOverview(guest, current, live, ::navigate)
                                Section.SYSTEM -> SystemOptions(current, edit, running) { draft = it }
                                Section.FOLDERS -> FolderOptions(current, edit, running, projects,
                                    "/home/${guest.managed?.id}/projects", live) { draft = it }
                                Section.STORAGE -> ImageOptions(current, running) { pending = it }
                                Section.PROCESSES -> {
                                    Text(t.optProcessesHint, style = MaterialTheme.typography.bodySmall)
                                    val procs = live?.processes.orEmpty()
                                    if (procs.isEmpty()) Text(t.optNoVitals)
                                    else for (proc in procs) Metric(proc.substringAfter(' ').trim(), proc.substringBefore(' '))
                                }
                            }
                        }
                    }
                    if (editable) {
                        Button(onClick = { pending = GuestAction.SAVE }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            enabled = edit != current.settings && edit.valid(current)) { Text(L.common.save) }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionsOverview(guest: Droidspaces.Container, state: GuestOptions, live: GuestVitals?, navigate: (Section) -> Unit) {
    val t = L.droidspaces
    val settings = state.settings
    val running = guest.pid != null
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${guest.managed?.label} · systemd · NAT", style = MaterialTheme.typography.titleMedium)
            Text(if (state.isolated) t.unprivileged else t.privilegedType, style = MaterialTheme.typography.bodySmall)
            if (!running && state.image > 0) {
                HorizontalDivider()
                Metric(t.optUsage, storage(state.allocated))
                Metric(t.optCapacity, storage(state.image))
            }
            if (running) {
                HorizontalDivider()
                if (live == null) Text(t.optNoVitals) else {
                    Metric("PID ${guest.pid}", live.initState ?: "—")
                    Metric(t.optSince, live.uptime)
                    Metric(t.optAddress, live.ip)
                    live.ramKb?.let { Metric("RAM", storage(it * 1024)) }
                    live.limitKb?.let { Metric(t.optLimit, if (it == 0L) t.optUnlimited else storage(it * 1024)) }
                    live.cpuPermill?.let { Metric("CPU", "%.1f %%".format(it / 10.0)) }
                    live.freeKb?.let { Metric(t.optLinuxFree, storage(it * 1024)) }
                }
            }
        }
    }
    MenuRow(Icons.Outlined.Tune, t.optSystem, settings.hostname) { navigate(Section.SYSTEM) }
    MenuRow(Icons.Outlined.Folder, t.optFolders, (listOf("~/projects") +
        settings.shares.map { GuestSettings.mount(it) }).joinToString(" · ")) { navigate(Section.FOLDERS) }
    MenuRow(Icons.Outlined.Backup, t.optBackup, if (state.image == 0L) t.diskSize
        else "${t.optUsage} · ${storage(state.allocated)}") { navigate(Section.STORAGE) }
    if (running) MenuRow(Icons.Outlined.Memory, t.optProcesses, "PID · systemd") { navigate(Section.PROCESSES) }
    Text(t.packagePath, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, hint: String, click: () -> Unit) {
    OutlinedCard(onClick = click, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(hint, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Outlined.ChevronRight, null)
        }
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value.ifBlank { "—" }, style = MaterialTheme.typography.labelLarge)
    }
}

private fun storage(bytes: Long): String = if (bytes >= 1L shl 30) "%.2f GiB".format(bytes / 1073741824.0)
    else "%.1f MiB".format(bytes / 1048576.0)

@Composable
private fun SystemOptions(state: GuestOptions, edit: GuestSettings, running: Boolean, change: (GuestSettings) -> Unit) {
    val t = L.droidspaces
    Text(if (running) t.optOffline else t.optNext, color = MaterialTheme.colorScheme.primary)
    OutlinedTextField(edit.hostname, { change(edit.copy(hostname = it)) },
        readOnly = running, modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t.optHostname) }, isError = !GuestSettings.host.matches(edit.hostname),
        supportingText = { Text(t.optHostHint) })
    OutlinedTextField(edit.dns, { change(edit.copy(dns = it.split(',').joinToString(",") { part -> part.trim() })) },
        readOnly = running, modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(t.optDns) }, placeholder = { Text(t.optDefault) },
        isError = !GuestSettings.validDns(edit.dns), supportingText = { Text(t.optDnsHint) })
    if (state.hasMemory || state.settings.memoryMiB != 0L) {
        OutlinedTextField(edit.memoryMiB.takeUnless { it == 0L }?.toString().orEmpty(), {
            if (it.isEmpty() || it.matches(Regex("[1-9][0-9]{0,4}")))
                change(edit.copy(memoryMiB = it.toLongOrNull() ?: 0))
        }, readOnly = running || !state.hasMemory, modifier = Modifier.fillMaxWidth(), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text(t.optMemory) }, placeholder = { Text(t.optUnlimited) },
            isError = edit.memoryMiB != 0L && edit.memoryMiB !in 256L..65536L,
            supportingText = { Text(t.optMemoryHint) })
    }
    if (!state.hasMemory) Text(t.optNoMemory)
}

@Composable
private fun FolderOptions(
    state: GuestOptions, edit: GuestSettings, running: Boolean, projects: String?,
    target: String, live: GuestVitals?, change: (GuestSettings) -> Unit
) {
    val t = L.droidspaces
    Text(if (running) t.optOffline else t.optNext, color = MaterialTheme.colorScheme.primary)
    Text(target, style = MaterialTheme.typography.titleMedium)
    projects?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    Text(t.optProjectHint)
    if (running) Access(live, target)
    HorizontalDivider()
    Text("Android · ${t.optReadOnly}", style = MaterialTheme.typography.titleMedium)
    Text(t.optAndroidHint, style = MaterialTheme.typography.bodySmall)
    if (edit.shares.isEmpty()) Text(t.optNoFolders)
    for (folder in GuestSettings.folders) {
        val checked = folder in edit.shares
        val path = GuestSettings.mount(folder)
        val available = folder in state.available
        if (!checked && (!available || running)) continue
        if (running) {
            Text(path, style = MaterialTheme.typography.titleSmall)
            Access(live, path)
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .toggleable(checked, role = Role.Checkbox) { change(edit.withFolder(folder, it)) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Checkbox(checked, onCheckedChange = null)
                Column(Modifier.weight(1f)) {
                    Text(path)
                    Text(if (folder == "sdcard") "/storage/emulated/0" else "/storage/emulated/0/$folder",
                        style = MaterialTheme.typography.bodySmall)
                    if (!available) Text(t.optUnavailable, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun Access(live: GuestVitals?, path: String) {
    val t = L.droidspaces
    val value = when (live?.access?.get(path)) {
        "rw" -> t.optReadWrite
        "ro" -> t.optReadOnly
        "absent" -> t.optMissing
        "denied" -> t.optNoRead
        else -> null
    }
    if (value == null) Text(t.optNoVitals) else Metric(t.optAccess, value)
}

@Composable
private fun ImageOptions(state: GuestOptions, running: Boolean, choose: (GuestAction) -> Unit) {
    val t = L.droidspaces
    Metric(t.optFree, storage(state.free))
    if (state.image <= 0L) {
        Text(t.optNoImage)
        return
    }
    Metric(t.optUsage, storage(state.allocated))
    Metric(t.optCapacity, storage(state.image))
    LinearProgressIndicator(progress = { (state.allocated.toFloat() / state.image).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth())
    HorizontalDivider()
    val exists = state.saved > 0L
    if (exists) {
        Text(t.optLast, style = MaterialTheme.typography.titleMedium)
        Text(DateFormat.getDateTimeInstance().format(Date(state.saved * 1000)))
        Metric(t.optUsage, storage(state.backup))
    } else Text(t.optNoBackup, style = MaterialTheme.typography.titleMedium)
    Text(t.optBackupHint)
    if (running) {
        Text(t.optOffline, color = MaterialTheme.colorScheme.primary)
        return
    }
    val width = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    Button(modifier = width, onClick = { choose(GuestAction.BACKUP) }) { Text(if (exists) t.optReplace else t.optCreate) }
    if (exists) {
        OutlinedButton(modifier = width, onClick = { choose(GuestAction.RESTORE) }) { Text(t.optRestore) }
        TextButton(modifier = width, onClick = { choose(GuestAction.DISCARD) }) {
            Text(t.optDiscard, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ConfirmOptions(
    guest: Droidspaces.Container, state: GuestOptions, edit: GuestSettings, action: GuestAction,
    dismiss: () -> Unit, confirm: (String) -> Unit
) {
    val t = L.droidspaces
    val label = when (action) {
        GuestAction.BACKUP -> if (state.saved > 0L) t.optReplace else t.optCreate
        GuestAction.RESTORE -> t.optRestore
        GuestAction.DISCARD -> t.optDiscard
        GuestAction.SAVE -> L.common.save
    }
    var name by remember(guest, action) { mutableStateOf("") }
    AlertDialog(onDismissRequest = dismiss, title = { Text(label) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(guest.name, style = MaterialTheme.typography.titleMedium)
            when (action) {
                GuestAction.SAVE -> {
                    Text(t.optApplyHint)
                    if (edit.hostname != state.settings.hostname) Text("${t.optHostname} · ${edit.hostname}")
                    if (edit.dns != state.settings.dns) Text("DNS · ${edit.dns.ifBlank { t.optDefault }}")
                    if (edit.memoryMiB != state.settings.memoryMiB)
                        Text("RAM · " + if (edit.memoryMiB == 0L) t.optUnlimited else "${edit.memoryMiB} MiB")
                    if (edit.shares != state.settings.shares)
                        Text(edit.shares.joinToString("\n") { GuestSettings.mount(it) }.ifBlank { t.optNoFolders })
                }
                GuestAction.BACKUP -> Text(if (state.saved > 0L) t.optOverwrite else t.optBackupHint)
                GuestAction.RESTORE -> Text(t.optRestoreHint)
                GuestAction.DISCARD -> Text(t.optDeleteHint)
            }
            if (state.needsName(action)) OutlinedTextField(name, { name = it.take(64) }, singleLine = true,
                label = { Text(t.optConfirmName) })
        }
    }, confirmButton = {
        Button(onClick = { confirm(name) }, enabled = state.allows(action, name, guest)) { Text(label) }
    }, dismissButton = { TextButton(onClick = dismiss) { Text(L.common.cancel) } })
}
