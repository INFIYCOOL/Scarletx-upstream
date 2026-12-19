package ai.antigem.ui.settings

import ai.antigem.data.androiddev.*
import ai.antigem.data.androiddev.AndroidDevManager.Component
import ai.antigem.data.local.LocalPtySession
import ai.antigem.data.local.droidspaces.GuestToolOrder
import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.local.droidspaces.ChrootTools
import ai.antigem.data.local.droidspaces.PackageTools
import ai.antigem.data.local.droidspaces.GuestTools
import ai.antigem.i18n.L
import ai.antigem.ui.components.SudoTerminal
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

internal fun Component.guestLabel() = when (this) {
    Component.ADB -> L.androiddev.manager.adbAndFastboot
    Component.BASE -> L.androiddev.manager.baseTools
    Component.LAUNCHER -> L.androiddev.manager.adevCommands
    Component.NODE -> L.androiddev.manager.nodeJs24
    Component.FLUTTER -> L.androiddev.manager.flutter
    Component.FLUTTER_RELEASE -> L.androiddev.manager.flutterReleaseBuilds
    else -> error("Expected a non-versioned guest step")
}

/** This dialog owns both the inventory and the privileged PTY. No background terminal tab or shared status. */
@Composable
internal fun GuestToolsDialog(tools: PackageTools, readOnly: ToolInventory? = null, onClose: () -> Unit) {
    key(tools) { GuestToolsContent(tools, readOnly, onClose) }
}

@Composable
private fun GuestToolsContent(tools: PackageTools, readOnly: ToolInventory?, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val t = L.droidspaces
    val a = L.androiddev.tools
    val state = remember { AndroidDevManager.State(ready = true, chroot = true, packageApi = 2) }
    var tick by remember { mutableIntStateOf(0) }
    var inventory by remember(tick) { mutableStateOf(readOnly) }
    var failure by remember { mutableStateOf<String?>(null) }
    var completed by remember { mutableStateOf<GuestToolOrder?>(null) }
    var choose by remember { mutableStateOf(false) }
    var environment by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<GuestToolOrder?>(null) }
    var task by remember { mutableStateOf<Pair<GuestToolOrder, Boolean>?>(null) }
    val action = remember {
        GuestToolAction(tools) { order, accepted ->
            if (readOnly == null && order.tools == tools && task == null) {
                failure = null
                completed = null
                if (tools is ChrootTools) {
                    if (ChrootManager.task.value?.running == true || AndroidDevManager.state.value.busy) {
                        failure = a.changed
                    } else {
                        ChrootManager.runTask(context, tools.target.runtime) { log ->
                            tools.run(context, order, accepted, log)
                        }
                        onClose()
                    }
                } else task = order to accepted
            }
        }
    }
    LaunchedEffect(tick) {
        if (readOnly == null) try {
            inventory = ToolInventory(tools.target, tools.inspect(context), AndroidCatalog(), null)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failure = a.unavailable }
    }
    val pending = task
    if (pending != null) {
        var terminal by remember(pending) { mutableStateOf<LocalPtySession?>(null) }
        LaunchedEffect(pending) {
            var file: File? = null
            try {
                val bundle = File.createTempFile("guest-tools-", ".tgz", context.cacheDir)
                file = bundle
                val args = pending.first.prepare(context, pending.second, bundle)
                terminal = LocalPtySession(id = "ds-tools-${UUID.randomUUID()}", initialTitle = tools.target.runtime,
                    context = context, rawShellArgs = args, preparedForChroot = true, showExitNotice = false)
                awaitCancellation()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                failure = a.changed
                task = null
                tick++
            } finally {
                terminal?.close()
                file?.delete()
            }
        }
        val session = terminal
        if (session == null) ToolDialog(t.androidTools, { task = null }) {
            Text(tools.target.runtime)
            ToolNote(t.toolChecking)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else SudoTerminal(session, tools.target.runtime, tools = true) {
            if (session.isExited.value && session.terminalSession.exitStatus == 0) completed = pending.first
            else failure = t.toolFailed
            task = null
            tick++
        }
        return
    }
    if (choose) {
        PackageDialog(emptyList(), state, readOnly = readOnly, guest = action) { choose = false }
        return
    }
    val order = review
    if (order != null) {
        SetupConfirmation(tools.target, order.steps, state, { review = null }, inventory = order.inventory,
            readOnly = readOnly != null, guest = action, guestOrder = order)
        return
    }
    if (environment && tools is GuestTools) BuildEnvironmentDialog(tools.guest) { environment = false }
    ToolDialog(t.androidTools, onClose) {
        Text(tools.target.runtime, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            failure?.let { ToolNote(it, true) }
            val current = inventory
            if (current == null && failure == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (current != null) {
                val env = current.environment
                completed?.let {
                    val ok = it.verified(env)
                    ToolNote(if (ok) t.toolVerified else a.checkFailed + " " +
                        it.plan?.packages.orEmpty().filterNot { p -> p.id in env.ready }.joinToString { p -> p.id }, !ok)
                }
                ToolNote("${env.meta["os"]} · ${tools.target.sdk}")
                val optional = listOf(Component.LAUNCHER, Component.ADB, Component.NODE, Component.FLUTTER, Component.FLUTTER_RELEASE)
                val installed = (listOf(Component.BASE) + optional).filter { env.meta[it.step] == "present" }
                val names = env.ready.sorted() + installed.map { it.guestLabel() }
                if (names.isEmpty()) ToolNote(t.toolEmpty)
                else DetailLine(L.common.installed, names.joinToString(" · "))
                if (env.availableJdks.isEmpty()) ToolNote(t.toolPrepare)
                OutlinedButton(onClick = { review = GuestToolOrder(tools, current, extra = Component.BASE) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t.toolBase) }
                Button(onClick = { choose = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(a.versions)
                }
                if (tools is GuestTools) OutlinedButton(onClick = { environment = true }, enabled = readOnly == null,
                    modifier = Modifier.fillMaxWidth()) { Text(a.environment) }
                HorizontalDivider()
                ToolNote(t.toolExtras)
                for (part in optional) {
                    if (part == Component.FLUTTER && part in installed) continue
                    val enabled = when (part) {
                        Component.FLUTTER -> env.hasCommandLine && env.hasJava
                        Component.FLUTTER_RELEASE -> Component.FLUTTER in installed
                        else -> true
                    }
                    OutlinedButton(onClick = { review = GuestToolOrder(tools, current, extra = part) }, enabled = enabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("${part.guestLabel()} · ${part.size}")
                    }
                }
            }
            if (readOnly == null && (current != null || failure != null)) TextButton(onClick = {
                completed = null
                failure = null
                tick++
            }) { Text(L.common.refresh) }
        }
    }
}
