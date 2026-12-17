package ai.antigem.ui.settings

import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.local.WorkspaceSelection
import ai.antigem.data.local.droidspaces.Droidspaces
import ai.antigem.data.local.droidspaces.Engine
import ai.antigem.data.local.droidspaces.GuestIde
import ai.antigem.i18n.L
import ai.antigem.theme.AppColors
import ai.antigem.theme.ClaudeTerracotta
import ai.antigem.ui.settings.chroot.ChrootNote
import ai.antigem.ui.settings.chroot.ChrootSection
import ai.antigem.ui.settings.chroot.ChrootTag
import ai.antigem.ui.settings.search.SearchableSetting
import ai.antigem.ui.settings.search.searchableSetting
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException

/** A running container is not necessarily the agent or IDE destination. */
@Composable
internal fun DroidspacesRuntimeCard(cardBg: Color, border: BorderStroke, refresh: Int,
                                   manage: (String?) -> Unit, create: () -> Unit) {
    val context = LocalContext.current
    val t = L.droidspaces
    val installs by ChrootManager.installs.collectAsState()
    val active by GuestIde.active.collectAsState()
    var retry by remember { mutableIntStateOf(0) }
    // A phone with no Ubuntu installation should not receive a root prompt just for reading settings.
    val inspect = installs.isNotEmpty() || retry > 0 || refresh > 0
    var items by remember(refresh, retry, inspect) { mutableStateOf<List<Droidspaces.Container>?>(null) }
    var problem by remember(refresh, retry, inspect) { mutableStateOf<Droidspaces.Problem?>(null) }
    LaunchedEffect(refresh, retry, inspect) {
        if (!inspect) return@LaunchedEffect
        try {
            Engine(context).status()
            items = Droidspaces().containers()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = (e as? Droidspaces.Failure)?.problem ?: Droidspaces.Problem.FAILED
        }
    }

    SearchableSetting(SettingsSection.SERVERS, L.droidspaces.title,
        hint = L.droidspaces.cardHint, keywords = "Droidspaces Ubuntu Debian systemd terminal sudo password rootfs.json repositories") {
        ChrootSection(t.newTab, t.cardHint, Icons.Outlined.Dns, AppColors.info, cardBg, border) {
            when {
                !inspect -> Unit
                problem == Droidspaces.Problem.MISSING -> ChrootNote(t.missing)
                problem == Droidspaces.Problem.UNBUNDLED -> ChrootNote(t.unbundled)
                problem == Droidspaces.Problem.OUTDATED -> ChrootNote(t.updateHint)
                problem == Droidspaces.Problem.DENIED -> ChrootNote(t.denied, AppColors.warning)
                problem != null -> ChrootNote(t.failed, AppColors.warning)
                items == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                items.isNullOrEmpty() -> ChrootNote(t.empty)
            }
            GuestRows(items.orEmpty(), active?.target, manage)
            if (items != null) {
                OutlinedButton(onClick = create, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 50.dp)
                    .searchableSetting(SettingsSection.SERVERS, L.droidspaces.createGuest, keywords = "rootfs repository ubuntu debian linux containers")) {
                    Text("+  ${t.createGuest}")
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { manage(null) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ClaudeTerracotta)) { Text(t.manageEngine) }
                IconButton(onClick = { retry++ }, enabled = !inspect || problem != null || items != null) {
                    Icon(Icons.Outlined.Refresh, t.refresh)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GuestRows(items: List<Droidspaces.Container>, active: ai.antigem.data.local.LinuxRuntime.Guest?,
                       manage: (String) -> Unit) {
    val t = L.droidspaces
    for (guest in items) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .clickable(role = Role.Button, onClickLabel = t.manage) { manage(guest.name) }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(guest.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AppColors.onBackground)
                val os = guest.os.ifBlank { guest.managed?.label.orEmpty() }
                if (os.isNotEmpty()) ChrootNote(os)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (guest.pid != null) ChrootTag(t.running, AppColors.success)
                    else ChrootTag(t.stopped, AppColors.textSecondary)
                    if (WorkspaceSelection.isActive(active, guest)) ChrootTag(t.activeWorkspace, ClaudeTerracotta)
                }
            }
            Text(t.manage, color = ClaudeTerracotta, fontSize = 13.sp)
            Icon(Icons.Outlined.ChevronRight, null, tint = ClaudeTerracotta)
        }
        HorizontalDivider(color = AppColors.border.copy(alpha = 0.35f))
    }
}
