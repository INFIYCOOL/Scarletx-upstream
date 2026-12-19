package ai.antigem.ui.settings

import ai.antigem.BuildConfig
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.LocalPtySession
import ai.antigem.data.local.chroot.ChrootInstall
import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.local.droidspaces.*
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.i18n.L
import ai.antigem.ui.components.SudoTerminal
import ai.antigem.ui.settings.chroot.ChrootTaskDialog
import ai.antigem.ui.settings.search.SearchableSetting
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Installation selection is ephemeral and independent of the workspace, terminal and phone default. */
@Composable
internal fun PackageCenter(cardBg: Color, cardBorder: BorderStroke, onOpenAdbConnect: () -> Unit,
                           onOpenPlugins: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val t = L.droidspaces
    if (AuthPreferences.currentRemoteMode) {
        val server = LinuxRuntime.current()
        var adb by remember(server) { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ToolNote(t.remoteDefault)
            if (server is LinuxRuntime.Remote) {
                val title = "${L.common.server} · ADB"
                PackageRowCard(title, L.settings.adbConnect.installAdb, true) { adb = true }
                if (adb) ToolDialog(title, { adb = false }) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        AdbPackageSetup(server, cardBg, cardBorder)
                    }
                }
            }
        }
        return
    }
    val installs by ChrootManager.installs.collectAsState()
    val path by ChrootManager.activePath.collectAsState()
    val phone = remember(path, installs) { LinuxRuntime.phone(context) }
    val workspace by GuestIde.active.collectAsState()
    val engine = remember { Engine(context) }
    val client = remember { Droidspaces() }
    val guests = remember { PackageGuests(client) { engine.status().projects } }
    val scope = rememberCoroutineScope()
    val showGuests = BuildConfig.HAS_CHROOT && BuildConfig.TARGET_ABI == "arm64"
    var refresh by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf(emptyList<Droidspaces.Container>()) }
    var share by remember { mutableStateOf<ProjectsShare?>(null) }
    var loading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<LinuxRuntime?>(null) }
    var confirm by remember { mutableStateOf<Droidspaces.Container?>(null) }
    var destination by remember { mutableStateOf<GuestTools?>(null) }
    var terminal by remember { mutableStateOf<Pair<String, LocalPtySession>?>(null) }

    fun message(error: Exception) = when ((error as? Droidspaces.Failure)?.problem) {
        Droidspaces.Problem.MISSING -> t.missing
        Droidspaces.Problem.OUTDATED -> t.updateHint
        Droidspaces.Problem.UNBUNDLED -> t.unbundled
        Droidspaces.Problem.DENIED -> t.denied
        Droidspaces.Problem.START_FAILED -> t.startFailed
        Droidspaces.Problem.WORKSPACE -> t.workspaceFailed
        Droidspaces.Problem.CHANGED -> t.packageChanged
        else -> t.failed
    }

    LaunchedEffect(refresh, path, installs) {
        rows = emptyList()
        share = null
        if (!showGuests || (installs.isEmpty() && refresh == 0)) return@LaunchedEffect
        loading = true
        problem = null
        try {
            share = engine.status().projects
            rows = client.containers().filter { it.managed != null }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { problem = message(e) }
        finally { loading = false }
    }

    fun perform(block: suspend () -> Unit) {
        if (opening || loading || AuthPreferences.currentRemoteMode) return
        opening = true
        problem = null
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { problem = message(e) }
            finally { opening = false }
        }
    }

    fun open(row: Droidspaces.Container, start: Boolean) {
        val expected = share
        perform {
            val tools = guests.open(row, start, expected)
            rows = rows.map { if (it == row) tools.guest.container else it }
            destination = tools
            selected = tools.guest
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SearchableSetting(SettingsSection.ANDROID_DEV, L.droidspaces.packages, hint = L.droidspaces.packageHint,
            keywords = "Android Development Linux apt Debian Ubuntu Docker SDK NDK JDK CMake Flutter REA adb install update upgrade") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t.chooseSystem, style = MaterialTheme.typography.titleLarge)
                ToolNote(t.packageIntro)
            }
        }
        PackageTargets(phone, installs, if (showGuests) rows else null, workspace?.target,
            opening, loading, problem, { refresh++ }, { selected = it }) {
            if (it.pid == null) confirm = it else open(it, false)
        }
    }
    confirm?.let { row ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text(row.name) },
            text = { Text(t.packageStart) },
            confirmButton = { Button(onClick = { confirm = null; open(row, true) }) { Text(t.start) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(L.common.cancel) } })
    }
    selected?.let { target ->
        key(target) {
            val guest = destination?.takeIf { it.guest == target }
            val local = target == phone
            val chroot = (target as? LinuxRuntime.Ubuntu)?.install
            val pinned = if (!local && chroot != null) ChrootTools(chroot) else null
            val valid = when (target) {
                is LinuxRuntime.Guest -> guest != null && guest.share == share
                is LinuxRuntime.Ubuntu -> target.install in installs && local == (target == LinuxRuntime.current())
                LinuxRuntime.Termux -> local
                is LinuxRuntime.Remote -> false
            }
            val close = { selected = null; destination = null }
            if (!valid) {
                AlertDialog(onDismissRequest = close, text = { Text(t.packageChanged) },
                    confirmButton = { TextButton(onClick = close) { Text(L.common.close) } })
            } else {
                val tools = guest ?: pinned?.takeIf { it.eligible(installs, (phone as? LinuxRuntime.Ubuntu)?.install) }
                LinuxPackagesDialog(target, local, tools != null || local, onGuestRequest = { plan ->
                    val current = requireNotNull(guest)
                    perform {
                        val args = guests.prepare(current, plan)
                        check(!AuthPreferences.currentRemoteMode)
                        terminal = current.guest.container.name to LocalPtySession(
                            id = "ds-packages-${UUID.randomUUID()}", initialTitle = t.packages,
                            context = context, rawShellArgs = args, preparedForChroot = true, showExitNotice = false)
                    }
                }, onClose = close, buildTools = { done ->
                    if (tools != null) GuestToolsDialog(tools, onClose = done)
                    else if (local) ToolDialog(t.androidTools, done) {
                        AndroidDevScreen(target, cardBg, cardBorder, onOpenAdbConnect, onOpenPlugins)
                    }
                })
            }
        }
    }
    terminal?.let { (name, session) ->
        SudoTerminal(session, name) { terminal = null }
    }
    ChrootTaskDialog()
}

/** Rendering the picker has no side effects. In particular it never starts a stopped guest. */
@Composable
internal fun PackageTargets(phone: LinuxRuntime, installs: List<ChrootInstall>, rows: List<Droidspaces.Container>?,
                            workspace: LinuxRuntime.Guest?, opening: Boolean, loading: Boolean, problem: String?,
                            onRefresh: () -> Unit, onLocal: (LinuxRuntime) -> Unit, onGuest: (Droidspaces.Container) -> Unit) {
    val t = L.droidspaces
    Text("AntiGem Linux", style = MaterialTheme.typography.titleMedium)
    if (phone == LinuxRuntime.Termux) {
        PackageRowCard(L.common.termux, "PRoot · ${t.phoneDefault}", !opening) { onLocal(phone) }
    }
    for (install in installs) {
        val runtime = LinuxRuntime.Ubuntu(install)
        val label = if (phone == runtime) "${install.name} · ${t.phoneDefault}" else install.name
        PackageRowCard(label, "${install.user} · ${install.path}", !opening) { onLocal(runtime) }
    }
    if (rows == null) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Droidspaces", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        IconButton(onClick = onRefresh, enabled = !loading && !opening) { Icon(Icons.Outlined.Refresh, t.refresh) }
    }
    when {
        loading || opening -> LinearProgressIndicator(Modifier.fillMaxWidth())
        problem != null -> ToolNote(problem, true)
        rows.isEmpty() -> ToolNote(t.noGuests)
    }
    for (row in rows) {
        val status = if (row.pid == null) t.stopped else "${t.running} · PID ${row.pid}"
        val active = if (workspace?.container == row) " · ${t.activeWorkspace}" else ""
        PackageRowCard(row.name, "${row.managed?.label} · $status$active", !loading && !opening) { onGuest(row) }
    }
}

@Composable
private fun PackageRowCard(title: String, detail: String, enabled: Boolean, choose: () -> Unit) {
    OutlinedCard(onClick = choose, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                ToolNote(detail)
            }
            Icon(Icons.Outlined.ChevronRight, null)
        }
    }
}
