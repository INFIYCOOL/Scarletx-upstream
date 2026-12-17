package ai.antigem.ui.ide

import ai.antigem.data.daemon.*
import ai.antigem.data.ide.RunConfigManager
import ai.antigem.i18n.L
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.util.Date

private val reviewText get() = L.ide.gitReview

internal fun GitPushInfo.agentLabel(): String = when {
    linkActive -> reviewText.agentLinked
    linkPresent -> reviewText.agentExpired
    agentSocket -> L.ide.gitSourceControlView.agentAvailable
    else -> L.ide.gitSourceControlView.agentMissing
}

@Composable
internal fun GitOverviewDialog(project: ProjectItem, onTerminal: (String) -> Unit, onClose: () -> Unit) {
    val workspace = LocalIdeWorkspace.current
    val projects by workspace.projects.collectAsState()
    val target = workspace.target
    var selected by remember(project.path, target) { mutableStateOf(project) }
    var tab by remember { mutableIntStateOf(0) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.widthIn(max = 600.dp).fillMaxWidth(.96f).fillMaxHeight(.94f),
            shape = RoundedCornerShape(20.dp)
        ) {
            // A new path or runtime always starts with an offline request, never a previous approval.
            key(selected.path, target) {
                val path = selected.path
                var request by remember { mutableStateOf<String?>(null) }
                var generation by remember { mutableIntStateOf(0) }
                var result by remember { mutableStateOf<GitCheck?>(null) }
                var checkedAt by remember { mutableStateOf<String?>(null) }
                var confirm by remember { mutableStateOf(false) }
                fun load(review: String?) {
                    result = null
                    checkedAt = null
                    request = review
                    generation++
                }
                LaunchedEffect(generation) {
                    val response = workspace.git.overview(path, request)
                    if (target == workspace.target) {
                        result = response
                        if (request != null) checkedAt = DateFormat.getTimeInstance().format(Date())
                    } else onClose()
                }
                val report = (result as? GitCheck.Data)?.report
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Git · " + selected.name, Modifier.weight(1f), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge
                        )
                        IconButton({ load(null) }, enabled = result != null) {
                            Icon(Icons.Default.Refresh, L.common.refresh)
                        }
                        IconButton(onClose) { Icon(Icons.Default.Close, L.common.close) }
                    }
                    OverviewTabs(tab) { tab = it }
                    key(tab, generation) {
                        Column(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (tab == 2) ProjectPicker(selected, (listOf(project) + projects).distinctBy { it.path }) {
                                selected = it
                            }
                            when (val status = result) {
                                null -> {
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                    Caption(L.common.checking)
                                }
                                is GitCheck.Error -> {
                                    Text(when (status.reason) {
                                        GitCheckFailure.OLD_BRIDGE -> reviewText.old
                                        GitCheckFailure.CHANGED -> reviewText.stale
                                        GitCheckFailure.UNAVAILABLE -> reviewText.unavailable
                                        GitCheckFailure.NETWORK -> reviewText.offline
                                    }, color = MaterialTheme.colorScheme.error)
                                    OutlinedButton({ load(null) }) { Text(L.common.retry) }
                                }
                                is GitCheck.Data -> when (tab) {
                                    0 -> PushPanel(status.report)
                                    1 -> ComparePanel(status.report)
                                    else -> ProjectPanel(status.report)
                                }
                            }
                            if (tab != 1) OutlinedButton(
                                onClick = { if (target == workspace.target) onTerminal(path) else onClose() },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(L.ide.gitSourceControlView.openProjectTerminal) }
                        }
                    }
                    if (report != null) {
                        Caption(checkedAt?.let { reviewText.checked(it) } ?: reviewText.cache)
                        Button({ confirm = true }, Modifier.fillMaxWidth(), enabled = report.canCheck) {
                            Text(reviewText.check)
                        }
                        if (confirm) CheckPermission(report, onClose = { confirm = false }) {
                            confirm = false
                            if (target == workspace.target) load(report.review) else onClose()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewTabs(selected: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(14.dp), color = colors.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(4.dp).selectableGroup()) {
            listOf(reviewText.pushTab, reviewText.compareTab, L.common.projects).forEachIndexed { index, name ->
                val current = index == selected
                Surface(
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp),
                    color = if (current) colors.primaryContainer else Color.Transparent
                ) {
                    Box(
                        Modifier.selectable(current, role = Role.Tab) { onSelect(index) }
                            .heightIn(min = 48.dp).padding(horizontal = 3.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(name, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

private fun GitOverview.endpoints() = listOf(
    reviewText.fork to fork, reviewText.original to original, reviewText.mirror to mirror
)

private fun GitSite.host() = url.substringAfter("://", "").substringBefore('/')

@Composable
private fun CheckPermission(report: GitOverview, onClose: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(reviewText.check) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(reviewText.permission)
                for ((role, site) in report.endpoints()) if (report.canRead(site)) {
                    Caption(role)
                    Code(site.url)
                }
            }
        },
        confirmButton = { TextButton(onConfirm) { Text(L.common.check) } },
        dismissButton = { TextButton(onClose) { Text(L.common.cancel) } }
    )
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun Caption(value: String) {
    Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Code(value: String) {
    SelectionContainer { Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
}

private fun GitSite.statusLabel() = when (state) {
    "live" -> reviewText.read
    "cached", "unchecked" -> reviewText.unchecked
    "unset" -> reviewText.noSetup
    "multiple" -> reviewText.many
    "unsupported" -> reviewText.unsupported
    "custom" -> reviewText.custom
    "timeout" -> reviewText.timeout
    "hostKey" -> reviewText.hostKey
    "network" -> reviewText.connectionError
    "ssh" -> reviewText.sshFailed
    else -> reviewText.failed
}

@Composable
private fun StatusLine(label: String, success: Boolean? = null) {
    val colors = MaterialTheme.colorScheme
    val icon = when (success) {
        true -> Icons.Default.CheckCircle
        false -> Icons.Default.ErrorOutline
        null -> Icons.Default.Info
    }
    val color = when (success) {
        true -> colors.tertiary
        false -> colors.error
        null -> colors.onSurfaceVariant
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = color)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
private fun SiteResult(site: GitSite) {
    val ok = when (site.state) {
        "live" -> true
        "cached", "unchecked", "unset" -> null
        else -> false
    }
    StatusLine(site.statusLabel(), ok)
    if (site.recognized) StatusLine(reviewText.keyKnown(site.key.ifBlank { reviewText.keyHidden }), true)
    else if (site.key.isNotBlank()) Caption(reviewText.keyOffered(site.key))
    if (site.viaAgent) Caption(reviewText.viaAgent)
}

@Composable
private fun BranchRow(label: String, name: String, hash: String, remote: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(
            if (remote) Icons.Default.Cloud else Icons.Default.FolderOpen,
            null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary
        )
        Column(Modifier.weight(1f)) {
            Caption(label)
            Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            if (hash.isNotEmpty()) Code(hash.take(8))
        }
    }
}

@Composable
private fun PushPanel(r: GitOverview) {
    val info = r.push
    val t = reviewText
    SectionCard(t.pushTarget) {
        BranchRow(t.from, info.branch.ifBlank { t.noBranch }, r.local.active, false)
        if (info.destinations.isNotEmpty()) {
            HorizontalDivider()
            BranchRow(t.to + " · " + info.remote, info.targetBranch.orEmpty().ifBlank { t.unknownTarget }, r.fork.active, true)
            info.destinations.forEach { Code(it) }
            when {
                r.synced -> StatusLine(t.synced, true)
                r.fork.state == "live" && r.fork.active.isEmpty() && !info.targetBranch.isNullOrBlank() ->
                    StatusLine(t.missing)
                !info.targetBranch.isNullOrBlank() -> DistanceLine(r.compare["active"], false)
            }
        }
        if (!r.fork.ssh || info.destinations.size > 1) SiteResult(r.fork)
    }
    if (info.ssh || r.sites.any { it.ssh }) {
        SectionCard(t.auth) {
            val strings = L.ide.gitSourceControlView
            if (info.customSsh) StatusLine(t.custom)
            else StatusLine(info.agentLabel(), when {
                info.linkActive || info.agentSocket -> true
                info.linkPresent || r.needsAgentHelp -> false
                else -> null
            })
            Caption(if (info.sshConfig) strings.configAvailable else strings.configMissing)
            for ((role, site) in r.endpoints()) if (site.ssh) {
                HorizontalDivider()
                Caption(role + " · " + site.host())
                SiteResult(site)
            }
            info.agentCommand()?.let { AgentInstructions(it, info.linkPresent) }
        }
    }
}

@Composable
private fun AgentInstructions(command: String, unlink: Boolean) {
    val context = LocalContext.current
    var expanded by remember(command) { mutableStateOf(false) }
    val t = reviewText
    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
        Text(if (unlink) t.unlink else t.link)
        Spacer(Modifier.width(6.dp))
        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
    }
    if (expanded) {
        Caption(if (unlink) t.unlinkHelp else t.linkHelp)
        Code(command)
        OutlinedButton(onClick = {
            context.getSystemService(ClipboardManager::class.java)?.let { clipboard ->
                clipboard.setPrimaryClip(ClipData.newPlainText(t.title, command))
                Toast.makeText(context, L.common.copied, Toast.LENGTH_SHORT).show()
            }
        }) { Text(t.copyLink) }
    }
}

@Composable
private fun DistanceLine(distance: GitDistance?, live: Boolean) {
    val t = reviewText
    when (distance?.state) {
        "equal" -> if (live) StatusLine(t.synced, true) else StatusLine(t.equalCache)
        "different" -> StatusLine(t.different)
        "known" -> {
            val a = distance.ahead
            val b = distance.behind
            StatusLine(when {
                a > 0 && b > 0 -> t.both(a, b)
                a > 0 -> t.ahead(a)
                else -> t.behind(b)
            })
            if (distance.subjects.isNotEmpty()) {
                var preview by remember(distance) { mutableStateOf(false) }
                TextButton({ preview = !preview }) {
                    Text(t.preview)
                    Icon(if (preview) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }
                if (preview) {
                    Caption(t.previewInfo)
                    distance.subjects.take(3).forEach { Text("• " + it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
        else -> StatusLine(t.unknown)
    }
}

private fun GitSite.commitLabel(base: Boolean): String {
    if (base && baseUnknown) return reviewText.unknown
    val hash = if (base) this.base else active
    if (hash.isNotEmpty()) return hash.take(8)
    return when (state) {
        "live" -> reviewText.missing
        "local", "cached" -> reviewText.noCommit
        else -> statusLabel()
    }
}

@Composable
private fun Comparison(
    label: String, first: GitSite, second: GitSite, distance: GitDistance?, base: Boolean
) {
    HorizontalDivider()
    Text(label, style = MaterialTheme.typography.labelLarge)
    Caption(first.commitLabel(base) + " → " + second.commitLabel(base))
    DistanceLine(distance, first.state in listOf("local", "live") && second.state == "live")
}

@Composable
private fun ComparePanel(r: GitOverview) {
    val t = reviewText
    val target = r.push.targetBranch
    val active = r.push.branch
    for ((role, site) in r.endpoints()) {
        if (site.host().isNotBlank()) Caption(role + " · " + site.host())
    }
    SectionCard(t.current) {
        if (active.isEmpty()) Caption(t.noBranch)
        else if (target.isNullOrBlank()) Caption(if (r.push.destinations.isEmpty()) t.noSetup else t.unknownTarget)
        else {
            Code(if (target == active) active else "$active → $target")
            Comparison(t.local + " → " + t.fork, r.local, r.fork, r.compare["active"], false)
            if (r.mirror.state != "unset") {
                Comparison(t.mirror + " → " + t.fork, r.mirror, r.fork, r.compare["mirror"], false)
            }
        }
    }
    SectionCard(t.defaultBranch) {
        if (r.baseBranch.isBlank()) Caption(t.noBase)
        else {
            Code(r.baseBranch)
            Comparison(t.local + " → " + t.fork, r.local, r.fork, r.compare["base"], true)
            if (r.original.state != "unset") {
                Comparison(t.fork + " → " + t.original, r.fork, r.original, r.compare["original"], true)
            }
            if (r.mirror.state != "unset") {
                Comparison(t.mirror + " → " + t.fork, r.mirror, r.fork, r.compare["mirrorBase"], true)
            }
        }
    }
    if (r.original.state == "live" && active.isNotEmpty() && r.baseBranch.isNotEmpty()) {
        SectionCard(t.local + " → " + t.original) {
            Code(active + " → " + r.baseBranch)
            val included = r.compare["included"]
            if (included?.includesSource == true) StatusLine(t.included, true)
            else DistanceLine(included, true)
        }
    }
}

@Composable
private fun ProjectPicker(selected: ProjectItem, options: List<ProjectItem>, onSelect: (ProjectItem) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Caption(reviewText.select)
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selected.name, Modifier.weight(1f))
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { item ->
                DropdownMenuItem(
                    text = { Column { Text(item.name); Caption(item.path) } },
                    onClick = { open = false; onSelect(item) }
                )
            }
        }
    }
    Code(selected.path)
}

@Composable
private fun ProjectPanel(r: GitOverview) {
    SectionCard(reviewText.local) {
        Text(r.push.branch.ifBlank { reviewText.noBranch })
        Code(r.local.commitLabel(false))
        if (r.baseBranch.isNotBlank()) Caption(r.baseBranch + " · " + r.local.commitLabel(true))
    }
    for ((label, site) in r.endpoints()) {
        SectionCard(label) {
            if (site.url.isNotBlank()) Code(site.url)
            SiteResult(site)
            if (site.state == "live" || site.state == "cached") {
                if (site !== r.original && !r.push.targetBranch.isNullOrBlank()) {
                    Caption(r.push.targetBranch + " · " + site.commitLabel(false))
                }
                if (r.baseBranch.isNotBlank()) Caption(r.baseBranch + " · " + site.commitLabel(true))
            }
        }
    }
    if (r.original.state == "unset" || r.mirror.state == "unset") Caption(reviewText.setup)
}
