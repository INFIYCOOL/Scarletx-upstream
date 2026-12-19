package ai.antigem.ui.components

import ai.antigem.data.ide.QuickCommandStore
import ai.antigem.data.local.LocalPtySession
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.LocalTerminalManager
import ai.antigem.data.local.droidspaces.Droidspaces
import ai.antigem.data.local.droidspaces.DroidspacesTab
import ai.antigem.i18n.L
import ai.antigem.data.local.droidspaces.Engine
import ai.antigem.data.local.droidspaces.EngineStatus
import ai.antigem.data.local.droidspaces.GuestShortcut
import ai.antigem.data.local.droidspaces.GuestBridge
import ai.antigem.data.local.droidspaces.GuestIde
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The terminal action stays on the current screen while resolving the target. */
@Composable
internal fun DroidspacesNewShell(preferred: LinuxRuntime.Guest?, onClose: () -> Unit) {
    val context = LocalContext.current
    var manage by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Droidspaces.Problem?>(null) }
    LaunchedEffect(Unit) {
        val shortcut = GuestShortcut.terminal
        try {
            val target = shortcut.resolve(Droidspaces(), preferred) { Engine(context).status() }
            if (target == null) {
                manage = true
                return@LaunchedEffect
            }
            val book = QuickCommandStore(context.noBackupFilesDir).load()
            LocalTerminalManager.openDroidspaces(context, DroidspacesTab(target.container, target.user, book))
            onClose()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            shortcut.forget()
            failure = (e as? Droidspaces.Failure)?.problem ?: Droidspaces.Problem.FAILED
            manage = true
        }
    }
    if (manage) DroidspacesDialog(initialFailure = failure, onClose = onClose)
}

@Composable
internal fun DroidspacesDialog(
    initialName: String? = null,
    create: Boolean = false,
    initialFailure: Droidspaces.Problem? = null,
    onTabOpened: () -> Unit = {},
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val t = L.droidspaces
    val client = remember { Droidspaces() }
    val engine = remember(context) { Engine(context) }
    var status by remember { mutableStateOf<EngineStatus?>(null) }
    var sudoTarget by remember { mutableStateOf<Droidspaces.Details?>(null) }
    var sudoTerminal by remember { mutableStateOf<LocalPtySession?>(null) }
    var confirmModule by remember { mutableStateOf(false) }
    var setup by remember { mutableStateOf<EngineStatus?>(null) }
    var stop by remember { mutableStateOf<Droidspaces.Container?>(null) }
    var restart by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    var verified by remember { mutableStateOf(false) }
    var bridgeChecked by remember { mutableStateOf(false) }
    var environment by remember { mutableStateOf<LinuxRuntime.Guest?>(null) }
    val scope = rememberCoroutineScope()
    var containers by remember { mutableStateOf(emptyList<Droidspaces.Container>()) }
    var selected by remember { mutableStateOf<Droidspaces.Container?>(null) }
    var details by remember { mutableStateOf<Droidspaces.Details?>(null) }
    var account by remember { mutableStateOf<Droidspaces.Account?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf(initialFailure) }

    fun perform(label: String, work: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        failure = null
        scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = (e as? Droidspaces.Failure)?.problem ?: Droidspaces.Problem.FAILED
            } finally {
                busy = null
            }
        }
    }

    suspend fun select(container: Droidspaces.Container?) {
        verified = false
        bridgeChecked = false
        account = null
        details = null
        selected = container
        if (container?.pid != null) {
            val current = client.details(container)
            details = current
            account = current.users.singleOrNull()
        }
    }

    suspend fun refresh(name: String?, load: suspend () -> EngineStatus = engine::status) {
        select(null)
        status = null
        containers = emptyList()
        status = load()
        containers = client.containers()
        if (name != null) {
            val next = containers.find { it.name == name } ?: throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
            select(next)
        }
    }

    suspend fun startAndRefresh(stopped: Droidspaces.Container) {
        client.start(stopped, status?.projects)
        // PID 1 can be live before the distribution is ready to answer.
        delay(500)
        refresh(stopped.name)
        if (selected?.pid == null) throw Droidspaces.Failure(Droidspaces.Problem.START_FAILED)
    }

    fun back() {
        if (busy != null) return
        if (selected == null) onClose()
        else {
            selected = null
            details = null
            account = null
            failure = null
        }
    }

    fun openCatalog() {
        perform(t.checking) {
            refresh(null, engine::check)
            val current = requireNotNull(status)
            if (current.projects != null && current.checks?.ubuntuBase == true &&
                (current.checks.ubuntuReady || current.projects.owner in 10000..65533)) setup = current
        }
    }

    LaunchedEffect(Unit) {
        if (create) openCatalog()
        else if (initialFailure == null) perform(t.loading) { refresh(initialName) }
    }
    environment?.let { target ->
        ai.antigem.ui.settings.BuildEnvironmentDialog(target) { environment = null }
    }
    val activeWorkspace by GuestIde.active.collectAsState()
    if (options) {
        selected?.let { guest ->
            GuestOptionsDialog(guest, details, status?.projects) { options = false }
        }
        return
    }
    sudoTarget?.let { target ->
        AlertDialog(onDismissRequest = { sudoTarget = null },
            title = { Text(t.sudoSetup) }, text = { Text("${target.container.name} · ${target.container.managed?.id}\n\n${t.sudoExplain}") },
            dismissButton = { TextButton(onClick = { sudoTarget = null }) { Text(L.common.cancel) } },
            confirmButton = {
                Button(onClick = {
                    sudoTarget = null
                    perform(t.opening) {
                        val current = engine.status()
                        if (current.projects != status?.projects) throw Droidspaces.Failure(Droidspaces.Problem.WORKSPACE)
                        val args = Droidspaces.setupSudoArgs(target, current.projects)
                        // Keep this private PTY outside the tab list and terminal tools.
                        sudoTerminal = LocalPtySession(
                            id = "ds-passwd-" + java.util.UUID.randomUUID(),
                            initialTitle = t.sudoSetup, context = context.applicationContext,
                            rawShellArgs = args, preparedForChroot = true, showExitNotice = false
                        )
                    }
                }) { Text(t.sudoSetup) }
            })
    }
    setup?.let { current ->
        RootfsCatalogDialog(current, containers.map { it.name }.toSet(), onClose = { setup = null }) { image, name, size, privileged ->
            setup = null
            perform(t.checking) {
                engine.installGuest(requireNotNull(current.projects), size, privileged, name, image) {
                    busy = if (it < 0) t.extracting else "${t.downloading} $it %"
                }
                refresh(name)
            }
        }
    }
    stop?.let { running ->
        val sessions by LocalTerminalManager.sessions.collectAsState()
        val count = sessions.count {
            val tab = it.droidspaces?.runtime?.container
            tab?.name == running.name && tab.pid == running.pid
        }
        val label = if (restart) t.optRestart else t.stop
        val connected = activeWorkspace?.target?.container?.name == running.name
        AlertDialog(onDismissRequest = { stop = null },
            title = { Text(label) }, text = {
                Text("${running.name} · PID ${running.pid}\n${t.optSessions} · $count\n\n" +
                    if (connected) t.optDisconnect else t.stopHint)
            },
            dismissButton = { TextButton(onClick = { stop = null }) { Text(L.common.cancel) } },
            confirmButton = {
                Button(enabled = !connected, onClick = {
                    stop = null
                    perform(if (restart) t.optRestarting else t.stopping) {
                        if (GuestIde.active.value?.target?.container?.name == running.name)
                            throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
                        client.stop(running)
                        GuestShortcut.terminal.forget()
                        refresh(running.name)
                        if (restart) {
                            val stopped = requireNotNull(selected)
                            if (stopped.pid != null || stopped.managed != running.managed)
                                throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
                            startAndRefresh(stopped)
                        }
                    }
                }) { Text(label) }
            })
    }
    if (confirmModule) {
        AlertDialog(
            onDismissRequest = { confirmModule = false },
            title = { Text(t.moduleTitle) },
            text = { Text(t.moduleConsent) },
            dismissButton = { TextButton(onClick = { confirmModule = false }) { Text(L.common.cancel) } },
            confirmButton = {
                Button(onClick = {
                    confirmModule = false
                    perform(t.installing) { refresh(null, engine::installConfirmedModule) }
                }) { Text(t.installModule) }
            }
        )
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 540.dp).fillMaxWidth(.94f).fillMaxHeight(.85f),
            shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val guest = selected
                val info = details
                val user = account
                val problem = failure
                val ready = busy == null
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (guest != null) IconButton(onClick = ::back, enabled = ready) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, L.common.back)
                    }
                    Text(guest?.name ?: t.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { perform(t.loading) { refresh(guest?.name) } }, enabled = ready) {
                        Icon(Icons.Outlined.Refresh, t.refresh)
                    }
                    IconButton(onClick = onClose, enabled = ready) { Icon(Icons.Outlined.Close, L.common.close) }
                }
                HorizontalDivider()
                activeWorkspace?.let { session ->
                    key(session) { ai.antigem.ui.ide.GuestIdeBar(session, showDisconnectLabel = true) }
                }
                key(guest?.name, problem) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (guest?.managed != null && problem == null) {
                            OutlinedCard(onClick = { options = true }, enabled = ready,
                                modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Icon(Icons.Outlined.Tune, null, tint = MaterialTheme.colorScheme.primary)
                                    Column(Modifier.weight(1f)) {
                                        Text(t.containerOptions, style = MaterialTheme.typography.titleMedium)
                                        Text(t.optionsHint, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Icon(Icons.Outlined.ChevronRight, null)
                                }
                            }
                        }
                        if (problem == Droidspaces.Problem.MISSING || problem == Droidspaces.Problem.OUTDATED) {
                            Text(if (problem == Droidspaces.Problem.MISSING) t.missing else t.updateHint,
                                style = MaterialTheme.typography.titleMedium)
                            Text(t.deployHint)
                            Text(t.probeHint, style = MaterialTheme.typography.bodySmall)
                        } else if (problem != null) {
                            Text(when (problem) {
                                Droidspaces.Problem.MISSING, Droidspaces.Problem.OUTDATED -> t.missing
                                Droidspaces.Problem.UNBUNDLED -> t.unbundled
                                Droidspaces.Problem.CONFLICT -> t.conflict
                                Droidspaces.Problem.IN_USE -> if (guest != null) t.optBusy else t.inUse
                                Droidspaces.Problem.WORKSPACE -> t.workspaceFailed
                                Droidspaces.Problem.ARCHIVE -> t.archiveFailed
                                Droidspaces.Problem.DOWNLOAD -> t.downloadFailed
                                Droidspaces.Problem.SPACE -> t.noSpace
                                Droidspaces.Problem.IMAGE -> t.imageFailed
                                Droidspaces.Problem.EXTRACT -> t.extractFailed
                                Droidspaces.Problem.SHIFT -> t.shiftFailed
                                Droidspaces.Problem.DENIED -> t.denied
                                Droidspaces.Problem.CHANGED -> t.changed
                                Droidspaces.Problem.TIMEOUT -> t.timeout
                                Droidspaces.Problem.START_FAILED -> t.startFailed
                                Droidspaces.Problem.FAILED -> t.failed
                            }, color = MaterialTheme.colorScheme.error)
                        } else if (guest == null) {
                            val current = status
                            if (ready && current != null) {
                                Button(onClick = ::openCatalog, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                                    Icon(Icons.Outlined.Add, null)
                                    Text(t.createGuest, Modifier.padding(start = 8.dp))
                                }
                                if (current.checks != null && (current.projects == null || !current.checks.ubuntuBase ||
                                    (!current.checks.ubuntuReady && current.projects.owner !in 10000..65533))) {
                                    Text(t.notReady, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            for (item in containers) {
                                OutlinedCard(onClick = { perform(t.loading) { select(item) } }, enabled = ready,
                                    modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(Icons.Outlined.Dns, null, tint = MaterialTheme.colorScheme.primary)
                                        Column(Modifier.weight(1f)) {
                                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                                            Text(listOf(if (item.pid == null) t.stopped else t.running,
                                                item.os.ifBlank { item.managed?.label.orEmpty() })
                                                .filter(String::isNotBlank).joinToString(" · "),
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                        Icon(Icons.Outlined.ChevronRight, null)
                                    }
                                }
                            }
                            status?.let { current ->
                                EnginePanel(current, ready,
                                    onProbe = { perform(t.checking) { refresh(null, engine::check) } },
                                    onModule = { confirmModule = true })
                            }
                            if (ready) Text(if (containers.isEmpty()) t.empty else t.hint)
                        } else if (guest.pid == null) {
                            Text(t.stopped, style = MaterialTheme.typography.titleMedium)
                            guest.managed?.let { Text("${it.label} · systemd · NAT") }
                            Text(t.startHint)
                            if (guest.managed != null) Text(t.shareHint)
                        } else if (info != null) {
                            Text(listOf(guest.os, info.init, info.network).filter(String::isNotBlank).joinToString(" · "),
                                style = MaterialTheme.typography.titleMedium)
                            Text(when (info.unprivileged) {
                                true -> t.unprivileged
                                false -> t.privilegedType
                                null -> t.typeUnknown
                            }, color = MaterialTheme.colorScheme.primary)
                            if (info.extendedAccess) Text(t.privileged, color = MaterialTheme.colorScheme.error)
                            if (guest.managed != null) {
                                val managed = Droidspaces.setupAccount(info, status?.projects)
                                if (managed != null && user == managed) {
                                    val activeIde = activeWorkspace
                                    val target = LinuxRuntime.Guest(info.container, managed)
                                    val taken = activeIde != null && activeIde.target != target
                                    val connected = activeIde?.workspace?.status?.collectAsState()?.value ==
                                        ai.antigem.data.daemon.DaemonStatus.RUNNING && !taken
                                    OutlinedButton(onClick = {
                                        val share = status?.projects ?: return@OutlinedButton
                                        perform(t.ideConnecting) { GuestIde.connect(context, target, share) }
                                    }, enabled = ready && !connected && !taken,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                                        Icon(Icons.Outlined.Code, null)
                                        Text(t.ideConnect, Modifier.padding(start = 8.dp))
                                    }
                                    Text(when {
                                        taken -> t.ideBusy
                                        connected -> t.ideConnected
                                        else -> t.ideHint
                                    }, style = MaterialTheme.typography.bodySmall)
                                    Text(t.packagePath, style = MaterialTheme.typography.bodySmall)
                                    OutlinedButton(onClick = { environment = LinuxRuntime.Guest(info.container, managed) },
                                        enabled = ready && !ai.antigem.data.preferences.AuthPreferences.currentRemoteMode,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                        Text(L.androiddev.tools.environment)
                                    }
                                    OutlinedButton(onClick = {
                                        perform(t.checking) {
                                            bridgeChecked = false
                                            GuestBridge.check(context, info, status?.projects)
                                            bridgeChecked = true
                                        }
                                    }, enabled = ready, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                        Text(t.bridgeCheck)
                                    }
                                    Text(if (bridgeChecked) "${t.bridgePassed} · ${ai.antigem.BuildConfig.VERSION_NAME} · UID ${managed.uid}"
                                        else t.bridgeHint, style = MaterialTheme.typography.bodySmall)
                                    OutlinedButton(onClick = { sudoTarget = info }, enabled = ready,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                        Icon(Icons.Outlined.Lock, null)
                                        Text(t.sudoSetup, Modifier.padding(start = 8.dp))
                                    }
                                }
                                if (verified) Text(t.writeVerified, color = MaterialTheme.colorScheme.primary)
                                else {
                                    Text(t.writeHint)
                                    OutlinedButton(enabled = ready, onClick = {
                                        perform(t.checking) {
                                            client.checkProjects(guest, status?.projects, info.unprivileged != false)
                                            verified = true
                                        }
                                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t.writeCheck) }
                                }
                            }
                            Text(t.account, style = MaterialTheme.typography.titleMedium)
                            if (info.users.isEmpty()) Text(t.noUsers)
                            else {
                                Column(Modifier.selectableGroup()) {
                                    for (entry in info.users) {
                                        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp)
                                            .selectable(entry == user, enabled = ready, role = Role.RadioButton) { account = entry },
                                            verticalAlignment = Alignment.CenterVertically) {
                                            RadioButton(entry == user, onClick = null, enabled = ready)
                                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                                Text(entry.name, style = MaterialTheme.typography.titleSmall)
                                                Text("UID ${entry.uid} · ${entry.shell}", style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                                Text(t.leaveRunning, style = MaterialTheme.typography.bodyMedium)
                                Text(t.preview, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                busy?.let {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
                if (ready) {
                    if (guest?.pid != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { restart = false; stop = guest },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(t.stop) }
                            if (guest.managed != null) OutlinedButton(onClick = { restart = true; stop = guest },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(t.optRestart) }
                        }
                    }
                    if (problem == Droidspaces.Problem.MISSING || problem == Droidspaces.Problem.OUTDATED) {
                        Button(onClick = { perform(t.installing) {
                            GuestShortcut.terminal.forget()
                            refresh(null, engine::deploy)
                        } },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                            Text(if (problem == Droidspaces.Problem.MISSING) t.deploy else t.update)
                        }
                    } else if (problem != null) {
                        Button(onClick = { perform(t.loading) { refresh(guest?.name) } }, modifier = Modifier.fillMaxWidth()) {
                            Text(t.refresh)
                        }
                    } else if (guest != null && guest.pid == null) {
                        Button(onClick = {
                            perform(t.starting) { startAndRefresh(guest) }
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                            Text(t.start)
                        }
                    } else if (info != null && info.users.isNotEmpty()) {
                        Button(enabled = user != null, onClick = {
                            if (user != null) perform(t.opening) {
                                val book = QuickCommandStore(context.noBackupFilesDir).load()
                                client.verify(info.container, user)
                                LocalTerminalManager.openDroidspaces(context, DroidspacesTab(info.container, user, book))
                                onClose()
                                onTabOpened()
                            }
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                            Icon(Icons.Outlined.Terminal, null)
                            Text(t.open, Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
    }
    sudoTerminal?.let { terminal ->
        SudoTerminal(terminal) { sudoTerminal = null }
    }
}

@Composable
internal fun SudoTerminal(session: LocalPtySession, packageGuest: String? = null, tools: Boolean = false, onClose: () -> Unit) {
    val t = L.droidspaces
    val exited by session.isExited.collectAsState()
    var abort by remember { mutableStateOf(false) }
    fun close() {
        if (packageGuest != null && !exited) abort = true else onClose()
    }
    DisposableEffect(session) { onDispose { if (!tools) session.close() } }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(
        usePlatformDefaultWidth = false, dismissOnClickOutside = false, securePolicy = SecureFlagPolicy.SecureOn
    )) {
        val view = androidx.compose.ui.platform.LocalView.current
        DisposableEffect(view, exited, tools) {
            val before = view.keepScreenOn
            if (tools && !exited) view.keepScreenOn = true
            onDispose { view.keepScreenOn = before }
        }
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.9f), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxSize().imePadding().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (tools) packageGuest.orEmpty() else if (packageGuest != null) "${t.packages} · $packageGuest" else t.sudoSetup,
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = ::close) { Text(if (exited) L.common.close else L.common.cancel) }
                }
                Text(when {
                    tools && !exited -> t.toolPrompt
                    tools && session.terminalSession.exitStatus == 0 -> t.toolDone
                    tools -> t.toolFailed
                    packageGuest != null && !exited -> t.sudoReview
                    packageGuest != null && session.terminalSession.exitStatus == 0 -> t.aptReady
                    packageGuest != null -> t.aptFailed
                    !exited -> t.sudoPrompt
                    session.terminalSession.exitStatus == 0 -> t.sudoReady
                    else -> t.sudoFailed
                }, Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    LocalTerminalContent(onClose = ::close, customSession = session, showFloatingPill = false,
                        showSessionHeader = false, focusScreenMode = null)
                }
            }
        }
    }
    if (abort && !exited) AlertDialog(onDismissRequest = { abort = false },
        title = { Text(t.packages) }, text = { Text(if (tools) t.toolAbort else t.aptAbort) },
        confirmButton = { TextButton(onClick = onClose) { Text(L.common.stop) } },
        dismissButton = { TextButton(onClick = { abort = false }) { Text(L.common.cancel) } })
}
