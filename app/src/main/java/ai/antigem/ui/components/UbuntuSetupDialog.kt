package ai.antigem.ui.components

import ai.antigem.data.local.droidspaces.EngineStatus
import ai.antigem.data.local.droidspaces.UbuntuGuest
import ai.antigem.i18n.L
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun UbuntuSetupDialog(status: EngineStatus, onClose: () -> Unit, onInstall: (Int, Boolean) -> Unit) {
    val t = L.droidspaces
    val image = status.checks?.image == true
    var size by remember { mutableIntStateOf(if (image) 64 else 0) }
    var privileged by remember { mutableStateOf(false) }
    val isolated = status.checks?.ubuntuReady == true
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t.installUbuntu) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t.ubuntuSource)
                Text(t.shareHint, style = MaterialTheme.typography.titleSmall)
                Text(requireNotNull(status.projects).source, style = MaterialTheme.typography.bodySmall)
                Text(t.guestPrivacy)
                if (!isolated) Text(t.noMapping, color = MaterialTheme.colorScheme.error)
                if (status.projects.owner in 10000..65533) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(value = privileged, role = Role.Checkbox, onValueChange = { privileged = it }),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(privileged, onCheckedChange = null)
                        Text(t.privilegedOption, Modifier.padding(start = 10.dp))
                    }
                    if (privileged) Text(t.privilegedWarning, color = MaterialTheme.colorScheme.error)
                }
                HorizontalDivider()
                Text(t.diskSize, style = MaterialTheme.typography.titleSmall)
                Text(t.diskHint, style = MaterialTheme.typography.bodySmall)
                Column(Modifier.selectableGroup()) {
                    for (value in UbuntuGuest.sizes) {
                        if (value != 0 && !image) continue
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(size == value, role = Role.RadioButton) { size = value },
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(size == value, onClick = null)
                            Text(if (value == 0) t.directory else "$value GiB · ext4", Modifier.padding(start = 10.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = isolated || privileged, onClick = { onInstall(size, privileged) }) {
                Text(if (privileged) t.confirmPrivileged else L.common.install)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(L.common.cancel) } }
    )
}
