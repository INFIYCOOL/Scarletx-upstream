package ai.antigem.data.websync

import ai.antigem.data.adb.AdbConnectManager
import ai.antigem.data.adb.DeviceAccess
import ai.antigem.data.adb.RootShell
import ai.antigem.data.adb.ShizukuShell
import ai.antigem.data.androiddev.AndroidDevManager
import ai.antigem.data.github.GitHubManager
import ai.antigem.data.local.LocalServerStatus
import ai.antigem.data.netcap.NetcapManager
import ai.antigem.data.netcap.NetcapRootCapture
import ai.antigem.data.rea.ReaManager
import ai.antigem.data.remote.dto.BuildWithGooglePluginDto
import ai.antigem.data.remote.dto.BuildWithGooglePluginItemDto
import ai.antigem.data.remote.dto.InstalledPluginDto
import ai.antigem.data.remote.dto.SkillDefinitionDto
import ai.antigem.data.skills.AgentSkillDto
import ai.antigem.data.vscreen.VScreen
import ai.antigem.data.websync.sync.Phase4ToolsDevicePageHandler
import ai.antigem.data.websync.sync.WebSyncPageSchema
import ai.antigem.domain.model.McpServerSpec
import ai.antigem.domain.model.McpServerState
import ai.antigem.ui.browser.BrowserExtension
import ai.antigem.ui.browser.PluginRepo
import ai.antigem.ui.browser.RepoListing
import ai.antigem.ui.browser.RepoPlugin
import ai.antigem.ui.components.pet.PetKind
import ai.antigem.ui.components.pet.PetPower
import ai.antigem.ui.components.pet.PetSettings
import ai.antigem.ui.components.pet.pack.PackInfo
import ai.antigem.ui.components.pet.pack.PetStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [Phase4ToolsDevicePageHandler].
 * Uses kotlinx.serialization.json and an in-memory [FakeAdapter] (no Robolectric, no org.json).
 */
class Phase4ToolsDevicePageHandlerTest {

    private class FakeAdapter : Phase4ToolsDevicePageHandler.Adapter {
        // MCP
        var mcpList = mutableListOf(
            McpServerState(
                name = "browser_mcp",
                spec = McpServerSpec(serverName = "browser_mcp", serverUrl = "http://127.0.0.1:8767/browser"),
                status = "MCP_SERVER_STATUS_CONNECTED",
                isEnabled = true
            )
        )
        var mcpErr: String? = null
        val savedMcpSpecs = mutableListOf<McpServerSpec>()

        override fun mcpServers(): List<McpServerState> = mcpList.toList()
        override fun mcpError(): String? = mcpErr
        override suspend fun refreshMcpServers(): Result<Unit> = Result.success(Unit)
        override suspend fun toggleMcpServer(serverName: String, enabled: Boolean): Result<Unit> {
            mcpList = mcpList.map { if (it.name == serverName) it.copy(isEnabled = enabled) else it }.toMutableList()
            return Result.success(Unit)
        }
        override suspend fun saveMcpServer(spec: McpServerSpec): Result<Unit> {
            savedMcpSpecs += spec
            mcpList.removeAll { it.name == spec.serverName }
            mcpList.add(McpServerState(name = spec.serverName, spec = spec, status = "MCP_SERVER_STATUS_CONNECTED", isEnabled = !spec.disabled))
            return Result.success(Unit)
        }
        override suspend fun deleteMcpServer(serverName: String): Result<Unit> {
            mcpList.removeAll { it.name == serverName }
            return Result.success(Unit)
        }
        override fun localBridgePort(): Int = 8767
        override fun localDeviceId(): String = "super-secret-device-id"
        override fun extensionMcpServerName(extensionId: String): String = "extension_$extensionId"
        override fun extensionMcpUrl(extensionId: String): String = "http://127.0.0.1:8867/mcp?extension=$extensionId"

        // Skills & Plugins
        var scope = "GLOBAL"
        var skills = listOf(SkillDefinitionDto(path = "/skills/debug", name = "debug", displayName = "Debug", description = "Find bugs"))
        var installedPlugs = mutableListOf(InstalledPluginDto(name = "firebase", displayName = "Firebase", version = "1.0.0"))
        var catalogPlugs = listOf(
            BuildWithGooglePluginItemDto(plugin = BuildWithGooglePluginDto(name = "Firebase", uid = "firebase", description = "Firebase tools")),
            BuildWithGooglePluginItemDto(plugin = BuildWithGooglePluginDto(name = "Cloud Run", uid = "cloudrun", description = "Deploy to Cloud Run"))
        )
        var ghSkillsResult: Result<List<AgentSkillDto>> = Result.success(
            listOf(AgentSkillDto(id = "my-skill", name = "My Skill", description = "Custom skill", enabled = true))
        )

        override fun skillsFilterScope(): String = scope
        override fun setSkillsFilterScope(scope: String) { this.scope = scope }
        override fun allSkills(): List<SkillDefinitionDto> = skills
        override suspend fun refreshSkills(): Result<Unit> = Result.success(Unit)
        override fun installedPlugins(): List<InstalledPluginDto> = installedPlugs.toList()
        override fun googlePluginsCatalog(): List<BuildWithGooglePluginItemDto> = catalogPlugs
        override suspend fun refreshPlugins(): Result<Unit> = Result.success(Unit)
        override suspend fun installGooglePlugin(pluginId: String, pluginName: String): Result<Unit> {
            installedPlugs.add(InstalledPluginDto(name = pluginId, displayName = pluginName, version = "1.0.0"))
            return Result.success(Unit)
        }
        override suspend fun deleteInstalledPlugin(pluginId: String, pluginName: String): Result<Unit> {
            installedPlugs.removeAll { it.name == pluginId }
            return Result.success(Unit)
        }
        override suspend fun listAgyGitHubSkills(): Result<List<AgentSkillDto>> = ghSkillsResult
        override suspend fun installAgyGitHubSkill(source: String, subpath: String?): Result<List<String>> = Result.success(listOf("added-skill"))
        override suspend fun updateAgyGitHubSkill(id: String): Result<Unit> = Result.success(Unit)
        override suspend fun removeAgyGitHubSkill(id: String): Result<Unit> = Result.success(Unit)
        override suspend fun setAgyGitHubSkillEnabled(id: String, enabled: Boolean): Result<Unit> = Result.success(Unit)

        // WebView Extensions
        var extList = mutableListOf(
            BrowserExtension(id = "ext_1", name = "Helper Ext", version = "1.0", description = "Helper", toolCount = 2, isEnabled = true)
        )
        var repos = mutableListOf(PluginRepo("antigem", "antigem_plugins"))
        var listings = mutableMapOf(
            "antigem/antigem_plugins" to RepoListing(
                title = "Official",
                plugins = listOf(RepoPlugin(path = "notes", id = "notes_ext", name = "Notes Ext", version = "1.2", description = "Notes", iconUrl = "")),
                fromIndex = true
            )
        )
        var lastUninstalledDeleteData: Boolean? = null

        override fun extensions(): List<BrowserExtension> = extList.toList()
        override fun isExtensionHostRunning(): Boolean = true
        override fun extensionHostError(): String? = null
        override suspend fun refreshExtensions(): Result<Unit> = Result.success(Unit)
        override suspend fun setExtensionEnabled(id: String, enabled: Boolean): Result<Unit> {
            extList = extList.map { if (it.id == id) it.copy(isEnabled = enabled) else it }.toMutableList()
            return Result.success(Unit)
        }
        override suspend fun reloadExtension(id: String): Result<Unit> = Result.success(Unit)
        override suspend fun uninstallExtension(id: String, deleteData: Boolean): Result<Unit> {
            lastUninstalledDeleteData = deleteData
            extList.removeAll { it.id == id }
            return Result.success(Unit)
        }
        override fun pluginRepos(): List<PluginRepo> = repos.toList()
        override fun pluginRepoListings(): Map<String, RepoListing> = listings.toMap()
        override fun pluginRepoErrors(): Map<String, String> = emptyMap()
        override fun findPluginUpdate(ext: BrowserExtension): RepoPlugin? = null
        override fun isRepoPluginInstalled(repo: PluginRepo, plugin: RepoPlugin): Boolean = extList.any { it.id == plugin.id }
        override suspend fun refreshPluginRepos(): Result<Unit> = Result.success(Unit)
        override fun addPluginRepo(input: String): Result<PluginRepo> {
            val r = PluginRepo(input.substringBefore('/'), input.substringAfter('/'))
            repos.add(r)
            return Result.success(r)
        }
        override fun removePluginRepo(label: String): Boolean = repos.removeAll { it.label == label }
        override suspend fun installRepoPlugin(repoLabel: String, pluginPath: String): Result<BrowserExtension> =
            Result.success(BrowserExtension(id = pluginPath, name = pluginPath, version = "1.0", description = ""))

        // Servers
        // Adapter exposes setRemoteMode(); keep the property setter off that JVM name.
        @set:kotlin.jvm.JvmName("setRemoteModeState")
        var remoteMode = false
        var bridgeUrl = "http://127.0.0.1:1236"
        var hubUrl = "http://127.0.0.1:1237"
        var rawSecretToken = "SECRET_TOKEN_DO_NOT_LEAK_12345"
        var serverRestarted = false

        override fun activeServerModeLabel(): String = if (remoteMode) "Remote Server" else "Phone (Termux)"
        override fun localServerStatus(): LocalServerStatus = LocalServerStatus.Running(1000L)
        override fun isRemoteMode(): Boolean = remoteMode
        override fun setRemoteMode(enabled: Boolean) { remoteMode = enabled }
        override fun currentBridgeHttpUrl(): String = bridgeUrl
        override fun currentHubUrl(): String = hubUrl
        override suspend fun saveBridgeHttpUrl(url: String) { bridgeUrl = url }
        override suspend fun saveHubUrl(url: String) { hubUrl = url }
        override fun securityTokenLength(): Int = rawSecretToken.length
        override fun pcPhoneName(): String = "Pixel Test"
        override fun restartLocalServer() { serverRestarted = true }

        // GitHub
        var ghState = GitHubManager.State(
            ghInstalled = true,
            ghVersion = "gh version 2.60.0",
            signedIn = true,
            account = GitHubManager.Account(
                login = "octocat", id = 1L, name = "Octocat", email = "octo@example.com",
                avatarUrl = null, htmlUrl = "https://github.com/octocat", bio = null, company = null,
                location = null, blog = null, publicRepos = 5, privateRepos = 1, followers = 10,
                following = 2, plan = "pro", createdAt = null
            ),
            gitCredentialHelper = true,
            gitUserName = "Octocat",
            gitUserEmail = "octo@example.com",
            repos = listOf(
                GitHubManager.Repo(
                    fullName = "octocat/hello", name = "hello", owner = "octocat", description = "Hello repo",
                    isPrivate = false, isFork = false, isArchived = false,
                    htmlUrl = "https://github.com/octocat/hello", cloneUrl = "https://github.com/octocat/hello.git",
                    pushedAt = null, stars = 42, language = "Kotlin"
                )
            ),
            reposLoaded = true
        )
        var installGhCalled = false

        override suspend fun githubStatusNow(): GitHubManager.State = ghState
        override fun githubState(): GitHubManager.State = ghState
        override fun isGithubRemote(): Boolean = false
        override fun githubInstallGh() { installGhCalled = true }
        override suspend fun githubStartBrowserLogin(): GitHubManager.State {
            ghState = ghState.copy(login = GitHubManager.Login.WaitingForBrowser("ABCD-1234", "https://github.com/login/device"))
            return ghState
        }
        override fun githubCancelLogin() { ghState = ghState.copy(login = GitHubManager.Login.Idle) }
        override suspend fun githubLoginWithToken(token: String): GitHubManager.State {
            ghState = ghState.copy(signedIn = true, login = GitHubManager.Login.Idle)
            return ghState
        }
        override suspend fun githubLogout(): GitHubManager.State {
            ghState = ghState.copy(signedIn = false, account = null, message = "Signed out")
            return ghState
        }
        override suspend fun githubSetupGit(): GitHubManager.State = ghState.copy(gitCredentialHelper = true, message = "Configured")
        override suspend fun githubSetGitIdentity(name: String, email: String): GitHubManager.State {
            ghState = ghState.copy(gitUserName = name, gitUserEmail = email, message = "Saved")
            return ghState
        }
        override suspend fun githubReposNow(reload: Boolean): Result<List<GitHubManager.Repo>> = Result.success(ghState.repos)
        override suspend fun githubCloneNow(cloneUrl: String, folder: String?): Result<String> =
            Result.success("/data/home/${folder ?: "hello"}")

        // Network Interceptor
        var netcapOn = true
        var netcapSt = NetcapManager.State(engine = NetcapManager.Engine.RUNNING, capturing = false)
        var netcapCapMode = NetcapRootCapture.Mode.VPN
        var vpnConsentNeeded = true
        var agentsStart = false
        var showSec = false
        var devSrv = listOf("dev.local")
        var homeIcon = false
        var canOverlay = false

        override fun isNetcapFeatureOn(): Boolean = netcapOn
        override fun setNetcapFeatureOn(on: Boolean) { netcapOn = on }
        override fun netcapState(): NetcapManager.State = netcapSt
        override suspend fun ensureNetcapStarted(): Boolean = true
        override fun netcapRootOffered(): Boolean = true
        override fun netcapMode(): NetcapRootCapture.Mode = netcapCapMode
        override fun setNetcapMode(mode: NetcapRootCapture.Mode) { netcapCapMode = mode }
        override fun netcapAgentsMayStart(): Boolean = agentsStart
        override fun setNetcapAgentsMayStart(on: Boolean) { agentsStart = on }
        override fun netcapShowSecrets(): Boolean = showSec
        override fun setNetcapShowSecrets(on: Boolean) { showSec = on }
        override fun netcapDevServers(): List<String> = devSrv
        override fun setNetcapDevServers(text: String) { devSrv = text.split(',').map { it.trim() }.filter { it.isNotEmpty() } }
        override fun netcapLastApps(): List<String> = listOf("com.example.app")
        override fun netcapProxyPort(): Int = 8787
        override fun netcapCertStatus(): String = "User CA installed"
        override fun netcapCanOverlay(): Boolean = canOverlay
        override fun netcapHomeIconEnabled(): Boolean = homeIcon
        override fun setNetcapHomeIconEnabled(on: Boolean) { homeIcon = on }
        override fun needsVpnConsent(): Boolean = vpnConsentNeeded
        override suspend fun startNetcapCapture(apps: List<String>): Result<Unit> {
            netcapSt = netcapSt.copy(capturing = true, apps = apps)
            return Result.success(Unit)
        }
        override fun stopNetcapCapture() { netcapSt = netcapSt.copy(capturing = false) }

        // Android Automation
        var accessibilityRunning = false
        var vscreenEnabled = false
        var vscreenSizeVal = VScreen.Size.BALANCED

        override fun isAccessibilityServiceRunning(): Boolean = accessibilityRunning
        override fun isAccessibilityEnabledInSettings(): Boolean = accessibilityRunning
        override fun canTakeAccessibilityScreenshots(): Boolean = true
        override fun deviceAccessDescription(): String = "ADB (localhost:5555)"
        override fun automationTools(): List<String> = listOf("android_get_status", "android_tap")
        override suspend fun enableAccessibilityViaShell(): Result<Unit> {
            accessibilityRunning = true
            return Result.success(Unit)
        }
        override fun isVScreenSupported(): Boolean = true
        override fun isVScreenEnabled(): Boolean = vscreenEnabled
        override fun setVScreenEnabled(on: Boolean) { vscreenEnabled = on }
        override fun vscreenSize(): VScreen.Size = vscreenSizeVal
        override fun setVScreenSize(size: VScreen.Size) { vscreenSizeVal = size }
        override fun vscreenState(): VScreen.State = VScreen.State(phase = VScreen.Phase.OFF)

        // ADB Connect
        var accessMode = DeviceAccess.Mode.ADB
        var adbSt = AdbConnectManager.State(
            adbInstalled = true,
            adbVersion = "Android Debug Bridge version 1.0.41",
            host = "localhost",
            devices = listOf(AdbConnectManager.Device("localhost:5555", "device"))
        )
        var lastConnectHost: String? = null
        var lastConnectPort: Int? = null
        var lastPairHost: String? = null
        var lastPairPort: Int? = null
        var lastPairCode: String? = null

        override fun deviceAccessMode(): DeviceAccess.Mode = accessMode
        override fun setDeviceAccessMode(mode: DeviceAccess.Mode) { accessMode = mode }
        override fun adbState(): AdbConnectManager.State = adbSt
        override fun adbSetHost(host: String) { adbSt = adbSt.copy(host = host); lastConnectHost = host; lastPairHost = host }
        override fun adbSetAutoReconnect(enabled: Boolean) { adbSt = adbSt.copy(autoReconnect = enabled) }
        override fun adbConnect(port: Int?) { lastConnectPort = port }
        override fun adbPairManually(port: Int, code: String) { lastPairPort = port; lastPairCode = code }
        override fun adbDisconnect(serial: String) { adbSt = adbSt.copy(devices = adbSt.devices.filterNot { it.serial == serial }) }
        override fun adbDisconnectAll() { adbSt = adbSt.copy(devices = emptyList()) }
        override fun adbInstall() {}
        override suspend fun adbRefresh() {}
        override fun shizukuStatus(): ShizukuShell.Status = ShizukuShell.Status(installed = true, running = true, granted = true, uid = 2000, version = 13)
        override fun rootState(): RootShell.State = RootShell.State(check = RootShell.Check.NO_SU)
        override suspend fun refreshShellStatus() {}

        // REA
        var reaSt = ReaManager.State(
            ready = true,
            filesVersion = "1.2.0",
            installed = setOf(ReaManager.Component.CONTAINER, ReaManager.Component.REA, ReaManager.Component.LAUNCHER),
            reaVersion = "6.8.0",
            groups = listOf(
                ReaManager.Group("apk", "APK Analysis", "Decompile APKs", builtin = true, tools = listOf("jadx_decompile"))
            ),
            defaultGroups = listOf(
                ReaManager.Group("apk", "APK Analysis", "Decompile APKs", builtin = true, tools = listOf("jadx_decompile"))
            )
        )

        override fun reaState(): ReaManager.State = reaSt
        override fun reaLauncher(): String = "/data/data/antigem.ai/files/usr/bin/rea-mcp"
        override fun reaServerEnv(groupIds: List<String>, mode: ReaManager.Mode): Map<String, String> =
            mapOf("REA_MODE" to mode.env, "REA_GROUPS" to if (groupIds.isEmpty()) "all" else groupIds.joinToString(","))
        override suspend fun reaRefresh(force: Boolean) {}
        override fun reaDownloadSetupFiles() {}
        override fun reaInstallComponent(step: String) {}
        override fun reaInstallRequired() {}
        override fun reaRunDoctor() {}
        override fun reaUninstall() {}
        override fun reaSetWebEnabled(on: Boolean) { reaSt = reaSt.copy(webEnabled = on) }
        override fun reaRefreshTools() {}
        override fun reaResetAllGroups() { reaSt = reaSt.copy(groups = reaSt.defaultGroups) }
        override fun reaCreateGroup(name: String, description: String): String {
            val id = name.lowercase().replace(' ', '-')
            reaSt = reaSt.copy(groups = reaSt.groups + ReaManager.Group(id, name, description, builtin = false, tools = emptyList()))
            return id
        }
        override fun reaUpdateGroup(id: String, name: String, description: String) {
            reaSt = reaSt.copy(groups = reaSt.groups.map { if (it.id == id) it.copy(name = name, description = description) else it })
        }
        override fun reaSetGroupTools(id: String, tools: List<String>) {
            reaSt = reaSt.copy(groups = reaSt.groups.map { if (it.id == id) it.copy(tools = tools) else it })
        }
        override fun reaDeleteGroup(id: String) {
            reaSt = reaSt.copy(groups = reaSt.groups.filterNot { it.id == id })
        }
        override fun reaResetGroup(id: String) {
            val def = reaSt.defaultGroups.firstOrNull { it.id == id } ?: return
            reaSt = reaSt.copy(groups = reaSt.groups.map { if (it.id == id) def else it })
        }

        // Android Dev
        var abi = "arm64-v8a"
        var devSt = AndroidDevManager.State(
            ready = true,
            filesVersion = "1.1.0",
            projectsDir = "/data/home/AndroidProjects",
            installed = setOf(
                AndroidDevManager.Component.CONTAINER,
                AndroidDevManager.Component.BASE,
                AndroidDevManager.Component.JAVA,
                AndroidDevManager.Component.SDK,
                AndroidDevManager.Component.LAUNCHER
            )
        )
        var lastDevAction: String? = null

        override fun targetAbi(): String = abi
        override fun androidDevState(): AndroidDevManager.State = devSt
        override suspend fun androidDevRefresh(force: Boolean) {}
        override fun androidDevInstallFramework(key: String) { lastDevAction = "fw:$key" }
        override fun androidDevInstallComponent(step: String) { lastDevAction = "comp:$step" }
        override fun androidDevTestBuild(key: String) { lastDevAction = "test:$key" }
        override fun androidDevRunDoctor() { lastDevAction = "doctor" }

        // Pets (pure in-memory PetSettings — never calls org.json-backed toJson/fromJson)
        var gemmyOn = true
        @get:kotlin.jvm.JvmName("petSettingsState")
        var petSettings = PetSettings()
        var packs = mutableListOf(
            PackInfo(
                id = "my_pack", name = "Pixel Fox", author = "Tester", license = "MIT",
                source = "", about = "A pixel fox", emoji = "🦊", pixelArt = true,
                animations = 5, frames = 20, cells = 20, bakedBytes = 1024L, diskBytes = 2048L,
                states = setOf("idle"), reactions = emptySet(), warnings = emptyList(), thumb = null,
                origin = "store", importedAt = 100L, looks = listOf("Autumn"), specialName = "Spark",
                treat = "Berry", storeSource = "antigem/antigem_pets", storeVersion = "1.0.0", storeSha = "abc"
            )
        )
        val builtInSource = PetStore.Source(
            key = "antigem/antigem_pets", name = "AntiGem Pets",
            rawRepo = "https://raw.githubusercontent.com/antigem/antigem_pets", ref = "HEAD",
            path = "", baseUrl = null, page = "https://github.com/antigem/antigem_pets", builtIn = true
        )
        var storeSources = mutableListOf(builtInSource)
        var storeCatalogs = mutableMapOf(
            builtInSource.key to PetStore.Catalog(
                entries = listOf(
                    PetStore.Entry(
                        source = builtInSource, id = "robo-cat", name = "Robo Cat", version = "1.0",
                        description = "A tiny robot cat", authors = listOf("Alice"), license = "MIT",
                        tags = listOf("cat"), emoji = "🤖", pixelArt = true, animations = 4, frames = 16,
                        states = listOf("idle"), previewUrl = "", zipUrl = "https://example.com/robo.zip",
                        zipFallbackUrl = "https://example.com/robo.zip", size = 1000L, sha256 = "0".repeat(64),
                        link = "https://github.com/antigem/antigem_pets", minApp = ""
                    )
                ),
                error = null, fetchedAt = 1000L, loading = false
            )
        )

        override suspend fun isGemmyEnabled(): Boolean = gemmyOn
        override suspend fun setGemmyEnabled(enabled: Boolean) { gemmyOn = enabled }
        override suspend fun getPetSettings(): PetSettings = petSettings
        override suspend fun updatePetSettings(transform: (PetSettings) -> PetSettings) {
            petSettings = transform(petSettings)
        }
        override fun installedPetPacks(): List<PackInfo> = packs.toList()
        override fun petPackInfo(id: String): PackInfo? = packs.firstOrNull { it.id == id }
        override suspend fun deletePetPack(id: String): Boolean = packs.removeAll { it.id == id }
        override fun petStoreSources(): List<PetStore.Source> = storeSources.toList()
        override fun petStoreCatalogs(): Map<String, PetStore.Catalog> = storeCatalogs.toMap()
        override fun petStoreStateOf(entry: PetStore.Entry): PetStore.State =
            if (packs.any { it.id == entry.id }) PetStore.State.INSTALLED else PetStore.State.GET
        override suspend fun petStoreRefresh() {}
        override suspend fun petStoreAddSource(text: String): Result<PetStore.Source> {
            val s = PetStore.Source(key = text, name = text, rawRepo = null, ref = "", path = "", baseUrl = null, page = text, builtIn = false)
            storeSources.add(s)
            return Result.success(s)
        }
        override fun petStoreRemoveSource(key: String) { storeSources.removeAll { it.key == key && !it.builtIn } }
        override suspend fun petStoreInstall(key: String): Result<String> {
            val id = key.substringAfter('#')
            packs.add(
                PackInfo(
                    id = id, name = "Robo Cat", author = "Alice", license = "MIT", source = "", about = "",
                    emoji = "🤖", pixelArt = true, animations = 4, frames = 16, cells = 16, bakedBytes = 500L,
                    diskBytes = 800L, states = emptySet(), reactions = emptySet(), warnings = emptyList(),
                    thumb = null, origin = "store", importedAt = 200L, looks = emptyList(), specialName = "", treat = ""
                )
            )
            return Result.success("Robo Cat")
        }

        override fun themeState() = Phase4ToolsDevicePageHandler.ThemeState(
            "SYSTEM", listOf("light_default" to "Default"), listOf("dark_default" to "Default"), "light_default", "dark_default"
        )
        override suspend fun setThemeMode(mode: String) = Unit
        override suspend fun selectTheme(themeId: String): Result<Unit> = Result.success(Unit)
        override suspend fun appearanceState() = Phase4ToolsDevicePageHandler.AppearanceState(
            1f, 1f, true, 2, true, false, "RIGHT", 16, listOf("newchat")
        )
        override suspend fun setAppearance(key: String, value: JsonElement?): Result<Unit> = Result.success(Unit)
        override fun filePickerState() = Phase4ToolsDevicePageHandler.FilePickerState(false, false, false, false, "/home")
        override fun setFilePickerOption(key: String, on: Boolean) = Unit
    }

    private fun assertValidPageSchema(page: JsonObject, expectedId: String) {
        assertEquals(expectedId, page["id"]!!.jsonPrimitive.content)
        assertTrue(page["title"]!!.jsonPrimitive.content.isNotBlank())
        val sections = page["sections"]!!.jsonArray
        assertTrue("Page $expectedId should have sections", sections.isNotEmpty())
        sections.forEach { secEl ->
            val sec = secEl.jsonObject
            assertTrue(sec["id"]!!.jsonPrimitive.content.isNotBlank())
            sec["items"]!!.jsonArray.forEach { itemEl ->
                val kind = itemEl.jsonObject["kind"]!!.jsonPrimitive.content
                assertNotEquals("action", kind)
                assertTrue("Invalid item kind '$kind' on $expectedId", kind in WebSyncPageSchema.VALID_SETTING_ITEM_KINDS)
            }
        }
    }

    @Test
    fun all14Phase4PagesBuildValidSettingsPageSchemas() = runTest {
        val adapter = FakeAdapter()
        val handler = Phase4ToolsDevicePageHandler(adapter)

        val pages = listOf(
            "MCP",
            "SKILLS_PLUGINS",
            "WEBVIEW_EXTENSIONS",
            "SERVERS",
            "GITHUB",
            "NETWORK_INTERCEPTOR",
            "ANDROID_AUTOMATION",
            "ADB_CONNECT",
            "REA",
            "REA_GROUPS",
            "ANDROID_DEV",
            "PETS",
            "PET_EDIT",
            "PET_EDIT:kitsu",
            "PET_EDIT:my_pack",
            "PET_STORE"
        )

        pages.forEach { id ->
            assertTrue("Handler should support $id", handler.supports(id))
            val page = handler.buildPage(id)
            assertNotNull("Expected non-null page for $id", page)
            assertValidPageSchema(page!!, id)
        }
    }

    @Test
    fun serversValidatesHttpUrlsAndNeverExposesRawSecurityToken() = runTest {
        val adapter = FakeAdapter()
        val handler = Phase4ToolsDevicePageHandler(adapter)

        val pageJson = handler.buildPage("SERVERS")!!.toString()
        assertFalse("Raw security token must never appear on SERVERS page", pageJson.contains(adapter.rawSecretToken))
        assertTrue(pageJson.contains("Configured ("))

        // Reject invalid schemes & empty/malformed URLs
        for (bad in listOf("", "ftp://example.com", "javascript:alert(1)", "http://", "not a url")) {
            val res = handler.handleChange("SERVERS", "remote_bridge_url", null, JsonPrimitive(bad))
            assertFalse("Expected rejection for '$bad'", res.ok)
            assertEquals("http://127.0.0.1:1236", adapter.bridgeUrl)
        }

        val okBridge = handler.handleChange("SERVERS", "remote_bridge_url", null, JsonPrimitive("https://my.vps.example.com:8443/"))
        assertTrue(okBridge.ok)
        assertEquals("warning", okBridge.level)
        assertEquals("https://my.vps.example.com:8443", adapter.bridgeUrl)

        val okHub = handler.handleChange("SERVERS", "remote_hub_url", null, JsonPrimitive("http://10.0.0.2:1237"))
        assertTrue(okHub.ok)
        assertEquals("http://10.0.0.2:1237", adapter.hubUrl)

        val fallbackPick = handler.handleAction("SERVERS", "pick_ssh_key", null, null, null)
        assertFalse(fallbackPick.ok)
        assertTrue(fallbackPick.androidOnlyFallback)

        val fallbackQr = handler.handleAction("SERVERS", "pair_pc_qr", null, null, null)
        assertFalse(fallbackQr.ok)
        assertTrue(fallbackQr.androidOnlyFallback)
    }

    @Test
    fun adbConnectValidatesHostAndPortRangeAndSplitsHostPort() = runTest {
        val adapter = FakeAdapter()
        val handler = Phase4ToolsDevicePageHandler(adapter)

        // Invalid ports rejected
        for (badPort in listOf("0", "65536", "-1", "abc")) {
            val res = handler.handleAction(
                "ADB_CONNECT",
                "adb_connect",
                null,
                null,
                buildJsonObject { put("host", "192.168.1.10"); put("port", badPort) }
            )
            assertFalse("Port '$badPort' should be rejected", res.ok)
        }

        // Blank host rejected
        val blankHost = handler.handleAction("ADB_CONNECT", "adb_connect", null, null, buildJsonObject { put("host", "  ") })
        assertFalse(blankHost.ok)

        // Split host:port parsed cleanly
        val splitConnect = handler.handleAction(
            "ADB_CONNECT",
            "adb_connect",
            null,
            null,
            buildJsonObject { put("host", "192.168.1.50:37421"); put("port", "") }
        )
        assertTrue(splitConnect.ok)
        assertEquals("Started; tap Refresh to check progress", splitConnect.message)
        assertEquals("192.168.1.50", adapter.lastConnectHost)
        assertEquals(37421, adapter.lastConnectPort)

        // Pair validation + success
        val badCode = handler.handleAction(
            "ADB_CONNECT",
            "adb_pair",
            null,
            null,
            buildJsonObject { put("host", "192.168.1.50"); put("port", "40123"); put("pairingCode", "123") }
        )
        assertFalse(badCode.ok)

        val okPair = handler.handleAction(
            "ADB_CONNECT",
            "adb_pair",
            null,
            null,
            buildJsonObject { put("host", "192.168.1.50"); put("port", "40123"); put("pairingCode", "654321") }
        )
        assertTrue(okPair.ok)
        assertEquals("Started; tap Refresh to check progress", okPair.message)
        assertEquals("192.168.1.50", adapter.lastPairHost)
        assertEquals(40123, adapter.lastPairPort)
        assertEquals("654321", adapter.lastPairCode)

        // Android-only fallbacks
        assertTrue(handler.handleAction("ADB_CONNECT", "open_wireless_debugging", null, null, null).androidOnlyFallback)
        assertTrue(handler.handleAction("ADB_CONNECT", "open_shizuku", null, null, null).androidOnlyFallback)
    }

    @Test
    fun githubAndAndroidDevRespectAsyncAndAbiGuards() = runTest {
        val adapter = FakeAdapter()
        val handler = Phase4ToolsDevicePageHandler(adapter)

        // GitHub install_gh is async job -> "Started; tap Refresh to check progress"
        val installGh = handler.handleAction("GITHUB", "install_gh", null, null, null)
        assertTrue(installGh.ok)
        assertEquals("Started; tap Refresh to check progress", installGh.message)
        assertTrue(adapter.installGhCalled)

        // Browser login returns openUrl + code
        val browserLogin = handler.handleAction("GITHUB", "start_browser_login", null, null, null)
        assertTrue(browserLogin.ok)
        assertEquals("https://github.com/login/device", browserLogin.openUrl)
        assertTrue(browserLogin.message!!.contains("ABCD-1234"))

        // Clone repo calls suspend cloneNow
        val cloneRes = handler.handleAction(
            "GITHUB",
            "github_repos",
            "octocat/hello",
            "clone_repo",
            buildJsonObject { put("folder", "hello-copy") }
        )
        assertTrue(cloneRes.ok)
        assertTrue(cloneRes.message!!.contains("/data/home/hello-copy"))

        // ANDROID_DEV x86_64 guard
        adapter.abi = "x86_64"
        val x86Page = handler.buildPage("ANDROID_DEV")!!
        val x86Text = x86Page.toString()
        assertTrue(x86Text.contains("arm64 devices only"))
        val x86Action = handler.handleAction("ANDROID_DEV", "android_dev_doctor", null, null, null)
        assertFalse(x86Action.ok)
    }

    @Test
    fun netcapAutomationAndExtensionsReturnAndroidOnlyFallbacks() = runTest {
        val adapter = FakeAdapter()
        val handler = Phase4ToolsDevicePageHandler(adapter)

        // Network Interceptor Android-only fallbacks
        adapter.vpnConsentNeeded = true
        val vpnConsentFallback = handler.handleAction(
            "NETWORK_INTERCEPTOR",
            "start_vpn_capture",
            null,
            null,
            buildJsonObject { put("apps", "com.example.target") }
        )
        assertFalse(vpnConsentFallback.ok)
        assertTrue(vpnConsentFallback.androidOnlyFallback)
        assertEquals("info", vpnConsentFallback.level)

        // When VPN consent already granted, capture starts cleanly
        adapter.vpnConsentNeeded = false
        val vpnStartOk = handler.handleAction(
            "NETWORK_INTERCEPTOR",
            "start_vpn_capture",
            null,
            null,
            buildJsonObject { put("apps", "com.example.target") }
        )
        assertTrue(vpnStartOk.ok)
        assertTrue(adapter.netcapSt.capturing)

        assertTrue(handler.handleAction("NETWORK_INTERCEPTOR", "install_cert", null, null, null).androidOnlyFallback)
        assertTrue(handler.handleAction("NETWORK_INTERCEPTOR", "overlay_permission", null, null, null).androidOnlyFallback)

        // Android Automation fallbacks & shell enable
        assertTrue(handler.handleAction("ANDROID_AUTOMATION", "open_accessibility_settings", null, null, null).androidOnlyFallback)
        assertTrue(handler.handleAction("ANDROID_AUTOMATION", "open_app_info", null, null, null).androidOnlyFallback)
        val enableShell = handler.handleAction("ANDROID_AUTOMATION", "enable_via_shell", null, null, null)
        assertTrue(enableShell.ok)
        assertTrue(adapter.accessibilityRunning)

        // WebView Extensions fallbacks & uninstall with deleteData
        assertTrue(handler.handleAction("WEBVIEW_EXTENSIONS", "install_zip", null, null, null).androidOnlyFallback)
        assertTrue(handler.handleAction("WEBVIEW_EXTENSIONS", "installed_extensions", "ext_1", "export_zip", null).androidOnlyFallback)
        val uninstallRes = handler.handleAction(
            "WEBVIEW_EXTENSIONS",
            "installed_extensions",
            "ext_1",
            "uninstall",
            buildJsonObject { put("deleteData", true) }
        )
        assertTrue(uninstallRes.ok)
        assertEquals(true, adapter.lastUninstalledDeleteData)
        assertTrue(adapter.extList.isEmpty())
    }

    @Test
    fun petsPetEditAndPetStoreRoundTripViaAdapterWithoutOrgJson() = runTest {
        val adapter = FakeAdapter()
        val handler = Phase4ToolsDevicePageHandler(adapter)

        // PETS changes
        assertTrue(handler.handleChange("PETS", "gemmy_enabled", null, JsonPrimitive(false)).ok)
        assertFalse(adapter.gemmyOn)

        assertTrue(handler.handleChange("PETS", "pet_kind", null, JsonPrimitive("kitsu")).ok)
        assertEquals(PetKind.KITSU, adapter.petSettings.kind)

        assertTrue(handler.handleChange("PETS", "pet_power", null, JsonPrimitive("LIVELY")).ok)
        assertEquals(PetPower.LIVELY, adapter.petSettings.power)

        assertTrue(handler.handleChange("PETS", "pet_size", null, JsonPrimitive("1.4")).ok)
        assertEquals(1.4f, adapter.petSettings.size, 0.01f)

        val outsideWarn = handler.handleChange("PETS", "pet_outside", null, JsonPrimitive(true))
        assertTrue(outsideWarn.ok)
        assertEquals("warning", outsideWarn.level)
        assertTrue(adapter.petSettings.outside)

        assertTrue(handler.handleAction("PETS", "import_pet_zip", null, null, null).androidOnlyFallback)

        // PET_EDIT drawn pet
        assertTrue(handler.handleChange("PET_EDIT:kitsu", "pet_nickname", null, JsonPrimitive("Foxy")).ok)
        assertTrue(handler.handleChange("PET_EDIT:kitsu", "pet_palette", null, JsonPrimitive("2")).ok)
        assertTrue(handler.handleChange("PET_EDIT:kitsu", "pet_option", null, JsonPrimitive("3")).ok)
        val kitsuLook = adapter.petSettings.look(PetKind.KITSU)
        assertEquals("Foxy", kitsuLook.nickname)
        assertEquals(2, kitsuLook.palette)
        assertEquals(3, kitsuLook.option)

        // PET_EDIT pack
        assertTrue(handler.handleChange("PET_EDIT:my_pack", "pack_hue", null, JsonPrimitive("120")).ok)
        assertTrue(handler.handleChange("PET_EDIT:my_pack", "pack_mirror", null, JsonPrimitive(true)).ok)
        assertTrue(handler.handleAction("PET_EDIT:my_pack", "pet_use_this", null, null, null).ok)
        assertEquals(PetKind.PACK, adapter.petSettings.kind)
        assertEquals("my_pack", adapter.petSettings.packId)
        assertEquals(120f, adapter.petSettings.packLook("my_pack").hue, 0.01f)
        assertTrue(adapter.petSettings.packLook("my_pack").mirror)
        assertTrue(handler.handleAction("PET_EDIT:my_pack", "export_pet_zip", null, null, null).androidOnlyFallback)

        val editPage = handler.buildPage("PET_EDIT:my_pack")!!
        val editItems = editPage["sections"]!!.jsonArray[0].jsonObject["items"]!!.jsonArray
        val useBtn = editItems.first { it.jsonObject["id"]!!.jsonPrimitive.content == "pet_use_this" }.jsonObject
        assertTrue(useBtn["disabled"]!!.jsonPrimitive.boolean)

        // PET_STORE install & use
        val addSrc = handler.handleAction("PET_STORE", "pet_store_sources", null, "add", buildJsonObject { put("source", "alice/pets") })
        assertTrue(addSrc.ok)
        val installPet = handler.handleAction("PET_STORE", "pet_store_entries", "antigem/antigem_pets#robo-cat", "install", null)
        assertTrue(installPet.ok)
        assertTrue(adapter.packs.any { it.id == "robo-cat" })
        val usePet = handler.handleAction("PET_STORE", "pet_store_entries", "antigem/antigem_pets#robo-cat", "use", null)
        assertTrue(usePet.ok)
        assertEquals("robo-cat", adapter.petSettings.packId)
    }

    @Test
    fun mcpPresetsAndCustomServerValidateAndPersist() = runTest {
        val adapter = FakeAdapter()
        val handler = Phase4ToolsDevicePageHandler(adapter)

        val stitchMissingKey = handler.handleAction("MCP", "agy_mcp_presets", null, "stitch", buildJsonObject { put("apiKey", "") })
        assertFalse(stitchMissingKey.ok)

        val stitchOk = handler.handleAction("MCP", "agy_mcp_presets", null, "stitch", buildJsonObject { put("apiKey", "stitch-key-123") })
        assertTrue(stitchOk.ok)
        assertTrue(adapter.savedMcpSpecs.any { it.serverName == "stitch" && it.headers["X-Goog-Api-Key"] == "stitch-key-123" })

        val badUrl = handler.handleAction(
            "MCP",
            "agy_mcp_servers",
            null,
            "add",
            buildJsonObject { put("name", "bad"); put("transport", "remote"); put("url", "ftp://bad") }
        )
        assertFalse(badUrl.ok)

        val toggleRes = handler.handleChange("MCP", "agy_mcp_servers", "browser_mcp", JsonPrimitive(false))
        assertTrue(toggleRes.ok)
        assertFalse(adapter.mcpList.first { it.name == "browser_mcp" }.isEnabled)
    }
}
