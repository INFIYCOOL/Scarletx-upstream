package ai.antigem.ui.settings

import ai.antigem.BuildConfig
import ai.antigem.data.daemon.IdeDaemonManager
import ai.antigem.data.local.ChrootChange
import ai.antigem.data.local.WorkspaceSelection
import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.local.droidspaces.GuestIde
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.i18n.L
import ai.antigem.theme.AppColors
import ai.antigem.ui.components.DroidspacesDialog
import ai.antigem.ui.ide.GuestIdeBar
import ai.antigem.ui.settings.chroot.ChrootManageScreen
import ai.antigem.ui.settings.chroot.ChrootRuntimeCard
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Reuse the two settings cards. Opening an entry only opens its management page. */
@Composable
internal fun WorkspaceManagerDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val t = L.droidspaces
    val border = BorderStroke(1.dp, AppColors.border.copy(alpha = .6f))
    val active by GuestIde.active.collectAsState()
    val installs by ChrootManager.installs.collectAsState()
    val path by ChrootManager.activePath.collectAsState()
    val auth = remember(context) { AuthPreferences(context) }
    val local = if (auth.isChrootModeSync()) installs.firstOrNull { it.path == path } else null
    val selection = WorkspaceSelection(local, AuthPreferences.currentRemoteMode, active?.target)
    var review by remember { mutableStateOf<ChrootChange?>(null) }
    var chroot by remember { mutableStateOf<String?>(null) }
    var guest by remember { mutableStateOf<String?>(null) }
    var create by remember { mutableStateOf(false) }
    var engine by remember { mutableStateOf(false) }
    var environment by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(1) }

    ToolDialog(t.manageWorkspace, onClose) {
        active?.let { session ->
            key(session) { GuestIdeBar(session, showDisconnectLabel = true) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                selection.guest != null -> ToolNote(t.disconnectForLocal)
                selection.remote -> ToolNote(t.remoteDefault)
                else -> ToolNote(t.workspaceSummary)
            }
            if (local == null && !selection.remote) ToolNote("${t.phoneDefault} · ${L.common.termux}")
            if (BuildConfig.HAS_CHROOT) {
                ChrootRuntimeCard(AppColors.card, border, onManage = { chroot = it }, workspace = selection) { install ->
                    if (selection.canChoose(install)) review = ChrootChange(selection, install)
                }
            }
            if (BuildConfig.HAS_CHROOT && BuildConfig.TARGET_ABI == "arm64") {
                DroidspacesRuntimeCard(AppColors.card, border, refresh, manage = {
                    guest = it
                    create = false
                    engine = true
                }, create = {
                    guest = null
                    create = true
                    engine = true
                })
            }
            OutlinedButton(onClick = { environment = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(L.androiddev.tools.environment)
            }
        }
    }

    chroot?.let { selected ->
        key(selected) {
            ToolDialog(installs.firstOrNull { it.path == selected }?.name ?: L.common.ubuntuChroot,
                onClose = { chroot = null }) {
                ChrootManageScreen(selected, AppColors.card, border, onOpenTerminal = onClose,
                    onDeleted = { chroot = null })
            }
        }
    }
    if (engine) DroidspacesDialog(initialName = guest, create = create, onTabOpened = onClose) {
        engine = false
        refresh++
    }
    if (environment) BuildEnvironmentDialog(pinnedGuest = selection.guest) { environment = false }
    review?.let { change ->
        val scope = rememberCoroutineScope()
        val tabs by IdeDaemonManager.openTabs.collectAsState()
        var busy by remember(change) { mutableStateOf(false) }
        var failed by remember(change) { mutableStateOf(false) }
        ChrootChangeDialog(change, busy, failed, dirty = tabs.any { it.isModified }, onCancel = { review = null }) {
            if (!busy) {
                busy = true
                scope.launch {
                    try {
                        change.applyConfirmed(context)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChrootChangeDialog(change: ChrootChange, busy: Boolean, failed: Boolean, dirty: Boolean,
                                onCancel: () -> Unit, onConfirm: () -> Unit) {
    val t = L.droidspaces
    val target = change.target
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        title = { Text(t.chooseChroot) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${change.before.local?.name ?: L.common.termux} → ${target.name}",
                    style = MaterialTheme.typography.titleMedium)
                Text("${target.user} · ${target.path}")
                Text(t.changeWarning)
                Text(t.shareWarning)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (dirty) Text(t.saveBeforeChange, color = MaterialTheme.colorScheme.error)
                if (failed) Text(t.changeFailed, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onCancel) { Text(L.common.cancel) } },
        confirmButton = { Button(enabled = !busy && !failed && !dirty, onClick = onConfirm) { Text(t.changeAndReopen) } }
    )
}
