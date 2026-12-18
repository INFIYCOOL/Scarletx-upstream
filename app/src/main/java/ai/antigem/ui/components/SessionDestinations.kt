package ai.antigem.ui.components

import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.LocalEnvironmentManager
import ai.antigem.data.local.LocalPtySession
import ai.antigem.data.local.LocalTerminalManager
import ai.antigem.data.local.SessionChoice
import ai.antigem.data.local.SessionTarget
import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.local.droidspaces.GuestIde
import ai.antigem.data.local.droidspaces.GuestShortcut
import ai.antigem.data.local.sessionChoices
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.i18n.L
import ai.antigem.theme.AppColors
import ai.antigem.theme.ClaudeTerracotta
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The floating switcher and the left drawer launch exactly the same destinations. */
@Composable
internal fun SessionDestinations(
    session: LocalPtySession,
    enabled: Boolean,
    onGuest: (SessionTarget.Container) -> Unit,
    onManage: () -> Unit,
    dismiss: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) { AuthPreferences(context) }
    val useSsh by prefs.useSshTerminal.collectAsState(initial = false)
    val active by GuestIde.active.collectAsState()
    val installs by ChrootManager.installs.collectAsState()
    val termuxReady = remember(context) { LocalEnvironmentManager.isTermuxInstalled(context) }
    val ssh = AuthPreferences.remoteShell || (AuthPreferences.pcOverride == null && useSsh)
    val selected = active
    val workspace = selected?.target ?: LinuxRuntime.current()
    val shortcut = GuestShortcut.terminal.known(session.droidspaces?.runtime)
    val choices = sessionChoices(installs, termuxReady, workspace, shortcut, ssh)
    val t = L.droidspaces
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(L.components.localTerminal.newSession, Modifier.weight(1f), fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, color = AppColors.editorText)
            if (choices.any { it.workspace }) {
                Icon(Icons.Filled.Star, null, Modifier.size(14.dp), tint = ClaudeTerracotta)
                Text(L.common.workspace, Modifier.padding(start = 4.dp), fontSize = 12.sp, color = ClaudeTerracotta)
            }
        }
        for (choice in choices) key(choice.target) {
            fun open(bash: Boolean) {
                dismiss()
                when (val target = choice.target) {
                    is SessionTarget.Local -> LocalTerminalManager.openLocalTab(context, target, bash)
                    SessionTarget.Ssh -> LocalTerminalManager.createNewSession(context, sshOnly = true)
                    is SessionTarget.Container -> {
                        if (choice.workspace && selected != null && target.guest == selected.target)
                            LocalTerminalManager.newGuestSession(context, selected)
                        else onGuest(target)
                    }
                }
            }
            DestinationRow(choice, enabled, ::open)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(role = Role.Button) { dismiss(); onManage() }
            .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Tune, null, tint = AppColors.editorText, modifier = Modifier.size(20.dp))
            Text(t.manageWorkspace, Modifier.weight(1f).padding(horizontal = 12.dp),
                fontSize = 13.sp, color = AppColors.editorText)
        }
        HorizontalDivider(color = AppColors.editorText.copy(alpha = .15f))
        SessionHeading(t.openSessions)
    }
}

@Composable
private fun SessionHeading(label: String) {
    Text(label, Modifier.padding(start = 16.dp, top = 10.dp, bottom = 5.dp, end = 12.dp),
        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AppColors.editorText.copy(alpha = .75f))
}

@Composable
private fun DestinationRow(choice: SessionChoice, enabled: Boolean, open: (Boolean) -> Unit) {
    val target = choice.target
    val termux = target is SessionTarget.Local && target.runtime === LinuxRuntime.Termux
    val icon: ImageVector
    val label: String
    val note: String
    when (target) {
        is SessionTarget.Local -> {
            val ubuntu = target.runtime as? LinuxRuntime.Ubuntu
            icon = if (ubuntu == null) Icons.Outlined.Terminal else Icons.Outlined.Computer
            label = ubuntu?.install?.name ?: L.common.termux
            note = when {
                !choice.available -> L.common.notInstalled
                ubuntu != null -> "Chroot · ${ubuntu.install.user}"
                else -> L.components.localTerminal.longPressToForceBashShell
            }
        }
        is SessionTarget.Container -> {
            icon = Icons.Outlined.Dns
            label = target.guest?.container?.name ?: L.droidspaces.newShell
            note = target.guest?.let { "Droidspaces · ${it.user.name}" }.orEmpty()
        }
        SessionTarget.Ssh -> {
            icon = Icons.Outlined.Lan
            label = "SSH"
            note = "tmux"
        }
    }
    val canOpen = enabled && choice.available
    val foreground = AppColors.editorText.copy(alpha = if (canOpen) 1f else .50f)
    val accent = if (choice.workspace) ClaudeTerracotta else foreground
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp)
        .then(if (choice.workspace) Modifier.background(ClaudeTerracotta.copy(alpha = .10f)) else Modifier)
        .combinedClickable(
            enabled = canOpen, role = Role.Button, onClickLabel = L.components.localTerminal.newSession,
            onLongClickLabel = if (termux) L.components.terminalSessionsDrawer.newBashSession else null,
            onLongClick = if (termux) ({ open(true) }) else null,
            onClick = { open(false) }
        ).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = accent)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(label, fontSize = 14.sp, color = foreground, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note.isNotEmpty()) Text(note, color = foreground.copy(alpha = if (canOpen) .73f else .5f),
                fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (choice.workspace) Icon(Icons.Filled.Star, L.droidspaces.activeWorkspace,
            Modifier.padding(end = 6.dp).size(16.dp), tint = ClaudeTerracotta)
        if (choice.available) Icon(Icons.Outlined.Add, null, Modifier.size(18.dp), tint = accent)
    }
}
