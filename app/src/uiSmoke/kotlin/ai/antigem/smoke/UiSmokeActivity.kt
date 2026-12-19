package ai.antigem.smoke

import ai.antigem.data.androiddev.*
import ai.antigem.data.androiddev.AndroidDevManager.Component
import ai.antigem.data.daemon.ProjectItem
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.droidspaces.*
import ai.antigem.ui.settings.GuestToolsDialog
import ai.antigem.ui.components.GuestOptionsPanel
import ai.antigem.ui.settings.PackageTargets
import ai.antigem.ui.settings.LinuxPackagesDialog
import ai.antigem.data.local.chroot.ChrootInstall
import ai.antigem.i18n.L
import ai.antigem.i18n.LanguageManager
import ai.antigem.theme.ThemeManager
import ai.antigem.ui.ide.WorkspaceAction
import ai.antigem.ui.ide.WorkspaceDock
import ai.antigem.ui.ide.WorkspaceHome
import ai.antigem.ui.run.QuickCommandsDialog
import ai.antigem.ui.settings.InstallationProgress
import ai.antigem.ui.settings.PackageDialog
import ai.antigem.ui.settings.ProfileEditor
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Only built by -PantigemUiSmoke=true. No bootstrap, real shell, downloads, bridge, chroot or installer. */
class UiSmokeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        check(packageName == "dev.kriz84.antigem.uipreview")
        // Keep this test off the user's main screen, including after a display change.
        window.decorView.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            if (view.display?.displayId == Display.DEFAULT_DISPLAY && !isFinishing) finishAndRemoveTask()
        }
        LanguageManager.init(this)
        ThemeManager.init(this)
        setContent {
            var dark by remember { mutableStateOf(true) }
            var language by remember { mutableStateOf(LanguageManager.currentId) }
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                key(language) {
                    SmokePages(
                        onTheme = { dark = !dark },
                        onLanguage = {
                            if (LanguageManager.apply(if (language == "de") "en" else "de")) language = LanguageManager.currentId
                        }
                    )
                }
            }
        }
    }
}

private fun inventory(os: GuestSystem = GuestSystem.NOBLE): ToolInventory {
    val target = ToolTarget("Ubuntu 26.04 · UI test", "/opt/antigem/android-sdk", true)
    val sdk = target.sdk
    val inventory = listOf(
        "META\tuser\t${os.id}", "META\tos\t${os.label}", "META\tosId\t${os.id}",
        "META\tosVersion\t${os.version}", "META\taptLlvm\t18,19", "META\tfreeKiB\t12582912",
        "META\tarch\taarch64", "META\tsdk\t$sdk", "META\tsdkDirectory\tpresent", "META\tcommandLine\tready",
        "META\tsystemCmake\t4.2.3", "META\tprofile\t.profile", "META\tprofileDigest\tnone", "VAR\tHOME\tdir\t/home/demo",
        "PKG\tjdk;21\t21\t/jdk21\t/bin/javac\tpresent", "PKG\tjdk;17\t17\t/jdk17\t/bin/javac\tpresent",
        "PKG\tndk;28.2.13676358\t28.2.13676358\t$sdk/ndk/28.2.13676358\t/bin/clang\tadapter",
        "PKG\tcmake;3.22.1\t3.22.1\t$sdk/cmake/3.22.1\t/usr/bin/cmake\tmismatch\t4.2.3",
        "PKG\tplatform-tools\t36.0.0\t$sdk/platform-tools\t/usr/bin/adb\tpresent",
        "PKG\tbuild-tools;36.0.0\t36.0.0\t$sdk/build-tools/36.0.0\t/bin/aapt2\twrong_host",
        "APT\t17", "APT\t21", "APT\t25", "END"
    )
    val env = checkNotNull(ToolEnvironment.parse(inventory.map { "AGV\t$it" }))
    val packages = listOf("platform-tools", "platforms;android-35", "platforms;android-36", "platforms;android-37",
        "build-tools;36.0.0", "build-tools;35.0.0", "cmdline-tools;21.0", "cmake;3.22.1", "cmake;4.1.2",
        "ndk;27.1.12297006", "ndk;28.2.13676358", "ndk;29.0.14206865")
    // A real catalog includes a license reference and text. This inert fixture lets the
    // normal validator reach review. Installation stays disabled in read-only mode.
    val catalog = AndroidCatalog(
        packages.associateWith { ToolPackage(it, bytes = 1024L * 1024L, license = "ui-test-only") },
        licenses = mapOf("ui-test-only" to "UI test only. No packages will be installed."),
        timestamp = System.currentTimeMillis()
    )
    return ToolInventory(target, env, catalog, null)
}

@Composable
private fun SmokePages(onTheme: () -> Unit, onLanguage: () -> Unit) {
    var page by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    val data = remember { inventory() }
    val state = remember {
        AndroidDevManager.State(ready = true, chroot = true, filesVersion = "1.2.7", packageApi = 2,
            installed = setOf(Component.BASE, Component.LAUNCHER, Component.JAVA, Component.CONTAINER))
    }
    val home = { page = "" }
    val folder = "/home/demo/Project"
    val select: (WorkspaceAction) -> Unit = {
        when (it) {
            WorkspaceAction.ENVIRONMENT -> page = "PATH"
            WorkspaceAction.COMMANDS -> page = "Commands"
            WorkspaceAction.RUN -> page = "Run"
            else -> result = it.title
        }
    }
    BackHandler(enabled = page.isNotBlank(), onBack = home)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp)) {
            Text("AntiGem UI Test", style = MaterialTheme.typography.titleLarge)
            if (result.isNotEmpty()) Text(result)
            if (page.isNotBlank()) TextButton(onClick = home) { Text("Home") }
            when (page) {
                "Container", "Live" -> {
                    val running = page == "Live"
                    val guest = Droidspaces.Container("debian-13", if (running) 555 else null, profile = GuestSystem.TRIXIE)
                    var snapshot by remember {
                        mutableStateOf(GuestOptions("sample", GuestSettings("debian-13", "", 0, listOf("sdcard")),
                            true, GuestSettings.folders, true, 64L shl 30, 2L shl 30, 130L shl 30,
                            1L shl 30, 1797606000L))
                    }
                    GuestOptionsPanel(guest, "/home/ubuntu/projects", { snapshot }, {
                        if (!running) null else GuestVitals("15m 20s", "172.29.2.15", 22440, 0, 3,
                            64000000, 60000000, "running", mapOf("/home/debian/projects" to "rw", "/sdcard" to "ro"),
                            listOf("1 systemd", "55 systemd-logind"))
                    }, { action, before, edit, _ ->
                        if (action == GuestAction.SAVE) snapshot = before.copy(settings = edit)
                        result = "UI test · $action"
                    }, home)
                }
                "Packages" -> {
                    val local = ChrootInstall("/data/local/antigem/ubuntu-26.04", "Ubuntu 26.04", "Ubuntu",
                        "aarch64", "ubuntu", 10459, "test", 0, false)
                    val running = Droidspaces.Container("debian-13", 555, profile = GuestSystem.TRIXIE)
                    var chosen by remember { mutableStateOf<GuestTools?>(null) }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(L.droidspaces.chooseSystem, style = MaterialTheme.typography.titleLarge)
                        Text(L.droidspaces.packageIntro)
                        PackageTargets(LinuxRuntime.Ubuntu(local), listOf(local),
                            listOf(running, Droidspaces.Container("ubuntu-2404")), null, false, false, null,
                            {}, { result = it.key }) { row ->
                            if (row.pid != null) chosen = GuestTools(LinuxRuntime.Guest(row,
                                requireNotNull(row.managed).account), ProjectsShare("/data/local/antigem/test", "ubuntu", 10459))
                            else result = L.droidspaces.packageStart
                        }
                        Text(result)
                    }
                    chosen?.let { tools ->
                        LinuxPackagesDialog(tools.guest, false, true, { result = it.packages.joinToString() },
                            { chosen = null }) { done ->
                            val snapshot = remember { inventory(GuestSystem.TRIXIE) }
                            GuestToolsDialog(tools, ToolInventory(tools.target, snapshot.environment, snapshot.catalog, null), done)
                        }
                    }
                }
                "Workspaces" -> WorkspacePreview(onLanguage)
                "DS Tools" -> {
                    val guest = LinuxRuntime.Guest(Droidspaces.Container("test-2404", 312, profile = GuestSystem.NOBLE),
                        GuestSystem.NOBLE.account)
                    val tools = GuestTools(guest, ProjectsShare("/data/local/antigem/test", "ubuntu", 10459))
                    GuestToolsDialog(tools, ToolInventory(tools.target, data.environment, data.catalog, null), home)
                }
                "IDE" -> {
                    WorkspaceHome(ProjectItem("Project", folder), WorkspaceAction.entries, select,
                        Modifier.fillMaxWidth().weight(1f))
                    WorkspaceDock(WorkspaceAction.entries, false, select)
                }
                "Progress" -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    InstallationProgress(state.copy(task = "batch", batch = listOf(Component.SDK),
                        reviewedPackages = listOf("ndk;27.1.12297006", "ndk;29.0.14206865"),
                        installing = Component.SDK, progress = "35%"),
                        MaterialTheme.colorScheme.surfaceVariant, BorderStroke(1.dp, MaterialTheme.colorScheme.outline), onStop = home)
                }
                "PATH" -> ProfileEditor(checkNotNull(BuildProfile.from(data.target, data.environment)), data.environment,
                    onSaved = {}, readOnly = true, onClose = home)
                "Commands", "Run" -> QuickCommandsDialog("ubuntu:demo", folder,
                    terminal = if (page == "Commands") "Bash 1" else null,
                    onInsert = if (page == "Commands") ({ line -> result = "Insert · $line"; true }) else null,
                    onRun = { name, command -> result = "$name · ${command.command}"; true },
                    onClose = home)
                "NDK", "SDK", "JDK", "Tools" -> {
                    val parts = when (page) {
                        "NDK" -> listOf(Component.NDK)
                        "SDK" -> listOf(Component.SDK)
                        "JDK" -> listOf(Component.JAVA)
                        else -> emptyList()
                    }
                    PackageDialog(parts, state, readOnly = data, onClose = home)
                }
                else -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row {
                        TextButton(onClick = onTheme) { Text("Dark / Light") }
                        TextButton(onClick = onLanguage) { Text("EN / DE · ${LanguageManager.currentId}") }
                    }
                    for (label in listOf("Container", "Live", "Packages", "Workspaces", "DS Tools", "Commands", "Run", "NDK", "SDK", "JDK", "Tools", "PATH", "Progress", "IDE")) {
                        OutlinedButton(onClick = { page = label; result = "" }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                    }
                }
            }
        }
    }
}
