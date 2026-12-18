package ai.antigem.ui.run

import ai.antigem.data.androiddev.*
import ai.antigem.data.ide.RunCommand
import ai.antigem.data.local.droidspaces.GuestIde
import ai.antigem.data.local.droidspaces.GuestTools
import ai.antigem.ui.settings.GuestToolsDialog
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.i18n.L
import ai.antigem.ui.settings.DetailLine
import ai.antigem.ui.settings.PackageDialog
import ai.antigem.ui.settings.ToolNote
import ai.antigem.ui.settings.ToolProjectDetails
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

private class PendingBuild(val command: RunCommand, val target: String, val launch: () -> Unit)

/** IDE, Run and rerun share this check. Dismissing a review or finishing an install never launches project code. */
@Composable
internal fun rememberBuildReview(): (RunCommand?, () -> Unit) -> Unit {
    val context = LocalContext.current
    val workspace = ai.antigem.ui.ide.LocalIdeWorkspace.current
    val guest = workspace.guest
    val target = workspace.target
    var pending by remember(target) { mutableStateOf<PendingBuild?>(null) }
    val request = pending
    if (request != null) key(request) {
        val t = L.androiddev.tools
        var checking by remember { mutableStateOf(true) }
        var env by remember { mutableStateOf<ToolEnvironment?>(null) }
        var project by remember { mutableStateOf<AndroidProject?>(null) }
        var packages by remember { mutableStateOf(false) }
        val state by AndroidDevManager.state.collectAsState()
        LaunchedEffect(request) {
            try {
                val model = AndroidToolInspector.project(request.command.folder, workspace.profiles)
                project = model
                env = if (guest != null) {
                    (AndroidToolInspector.guestEnvironment(context, guest) as? EnvironmentReport.Ready)?.environment
                } else {
                    AndroidDevManager.init(context)
                    AndroidDevManager.refresh()
                    AndroidToolInspector.environment(context, EnvironmentSource.ADEV, model?.settings?.get("Gradle"))
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { env = null }
            finally { checking = false }
        }
        val snapshot = env
        val missing = snapshot?.let { AndroidBuildCheck.missing(project, it) }.orEmpty()
        val conflict = project?.settings?.get("local.properties · sdk.dir")?.trimEnd('/')?.let { it != snapshot?.sdk } == true
        val disabled = snapshot != null && AndroidBuildCheck.downloadDisabled(request.command.command, snapshot, project)
        val blocked = checking || snapshot == null || missing.isNotEmpty() || conflict ||
            snapshot.legacyOverride || !disabled || (guest == null && state.busy) || !workspace.canRun
        val session = GuestIde.active.collectAsState().value?.takeIf { it.workspace === workspace &&
            it.target == guest && it.target.container.managed?.id == "ubuntu" && !AuthPreferences.currentRemoteMode }
        if (packages && guest != null && session != null) {
            GuestToolsDialog(GuestTools(guest, session.share)) { pending = null }
        } else if (packages && guest == null) {
            PackageDialog(emptyList(), state, request.command.folder) { pending = null }
        } else AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(t.confirmRun) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolNote(request.command.folder)
                    if (checking) LinearProgressIndicator(Modifier.fillMaxWidth()) else {
                        if (snapshot == null) ToolNote(t.unavailableManaged, true)
                        if (missing.isNotEmpty()) DetailLine(t.hintRun, missing.joinToString("\n"), true)
                        if (conflict) ToolNote(t.conflict, true)
                        if (snapshot != null && !disabled) ToolNote(t.enableGuard, true)
                        if (blocked && guest != null) ToolNote(L.droidspaces.runTools, true)
                        if (blocked && session != null) OutlinedButton(onClick = { packages = true }) {
                            Text("${L.droidspaces.androidTools} · ${session.target.container.name}")
                        }
                        if (blocked && guest == null) OutlinedButton(onClick = { packages = true }, enabled = !state.busy) { Text(t.openVersions) }
                        if (guest == null) ToolNote(t.runHint)
                        ToolProjectDetails(project, snapshot)
                    }
                }
            },
            confirmButton = { Button(enabled = !blocked, onClick = {
                pending = null
                if (request.target == workspace.target && workspace.canRun) request.launch()
            }) { Text(t.continueBuild) } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(L.common.cancel) } }
        )
    }
    return { command, launch ->
        if (command != null && (guest != null || !AuthPreferences.currentRemoteMode) &&
            (AndroidBuildCheck.managed(command.command) || guest != null && AndroidBuildCheck.managed("adev ${command.command}"))) {
            pending = PendingBuild(command, target, launch)
        } else launch()
    }
}
