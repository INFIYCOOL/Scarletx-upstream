package ai.antigem.smoke

import ai.antigem.data.local.ChrootChange
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.WorkspaceSelection
import ai.antigem.data.local.chroot.ChrootFound
import ai.antigem.data.local.chroot.ChrootInstall
import ai.antigem.data.local.droidspaces.Droidspaces
import ai.antigem.i18n.L
import ai.antigem.ui.settings.ChrootChangeDialog
import ai.antigem.ui.settings.GuestRows
import ai.antigem.ui.settings.chroot.ChrootRows
import ai.antigem.ui.settings.chroot.ChrootSection
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Real rows and confirmation, with a private in-memory default. No controller, shell or restart. */
@Composable
internal fun WorkspacePreview(onLanguage: () -> Unit) {
    val installs = remember {
        listOf("26.04", "24.04").map { version ->
            ChrootInstall("/data/local/antigem/ubuntu-$version", "ubuntu-$version", "Ubuntu $version LTS",
                "aarch64", "ubuntu", 10459, "sample", 1, legacy = false)
        }
    }
    val guests = remember { listOf(Droidspaces.Container("ubuntu-2404", 123, "Ubuntu 24.04.5 LTS"),
        Droidspaces.Container("debian-13", null, "Debian 13")) }
    val guest = remember { LinuxRuntime.Guest(guests.first(), Droidspaces.Account("ubuntu", 1000, "/bin/bash")) }
    var selected by remember { mutableStateOf(installs.first()) }
    var connected by remember { mutableStateOf(true) }
    var dirty by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("Ready") }
    var review by remember { mutableStateOf<ChrootChange?>(null) }
    val state = WorkspaceSelection(selected, false, guest.takeIf { connected })
    val t = L.droidspaces
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row {
            TextButton(onClick = onLanguage) { Text("EN / DE") }
            TextButton(onClick = { connected = !connected }) { Text("DS · $connected") }
            TextButton(onClick = { dirty = !dirty }) { Text("Dirty · $dirty") }
        }
        Text("Test · $result")
        Text(if (connected) t.disconnectForLocal else t.workspaceSummary)
        ChrootSection(L.common.ubuntuChroot) {
            ChrootRows(installs, installs.map { ChrootFound(it.path, it.os, it.arch, emptyMap(), it.user,
                running = it == installs.first()) }, selected.path, true, state, onManage = { result = it }) {
                review = ChrootChange(state, it)
            }
        }
        ChrootSection(t.newTab, t.cardHint) {
            GuestRows(guests, state.guest) { result = it }
        }
    }
    review?.let { change ->
        ChrootChangeDialog(change, busy = false, failed = false, dirty = dirty,
            onCancel = { review = null; result = "Cancelled" }) {
            selected = change.target
            result = "Simulated · ${selected.name}"
            review = null
        }
    }
}
