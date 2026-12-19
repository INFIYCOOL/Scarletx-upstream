package ai.antigem.ui.settings

import ai.antigem.data.androiddev.AndroidDevManager
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.local.chroot.ChrootPackageBundle
import ai.antigem.data.local.chroot.ChrootScripts
import ai.antigem.data.local.droidspaces.LinuxPackages
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.i18n.L
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private enum class PackageGroup { LINUX, DEVELOPMENT, ANDROID, CONTAINERS }
private data class Bundle(val group: PackageGroup, val title: String, val packages: List<String>,
                          val nodeSource: Boolean = false)

/** Reuse the chroot's standard bundles without changing the new-chroot installation defaults. */
private fun bundles(guest: LinuxRuntime.Guest?): List<Bundle> = buildList {
    val t = L.droidspaces
    for (bundle in ChrootPackageBundle.entries) {
        val group = when (bundle) {
            ChrootPackageBundle.ESSENTIALS, ChrootPackageBundle.TOOLS -> PackageGroup.LINUX
            ChrootPackageBundle.ANDROID -> PackageGroup.ANDROID
            else -> PackageGroup.DEVELOPMENT
        }
        if (guest != null && bundle.nodeJs) add(Bundle(group, "Node.js · APT", listOf("nodejs", "npm")))
        else add(Bundle(group, bundle.title, bundle.packages, bundle.nodeJs))
    }
    fun group(kind: PackageGroup, title: String, packages: String) = add(Bundle(kind, title, packages.split(' ')))
    group(PackageGroup.LINUX, t.networkTools, "iproute2 iputils-ping dnsutils traceroute netcat-openbsd")
    group(PackageGroup.LINUX, t.fileTools, "rsync tree ncdu zip unzip xz-utils zstd")
    group(PackageGroup.LINUX, t.sshTools, "git git-lfs openssh-client rsync")
    group(PackageGroup.DEVELOPMENT, "Go", "golang-go")
    group(PackageGroup.DEVELOPMENT, "Rust", "rustc cargo")
    group(PackageGroup.DEVELOPMENT, "Clang · Ninja", "clang ninja-build lld gdb")
    group(PackageGroup.CONTAINERS, "Docker Engine", "docker.io")
    group(PackageGroup.CONTAINERS, "Docker Compose", if (guest?.container?.managed?.id == "debian") "docker-compose" else "docker-compose-v2")
    group(PackageGroup.CONTAINERS, "Podman", "podman uidmap slirp4netns fuse-overlayfs")
}

/** One instance owns one system's APT basket. Closing it clears even unsubmitted custom names. */
@Composable
internal fun LinuxPackagesDialog(target: LinuxRuntime, local: Boolean, hasTools: Boolean,
                                 onGuestRequest: (LinuxPackages) -> Unit, onClose: () -> Unit,
                                 buildTools: @Composable (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val guest = target as? LinuxRuntime.Guest
    val chroot = (target as? LinuxRuntime.Ubuntu)?.install
    val subtitle = when (target) {
        is LinuxRuntime.Guest -> "DS · ${target.user.name}@${target.container.name} · PID ${target.container.pid}"
        is LinuxRuntime.Ubuntu -> "AntiGem · ${target.install.name} · ${target.install.path}"
        LinuxRuntime.Termux -> "${L.common.termux} · PRoot"
        is LinuxRuntime.Remote -> error("Local packages only")
    }
    val t = L.droidspaces
    val apt = L.settings.chrootSettingsScreens
    val choices = bundles(guest)
    val groups = listOf("Linux", t.development, "ADB · USB", "Docker")
    var group by remember(target) { mutableStateOf(PackageGroup.LINUX) }
    var selected by remember(target) { mutableStateOf(emptySet<Int>()) }
    var extra by remember(target) { mutableStateOf("") }
    var review by remember(target) { mutableStateOf<LinuxPackages?>(null) }
    var android by remember(target) { mutableStateOf(false) }
    var rea by remember(target) { mutableStateOf(false) }
    val task by ChrootManager.task.collectAsState()
    val dev by AndroidDevManager.state.collectAsState()
    val installs by ChrootManager.installs.collectAsState()
    val available = !AuthPreferences.currentRemoteMode && (guest != null ||
        (chroot in installs && task?.running != true && !dev.busy))
    val picks = selected.map { choices[it] }
    val names = (picks.flatMap { it.packages } + extra.split(Regex("[\\s,]+")).filter(String::isNotEmpty)).distinct()
    val node = picks.any { it.nodeSource }
    val valid = LinuxPackages.valid(names)
    val count = names.size + if (node) 1 else 0
    ToolDialog(t.packages, onClose) {
        Text(subtitle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (hasTools && ai.antigem.BuildConfig.TARGET_ABI != "x86_64") {
            Button(onClick = { android = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(t.androidTools)
            }
        } else if (chroot != null) ToolNote(t.packageMissing)
        if (target == LinuxRuntime.Termux) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { rea = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(L.settings.dialog.reaReverseEngineering)
                }
                AdbPackageSetup(target, MaterialTheme.colorScheme.surface,
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant))
            }
            return@ToolDialog
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (section in PackageGroup.entries) FilterChip(selected = group == section,
                onClick = { group = section }, label = { Text(groups[section.ordinal]) })
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(key(group) { rememberScrollState() }),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (group == PackageGroup.ANDROID) {
                ToolNote(t.androidApt)
                if (local) AdbPackageSetup(target, MaterialTheme.colorScheme.surface,
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant))
            }
            if (group == PackageGroup.DEVELOPMENT && local) {
                OutlinedButton(onClick = { rea = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(L.settings.dialog.reaReverseEngineering)
                }
                ToolNote(t.packageLocal)
            }
            if (group == PackageGroup.CONTAINERS) ToolNote(t.containerPackagesHint, true)
            choices.forEachIndexed { index, bundle ->
                if (group != bundle.group) return@forEachIndexed
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp)
                        .toggleable(index in selected, role = Role.Checkbox) {
                            selected = if (it) selected + index else selected - index
                        }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(index in selected, onCheckedChange = null)
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(bundle.title, style = MaterialTheme.typography.titleSmall)
                            ToolNote(if (bundle.nodeSource) ChrootPackageBundle.NODE.description
                                else bundle.packages.joinToString(", "))
                        }
                    }
                }
            }
            if (group == PackageGroup.LINUX) {
                OutlinedTextField(extra, { extra = it }, label = { Text(apt.packagesSpaceSeparated) },
                    isError = !valid, modifier = Modifier.fillMaxWidth())
                OutlinedButton(enabled = available, onClick = { review = LinuxPackages(upgrade = true) },
                    modifier = Modifier.fillMaxWidth()) { Text(apt.updateUpgradeAll) }
            }
        }
        if (!valid) ToolNote(t.invalidPackages, true)
        Button(enabled = valid && count > 0 && available, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            onClick = { review = LinuxPackages(names, nodeSource = node) }) { Text("${t.reviewPackages} ($count)") }
    }
    if (android && hasTools) buildTools { android = false }
    if (rea && local && target == LinuxRuntime.current()) {
        ToolDialog(L.settings.dialog.reaReverseEngineering, { rea = false }) {
            Text(subtitle, color = MaterialTheme.colorScheme.primary)
            ReaScreen(MaterialTheme.colorScheme.surface, BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                onOpenGroups = {}, onOpenAdbConnect = {}, onOpenPlugins = {}, setupOnly = true)
        }
    }
    review?.let { plan ->
        AlertDialog(onDismissRequest = { review = null }, title = {
            Text(if (plan.upgrade) apt.updateUpgradeAll else t.reviewPackages)
        }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, style = MaterialTheme.typography.titleMedium)
                Text(if (guest == null) t.rootReview else t.sudoReview)
                if (plan.upgrade) Text("apt-get update + apt-get upgrade")
                else Text(plan.packages.joinToString("  "))
                if (plan.nodeSource) Text(ChrootPackageBundle.NODE.description)
                if (!plan.upgrade && picks.any { it.group == PackageGroup.CONTAINERS }) ToolNote(t.containerPackagesHint, true)
            }
        }, confirmButton = {
            Button(enabled = available, onClick = {
                review = null
                if (AuthPreferences.currentRemoteMode) return@Button
                if (chroot != null) {
                    if (chroot !in ChrootManager.installs.value || ChrootManager.task.value?.running == true ||
                        AndroidDevManager.state.value.busy) return@Button
                    val title = if (plan.upgrade) apt.updatingUbuntu else apt.installingPackages
                    ChrootManager.runTask(context, "$title · ${chroot.name}") { log ->
                        check(chroot in ChrootManager.installs.value && !AuthPreferences.currentRemoteMode)
                        ChrootManager.execAsRoot(context, chroot.path,
                            ChrootScripts.packagesScript(plan.packages, plan.nodeSource, plan.upgrade), log)
                    }
                } else onGuestRequest(plan)
                onClose()
            }) { Text(if (plan.upgrade) apt.updateUpgradeAll else L.common.install) }
        }, dismissButton = { TextButton(onClick = { review = null }) { Text(L.common.cancel) } })
    }
}
