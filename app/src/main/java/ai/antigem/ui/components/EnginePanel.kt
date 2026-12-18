package ai.antigem.ui.components

import ai.antigem.data.local.droidspaces.Engine
import ai.antigem.data.local.droidspaces.EngineStatus
import ai.antigem.data.local.droidspaces.EngineStatus.Module
import ai.antigem.i18n.L
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun EnginePanel(status: EngineStatus, ready: Boolean, onProbe: () -> Unit, onModule: () -> Unit) {
    val t = L.droidspaces
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Droidspaces ${Engine.VERSION} · ARM64", style = MaterialTheme.typography.titleMedium)
            Text(if (status.daemon) t.daemon else t.direct, style = MaterialTheme.typography.bodyMedium)
            Text(if (status.projects != null) t.projectsFound else t.projectsMissing,
                style = MaterialTheme.typography.bodySmall)
            status.projects?.let { Text(it.source, style = MaterialTheme.typography.bodySmall) }
            status.checks?.let { checks ->
                HorizontalDivider()
                EngineResult(t.kernel, checks.supported)
                if (!checks.supported) {
                    Text(checks.missing.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                }
                EngineResult(t.isolation, checks.isolated)
                EngineResult(t.systemd, checks.systemd)
                EngineResult(t.nat, checks.nat)
                EngineResult(t.terminalCheck, checks.terminal)
                EngineResult(t.image, checks.image)
                EngineResult(t.ownerMapping, checks.mapping)
            }
            Text(t.probeHint, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onProbe, enabled = ready,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t.probe) }
        }
    }
    Text(t.moduleTitle, style = MaterialTheme.typography.titleSmall)
    Text(when (status.module) {
        Module.ABSENT -> t.moduleOptional
        Module.INSTALLED -> if (status.daemon) t.moduleActive else t.reboot
        Module.DISABLED -> t.moduleDisabled
        Module.UNAVAILABLE -> t.moduleUnavailable
        Module.CONFLICT -> t.moduleConflict
    }, style = MaterialTheme.typography.bodyMedium)
    if (status.module == Module.ABSENT && status.checks?.supported == true) {
        OutlinedButton(onClick = onModule, enabled = ready,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t.installModule) }
    }
    HorizontalDivider()
}

@Composable
private fun EngineResult(label: String, ok: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(if (ok) L.droidspaces.passed else L.droidspaces.unavailable,
            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.labelLarge)
    }
}
