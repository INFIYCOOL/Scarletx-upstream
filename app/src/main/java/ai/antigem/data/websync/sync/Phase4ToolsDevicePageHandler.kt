package ai.antigem.data.websync.sync

import android.app.Application
import android.net.VpnService
import ai.antigem.BuildConfig
import ai.antigem.data.adb.AdbConnectManager
import ai.antigem.data.adb.DeviceAccess
import ai.antigem.data.adb.RootShell
import ai.antigem.data.adb.ShizukuShell
import ai.antigem.data.androiddev.AndroidDevManager
import ai.antigem.data.androiddev.AndroidToolInspector
import ai.antigem.data.automation.AndroidAutomation
import ai.antigem.data.files.AntiGemDocumentsProvider
import ai.antigem.data.github.GitHubManager
import ai.antigem.data.local.LocalServerManager
import ai.antigem.data.local.LocalServerStatus
import ai.antigem.data.local.chroot.ChrootManager
import ai.antigem.data.netcap.InterceptorLauncher
import ai.antigem.data.netcap.NetcapCert
import ai.antigem.data.netcap.NetcapFeature
import ai.antigem.data.netcap.NetcapManager
import ai.antigem.data.netcap.NetcapRootCapture
import ai.antigem.data.netcap.NetcapVpnService
import ai.antigem.data.pc.PcConnect
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.data.preferences.JumpButtonPosition
import ai.antigem.data.preferences.JumpButtonSetting
import ai.antigem.data.preferences.ReplyCostSetting
import ai.antigem.data.rea.ReaManager
import ai.antigem.data.remote.AndroidLocalBridgeServer
import ai.antigem.data.remote.LocalServerAuth
import ai.antigem.data.remote.dto.BuildWithGooglePluginItemDto
import ai.antigem.data.remote.dto.InstalledPluginDto
import ai.antigem.data.remote.dto.SkillDefinitionDto
import ai.antigem.data.skills.AgentSkillDto
import ai.antigem.data.skills.AgentSkillsClient
import ai.antigem.data.vscreen.VScreen
import ai.antigem.domain.model.AgentKind
import ai.antigem.domain.model.McpServerSpec
import ai.antigem.domain.model.McpServerState
import ai.antigem.theme.AppFontScale
import ai.antigem.theme.ThemeManager
import ai.antigem.ui.browser.BrowserExtension
import ai.antigem.ui.browser.BrowserExtensionManager
import ai.antigem.ui.browser.PluginRepo
import ai.antigem.ui.browser.PluginRepositories
import ai.antigem.ui.browser.RepoListing
import ai.antigem.ui.browser.RepoPlugin
import ai.antigem.ui.chat.ChatViewModel
import ai.antigem.ui.components.pet.PetKind
import ai.antigem.ui.components.pet.PetLook
import ai.antigem.ui.components.pet.PetPower
import ai.antigem.ui.components.pet.PetSettings
import ai.antigem.ui.components.pet.pack.PackInfo
import ai.antigem.ui.components.pet.pack.PackLook
import ai.antigem.ui.components.pet.pack.PetPacks
import ai.antigem.ui.components.pet.pack.PetStore
import ai.antigem.ui.netcap.NetFloating
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Phase 4 Web Sync settings handler covering Tools, Device & Pets:
 * `MCP`, `SKILLS_PLUGINS`, `WEBVIEW_EXTENSIONS`, `SERVERS`, `GITHUB`, `NETWORK_INTERCEPTOR`,
 * `ANDROID_AUTOMATION`, `ADB_CONNECT`, `REA`, `REA_GROUPS`, `ANDROID_DEV`, `PETS`, `PET_EDIT`, `PET_STORE`.
 *
 * Thin JSON/command controller delegating directly to the authoritative Android managers via [Adapter].
 */
class Phase4ToolsDevicePageHandler(
    private val adapter: Adapter
) : SettingsPageHandler {

    constructor(
        application: Application,
        viewModelProvider: (() -> ChatViewModel)? = null
    ) : this(DefaultAdapter(application, viewModelProvider))

    /** Settings → Themes, as the web page shows it. */
    data class ThemeState(
        val mode: String,
        val lightThemes: List<Pair<String, String>>,
        val darkThemes: List<Pair<String, String>>,
        val lightId: String,
        val darkId: String
    )

    /** Settings → Appearance, as the web page shows it. */
    data class AppearanceState(
        val appFontScale: Float,
        val chatFontScale: Float,
        val groupAgentSteps: Boolean,
        val groupStepsMin: Int,
        val showMessageStats: Boolean,
        val showReplyCost: Boolean,
        val jumpPosition: String,
        val jumpSideOffset: Int,
        val headerItems: List<String>
    )

    /** Settings → Files in other apps, as the web page shows it. */
    data class FilePickerState(
        val enabled: Boolean,
        val chrootShown: Boolean,
        val hiddenShown: Boolean,
        val hasChroot: Boolean,
        val homePath: String
    )

    interface Adapter {
        // ---- MCP ----
        fun mcpServers(): List<McpServerState>
        fun mcpError(): String?
        suspend fun refreshMcpServers(): Result<Unit>
        suspend fun toggleMcpServer(serverName: String, enabled: Boolean): Result<Unit>
        suspend fun saveMcpServer(spec: McpServerSpec): Result<Unit>
        suspend fun deleteMcpServer(serverName: String): Result<Unit>
        fun localBridgePort(): Int
        fun localDeviceId(): String
        fun extensionMcpServerName(extensionId: String): String
        fun extensionMcpUrl(extensionId: String): String

        // ---- Skills & Plugins ----
        fun skillsFilterScope(): String
        fun setSkillsFilterScope(scope: String)
        fun allSkills(): List<SkillDefinitionDto>
        suspend fun refreshSkills(): Result<Unit>
        fun installedPlugins(): List<InstalledPluginDto>
        fun googlePluginsCatalog(): List<BuildWithGooglePluginItemDto>
        suspend fun refreshPlugins(): Result<Unit>
        suspend fun installGooglePlugin(pluginId: String, pluginName: String): Result<Unit>
        suspend fun deleteInstalledPlugin(pluginId: String, pluginName: String): Result<Unit>
        suspend fun listAgyGitHubSkills(): Result<List<AgentSkillDto>>
        suspend fun installAgyGitHubSkill(source: String, subpath: String?): Result<List<String>>
        suspend fun updateAgyGitHubSkill(id: String): Result<Unit>
        suspend fun removeAgyGitHubSkill(id: String): Result<Unit>
        suspend fun setAgyGitHubSkillEnabled(id: String, enabled: Boolean): Result<Unit>

        // ---- WebView Extensions ----
        fun extensions(): List<BrowserExtension>
        fun isExtensionHostRunning(): Boolean
        fun extensionHostError(): String?
        suspend fun refreshExtensions(): Result<Unit>
        suspend fun setExtensionEnabled(id: String, enabled: Boolean): Result<Unit>
        suspend fun reloadExtension(id: String): Result<Unit>
        suspend fun uninstallExtension(id: String, deleteData: Boolean): Result<Unit>
        fun pluginRepos(): List<PluginRepo>
        fun pluginRepoListings(): Map<String, RepoListing>
        fun pluginRepoErrors(): Map<String, String>
        fun findPluginUpdate(ext: BrowserExtension): RepoPlugin?
        fun isRepoPluginInstalled(repo: PluginRepo, plugin: RepoPlugin): Boolean
        suspend fun refreshPluginRepos(): Result<Unit>
        fun addPluginRepo(input: String): Result<PluginRepo>
        fun removePluginRepo(label: String): Boolean
        suspend fun installRepoPlugin(repoLabel: String, pluginPath: String): Result<BrowserExtension>

        // ---- Servers ----
        fun activeServerModeLabel(): String
        fun localServerStatus(): LocalServerStatus
        fun isRemoteMode(): Boolean
        fun setRemoteMode(enabled: Boolean)
        fun currentBridgeHttpUrl(): String
        fun currentHubUrl(): String
        suspend fun saveBridgeHttpUrl(url: String)
        suspend fun saveHubUrl(url: String)
        fun securityTokenLength(): Int
        fun pcPhoneName(): String
        fun restartLocalServer()

        // ---- GitHub ----
        suspend fun githubStatusNow(): GitHubManager.State
        fun githubState(): GitHubManager.State
        fun isGithubRemote(): Boolean
        fun githubInstallGh()
        suspend fun githubStartBrowserLogin(): GitHubManager.State
        fun githubCancelLogin()
        suspend fun githubLoginWithToken(token: String): GitHubManager.State
        suspend fun githubLogout(): GitHubManager.State
        suspend fun githubSetupGit(): GitHubManager.State
        suspend fun githubSetGitIdentity(name: String, email: String): GitHubManager.State
        suspend fun githubReposNow(reload: Boolean): Result<List<GitHubManager.Repo>>
        suspend fun githubCloneNow(cloneUrl: String, folder: String?): Result<String>

        // ---- Network Interceptor ----
        fun isNetcapFeatureOn(): Boolean
        fun setNetcapFeatureOn(on: Boolean)
        fun netcapState(): NetcapManager.State
        suspend fun ensureNetcapStarted(): Boolean
        fun netcapRootOffered(): Boolean
        fun netcapMode(): NetcapRootCapture.Mode
        fun setNetcapMode(mode: NetcapRootCapture.Mode)
        fun netcapAgentsMayStart(): Boolean
        fun setNetcapAgentsMayStart(on: Boolean)
        fun netcapShowSecrets(): Boolean
        fun setNetcapShowSecrets(on: Boolean)
        fun netcapDevServers(): List<String>
        fun setNetcapDevServers(text: String)
        fun netcapLastApps(): List<String>
        fun netcapProxyPort(): Int
        fun netcapCertStatus(): String
        fun netcapCanOverlay(): Boolean
        fun netcapHomeIconEnabled(): Boolean
        fun setNetcapHomeIconEnabled(on: Boolean)
        fun needsVpnConsent(): Boolean
        suspend fun startNetcapCapture(apps: List<String>): Result<Unit>
        fun stopNetcapCapture()

        // ---- Android Automation ----
        fun isAccessibilityServiceRunning(): Boolean
        fun isAccessibilityEnabledInSettings(): Boolean
        fun canTakeAccessibilityScreenshots(): Boolean
        fun deviceAccessDescription(): String
        fun automationTools(): List<String>
        suspend fun enableAccessibilityViaShell(): Result<Unit>
        fun isVScreenSupported(): Boolean
        fun isVScreenEnabled(): Boolean
        fun setVScreenEnabled(on: Boolean)
        fun vscreenSize(): VScreen.Size
        fun setVScreenSize(size: VScreen.Size)
        fun vscreenState(): VScreen.State

        // ---- ADB Connect ----
        fun deviceAccessMode(): DeviceAccess.Mode
        fun setDeviceAccessMode(mode: DeviceAccess.Mode)
        fun adbState(): AdbConnectManager.State
        fun adbSetHost(host: String)
        fun adbSetAutoReconnect(enabled: Boolean)
        fun adbConnect(port: Int?)
        fun adbPairManually(port: Int, code: String)
        fun adbDisconnect(serial: String)
        fun adbDisconnectAll()
        fun adbInstall()
        suspend fun adbRefresh()
        fun shizukuStatus(): ShizukuShell.Status
        fun rootState(): RootShell.State
        suspend fun refreshShellStatus()

        // ---- REA ----
        fun reaState(): ReaManager.State
        fun reaLauncher(): String
        fun reaServerEnv(groupIds: List<String>, mode: ReaManager.Mode): Map<String, String>
        suspend fun reaRefresh(force: Boolean = false)
        fun reaDownloadSetupFiles()
        fun reaInstallComponent(step: String)
        fun reaInstallRequired()
        fun reaRunDoctor()
        fun reaUninstall()
        fun reaSetWebEnabled(on: Boolean)
        fun reaRefreshTools()
        fun reaResetAllGroups()
        fun reaCreateGroup(name: String, description: String): String
        fun reaUpdateGroup(id: String, name: String, description: String)
        fun reaSetGroupTools(id: String, tools: List<String>)
        fun reaDeleteGroup(id: String)
        fun reaResetGroup(id: String)

        // ---- Android Dev ----
        fun targetAbi(): String
        fun androidDevState(): AndroidDevManager.State
        suspend fun androidDevRefresh(force: Boolean = false)
        fun androidDevInstallFramework(key: String)
        fun androidDevInstallComponent(step: String)
        fun androidDevTestBuild(key: String)
        fun androidDevRunDoctor()

        // ---- Pets ----
        suspend fun isGemmyEnabled(): Boolean
        suspend fun setGemmyEnabled(enabled: Boolean)
        suspend fun getPetSettings(): PetSettings
        suspend fun updatePetSettings(transform: (PetSettings) -> PetSettings)
        fun installedPetPacks(): List<PackInfo>
        fun petPackInfo(id: String): PackInfo?
        suspend fun deletePetPack(id: String): Boolean
        fun petStoreSources(): List<PetStore.Source>
        fun petStoreCatalogs(): Map<String, PetStore.Catalog>
        fun petStoreStateOf(entry: PetStore.Entry): PetStore.State
        suspend fun petStoreRefresh()
        suspend fun petStoreAddSource(text: String): Result<PetStore.Source>
        fun petStoreRemoveSource(key: String)
        suspend fun petStoreInstall(key: String): Result<String>

        // ---- Themes, Appearance & File Picker ----
        fun themeState(): ThemeState
        suspend fun setThemeMode(mode: String)
        suspend fun selectTheme(themeId: String): Result<Unit>
        suspend fun appearanceState(): AppearanceState
        suspend fun setAppearance(key: String, value: JsonElement?): Result<Unit>
        fun filePickerState(): FilePickerState
        fun setFilePickerOption(key: String, on: Boolean)
    }

    override val supportedPages: Set<String> = setOf(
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
        "PET_EDIT:*",
        "PET_STORE",
        "THEMES",
        "APPEARANCE",
        "FILE_PICKER"
    )

    override suspend fun buildPage(pageId: String): JsonObject? = when {
        pageId == "MCP" -> buildMcpPage()
        pageId == "SKILLS_PLUGINS" -> buildSkillsPluginsPage()
        pageId == "WEBVIEW_EXTENSIONS" -> buildWebViewExtensionsPage()
        pageId == "SERVERS" -> buildServersPage()
        pageId == "GITHUB" -> buildGithubPage()
        pageId == "NETWORK_INTERCEPTOR" -> buildNetworkInterceptorPage()
        pageId == "ANDROID_AUTOMATION" -> buildAndroidAutomationPage()
        pageId == "ADB_CONNECT" -> buildAdbConnectPage()
        pageId == "REA" -> buildReaPage()
        pageId == "REA_GROUPS" -> buildReaGroupsPage()
        pageId == "ANDROID_DEV" -> buildAndroidDevPage()
        pageId == "PETS" -> buildPetsPage()
        pageId == "PET_EDIT" || pageId.startsWith("PET_EDIT:") -> buildPetEditPage(pageId)
        pageId == "PET_STORE" -> buildPetStorePage()
        pageId == "THEMES" -> buildThemesPage()
        pageId == "APPEARANCE" -> buildAppearancePage()
        pageId == "FILE_PICKER" -> buildFilePickerPage()
        else -> null
    }

    override suspend fun handleAction(
        pageId: String,
        itemId: String,
        rowId: String?,
        actionId: String?,
        values: JsonObject?
    ): WebSyncActionResult = when {
        pageId == "MCP" -> handleMcpAction(itemId, rowId, actionId, values)
        pageId == "SKILLS_PLUGINS" -> handleSkillsPluginsAction(itemId, rowId, actionId, values)
        pageId == "WEBVIEW_EXTENSIONS" -> handleWebViewExtensionsAction(itemId, rowId, actionId, values)
        pageId == "SERVERS" -> handleServersAction(itemId)
        pageId == "GITHUB" -> handleGithubAction(itemId, rowId, actionId, values)
        pageId == "NETWORK_INTERCEPTOR" -> handleNetworkInterceptorAction(itemId, values)
        pageId == "ANDROID_AUTOMATION" -> handleAndroidAutomationAction(itemId)
        pageId == "ADB_CONNECT" -> handleAdbConnectAction(itemId, rowId, actionId, values)
        pageId == "REA" -> handleReaAction(itemId, rowId, actionId)
        pageId == "REA_GROUPS" -> handleReaGroupsAction(itemId, rowId, actionId, values)
        pageId == "ANDROID_DEV" -> handleAndroidDevAction(itemId, rowId, actionId)
        pageId == "PETS" -> handlePetsAction(itemId)
        pageId == "PET_EDIT" || pageId.startsWith("PET_EDIT:") -> handlePetEditAction(pageId, itemId)
        pageId == "PET_STORE" -> handlePetStoreAction(itemId, rowId, actionId, values)
        pageId == "APPEARANCE" -> handleAppearanceAction(itemId)
        else -> WebSyncActionResult(ok = false, message = "Unknown page: $pageId", refreshPage = false)
    }

    override suspend fun handleChange(
        pageId: String,
        itemId: String,
        rowId: String?,
        value: JsonElement?
    ): WebSyncActionResult = when {
        pageId == "MCP" -> handleMcpChange(itemId, rowId, value)
        pageId == "SKILLS_PLUGINS" -> handleSkillsPluginsChange(itemId, rowId, value)
        pageId == "WEBVIEW_EXTENSIONS" -> handleWebViewExtensionsChange(itemId, rowId, value)
        pageId == "SERVERS" -> handleServersChange(itemId, value)
        pageId == "NETWORK_INTERCEPTOR" -> handleNetworkInterceptorChange(itemId, value)
        pageId == "ANDROID_AUTOMATION" -> handleAndroidAutomationChange(itemId, value)
        pageId == "ADB_CONNECT" -> handleAdbConnectChange(itemId, value)
        pageId == "REA" -> handleReaChange(itemId, value)
        pageId == "PETS" -> handlePetsChange(itemId, value)
        pageId == "PET_EDIT" || pageId.startsWith("PET_EDIT:") -> handlePetEditChange(pageId, itemId, value)
        pageId == "THEMES" -> handleThemesChange(itemId, value)
        pageId == "APPEARANCE" -> handleAppearanceChange(itemId, value)
        pageId == "FILE_PICKER" -> handleFilePickerChange(itemId, value)
        else -> WebSyncActionResult(ok = false, message = "Unsupported change on $pageId/$itemId", refreshPage = false)
    }

    // =========================================================================
    // 1. MCP
    // =========================================================================

    private fun buildMcpPage(): JsonObject {
        val servers = adapter.mcpServers()
        val serverNames = servers.map { it.name }.toSet()
        val reaLauncher = adapter.reaLauncher()
        val hasRea = servers.any {
            val cmd = it.spec?.command
            it.spec?.serverUrl.isNullOrBlank() && cmd != null &&
                (cmd == reaLauncher || cmd.endsWith("/rea-mcp") || cmd == "rea-mcp")
        }
        val enabledExts = adapter.extensions().filter { it.isEnabled }
        val addForm = mcpServerAddForm()

        val presets = listOf(
            WebSyncPageSchema.presetTile(
                id = "browser_mcp",
                name = "Browser Automation",
                subtitle = "Control the in-app browser",
                icon = "language",
                accent = "info",
                added = "browser_mcp" in serverNames
            ),
            WebSyncPageSchema.presetTile(
                id = AndroidLocalBridgeServer.NOTES_MCP_NAME,
                name = "Notes & To-dos",
                subtitle = "Read & edit your notes",
                icon = "edit_note",
                accent = "warning",
                added = AndroidLocalBridgeServer.NOTES_MCP_NAME in serverNames
            ),
            WebSyncPageSchema.presetTile(
                id = AndroidLocalBridgeServer.JARVIS_MCP_NAME,
                name = "Jarvis",
                subtitle = "Voice control of AntiGem",
                icon = "record_voice_over",
                accent = "accent-teal",
                added = AndroidLocalBridgeServer.JARVIS_MCP_NAME in serverNames
            ),
            WebSyncPageSchema.presetTile(
                id = AndroidLocalBridgeServer.THEME_MCP_NAME,
                name = "Theme",
                subtitle = "Create & switch app themes",
                icon = "palette",
                accent = "accent-alt",
                added = AndroidLocalBridgeServer.THEME_MCP_NAME in serverNames
            ),
            WebSyncPageSchema.presetTile(
                id = "stitch",
                name = "Stitch",
                subtitle = "Google Stitch UI design",
                icon = "palette",
                accent = "accent-pink",
                added = "stitch" in serverNames,
                form = listOf(
                    WebSyncPageSchema.formField(
                        id = "apiKey",
                        label = "Stitch API Key (X-Goog-Api-Key)",
                        kind = "password",
                        placeholder = "Paste API key",
                        required = true
                    )
                )
            ),
            WebSyncPageSchema.presetTile(
                id = "google_flow_mcp",
                name = "Google Flow",
                subtitle = "Google Flow automation",
                icon = "auto_awesome",
                accent = "primary",
                added = "google_flow_mcp" in serverNames
            ),
            WebSyncPageSchema.presetTile(
                id = AndroidLocalBridgeServer.ANDROID_AUTOMATION_MCP_NAME,
                name = "Android Automation",
                subtitle = "Tap, type & read this phone",
                icon = "phone_android",
                accent = "accent-teal",
                added = AndroidLocalBridgeServer.ANDROID_AUTOMATION_MCP_NAME in serverNames
            ),
            WebSyncPageSchema.presetTile(
                id = AndroidLocalBridgeServer.NETWORK_MCP_NAME,
                name = "Network Interceptor",
                subtitle = "Inspect HTTP(S) traffic",
                icon = "network_check",
                accent = "success",
                added = AndroidLocalBridgeServer.NETWORK_MCP_NAME in serverNames
            ),
            WebSyncPageSchema.presetTile(
                id = "rea",
                name = "Reverse Engineering (REA)",
                subtitle = "APK & native analysis in Ubuntu",
                icon = "bug_report",
                accent = "accent-pink",
                added = hasRea,
                form = listOf(
                    WebSyncPageSchema.formField("name", "Server Name", "text", value = "rea", required = true),
                    WebSyncPageSchema.formField(
                        id = "mode",
                        label = "Tool Mode",
                        kind = "select",
                        value = "lazy",
                        options = listOf(
                            SettingOptionData("lazy", "On-demand (4 gateway tools)"),
                            SettingOptionData("direct", "Direct (all selected tools)")
                        )
                    ),
                    WebSyncPageSchema.formField("groups", "Tool Groups (comma-separated, or all)", "text", value = "all")
                )
            ),
            WebSyncPageSchema.presetTile(
                id = "custom_plugin_mcp",
                name = "Custom Plugin MCP",
                subtitle = if (enabledExts.isEmpty()) "No enabled plugins installed" else "Pick an enabled plugin",
                icon = "extension",
                accent = "primary",
                disabled = enabledExts.isEmpty(),
                form = if (enabledExts.isEmpty()) null else listOf(
                    WebSyncPageSchema.formField(
                        id = "extensionId",
                        label = "Enabled Plugin",
                        kind = "select",
                        value = enabledExts.first().id,
                        options = enabledExts.map { SettingOptionData(it.id, it.name.ifBlank { it.id }) },
                        required = true
                    )
                )
            ),
            WebSyncPageSchema.presetTile(
                id = "custom_server",
                name = "Custom Server",
                subtitle = "Add HTTP/SSE or stdio MCP",
                icon = "add",
                form = addForm
            )
        )

        val rows = servers.map { s ->
            val target = s.spec?.serverUrl?.takeIf { it.isNotBlank() }
                ?: s.spec?.command?.takeIf { it.isNotBlank() }
                ?: ""
            val errPart = s.error?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            val sub = buildString {
                if (target.isNotBlank()) append(target).append(" · ")
                append("${s.tools.size} tools")
                append(errPart)
            }
            val (statusLabel, tone) = when {
                !s.isEnabled -> "Disabled" to "muted"
                !s.error.isNullOrBlank() -> "Error" to "error"
                s.status.contains("CONNECTED", ignoreCase = true) || s.status.contains("READY", ignoreCase = true) -> "Connected" to "ok"
                else -> s.status.removePrefix("MCP_SERVER_STATUS_").lowercase().replaceFirstChar { it.uppercase() } to "muted"
            }
            WebSyncPageSchema.listRow(
                id = s.name,
                title = s.name,
                subtitle = sub,
                status = statusLabel,
                statusTone = tone,
                toggle = s.isEnabled,
                actions = listOf(
                    WebSyncPageSchema.rowAction(
                        id = "delete",
                        label = "Delete",
                        danger = true,
                        confirm = "Remove MCP server '${s.name}'?"
                    )
                )
            )
        }

        val serverItems = mutableListOf<JsonObject>()
        adapter.mcpError()?.takeIf { it.isNotBlank() }?.let { err ->
            serverItems += WebSyncPageSchema.infoItem("agy_mcp_error", "Daemon Status", err, tone = "error")
        }
        serverItems += WebSyncPageSchema.listItem(
            id = "agy_mcp_servers",
            label = "Configured Servers",
            rows = rows,
            emptyText = "No MCP servers configured yet.",
            addLabel = "Add MCP Server",
            addForm = addForm
        )
        serverItems += WebSyncPageSchema.buttonItem(
            id = "refresh_mcp",
            label = "Refresh MCP Servers",
            description = "Reload MCP server states and discovered tools"
        )

        return WebSyncPageSchema.page(
            id = "MCP",
            title = "MCP Servers",
            sections = listOf(
                WebSyncPageSchema.section(
                    id = "agy_mcp_presets_sec",
                    title = "Quick Presets",
                    agent = "AGY",
                    items = listOf(
                        WebSyncPageSchema.presetsItem(
                            id = "agy_mcp_presets",
                            label = "Built-in & Popular MCPs",
                            tiles = presets
                        )
                    )
                ),
                WebSyncPageSchema.section(
                    id = "agy_mcp_servers_sec",
                    title = "Configured Servers",
                    agent = "AGY",
                    items = serverItems
                )
            )
        )
    }

    private fun mcpServerAddForm(): List<JsonObject> = listOf(
        WebSyncPageSchema.formField("name", "Server Name", "text", placeholder = "my_mcp", required = true),
        WebSyncPageSchema.formField(
            id = "transport",
            label = "Transport",
            kind = "select",
            value = "remote",
            options = listOf(
                SettingOptionData("remote", "Remote (HTTP / SSE)"),
                SettingOptionData("local", "Local (stdio command)")
            ),
            required = true
        ),
        WebSyncPageSchema.formField(
            id = "url",
            label = "Server URL",
            kind = "text",
            placeholder = "https://example.com/mcp",
            showWhenField = "transport",
            showWhenValues = listOf("remote")
        ),
        WebSyncPageSchema.formField(
            id = "command",
            label = "Command",
            kind = "text",
            placeholder = "npx",
            showWhenField = "transport",
            showWhenValues = listOf("local")
        ),
        WebSyncPageSchema.formField(
            id = "args",
            label = "Arguments (space-separated)",
            kind = "text",
            placeholder = "-y @modelcontextprotocol/server-filesystem /path",
            showWhenField = "transport",
            showWhenValues = listOf("local")
        )
    )

    private suspend fun handleMcpAction(
        itemId: String,
        rowId: String?,
        actionId: String?,
        values: JsonObject?
    ): WebSyncActionResult = when (itemId) {
        "refresh_mcp" -> {
            adapter.refreshMcpServers().fold(
                onSuccess = { WebSyncActionResult(ok = true, message = "MCP servers refreshed") },
                onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Refresh failed") }
            )
        }
        "agy_mcp_presets" -> handleMcpPresetAction(actionId, values)
        "agy_mcp_servers" -> when (actionId) {
            "add" -> saveMcpFromForm(values)
            "delete" -> {
                val target = rowId ?: return WebSyncActionResult(ok = false, message = "Missing server name", refreshPage = false)
                adapter.deleteMcpServer(target).fold(
                    onSuccess = { WebSyncActionResult(ok = true, message = "Removed '$target'") },
                    onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to remove '$target'") }
                )
            }
            else -> WebSyncActionResult(ok = false, message = "Unknown MCP server action: $actionId", refreshPage = false)
        }
        else -> WebSyncActionResult(ok = false, message = "Unknown MCP item: $itemId", refreshPage = false)
    }

    private suspend fun handleMcpPresetAction(actionId: String?, values: JsonObject?): WebSyncActionResult {
        val localBase = "http://127.0.0.1:${adapter.localBridgePort()}"
        val deviceId = adapter.localDeviceId()
        val headers = if (deviceId.isNotBlank()) mapOf("X-Device-Id" to deviceId) else emptyMap()
        val localPaths = mapOf(
            "browser_mcp" to "/browser",
            AndroidLocalBridgeServer.NOTES_MCP_NAME to "/notes",
            AndroidLocalBridgeServer.JARVIS_MCP_NAME to "/jarvis",
            AndroidLocalBridgeServer.THEME_MCP_NAME to "/theme",
            "google_flow_mcp" to "/flow",
            AndroidLocalBridgeServer.ANDROID_AUTOMATION_MCP_NAME to "/android",
            AndroidLocalBridgeServer.NETWORK_MCP_NAME to "/network"
        )
        val path = localPaths[actionId]
        if (path != null && actionId != null) {
            val spec = McpServerSpec(serverName = actionId, serverUrl = "$localBase$path", headers = headers)
            return adapter.saveMcpServer(spec).fold(
                onSuccess = { WebSyncActionResult(ok = true, message = "Saved '$actionId'") },
                onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to save '$actionId'") }
            )
        }
        return when (actionId) {
            "stitch" -> {
                val apiKey = values.str("apiKey").trim()
                if (apiKey.isEmpty()) {
                    return WebSyncActionResult(ok = false, message = "Enter a Stitch API key", refreshPage = false)
                }
                val spec = McpServerSpec(
                    serverName = "stitch",
                    serverUrl = "https://stitch.googleapis.com/mcp",
                    headers = mapOf("X-Goog-Api-Key" to apiKey)
                )
                adapter.saveMcpServer(spec).fold(
                    onSuccess = { WebSyncActionResult(ok = true, message = "Saved 'stitch'") },
                    onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to save 'stitch'") }
                )
            }
            "rea" -> {
                val name = values.str("name").trim().ifBlank { "rea" }
                val mode = if (values.str("mode") == "direct") ReaManager.Mode.DIRECT else ReaManager.Mode.ON_DEMAND
                val groups = values.str("groups").split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "all" }
                val spec = McpServerSpec(
                    serverName = name,
                    command = adapter.reaLauncher(),
                    env = adapter.reaServerEnv(groups, mode)
                )
                adapter.saveMcpServer(spec).fold(
                    onSuccess = { WebSyncActionResult(ok = true, message = "Saved '$name'") },
                    onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to save '$name'") }
                )
            }
            "custom_plugin_mcp" -> {
                val extId = values.str("extensionId").trim()
                if (extId.isEmpty()) {
                    return WebSyncActionResult(ok = false, message = "Select an enabled plugin", refreshPage = false)
                }
                val serverName = adapter.extensionMcpServerName(extId)
                val spec = McpServerSpec(
                    serverName = serverName,
                    serverUrl = adapter.extensionMcpUrl(extId),
                    headers = headers
                )
                adapter.saveMcpServer(spec).fold(
                    onSuccess = { WebSyncActionResult(ok = true, message = "Saved '$serverName'") },
                    onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to save '$serverName'") }
                )
            }
            "custom_server" -> saveMcpFromForm(values)
            else -> WebSyncActionResult(ok = false, message = "Unknown preset: $actionId", refreshPage = false)
        }
    }

    private suspend fun saveMcpFromForm(values: JsonObject?): WebSyncActionResult {
        val name = values.str("name").trim()
        if (name.isEmpty()) return WebSyncActionResult(ok = false, message = "Server name is required", refreshPage = false)
        val transport = values.str("transport").ifBlank { "remote" }
        val spec = if (transport == "local") {
            val cmd = values.str("command").trim()
            if (cmd.isEmpty()) return WebSyncActionResult(ok = false, message = "Command is required for local MCP servers", refreshPage = false)
            val args = values.str("args").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            McpServerSpec(serverName = name, command = cmd, args = args)
        } else {
            val url = values.str("url").trim()
            if (!isValidHttpUrl(url)) {
                return WebSyncActionResult(ok = false, message = "Enter a valid http:// or https:// server URL", refreshPage = false)
            }
            McpServerSpec(serverName = name, serverUrl = url)
        }
        return adapter.saveMcpServer(spec).fold(
            onSuccess = { WebSyncActionResult(ok = true, message = "Saved MCP server '$name'") },
            onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to save '$name'") }
        )
    }

    private suspend fun handleMcpChange(itemId: String, rowId: String?, value: JsonElement?): WebSyncActionResult {
        if (itemId == "agy_mcp_servers" && rowId != null) {
            val on = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean toggle value", refreshPage = false)
            return adapter.toggleMcpServer(rowId, on).fold(
                onSuccess = { WebSyncActionResult(ok = true, message = if (on) "Enabled '$rowId'" else "Disabled '$rowId'") },
                onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to toggle '$rowId'") }
            )
        }
        return WebSyncActionResult(ok = false, message = "Unsupported change on MCP/$itemId", refreshPage = false)
    }

    // =========================================================================
    // 2. SKILLS_PLUGINS
    // =========================================================================

    private suspend fun buildSkillsPluginsPage(): JsonObject {
        val scope = adapter.skillsFilterScope()
        val skills = adapter.allSkills()
        val installedPlugins = adapter.installedPlugins()
        val installedNames = installedPlugins.map { it.name }.toSet()
        val catalog = adapter.googlePluginsCatalog()

        val skillRows = skills.map { sk ->
            WebSyncPageSchema.listRow(
                id = sk.path.ifBlank { sk.name },
                title = sk.displayName?.takeIf { it.isNotBlank() } ?: sk.name,
                subtitle = sk.description.ifBlank { sk.discoveredIn },
                status = if (sk.isBuiltin) "Built-in" else sk.pluginName ?: "Custom",
                statusTone = if (sk.isBuiltin) "muted" else "ok"
            )
        }

        val installedRows = installedPlugins.map { p ->
            WebSyncPageSchema.listRow(
                id = p.name,
                title = p.displayName.ifBlank { p.name },
                subtitle = p.description.ifBlank { "${p.skills.size} skills" },
                status = p.version.ifBlank { "Installed" },
                statusTone = "ok",
                actions = listOf(
                    WebSyncPageSchema.rowAction(
                        id = "delete",
                        label = "Uninstall",
                        danger = true,
                        confirm = "Uninstall plugin '${p.displayName.ifBlank { p.name }}'?"
                    )
                )
            )
        }

        val catalogRows = catalog.mapNotNull { item ->
            val plugin = item.plugin ?: return@mapNotNull null
            val id = plugin.uid.ifBlank { plugin.name }
            val isInstalled = plugin.name in installedNames || id in installedNames
            WebSyncPageSchema.listRow(
                id = id,
                title = plugin.name,
                subtitle = plugin.description,
                status = if (isInstalled) "Installed" else plugin.trustLevel.lowercase().replaceFirstChar { it.uppercase() },
                statusTone = if (isInstalled) "ok" else "muted",
                actions = if (isInstalled) emptyList() else listOf(WebSyncPageSchema.rowAction("install", "Install"))
            )
        }

        val ghSkillsResult = adapter.listAgyGitHubSkills()
        val ghSkillsItems = mutableListOf<JsonObject>()
        val addSkillForm = listOf(
            WebSyncPageSchema.formField("source", "GitHub Repository", "text", placeholder = "owner/repo or URL", required = true),
            WebSyncPageSchema.formField("subpath", "Subpath (optional)", "text", placeholder = "skills/my-skill")
        )
        ghSkillsResult.onSuccess { list ->
            ghSkillsItems += WebSyncPageSchema.listItem(
                id = "agy_github_skills",
                label = "Agent Skills Folder (~/.gemini/antigravity/skills)",
                rows = list.map { s ->
                    WebSyncPageSchema.listRow(
                        id = s.id,
                        title = s.name.ifBlank { s.id },
                        subtitle = s.description.ifBlank { s.source?.repo ?: s.path },
                        status = if (s.enabled) "Enabled" else "Disabled",
                        statusTone = if (s.enabled) "ok" else "muted",
                        toggle = s.enabled,
                        actions = buildList {
                            if (s.source != null) add(WebSyncPageSchema.rowAction("update", "Update"))
                            add(WebSyncPageSchema.rowAction("delete", "Delete", danger = true, confirm = "Remove skill '${s.name.ifBlank { s.id }}'?"))
                        }
                    )
                },
                emptyText = "No custom GitHub skills installed.",
                addLabel = "Install Skill from GitHub",
                addForm = addSkillForm
            )
        }.onFailure { err ->
            ghSkillsItems += WebSyncPageSchema.infoItem(
                id = "agy_github_skills_error",
                label = "Agent Skills Bridge",
                value = err.message ?: "Bridge unavailable",
                tone = "error"
            )
            ghSkillsItems += WebSyncPageSchema.buttonItem("refresh_github_skills", "Retry Skills Bridge")
        }

        return WebSyncPageSchema.page(
            id = "SKILLS_PLUGINS",
            title = "Skills & Plugins",
            sections = listOf(
                WebSyncPageSchema.section(
                    id = "agy_skills_sec",
                    title = "Antigravity Skills",
                    agent = "AGY",
                    items = listOf(
                        WebSyncPageSchema.selectItem(
                            id = "skills_scope",
                            label = "Skills Scope",
                            value = scope,
                            options = listOf(
                                SettingOptionData("GLOBAL", "Global"),
                                SettingOptionData("WORKSPACE", "Workspace"),
                                SettingOptionData("ALL", "All")
                            )
                        ),
                        WebSyncPageSchema.listItem(
                            id = "agy_skills",
                            label = "Discovered Skills",
                            rows = skillRows,
                            emptyText = "No skills found for scope $scope."
                        ),
                        WebSyncPageSchema.buttonItem("refresh_skills", "Refresh Skills")
                    )
                ),
                WebSyncPageSchema.section(
                    id = "agy_plugins_sec",
                    title = "Plugins & Marketplace",
                    agent = "AGY",
                    items = listOf(
                        WebSyncPageSchema.listItem(
                            id = "agy_plugins",
                            label = "Installed Plugins",
                            rows = installedRows,
                            emptyText = "No plugins installed."
                        ),
                        WebSyncPageSchema.listItem(
                            id = "agy_google_plugins",
                            label = "Google Plugins Catalog",
                            rows = catalogRows,
                            emptyText = "Catalog empty. Tap Refresh Plugins."
                        ),
                        WebSyncPageSchema.buttonItem("refresh_plugins", "Refresh Plugins & Catalog")
                    )
                ),
                WebSyncPageSchema.section(
                    id = "agy_github_skills_sec",
                    title = "GitHub Agent Skills",
                    agent = "AGY",
                    items = ghSkillsItems
                )
            )
        )
    }

    private suspend fun handleSkillsPluginsAction(
        itemId: String,
        rowId: String?,
        actionId: String?,
        values: JsonObject?
    ): WebSyncActionResult = when (itemId) {
        "refresh_skills" -> adapter.refreshSkills().fold(
            onSuccess = { WebSyncActionResult(ok = true, message = "Skills refreshed") },
            onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to refresh skills") }
        )
        "refresh_plugins" -> adapter.refreshPlugins().fold(
            onSuccess = { WebSyncActionResult(ok = true, message = "Plugins refreshed") },
            onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to refresh plugins") }
        )
        "refresh_github_skills" -> WebSyncActionResult(ok = true, message = "Reloading skills")
        "agy_plugins" -> if (actionId == "delete" && rowId != null) {
            adapter.deleteInstalledPlugin(rowId, rowId).fold(
                onSuccess = { WebSyncActionResult(ok = true, message = "Uninstalled '$rowId'") },
                onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to uninstall '$rowId'") }
            )
        } else WebSyncActionResult(ok = false, message = "Unknown plugin action", refreshPage = false)
        "agy_google_plugins" -> if (actionId == "install" && rowId != null) {
            val name = adapter.googlePluginsCatalog().firstOrNull {
                val p = it.plugin; p != null && (p.uid == rowId || p.name == rowId)
            }?.plugin?.name ?: rowId
            adapter.installGooglePlugin(rowId, name).fold(
                onSuccess = { WebSyncActionResult(ok = true, message = "Installed '$name'") },
                onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to install '$name'") }
            )
        } else WebSyncActionResult(ok = false, message = "Unknown catalog action", refreshPage = false)
        "agy_github_skills" -> when (actionId) {
            "add" -> {
                val src = values.str("source").trim()
                if (src.isEmpty()) return WebSyncActionResult(ok = false, message = "Repository is required", refreshPage = false)
                val sub = values.str("subpath").trim().takeIf { it.isNotEmpty() }
                adapter.installAgyGitHubSkill(src, sub).fold(
                    onSuccess = { WebSyncActionResult(ok = true, message = "Installed ${it.size} skill(s)") },
                    onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Skill install failed") }
                )
            }
            "update" -> {
                val id = rowId ?: return WebSyncActionResult(ok = false, message = "Missing skill id", refreshPage = false)
                adapter.updateAgyGitHubSkill(id).fold(
                    onSuccess = { WebSyncActionResult(ok = true, message = "Updated '$id'") },
                    onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to update '$id'") }
                )
            }
            "delete" -> {
                val id = rowId ?: return WebSyncActionResult(ok = false, message = "Missing skill id", refreshPage = false)
                adapter.removeAgyGitHubSkill(id).fold(
                    onSuccess = { WebSyncActionResult(ok = true, message = "Removed '$id'") },
                    onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to remove '$id'") }
                )
            }
            else -> WebSyncActionResult(ok = false, message = "Unknown skill action: $actionId", refreshPage = false)
        }
        else -> WebSyncActionResult(ok = false, message = "Unknown Skills/Plugins item: $itemId", refreshPage = false)
    }

    private suspend fun handleSkillsPluginsChange(
        itemId: String,
        rowId: String?,
        value: JsonElement?
    ): WebSyncActionResult = when (itemId) {
        "skills_scope" -> {
            val scope = value.strOrNull()?.uppercase()
            if (scope !in setOf("GLOBAL", "WORKSPACE", "ALL")) {
                WebSyncActionResult(ok = false, message = "Invalid scope", refreshPage = false)
            } else {
                adapter.setSkillsFilterScope(scope!!)
                adapter.refreshSkills()
                WebSyncActionResult(ok = true, message = "Scope set to $scope")
            }
        }
        "agy_github_skills" -> {
            val id = rowId ?: return WebSyncActionResult(ok = false, message = "Missing skill id", refreshPage = false)
            val enabled = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            adapter.setAgyGitHubSkillEnabled(id, enabled).fold(
                onSuccess = { WebSyncActionResult(ok = true, message = if (enabled) "Enabled '$id'" else "Disabled '$id'") },
                onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to toggle '$id'") }
            )
        }
        else -> WebSyncActionResult(ok = false, message = "Unsupported change on SKILLS_PLUGINS/$itemId", refreshPage = false)
    }

    // =========================================================================
    // 3. WEBVIEW_EXTENSIONS
    // =========================================================================

    private fun buildWebViewExtensionsPage(): JsonObject {
        val exts = adapter.extensions()
        val hostRunning = adapter.isExtensionHostRunning()
        val hostErr = adapter.extensionHostError()
        val repos = adapter.pluginRepos()
        val listings = adapter.pluginRepoListings()
        val repoErrors = adapter.pluginRepoErrors()

        val extRows = exts.map { ext ->
            val update = adapter.findPluginUpdate(ext)
            val actions = buildList {
                add(WebSyncPageSchema.rowAction("reload", "Reload"))
                if (update != null) {
                    add(WebSyncPageSchema.rowAction("update_from_repo", "Update to ${update.version}"))
                }
                add(WebSyncPageSchema.rowAction("export_zip", "Export .zip"))
                add(
                    WebSyncPageSchema.rowAction(
                        id = "uninstall",
                        label = "Uninstall",
                        danger = true,
                        confirm = "Uninstall '${ext.name.ifBlank { ext.id }}'?",
                        form = listOf(WebSyncPageSchema.formField("deleteData", "Delete stored plugin data", "toggle", value = "false"))
                    )
                )
            }
            val sub = buildString {
                append(ext.version.ifBlank { "0.0" })
                append(" · ${ext.toolCount} tools · ${ext.skillCount} skills")
                if (ext.needsApproval) append(" · Approval needed in Android")
            }
            WebSyncPageSchema.listRow(
                id = ext.id,
                title = ext.name.ifBlank { ext.id },
                subtitle = sub,
                status = if (ext.isEnabled) "Enabled" else "Disabled",
                statusTone = if (ext.isEnabled) "ok" else "muted",
                toggle = ext.isEnabled,
                actions = actions
            )
        }

        val repoRows = repos.map { repo ->
            val err = repoErrors[repo.label]
            val count = listings[repo.label]?.plugins?.size
            WebSyncPageSchema.listRow(
                id = repo.label,
                title = repo.label,
                subtitle = err ?: count?.let { "$it plugins available" } ?: "Not refreshed yet",
                status = if (err != null) "Error" else if (count != null) "Ready" else "Pending",
                statusTone = if (err != null) "error" else if (count != null) "ok" else "muted",
                actions = listOf(
                    WebSyncPageSchema.rowAction("remove_repo", "Remove", danger = true, confirm = "Remove repository '${repo.label}'?")
                )
            )
        }

        val availableRows = repos.flatMap { repo ->
            listings[repo.label]?.plugins.orEmpty().map { plugin ->
                val installed = adapter.isRepoPluginInstalled(repo, plugin)
                WebSyncPageSchema.listRow(
                    id = "${repo.label}|${plugin.path}",
                    title = plugin.name,
                    subtitle = "${repo.slug} · ${plugin.version.ifBlank { "latest" }} — ${plugin.description}",
                    status = if (installed) "Installed" else "Available",
                    statusTone = if (installed) "ok" else "muted",
                    actions = listOf(
                        WebSyncPageSchema.rowAction("install_repo_plugin", if (installed) "Reinstall / Update" else "Install")
                    )
                )
            }
        }

        return WebSyncPageSchema.page(
            id = "WEBVIEW_EXTENSIONS",
            title = "WebView Extensions & Plugins",
            sections = listOf(
                WebSyncPageSchema.section(
                    id = "ext_host_sec",
                    title = "Extension Host",
                    items = listOf(
                        WebSyncPageSchema.infoItem(
                            id = "ext_host_status",
                            label = "Host Status",
                            value = if (hostRunning) "Running" else "Stopped",
                            tone = if (hostRunning) "ok" else "muted",
                            description = hostErr
                        ),
                        WebSyncPageSchema.buttonItem(
                            id = "install_zip",
                            label = "Install Plugin (.zip)",
                            description = "Pick a plugin .zip archive from Android storage"
                        ),
                        WebSyncPageSchema.buttonItem("refresh_extensions", "Refresh Extensions")
                    )
                ),
                WebSyncPageSchema.section(
                    id = "installed_ext_sec",
                    title = "Installed Plugins",
                    items = listOf(
                        WebSyncPageSchema.listItem(
                            id = "installed_extensions",
                            label = "Installed Extensions",
                            rows = extRows,
                            emptyText = "No WebView extensions installed."
                        )
                    )
                ),
                WebSyncPageSchema.section(
                    id = "repo_plugins_sec",
                    title = "Plugin Repositories",
                    items = listOf(
                        WebSyncPageSchema.buttonItem("refresh_repos", "Refresh Repositories", style = "primary"),
                        WebSyncPageSchema.listItem(
                            id = "repo_list",
                            label = "Configured Repositories",
                            rows = repoRows,
                            emptyText = "No repositories configured.",
                            addLabel = "Add Repository",
                            addForm = listOf(
                                WebSyncPageSchema.formField(
                                    id = "repo",
                                    label = "GitHub Repository",
                                    kind = "text",
                                    placeholder = "owner/repo or https://github.com/owner/repo",
                                    required = true
                                )
                            )
                        ),
                        WebSyncPageSchema.listItem(
                            id = "repo_plugins",
                            label = "Available Repository Plugins",
                            rows = availableRows,
                            emptyText = "Tap Refresh Repositories to load plugins."
                        )
                    )
                )
            )
        )
    }

    private suspend fun handleWebViewExtensionsAction(
        itemId: String,
        rowId: String?,
        actionId: String?,
        values: JsonObject?
    ): WebSyncActionResult = when (itemId) {
        "install_zip" -> WebSyncPageSchema.androidOnly(
            "Install Plugin (.zip)",
            "Picking a local .zip archive requires Android's document picker. Open Settings → WebView Extensions in the AntiGem Android app."
        )
        "refresh_extensions" -> adapter.refreshExtensions().fold(
            onSuccess = { WebSyncActionResult(ok = true, message = "Extensions refreshed") },
            onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to refresh extensions") }
        )
        "refresh_repos" -> adapter.refreshPluginRepos().fold(
            onSuccess = { WebSyncActionResult(ok = true, message = "Repositories refreshed") },
            onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to refresh repositories") }
        )
        "installed_extensions" -> {
            val id = rowId ?: return WebSyncActionResult(ok = false, message = "Missing extension id", refreshPage = false)
            when (actionId) {
                "export_zip" -> WebSyncPageSchema.androidOnly(
                    "Export Plugin (.zip)",
                    "Exporting a plugin .zip to Downloads or Share Sheet must be done in the AntiGem Android app."
                )
                "reload" -> adapter.reloadExtension(id).fold(
                    onSuccess = { WebSyncActionResult(ok = true, message = "Reloaded '$id'") },
                    onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Reload failed") }
                )
                "uninstall" -> {
                    val deleteData = values?.get("deleteData")?.boolOrNull() ?: false
                    adapter.uninstallExtension(id, deleteData).fold(
                        onSuccess = { WebSyncActionResult(ok = true, message = "Uninstalled '$id'") },
                        onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Uninstall failed") }
                    )
                }
                "update_from_repo" -> {
                    val ext = adapter.extensions().firstOrNull { it.id == id }
                        ?: return WebSyncActionResult(ok = false, message = "Extension not found: $id", refreshPage = false)
                    val src = ext.source
                        ?: return WebSyncActionResult(ok = false, message = "No repository source for '$id'", refreshPage = false)
                    val repoLabel = if (src.ref.isBlank()) src.repo else "${src.repo}@${src.ref}"
                    adapter.installRepoPlugin(repoLabel, src.path).fold(
                        onSuccess = { WebSyncActionResult(ok = true, message = "Updated '${it.name}'") },
                        onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Update failed") }
                    )
                }
                else -> WebSyncActionResult(ok = false, message = "Unknown extension action: $actionId", refreshPage = false)
            }
        }
        "repo_list" -> when (actionId) {
            "add" -> {
                val input = values.str("repo").trim()
                if (input.isEmpty()) return WebSyncActionResult(ok = false, message = "Repository is required", refreshPage = false)
                adapter.addPluginRepo(input).fold(
                    onSuccess = { WebSyncActionResult(ok = true, message = "Added ${it.label}") },
                    onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Invalid repository") }
                )
            }
            "remove_repo" -> {
                val label = rowId ?: return WebSyncActionResult(ok = false, message = "Missing repository", refreshPage = false)
                if (adapter.removePluginRepo(label)) WebSyncActionResult(ok = true, message = "Removed $label")
                else WebSyncActionResult(ok = false, message = "Repository not found: $label", refreshPage = false)
            }
            else -> WebSyncActionResult(ok = false, message = "Unknown repository action: $actionId", refreshPage = false)
        }
        "repo_plugins" -> if (actionId == "install_repo_plugin" && rowId != null) {
            val sep = rowId.indexOf('|')
            if (sep <= 0) return WebSyncActionResult(ok = false, message = "Invalid plugin identifier", refreshPage = false)
            val repoLabel = rowId.substring(0, sep)
            val pluginPath = rowId.substring(sep + 1)
            adapter.installRepoPlugin(repoLabel, pluginPath).fold(
                onSuccess = { WebSyncActionResult(ok = true, message = "Installed '${it.name}'") },
                onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Install failed") }
            )
        } else WebSyncActionResult(ok = false, message = "Unknown repository plugin action", refreshPage = false)
        else -> WebSyncActionResult(ok = false, message = "Unknown WebView Extensions item: $itemId", refreshPage = false)
    }

    private suspend fun handleWebViewExtensionsChange(
        itemId: String,
        rowId: String?,
        value: JsonElement?
    ): WebSyncActionResult {
        if (itemId == "installed_extensions" && rowId != null) {
            val enabled = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            return adapter.setExtensionEnabled(rowId, enabled).fold(
                onSuccess = { WebSyncActionResult(ok = true, message = if (enabled) "Enabled '$rowId'" else "Disabled '$rowId'") },
                onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to update '$rowId'") }
            )
        }
        return WebSyncActionResult(ok = false, message = "Unsupported change on WEBVIEW_EXTENSIONS/$itemId", refreshPage = false)
    }

    // =========================================================================
    // 4. SERVERS
    // =========================================================================

    private fun buildServersPage(): JsonObject {
        val status = adapter.localServerStatus()
        val (statusText, statusTone) = when (status) {
            is LocalServerStatus.Running -> "Running" to "ok"
            is LocalServerStatus.Starting -> "Starting" to "warn"
            is LocalServerStatus.Stopping -> "Stopping" to "warn"
            is LocalServerStatus.Stopped -> "Stopped" to "muted"
            is LocalServerStatus.Error -> "Error: ${status.message}" to "error"
            LocalServerStatus.Idle -> "Idle" to "muted"
        }
        val tokenLen = adapter.securityTokenLength()

        return WebSyncPageSchema.page(
            id = "SERVERS",
            title = "Servers & Connectivity",
            sections = listOf(
                WebSyncPageSchema.section(
                    id = "servers_status",
                    title = "Active Runtime & Connection",
                    items = listOf(
                        WebSyncPageSchema.infoItem("active_mode", "Active Mode", adapter.activeServerModeLabel(), tone = "ok"),
                        WebSyncPageSchema.infoItem("server_status", "Server Status", statusText, tone = statusTone),
                        WebSyncPageSchema.infoItem("bridge_url_info", "Bridge HTTP URL", adapter.currentBridgeHttpUrl()),
                        WebSyncPageSchema.infoItem("hub_url_info", "Hub URL", adapter.currentHubUrl()),
                        WebSyncPageSchema.infoItem("phone_name", "Device Name", adapter.pcPhoneName()),
                        WebSyncPageSchema.infoItem(
                            id = "security_token_status",
                            label = "Security Token",
                            value = if (tokenLen > 0) "Configured ($tokenLen chars)" else "Not set",
                            tone = if (tokenLen > 0) "ok" else "warn"
                        ),
                        WebSyncPageSchema.buttonItem(
                            id = "restart_local_server",
                            label = "Restart Server",
                            description = "Restart the AntiGem bridge server. Active chats may pause briefly.",
                            style = "primary",
                            confirm = "Restart the server now?"
                        )
                    )
                ),
                WebSyncPageSchema.section(
                    id = "servers_remote",
                    title = "Server Mode & Endpoints",
                    items = listOf(
                        WebSyncPageSchema.toggleItem(
                            id = "remote_mode",
                            label = "Remote Server Mode",
                            value = adapter.isRemoteMode(),
                            description = "Run bridge and agents on a remote Linux server instead of this phone"
                        ),
                        WebSyncPageSchema.textItem(
                            id = "remote_bridge_url",
                            label = "Bridge HTTP URL",
                            value = adapter.currentBridgeHttpUrl(),
                            placeholder = "https://your-server.example.com:1236"
                        ),
                        WebSyncPageSchema.textItem(
                            id = "remote_hub_url",
                            label = "Hub URL",
                            value = adapter.currentHubUrl(),
                            placeholder = "https://your-server.example.com:1237"
                        )
                    )
                ),
                WebSyncPageSchema.section(
                    id = "servers_android_tools",
                    title = "Android-Only Setup",
                    items = listOf(
                        WebSyncPageSchema.buttonItem(
                            id = "pick_ssh_key",
                            label = "Pick SSH Private Key / Binary",
                            description = "Uses Android's document picker"
                        ),
                        WebSyncPageSchema.buttonItem(
                            id = "pair_pc_qr",
                            label = "Pair with PC (QR / mDNS)",
                            description = "Scan QR or discover VS Code on your Wi-Fi"
                        )
                    )
                )
            )
        )
    }

    private fun handleServersAction(itemId: String): WebSyncActionResult = when (itemId) {
        "restart_local_server" -> {
            adapter.restartLocalServer()
            WebSyncActionResult(ok = true, message = "Server restart initiated")
        }
        "pick_ssh_key" -> WebSyncPageSchema.androidOnly(
            "File & Binary Picker",
            "Picking an SSH private key or custom binary requires Android's system file picker in Settings → Servers."
        )
        "pair_pc_qr" -> WebSyncPageSchema.androidOnly(
            "Connect to PC Pairing",
            "QR scanning and local Wi-Fi mDNS discovery must be started in Settings → Servers in the AntiGem Android app."
        )
        else -> WebSyncActionResult(ok = false, message = "Unknown Servers action: $itemId", refreshPage = false)
    }

    private suspend fun handleServersChange(itemId: String, value: JsonElement?): WebSyncActionResult = when (itemId) {
        "remote_mode" -> {
            val on = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            adapter.setRemoteMode(on)
            WebSyncActionResult(
                ok = true,
                message = "Saved. Reopen or restart the server in the AntiGem Android app for mode changes to take effect.",
                level = "warning"
            )
        }
        "remote_bridge_url" -> {
            val raw = value.strOrNull()?.trim().orEmpty()
            if (!isValidHttpUrl(raw)) {
                return WebSyncActionResult(ok = false, message = "Enter a valid http:// or https:// Bridge URL", refreshPage = false)
            }
            adapter.saveBridgeHttpUrl(raw.trimEnd('/'))
            WebSyncActionResult(
                ok = true,
                message = "Bridge URL saved. Restart the server in the AntiGem Android app to apply.",
                level = "warning"
            )
        }
        "remote_hub_url" -> {
            val raw = value.strOrNull()?.trim().orEmpty()
            if (!isValidHttpUrl(raw)) {
                return WebSyncActionResult(ok = false, message = "Enter a valid http:// or https:// Hub URL", refreshPage = false)
            }
            adapter.saveHubUrl(raw.trimEnd('/'))
            WebSyncActionResult(
                ok = true,
                message = "Hub URL saved. Restart the server in the AntiGem Android app to apply.",
                level = "warning"
            )
        }
        else -> WebSyncActionResult(ok = false, message = "Unsupported change on SERVERS/$itemId", refreshPage = false)
    }

    // =========================================================================
    // 5. GITHUB
    // =========================================================================

    private suspend fun buildGithubPage(): JsonObject {
        val s = adapter.githubStatusNow()
        val remote = adapter.isGithubRemote()

        val statusItems = mutableListOf(
            WebSyncPageSchema.infoItem(
                id = "gh_installed",
                label = "GitHub CLI (gh)",
                value = if (s.ghInstalled == true) s.ghVersion ?: "Installed" else "Not installed",
                tone = if (s.ghInstalled == true) "ok" else "warn"
            ),
            WebSyncPageSchema.infoItem(
                id = "gh_auth",
                label = "GitHub Account",
                value = if (s.signedIn) "@${s.account?.login ?: "signed-in"}" else "Signed out",
                tone = if (s.signedIn) "ok" else "muted",
                description = s.authProblem ?: s.accountError
            ),
            WebSyncPageSchema.infoItem(
                id = "gh_git_helper",
                label = "Git Credential Helper",
                value = if (s.gitCredentialHelper) "Configured" else "Not configured",
                tone = if (s.gitCredentialHelper) "ok" else "muted"
            ),
            WebSyncPageSchema.infoItem(
                id = "gh_git_identity",
                label = "Git Commit Identity",
                value = listOfNotNull(s.gitUserName, s.gitUserEmail?.let { "<$it>" }).joinToString(" ").ifBlank { "Not set" }
            )
        )
        when (val login = s.login) {
            is GitHubManager.Login.WaitingForBrowser -> {
                statusItems += WebSyncPageSchema.infoItem(
                    id = "gh_login_code",
                    label = "One-Time Device Code",
                    value = login.code,
                    tone = "ok",
                    description = "Enter this code at ${login.url}"
                )
                statusItems += WebSyncPageSchema.buttonItem(
                    id = "open_github_login_url",
                    label = "Open GitHub Device Login",
                    style = "primary"
                )
            }
            is GitHubManager.Login.Failed -> {
                statusItems += WebSyncPageSchema.infoItem("gh_login_error", "Login Failed", login.message, tone = "error")
            }
            GitHubManager.Login.Starting, GitHubManager.Login.Finishing -> {
                statusItems += WebSyncPageSchema.infoItem("gh_login_busy", "Login Progress", "Waiting for GitHub…", tone = "muted")
            }
            GitHubManager.Login.Idle -> Unit
        }
        if (s.installing) {
            statusItems += WebSyncPageSchema.infoItem("gh_installing", "Installing gh", "Running in background…", tone = "muted")
        }

        val actionItems = mutableListOf<JsonObject>(
            WebSyncPageSchema.buttonItem("refresh_github", "Refresh Status", "Re-check gh CLI, authentication, and git config")
        )
        if (s.ghInstalled != true && !remote) {
            actionItems += WebSyncPageSchema.buttonItem("install_gh", "Install GitHub CLI (gh)", style = "primary")
        }
        if (s.ghInstalled == true) {
            if (!s.signedIn) {
                actionItems += WebSyncPageSchema.buttonItem("start_browser_login", "Sign in via Browser (Device Code)", style = "primary")
                actionItems += WebSyncPageSchema.buttonItem(
                    id = "login_token",
                    label = "Sign in with Personal Access Token",
                    form = listOf(
                        WebSyncPageSchema.formField("token", "Personal Access Token", "password", placeholder = "ghp_...", required = true)
                    )
                )
            }
            if (s.login !is GitHubManager.Login.Idle && s.login !is GitHubManager.Login.Failed) {
                actionItems += WebSyncPageSchema.buttonItem("cancel_login", "Cancel Login")
            }
            if (s.signedIn) {
                actionItems += WebSyncPageSchema.buttonItem("setup_git", "Configure Git Credential Helper")
                actionItems += WebSyncPageSchema.buttonItem(
                    id = "set_git_identity",
                    label = "Set Git Commit Identity",
                    form = listOf(
                        WebSyncPageSchema.formField("name", "Commit Author Name", "text", value = s.gitUserName ?: "", required = true),
                        WebSyncPageSchema.formField("email", "Commit Author Email", "text", value = s.gitUserEmail ?: "", required = true)
                    )
                )
                actionItems += WebSyncPageSchema.buttonItem(
                    id = "logout",
                    label = "Sign Out",
                    style = "danger",
                    confirm = "Sign out of GitHub CLI?"
                )
            }
        }

        val sections = mutableListOf(
            WebSyncPageSchema.section("github_status", "GitHub CLI & Account", statusItems),
            WebSyncPageSchema.section("github_actions", "Actions", actionItems)
        )

        if (s.signedIn) {
            val repoItems = mutableListOf<JsonObject>(
                WebSyncPageSchema.buttonItem("refresh_repos", "Refresh Repositories")
            )
            s.reposError?.takeIf { it.isNotBlank() }?.let { err ->
                repoItems += WebSyncPageSchema.infoItem("github_repos_error", "Repositories Error", err, tone = "error")
            }
            val repoRows = s.repos.take(50).map { r ->
                val meta = listOfNotNull(
                    r.language,
                    if (r.isPrivate) "Private" else "Public",
                    r.description?.take(80)
                ).joinToString(" · ")
                WebSyncPageSchema.listRow(
                    id = r.fullName,
                    title = r.fullName,
                    subtitle = meta.ifBlank { r.cloneUrl },
                    status = if (r.isPrivate) "Private" else "Public",
                    statusTone = "muted",
                    actions = listOf(
                        WebSyncPageSchema.rowAction("open_on_github", "Open on GitHub"),
                        WebSyncPageSchema.rowAction(
                            id = "clone_repo",
                            label = "Clone Repository",
                            form = listOf(
                                WebSyncPageSchema.formField("folder", "Target Folder (optional)", "text", placeholder = r.name)
                            )
                        )
                    )
                )
            }
            repoItems += WebSyncPageSchema.listItem(
                id = "github_repos",
                label = "Repositories",
                rows = repoRows,
                emptyText = if (s.reposLoaded) "No repositories found." else "Tap Refresh Repositories to load."
            )
            sections += WebSyncPageSchema.section("github_repos_sec", "Repositories", repoItems)
        }

        return WebSyncPageSchema.page(id = "GITHUB", title = "GitHub", sections = sections)
    }

    private suspend fun handleGithubAction(
        itemId: String,
        rowId: String?,
        actionId: String?,
        values: JsonObject?
    ): WebSyncActionResult = when (itemId) {
        "refresh_github" -> {
            adapter.githubStatusNow()
            WebSyncActionResult(ok = true, message = "GitHub status refreshed")
        }
        "install_gh" -> {
            if (adapter.isGithubRemote()) {
                WebSyncActionResult(ok = false, message = "In remote server mode, install gh on the server directly.", refreshPage = false)
            } else {
                adapter.githubInstallGh()
                WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
            }
        }
        "start_browser_login" -> {
            val st = adapter.githubStartBrowserLogin()
            val waiting = st.login as? GitHubManager.Login.WaitingForBrowser
            if (waiting != null) {
                WebSyncActionResult(
                    ok = true,
                    message = "Enter code ${waiting.code} at ${waiting.url}",
                    openUrl = waiting.url
                )
            } else {
                WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
            }
        }
        "open_github_login_url" -> {
            val waiting = adapter.githubState().login as? GitHubManager.Login.WaitingForBrowser
            if (waiting != null) {
                WebSyncActionResult(ok = true, message = "Code: ${waiting.code}", openUrl = waiting.url, refreshPage = false)
            } else {
                WebSyncActionResult(ok = false, message = "No active browser login code", refreshPage = true)
            }
        }
        "cancel_login" -> {
            adapter.githubCancelLogin()
            WebSyncActionResult(ok = true, message = "Login cancelled")
        }
        "login_token" -> {
            val token = values.str("token").trim()
            if (token.isEmpty()) return WebSyncActionResult(ok = false, message = "Token is required", refreshPage = false)
            val st = adapter.githubLoginWithToken(token)
            when (val login = st.login) {
                is GitHubManager.Login.Failed -> WebSyncActionResult(ok = false, message = login.message)
                else -> if (st.signedIn) {
                    WebSyncActionResult(ok = true, message = "Signed in as @${st.account?.login ?: "GitHub user"}")
                } else {
                    WebSyncActionResult(ok = false, message = st.message ?: "Sign in did not complete")
                }
            }
        }
        "setup_git" -> {
            val st = adapter.githubSetupGit()
            WebSyncActionResult(ok = !st.isError, message = st.message ?: "Git credential helper updated")
        }
        "set_git_identity" -> {
            val name = values.str("name").trim()
            val email = values.str("email").trim()
            if (name.isEmpty() || email.isEmpty()) {
                return WebSyncActionResult(ok = false, message = "Both name and email are required", refreshPage = false)
            }
            val st = adapter.githubSetGitIdentity(name, email)
            WebSyncActionResult(ok = !st.isError, message = st.message ?: "Git identity saved")
        }
        "logout" -> {
            val st = adapter.githubLogout()
            WebSyncActionResult(ok = !st.signedIn, message = st.message ?: if (!st.signedIn) "Signed out" else "Sign out failed")
        }
        "refresh_repos" -> adapter.githubReposNow(reload = true).fold(
            onSuccess = { WebSyncActionResult(ok = true, message = "Loaded ${it.size} repositories") },
            onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Could not load repositories") }
        )
        "github_repos" -> {
            val fullName = rowId ?: return WebSyncActionResult(ok = false, message = "Missing repository", refreshPage = false)
            val repo = adapter.githubState().repos.firstOrNull { it.fullName == fullName }
            when (actionId) {
                "open_on_github" -> {
                    val url = repo?.htmlUrl ?: "https://github.com/$fullName"
                    WebSyncActionResult(ok = true, openUrl = url, refreshPage = false)
                }
                "clone_repo" -> {
                    val cloneUrl = repo?.cloneUrl ?: "https://github.com/$fullName.git"
                    val folder = values.str("folder").trim().takeIf { it.isNotEmpty() }
                    adapter.githubCloneNow(cloneUrl, folder).fold(
                        onSuccess = { path -> WebSyncActionResult(ok = true, message = "Cloned to $path", refreshPage = false) },
                        onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Clone failed", refreshPage = false) }
                    )
                }
                else -> WebSyncActionResult(ok = false, message = "Unknown repository action: $actionId", refreshPage = false)
            }
        }
        else -> WebSyncActionResult(ok = false, message = "Unknown GitHub action: $itemId", refreshPage = false)
    }

    // =========================================================================
    // 6. NETWORK_INTERCEPTOR
    // =========================================================================

    private fun buildNetworkInterceptorPage(): JsonObject {
        val featureOn = adapter.isNetcapFeatureOn()
        val sections = mutableListOf(
            WebSyncPageSchema.section(
                id = "netcap_feature_sec",
                title = "Network Interceptor",
                items = listOf(
                    WebSyncPageSchema.toggleItem(
                        id = "netcap_feature_on",
                        label = "Enable Network Interceptor",
                        value = featureOn,
                        description = "Capture and inspect HTTP/HTTPS traffic from chosen apps"
                    )
                )
            )
        )

        if (featureOn) {
            val st = adapter.netcapState()
            val (engineLabel, engineTone) = when (st.engine) {
                NetcapManager.Engine.RUNNING -> "Running" to "ok"
                NetcapManager.Engine.STARTING -> "Starting" to "warn"
                NetcapManager.Engine.DOWNLOADING -> "Downloading" to "warn"
                NetcapManager.Engine.DOWNLOAD_FAILED, NetcapManager.Engine.ERROR -> "Error" to "error"
                NetcapManager.Engine.STOPPED -> "Stopped" to "muted"
            }
            val mode = adapter.netcapMode()
            val modeOptions = buildList {
                add(SettingOptionData("VPN", "VPN (No Root)"))
                if (adapter.netcapRootOffered()) add(SettingOptionData("ROOT", "Root (iptables)"))
            }
            val proxyPort = adapter.netcapProxyPort()
            val canOverlay = adapter.netcapCanOverlay()

            sections += WebSyncPageSchema.section(
                id = "netcap_engine_sec",
                title = "Engine & Capture",
                items = listOf(
                    WebSyncPageSchema.infoItem("netcap_engine_status", "Engine Status", engineLabel, tone = engineTone, description = st.error),
                    WebSyncPageSchema.infoItem(
                        id = "netcap_capture_status",
                        label = "Capture Status",
                        value = if (st.capturing) "Capturing (${st.apps.size} apps · ${st.flows} flows)" else "Not capturing",
                        tone = if (st.capturing) "ok" else "muted"
                    ),
                    WebSyncPageSchema.buttonItem(
                        id = "netcap_start_engine",
                        label = if (st.engine == NetcapManager.Engine.RUNNING) "Engine Running" else "Start / Download Engine",
                        style = "primary",
                        disabled = st.engine == NetcapManager.Engine.RUNNING
                    ),
                    WebSyncPageSchema.selectItem("netcap_mode", "Capture Method", mode.name, modeOptions),
                    WebSyncPageSchema.buttonItem(
                        id = "start_vpn_capture",
                        label = "Start Capture",
                        description = "Start traffic capture for the given package names",
                        form = listOf(
                            WebSyncPageSchema.formField(
                                id = "apps",
                                label = "App Package Names (comma-separated)",
                                kind = "text",
                                value = adapter.netcapLastApps().joinToString(", "),
                                placeholder = "com.example.app",
                                required = true
                            )
                        )
                    ),
                    WebSyncPageSchema.buttonItem(
                        id = "netcap_stop_capture",
                        label = "Stop Capture",
                        style = "danger",
                        disabled = !st.capturing
                    )
                )
            )
            sections += WebSyncPageSchema.section(
                id = "netcap_prefs_sec",
                title = "Capture Settings & Proxy",
                items = listOf(
                    WebSyncPageSchema.toggleItem("netcap_agents_start", "Agents May Start Capture", adapter.netcapAgentsMayStart()),
                    WebSyncPageSchema.toggleItem("netcap_show_secrets", "Show Secrets to AI", adapter.netcapShowSecrets()),
                    WebSyncPageSchema.toggleItem("netcap_home_icon", "Home-Screen Interceptor Icon", adapter.netcapHomeIconEnabled()),
                    WebSyncPageSchema.textItem(
                        id = "netcap_dev_servers",
                        label = "Dev Servers (Trust Self-Signed Certs)",
                        value = adapter.netcapDevServers().joinToString(", "),
                        placeholder = "192.168.1.10, dev.example.test"
                    ),
                    WebSyncPageSchema.infoItem(
                        id = "netcap_proxy_cmd",
                        label = "Terminal Proxy Command",
                        value = "export HTTP_PROXY=http://127.0.0.1:$proxyPort HTTPS_PROXY=http://127.0.0.1:$proxyPort"
                    )
                )
            )
            sections += WebSyncPageSchema.section(
                id = "netcap_cert_sec",
                title = "Certificate & Overlay",
                items = listOf(
                    WebSyncPageSchema.infoItem("netcap_cert_status", "CA Certificate", adapter.netcapCertStatus()),
                    WebSyncPageSchema.buttonItem("install_cert", "Install User CA Certificate", "Opens Android certificate installer"),
                    WebSyncPageSchema.buttonItem(
                        id = "overlay_permission",
                        label = "Display Over Other Apps",
                        description = if (canOverlay) "Granted — manage in Android Settings" else "Not granted — allow in Android Settings"
                    )
                )
            )
        }

        return WebSyncPageSchema.page(id = "NETWORK_INTERCEPTOR", title = "Network Interceptor", sections = sections)
    }

    private suspend fun handleNetworkInterceptorAction(itemId: String, values: JsonObject?): WebSyncActionResult = when (itemId) {
        "netcap_start_engine" -> {
            val started = adapter.ensureNetcapStarted()
            if (started) WebSyncActionResult(ok = true, message = "Network Interceptor engine running")
            else WebSyncActionResult(ok = false, message = adapter.netcapState().error ?: "Could not start engine")
        }
        "start_vpn_capture" -> {
            val apps = values.str("apps").split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (apps.isEmpty()) {
                return WebSyncActionResult(ok = false, message = "Enter at least one app package name", refreshPage = false)
            }
            if (adapter.netcapMode() == NetcapRootCapture.Mode.VPN && adapter.needsVpnConsent()) {
                return WebSyncPageSchema.androidOnly(
                    "VPN Permission",
                    "Android requires approving the VPN consent dialog on your phone. Open Settings → Network Interceptor in the AntiGem Android app."
                )
            }
            adapter.startNetcapCapture(apps).fold(
                onSuccess = { WebSyncActionResult(ok = true, message = "Capturing traffic for ${apps.joinToString(", ")}") },
                onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to start capture") }
            )
        }
        "netcap_stop_capture" -> {
            adapter.stopNetcapCapture()
            WebSyncActionResult(ok = true, message = "Capture stopped")
        }
        "install_cert" -> WebSyncPageSchema.androidOnly(
            "Install User Certificate",
            "Installing the CA certificate via KeyChain requires opening the Android system installer in Settings → Network Interceptor."
        )
        "overlay_permission" -> WebSyncPageSchema.androidOnly(
            "Overlay Permission",
            "Granting 'Display over other apps' requires opening Android system settings on your phone."
        )
        else -> WebSyncActionResult(ok = false, message = "Unknown Network Interceptor action: $itemId", refreshPage = false)
    }

    private fun handleNetworkInterceptorChange(itemId: String, value: JsonElement?): WebSyncActionResult = when (itemId) {
        "netcap_feature_on" -> {
            val on = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            adapter.setNetcapFeatureOn(on)
            WebSyncActionResult(ok = true, message = if (on) "Network Interceptor enabled" else "Network Interceptor disabled")
        }
        "netcap_mode" -> {
            val mode = when (value.strOrNull()?.uppercase()) {
                "ROOT" -> NetcapRootCapture.Mode.ROOT
                "VPN" -> NetcapRootCapture.Mode.VPN
                else -> return WebSyncActionResult(ok = false, message = "Invalid capture mode", refreshPage = false)
            }
            adapter.setNetcapMode(mode)
            WebSyncActionResult(ok = true, message = "Capture method set to ${mode.name}")
        }
        "netcap_agents_start" -> {
            val on = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            adapter.setNetcapAgentsMayStart(on)
            WebSyncActionResult(ok = true, message = "Saved")
        }
        "netcap_show_secrets" -> {
            val on = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            adapter.setNetcapShowSecrets(on)
            WebSyncActionResult(ok = true, message = "Saved")
        }
        "netcap_home_icon" -> {
            val on = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            adapter.setNetcapHomeIconEnabled(on)
            WebSyncActionResult(ok = true, message = "Saved")
        }
        "netcap_dev_servers" -> {
            adapter.setNetcapDevServers(value.strOrNull().orEmpty())
            WebSyncActionResult(ok = true, message = "Dev servers updated")
        }
        else -> WebSyncActionResult(ok = false, message = "Unsupported change on NETWORK_INTERCEPTOR/$itemId", refreshPage = false)
    }

    // =========================================================================
    // 7. ANDROID_AUTOMATION
    // =========================================================================

    private fun buildAndroidAutomationPage(): JsonObject {
        val running = adapter.isAccessibilityServiceRunning()
        val enabledInSettings = adapter.isAccessibilityEnabledInSettings()
        val canShots = adapter.canTakeAccessibilityScreenshots()
        val shellDesc = adapter.deviceAccessDescription()
        val tools = adapter.automationTools()
        val vSupported = adapter.isVScreenSupported()
        val vState = adapter.vscreenState()

        val vscreenItems = mutableListOf<JsonObject>(
            WebSyncPageSchema.infoItem(
                id = "aa_vscreen_status",
                label = "Virtual Screen",
                value = when {
                    !vSupported -> "Requires Android 11+"
                    vState.running -> "Running (${vState.logicalWidth}x${vState.logicalHeight})"
                    else -> vState.phase.name.lowercase().replaceFirstChar { it.uppercase() }
                },
                tone = if (vState.running) "ok" else "muted",
                description = vState.message
            )
        )
        if (vSupported) {
            vscreenItems += WebSyncPageSchema.toggleItem("vscreen_enabled", "Enable Virtual Screen", adapter.isVScreenEnabled())
            vscreenItems += WebSyncPageSchema.selectItem(
                id = "vscreen_size",
                label = "Virtual Screen Resolution",
                value = adapter.vscreenSize().key,
                options = VScreen.Size.entries.map {
                    SettingOptionData(it.key, it.name.lowercase().replaceFirstChar { c -> c.uppercase() })
                }
            )
        }

        return WebSyncPageSchema.page(
            id = "ANDROID_AUTOMATION",
            title = "Android Automation",
            sections = listOf(
                WebSyncPageSchema.section(
                    id = "aa_status_sec",
                    title = "Accessibility & Permissions",
                    items = listOf(
                        WebSyncPageSchema.infoItem(
                            id = "aa_service_running",
                            label = "Accessibility Service",
                            value = if (running) "Running" else "Stopped",
                            tone = if (running) "ok" else "warn"
                        ),
                        WebSyncPageSchema.infoItem(
                            id = "aa_enabled_in_settings",
                            label = "Enabled in Android Settings",
                            value = if (enabledInSettings) "Yes" else "No",
                            tone = if (enabledInSettings) "ok" else "muted"
                        ),
                        WebSyncPageSchema.infoItem(
                            id = "aa_screenshots",
                            label = "Accessibility Screenshots",
                            value = if (canShots) "Supported (Android 11+)" else "Shell access required (< Android 11)"
                        ),
                        WebSyncPageSchema.infoItem("aa_shell_mode", "Active Shell Access", shellDesc)
                    )
                ),
                WebSyncPageSchema.section("aa_vscreen_sec", "Virtual Screen", vscreenItems),
                WebSyncPageSchema.section(
                    id = "aa_tools_sec",
                    title = "MCP Tools",
                    items = listOf(
                        WebSyncPageSchema.infoItem(
                            id = "aa_tools_list",
                            label = "Automation Tools (${tools.size})",
                            value = if (tools.isEmpty()) "None" else tools.joinToString(", ")
                        )
                    )
                ),
                WebSyncPageSchema.section(
                    id = "aa_actions_sec",
                    title = "Setup Actions",
                    items = listOf(
                        WebSyncPageSchema.buttonItem(
                            id = "enable_via_shell",
                            label = "Enable Accessibility via Shell",
                            description = "Uses active ADB, Shizuku, or Root access",
                            style = "primary"
                        ),
                        WebSyncPageSchema.buttonItem("open_accessibility_settings", "Open Android Accessibility Settings"),
                        WebSyncPageSchema.buttonItem("open_app_info", "Open App Info (Restricted Settings)")
                    )
                )
            )
        )
    }

    private suspend fun handleAndroidAutomationAction(itemId: String): WebSyncActionResult = when (itemId) {
        "enable_via_shell" -> adapter.enableAccessibilityViaShell().fold(
            onSuccess = { WebSyncActionResult(ok = true, message = "Accessibility service enabled") },
            onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to enable Accessibility service") }
        )
        "open_accessibility_settings" -> WebSyncPageSchema.androidOnly(
            "Accessibility Settings",
            "Opening Android Accessibility Settings must be done on the phone in Settings → Android Automation."
        )
        "open_app_info" -> WebSyncPageSchema.androidOnly(
            "App Info",
            "Opening Android App Info (to allow restricted settings) must be done on the phone in Settings → Android Automation."
        )
        else -> WebSyncActionResult(ok = false, message = "Unknown Android Automation action: $itemId", refreshPage = false)
    }

    private fun handleAndroidAutomationChange(itemId: String, value: JsonElement?): WebSyncActionResult = when (itemId) {
        "vscreen_enabled" -> {
            val on = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            adapter.setVScreenEnabled(on)
            WebSyncActionResult(ok = true, message = if (on) "Virtual screen enabled" else "Virtual screen disabled")
        }
        "vscreen_size" -> {
            val size = VScreen.Size.of(value.strOrNull())
                ?: return WebSyncActionResult(ok = false, message = "Invalid virtual screen size", refreshPage = false)
            adapter.setVScreenSize(size)
            WebSyncActionResult(ok = true, message = "Virtual screen size set to ${size.key}")
        }
        else -> WebSyncActionResult(ok = false, message = "Unsupported change on ANDROID_AUTOMATION/$itemId", refreshPage = false)
    }

    // =========================================================================
    // 8. ADB_CONNECT
    // =========================================================================

    private fun buildAdbConnectPage(): JsonObject {
        val mode = adapter.deviceAccessMode()
        val adb = adapter.adbState()
        val shizuku = adapter.shizukuStatus()
        val root = adapter.rootState()

        val deviceRows = adb.devices.map { d ->
            WebSyncPageSchema.listRow(
                id = d.serial,
                title = d.serial,
                status = d.state,
                statusTone = if (d.state == "device") "ok" else "warn",
                actions = listOf(WebSyncPageSchema.rowAction("disconnect", "Disconnect"))
            )
        }

        val shizukuText = when {
            shizuku.ready -> "Ready (as ${shizuku.userLabel}, v${shizuku.version})"
            !shizuku.installed -> "Not installed"
            shizuku.appOff -> "App disabled/frozen"
            !shizuku.running -> "Not running"
            !shizuku.granted -> "Permission not granted"
            else -> "Unavailable"
        }
        val rootText = when (root.check) {
            RootShell.Check.GRANTED -> "Granted (su)"
            RootShell.Check.CHECKING -> "Checking…"
            RootShell.Check.DENIED -> "Denied"
            RootShell.Check.NO_SU -> "No su binary"
            RootShell.Check.UNKNOWN -> "Not checked"
        }

        val adbItems = mutableListOf<JsonObject>(
            WebSyncPageSchema.infoItem(
                id = "adb_status",
                label = "ADB Binary",
                value = if (adb.adbInstalled == true) adb.adbVersion ?: "Installed" else "Not installed",
                tone = if (adb.adbInstalled == true) "ok" else "warn",
                description = adb.adbBroken ?: adb.message
            ),
            WebSyncPageSchema.infoItem("adb_host", "Target Host", adb.host),
            WebSyncPageSchema.toggleItem("adb_auto_reconnect", "Auto-Reconnect", adb.autoReconnect),
            WebSyncPageSchema.listItem("adb_devices", "Connected Devices", deviceRows, emptyText = "No ADB devices connected"),
            WebSyncPageSchema.buttonItem(
                id = "adb_connect",
                label = "Connect ADB",
                description = "Connect over Wireless debugging (leave port empty for mDNS auto-discovery)",
                style = "primary",
                form = listOf(
                    WebSyncPageSchema.formField("host", "Host", "text", value = adb.host, required = true),
                    WebSyncPageSchema.formField("port", "Port (optional, 1–65535)", "text", placeholder = "Auto")
                )
            ),
            WebSyncPageSchema.buttonItem(
                id = "adb_pair",
                label = "Pair Manually",
                description = "Pair with host, pairing port, and 6-digit code",
                form = listOf(
                    WebSyncPageSchema.formField("host", "Host", "text", value = adb.host, required = true),
                    WebSyncPageSchema.formField("port", "Pairing Port (1–65535)", "text", required = true),
                    WebSyncPageSchema.formField("pairingCode", "6-Digit Pairing Code", "text", required = true)
                )
            ),
            WebSyncPageSchema.buttonItem("adb_refresh", "Refresh ADB & Devices")
        )
        if (adb.adbInstalled != true) {
            adbItems += WebSyncPageSchema.buttonItem("adb_install", "Install ADB Binary")
        }
        if (adb.devices.isNotEmpty()) {
            adbItems += WebSyncPageSchema.buttonItem("adb_disconnect_all", "Disconnect All")
        }
        adbItems += WebSyncPageSchema.buttonItem("open_wireless_debugging", "Open Wireless Debugging Settings")

        return WebSyncPageSchema.page(
            id = "ADB_CONNECT",
            title = "ADB, Shizuku & Root",
            sections = listOf(
                WebSyncPageSchema.section(
                    id = "adb_mode_sec",
                    title = "Device Access Mode",
                    items = listOf(
                        WebSyncPageSchema.selectItem(
                            id = "device_access_mode",
                            label = "Preferred Shell Mode",
                            value = mode.name,
                            options = DeviceAccess.Mode.entries.map { SettingOptionData(it.name, it.label) }
                        )
                    )
                ),
                WebSyncPageSchema.section("adb_wireless_sec", "ADB Wireless Debugging", adbItems),
                WebSyncPageSchema.section(
                    id = "adb_shizuku_root_sec",
                    title = "Shizuku & Root",
                    items = listOf(
                        WebSyncPageSchema.infoItem("shizuku_status", "Shizuku", shizukuText, tone = if (shizuku.ready) "ok" else "muted"),
                        WebSyncPageSchema.infoItem(
                            id = "root_status",
                            label = "Root (su)",
                            value = rootText,
                            tone = if (root.check == RootShell.Check.GRANTED) "ok" else "muted",
                            description = root.message
                        ),
                        WebSyncPageSchema.buttonItem("refresh_shell_status", "Refresh Shizuku & Root Status"),
                        WebSyncPageSchema.buttonItem("open_shizuku", "Open Shizuku / Request Permission")
                    )
                )
            )
        )
    }

    private suspend fun handleAdbConnectAction(
        itemId: String,
        rowId: String?,
        actionId: String?,
        values: JsonObject?
    ): WebSyncActionResult = when (itemId) {
        "adb_connect" -> {
            val parsed = parseHostAndPort(values.str("host"), values.str("port"), requirePort = false)
            if (parsed.isFailure) {
                return WebSyncActionResult(ok = false, message = parsed.exceptionOrNull()?.message ?: "Invalid host or port", refreshPage = false)
            }
            val (host, port) = parsed.getOrThrow()
            adapter.adbSetHost(host)
            adapter.adbConnect(port)
            WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
        }
        "adb_pair" -> {
            val parsed = parseHostAndPort(values.str("host"), values.str("port"), requirePort = true)
            if (parsed.isFailure) {
                return WebSyncActionResult(ok = false, message = parsed.exceptionOrNull()?.message ?: "Invalid host or port", refreshPage = false)
            }
            val (host, port) = parsed.getOrThrow()
            val code = values.str("pairingCode").trim()
            if (code.length != 6 || !code.all { it.isDigit() }) {
                return WebSyncActionResult(ok = false, message = "Pairing code must be 6 digits", refreshPage = false)
            }
            adapter.adbSetHost(host)
            adapter.adbPairManually(port!!, code)
            WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
        }
        "adb_refresh" -> {
            adapter.adbRefresh()
            WebSyncActionResult(ok = true, message = "ADB status refreshed")
        }
        "adb_install" -> {
            adapter.adbInstall()
            WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
        }
        "adb_disconnect_all" -> {
            adapter.adbDisconnectAll()
            WebSyncActionResult(ok = true, message = "Disconnected all ADB devices")
        }
        "adb_devices" -> if (actionId == "disconnect" && rowId != null) {
            adapter.adbDisconnect(rowId)
            WebSyncActionResult(ok = true, message = "Disconnected $rowId")
        } else WebSyncActionResult(ok = false, message = "Unknown device action", refreshPage = false)
        "refresh_shell_status" -> {
            adapter.refreshShellStatus()
            WebSyncActionResult(ok = true, message = "Shell status refreshed")
        }
        "open_wireless_debugging" -> WebSyncPageSchema.androidOnly(
            "Developer Options & Wireless Debugging",
            "Opening Android Wireless Debugging settings must be done on the phone in Settings → ADB Connect."
        )
        "open_shizuku" -> WebSyncPageSchema.androidOnly(
            "Shizuku App & Permission",
            "Launching Shizuku or approving its permission dialog must be done on the phone in Settings → ADB Connect."
        )
        else -> WebSyncActionResult(ok = false, message = "Unknown ADB Connect action: $itemId", refreshPage = false)
    }

    private fun handleAdbConnectChange(itemId: String, value: JsonElement?): WebSyncActionResult = when (itemId) {
        "device_access_mode" -> {
            val mode = runCatching { DeviceAccess.Mode.valueOf(value.strOrNull()?.uppercase().orEmpty()) }.getOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Invalid access mode", refreshPage = false)
            adapter.setDeviceAccessMode(mode)
            WebSyncActionResult(ok = true, message = "Device access mode set to ${mode.label}")
        }
        "adb_auto_reconnect" -> {
            val on = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            adapter.adbSetAutoReconnect(on)
            WebSyncActionResult(ok = true, message = if (on) "Auto-reconnect enabled" else "Auto-reconnect disabled")
        }
        else -> WebSyncActionResult(ok = false, message = "Unsupported change on ADB_CONNECT/$itemId", refreshPage = false)
    }

    // =========================================================================
    // 9. REA & 10. REA_GROUPS
    // =========================================================================

    private suspend fun buildReaPage(): JsonObject {
        adapter.reaRefresh(force = false)
        val st = adapter.reaState()
        val componentRows = ReaManager.Component.entries.map { c ->
            val installed = c in st.installed
            WebSyncPageSchema.listRow(
                id = c.step,
                title = c.label,
                subtitle = "${c.description} (${c.size})",
                status = if (installed) "Installed" else if (c.required) "Required" else "Optional",
                statusTone = if (installed) "ok" else if (c.required) "warn" else "muted",
                actions = listOf(WebSyncPageSchema.rowAction("install", if (installed) "Reinstall" else "Install"))
            )
        }

        val statusItems = mutableListOf<JsonObject>(
            WebSyncPageSchema.infoItem(
                id = "rea_ready",
                label = "REA Status",
                value = when {
                    st.usable -> "Ready (${st.reaVersion ?: "installed"})"
                    st.filesReady -> "Setup files ready (${st.filesVersion})"
                    else -> "Not installed"
                },
                tone = if (st.usable) "ok" else "muted"
            ),
            WebSyncPageSchema.infoItem("rea_launcher", "Launcher Command", adapter.reaLauncher()),
            WebSyncPageSchema.infoItem("rea_task", "Background Task", st.task?.let { "$it: ${st.progress ?: "running"}" } ?: "Idle")
        )
        st.message?.takeIf { it.isNotBlank() }?.let { msg ->
            statusItems += WebSyncPageSchema.infoItem("rea_message", "Last Message", msg, tone = if (st.isError) "error" else "muted")
        }
        statusItems += WebSyncPageSchema.toggleItem("rea_web_enabled", "Website Analysis Group (web)", st.webEnabled)
        statusItems += WebSyncPageSchema.pageItem(
            id = "REA_GROUPS",
            label = "Tool Groups",
            description = "${st.groups.size} groups · ${st.allToolNames.size} tools",
            badge = st.groups.size.toString()
        )

        return WebSyncPageSchema.page(
            id = "REA",
            title = "Reverse Engineering (REA)",
            sections = listOf(
                WebSyncPageSchema.section("rea_status_sec", "Status & Tool Groups", statusItems),
                WebSyncPageSchema.section(
                    id = "rea_components_sec",
                    title = "Components",
                    items = listOf(WebSyncPageSchema.listItem("rea_components", "REA Components", componentRows, emptyText = "No REA components configured yet."))
                ),
                WebSyncPageSchema.section(
                    id = "rea_actions_sec",
                    title = "Setup & Maintenance",
                    items = listOf(
                        WebSyncPageSchema.buttonItem("rea_refresh", "Refresh Status"),
                        WebSyncPageSchema.buttonItem("rea_download_files", "Download Setup Files"),
                        WebSyncPageSchema.buttonItem("rea_install_required", "Install Required Components", style = "primary"),
                        WebSyncPageSchema.buttonItem("rea_doctor", "Run REA Doctor"),
                        WebSyncPageSchema.buttonItem(
                            id = "rea_uninstall",
                            label = "Uninstall REA",
                            style = "danger",
                            confirm = "Uninstall REA from the container?"
                        )
                    )
                )
            )
        )
    }

    private suspend fun handleReaAction(itemId: String, rowId: String?, actionId: String?): WebSyncActionResult = when (itemId) {
        "rea_refresh" -> {
            adapter.reaRefresh(force = true)
            WebSyncActionResult(ok = true, message = "REA status refreshed")
        }
        "rea_download_files" -> {
            adapter.reaDownloadSetupFiles()
            WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
        }
        "rea_install_required" -> {
            adapter.reaInstallRequired()
            WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
        }
        "rea_doctor" -> {
            adapter.reaRunDoctor()
            WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
        }
        "rea_uninstall" -> {
            adapter.reaUninstall()
            WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
        }
        "rea_components" -> if (actionId == "install" && rowId != null) {
            adapter.reaInstallComponent(rowId)
            WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
        } else WebSyncActionResult(ok = false, message = "Unknown REA component action", refreshPage = false)
        else -> WebSyncActionResult(ok = false, message = "Unknown REA action: $itemId", refreshPage = false)
    }

    private fun handleReaChange(itemId: String, value: JsonElement?): WebSyncActionResult {
        if (itemId == "rea_web_enabled") {
            val on = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            adapter.reaSetWebEnabled(on)
            return WebSyncActionResult(ok = true, message = if (on) "Website analysis group enabled" else "Website analysis group disabled")
        }
        return WebSyncActionResult(ok = false, message = "Unsupported change on REA/$itemId", refreshPage = false)
    }

    private suspend fun buildReaGroupsPage(): JsonObject {
        adapter.reaRefresh(force = false)
        val st = adapter.reaState()
        val rows = st.groups.map { g ->
            val actions = buildList {
                add(
                    WebSyncPageSchema.rowAction(
                        id = "edit",
                        label = "Edit",
                        form = listOf(
                            WebSyncPageSchema.formField("name", "Name", "text", value = g.name, required = true),
                            WebSyncPageSchema.formField("description", "Description", "text", value = g.description),
                            WebSyncPageSchema.formField("tools", "Tools (comma-separated)", "multiline", value = g.tools.joinToString(", "))
                        )
                    )
                )
                if (g.builtin) {
                    add(WebSyncPageSchema.rowAction("reset", "Reset to Default", confirm = "Reset '${g.name}' to default?"))
                }
                add(WebSyncPageSchema.rowAction("delete", "Delete", danger = true, confirm = "Delete group '${g.name}'?"))
            }
            WebSyncPageSchema.listRow(
                id = g.id,
                title = g.name,
                subtitle = "${g.tools.size} tools" + if (g.description.isNotBlank()) " — ${g.description}" else "",
                status = if (g.builtin) "Built-in" else "Custom",
                statusTone = "muted",
                actions = actions
            )
        }

        return WebSyncPageSchema.page(
            id = "REA_GROUPS",
            title = "REA Tool Groups",
            sections = listOf(
                WebSyncPageSchema.section(
                    id = "rea_groups_header",
                    title = "Tools & Defaults",
                    items = listOf(
                        WebSyncPageSchema.infoItem("rea_tools_count", "Known Tools", "${st.allToolNames.size} tools across ${st.groups.size} groups"),
                        WebSyncPageSchema.buttonItem("rea_groups_refresh_tools", "Refresh Tool List"),
                        WebSyncPageSchema.buttonItem(
                            id = "rea_groups_reset_all",
                            label = "Reset All Groups",
                            style = "danger",
                            confirm = "Reset all built-in tool groups and delete custom groups?"
                        )
                    )
                ),
                WebSyncPageSchema.section(
                    id = "rea_groups_list_sec",
                    title = "Configured Groups",
                    items = listOf(
                        WebSyncPageSchema.listItem(
                            id = "rea_groups",
                            label = "Tool Groups",
                            rows = rows,
                            emptyText = "No tool groups yet.",
                            addLabel = "New Tool Group",
                            addForm = listOf(
                                WebSyncPageSchema.formField("name", "Group Name", "text", required = true),
                                WebSyncPageSchema.formField("description", "Description", "text")
                            )
                        )
                    )
                )
            )
        )
    }

    private fun handleReaGroupsAction(
        itemId: String,
        rowId: String?,
        actionId: String?,
        values: JsonObject?
    ): WebSyncActionResult = when (itemId) {
        "rea_groups_refresh_tools" -> {
            adapter.reaRefreshTools()
            WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
        }
        "rea_groups_reset_all" -> {
            adapter.reaResetAllGroups()
            WebSyncActionResult(ok = true, message = "Groups reset to defaults")
        }
        "rea_groups" -> when (actionId) {
            "add" -> {
                val name = values.str("name").trim()
                if (name.isEmpty()) return WebSyncActionResult(ok = false, message = "Group name is required", refreshPage = false)
                val desc = values.str("description").trim()
                val createdId = adapter.reaCreateGroup(name, desc)
                WebSyncActionResult(ok = true, message = "Created group '$createdId'")
            }
            "edit" -> {
                val id = rowId ?: return WebSyncActionResult(ok = false, message = "Missing group id", refreshPage = false)
                val name = values.str("name").trim()
                if (name.isEmpty()) return WebSyncActionResult(ok = false, message = "Group name is required", refreshPage = false)
                val desc = values.str("description").trim()
                adapter.reaUpdateGroup(id, name, desc)
                if (values?.containsKey("tools") == true) {
                    val tools = values.str("tools").split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    adapter.reaSetGroupTools(id, tools)
                }
                WebSyncActionResult(ok = true, message = "Updated group '$name'")
            }
            "delete" -> {
                val id = rowId ?: return WebSyncActionResult(ok = false, message = "Missing group id", refreshPage = false)
                adapter.reaDeleteGroup(id)
                WebSyncActionResult(ok = true, message = "Deleted group '$id'")
            }
            "reset" -> {
                val id = rowId ?: return WebSyncActionResult(ok = false, message = "Missing group id", refreshPage = false)
                adapter.reaResetGroup(id)
                WebSyncActionResult(ok = true, message = "Reset group '$id'")
            }
            else -> WebSyncActionResult(ok = false, message = "Unknown REA group action: $actionId", refreshPage = false)
        }
        else -> WebSyncActionResult(ok = false, message = "Unknown REA Groups action: $itemId", refreshPage = false)
    }

    // =========================================================================
    // 11. ANDROID_DEV
    // =========================================================================

    private suspend fun buildAndroidDevPage(): JsonObject {
        if (adapter.targetAbi() == "x86_64") {
            return WebSyncPageSchema.page(
                id = "ANDROID_DEV",
                title = "Android Development",
                sections = listOf(
                    WebSyncPageSchema.section(
                        id = "android_dev_unsupported_sec",
                        title = "Architecture Notice",
                        items = listOf(
                            WebSyncPageSchema.infoItem(
                                id = "android_dev_unsupported",
                                label = "Device ABI",
                                value = "Android Dev setup is for arm64 devices only",
                                tone = "warn",
                                description = "Current ABI: x86_64"
                            )
                        )
                    )
                )
            )
        }

        adapter.androidDevRefresh(force = false)
        val st = adapter.androidDevState()

        val fwRows = AndroidDevManager.Framework.entries.map { f ->
            val ready = st.ready(f)
            WebSyncPageSchema.listRow(
                id = f.key,
                title = f.label,
                subtitle = "${f.description} (${f.size})",
                status = if (ready) "Ready" else "Not installed",
                statusTone = if (ready) "ok" else "muted",
                actions = buildList {
                    add(WebSyncPageSchema.rowAction("install_framework", if (ready) "Reinstall" else "Install"))
                    if (ready) add(WebSyncPageSchema.rowAction("test_build", "Test Build"))
                }
            )
        }
        val compRows = AndroidDevManager.Component.entries.map { c ->
            val installed = c in st.installed
            WebSyncPageSchema.listRow(
                id = c.step,
                title = c.label,
                subtitle = "${c.description} (${c.size})",
                status = if (installed) "Installed" else "Not installed",
                statusTone = if (installed) "ok" else "muted",
                actions = listOf(WebSyncPageSchema.rowAction("install_component", if (installed) "Reinstall" else "Install"))
            )
        }

        val statusItems = mutableListOf<JsonObject>(
            WebSyncPageSchema.infoItem(
                id = "android_dev_ready",
                label = "Setup Status",
                value = when {
                    st.anyReady -> "Ready"
                    st.filesReady -> "Setup files v${st.filesVersion}"
                    else -> "Not installed"
                },
                tone = if (st.anyReady) "ok" else "muted"
            ),
            WebSyncPageSchema.infoItem("android_dev_projects", "Projects Folder", st.projectsDir ?: "~/${AndroidDevManager.PROJECTS_DIR}"),
            WebSyncPageSchema.infoItem("android_dev_task", "Background Task", st.task?.let { "$it: ${st.progress ?: "running"}" } ?: "Idle")
        )
        st.message?.takeIf { it.isNotBlank() }?.let { msg ->
            statusItems += WebSyncPageSchema.infoItem("android_dev_message", "Last Message", msg, tone = if (st.isError) "error" else "muted")
        }
        statusItems += WebSyncPageSchema.buttonItem("android_dev_refresh", "Refresh Status")
        statusItems += WebSyncPageSchema.buttonItem("android_dev_doctor", "Run Doctor")

        return WebSyncPageSchema.page(
            id = "ANDROID_DEV",
            title = "Android Development",
            sections = listOf(
                WebSyncPageSchema.section("android_dev_status_sec", "Environment", statusItems),
                WebSyncPageSchema.section(
                    id = "android_dev_fw_sec",
                    title = "Frameworks",
                    items = listOf(WebSyncPageSchema.listItem("android_dev_frameworks", "Frameworks", fwRows, emptyText = "No frameworks detected."))
                ),
                WebSyncPageSchema.section(
                    id = "android_dev_comp_sec",
                    title = "Components",
                    items = listOf(WebSyncPageSchema.listItem("android_dev_components", "SDK & Tools", compRows, emptyText = "No SDK components detected."))
                )
            )
        )
    }

    private suspend fun handleAndroidDevAction(itemId: String, rowId: String?, actionId: String?): WebSyncActionResult {
        if (adapter.targetAbi() == "x86_64") {
            return WebSyncActionResult(ok = false, message = "Android Dev setup is for arm64 devices only", refreshPage = false)
        }
        return when (itemId) {
            "android_dev_refresh" -> {
                adapter.androidDevRefresh(force = true)
                WebSyncActionResult(ok = true, message = "Android Dev status refreshed")
            }
            "android_dev_doctor" -> {
                adapter.androidDevRunDoctor()
                WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
            }
            "android_dev_frameworks" -> {
                val key = rowId ?: return WebSyncActionResult(ok = false, message = "Missing framework", refreshPage = false)
                when (actionId) {
                    "install_framework" -> {
                        adapter.androidDevInstallFramework(key)
                        WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
                    }
                    "test_build" -> {
                        adapter.androidDevTestBuild(key)
                        WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
                    }
                    else -> WebSyncActionResult(ok = false, message = "Unknown framework action: $actionId", refreshPage = false)
                }
            }
            "android_dev_components" -> {
                val step = rowId ?: return WebSyncActionResult(ok = false, message = "Missing component", refreshPage = false)
                if (actionId == "install_component") {
                    adapter.androidDevInstallComponent(step)
                    WebSyncActionResult(ok = true, message = "Started; tap Refresh to check progress")
                } else {
                    WebSyncActionResult(ok = false, message = "Unknown component action: $actionId", refreshPage = false)
                }
            }
            else -> WebSyncActionResult(ok = false, message = "Unknown Android Dev action: $itemId", refreshPage = false)
        }
    }

    // =========================================================================
    // 12. PETS, 13. PET_EDIT, 14. PET_STORE
    // =========================================================================

    private suspend fun buildPetsPage(): JsonObject {
        val enabled = adapter.isGemmyEnabled()
        val s = adapter.getPetSettings()
        val packs = adapter.installedPetPacks()
        val activeKindValue = if (s.usesPack) "pack:${s.packId}" else s.kind.id
        val kindOptions = PetKind.drawn.map { SettingOptionData(it.id, "${it.emoji} ${it.displayName}") } +
            packs.map { SettingOptionData("pack:${it.id}", "${it.emoji.ifBlank { "🐾" }} ${it.name} (Pack)") }

        return WebSyncPageSchema.page(
            id = "PETS",
            title = "Companion Pets",
            sections = listOf(
                WebSyncPageSchema.section(
                    id = "pets_main_sec",
                    title = "Active Pet",
                    items = listOf(
                        WebSyncPageSchema.toggleItem("gemmy_enabled", "Show Companion Pet", enabled),
                        WebSyncPageSchema.selectItem("pet_kind", "Pet", activeKindValue, kindOptions),
                        WebSyncPageSchema.pageItem(
                            id = "PET_EDIT",
                            label = "Customize ${s.displayName()}",
                            description = "Edit nickname, colors, and options"
                        ),
                        WebSyncPageSchema.pageItem(
                            id = "PET_STORE",
                            label = "Pet Store",
                            description = "Browse and install community picture pets",
                            badge = if (packs.isNotEmpty()) "${packs.size} packs" else null
                        )
                    )
                ),
                WebSyncPageSchema.section(
                    id = "pets_behavior_sec",
                    title = "Size, Behaviour & Power",
                    items = listOf(
                        WebSyncPageSchema.selectItem(
                            id = "pet_power",
                            label = "Power & Smoothness",
                            value = s.power?.name ?: "CUSTOM",
                            options = PetPower.entries.map {
                                SettingOptionData(it.name, it.name.lowercase().replaceFirstChar { c -> c.uppercase() })
                            }
                        ),
                        WebSyncPageSchema.selectItem(
                            id = "pet_size",
                            label = "Pet Size",
                            value = format1(s.size),
                            options = listOf("0.6", "0.8", "1.0", "1.2", "1.4", "1.6").map { SettingOptionData(it, "${it}×") }
                        ),
                        WebSyncPageSchema.selectItem(
                            id = "pet_opacity",
                            label = "Pet Opacity",
                            value = format1(s.opacity),
                            options = listOf("0.4", "0.6", "0.8", "1.0").map { SettingOptionData(it, "${(it.toFloat() * 100).roundToInt()}%") }
                        ),
                        WebSyncPageSchema.selectItem(
                            id = "pet_activity",
                            label = "Activity Level",
                            value = s.activity.toString(),
                            options = listOf(
                                SettingOptionData("0", "Off"),
                                SettingOptionData("1", "Rare"),
                                SettingOptionData("2", "Normal"),
                                SettingOptionData("3", "Often")
                            )
                        ),
                        WebSyncPageSchema.toggleItem("pet_wander", "Wander", s.wander),
                        WebSyncPageSchema.toggleItem("pet_speech", "Speech Bubbles", s.speech),
                        WebSyncPageSchema.toggleItem("pet_agent_react", "React to Agents", s.agentReact),
                        WebSyncPageSchema.toggleItem("pet_haptics", "Haptics", s.haptics),
                        WebSyncPageSchema.toggleItem("pet_effects", "Visual Effects", s.effects),
                        WebSyncPageSchema.toggleItem(
                            id = "pet_outside",
                            label = "Show Outside AntiGem",
                            value = s.outside,
                            description = "Requires 'Display over other apps' permission on Android"
                        )
                    )
                ),
                WebSyncPageSchema.section(
                    id = "pets_packs_sec",
                    title = "Picture Pet Packs",
                    items = listOf(
                        WebSyncPageSchema.buttonItem(
                            id = "import_pet_zip",
                            label = "Import Pet Pack (.zip)",
                            description = "Pick a pet .zip archive from Android storage"
                        )
                    )
                )
            )
        )
    }

    private fun handlePetsAction(itemId: String): WebSyncActionResult = when (itemId) {
        "import_pet_zip" -> WebSyncPageSchema.androidOnly(
            "Import Pet Pack (.zip)",
            "Importing a pet pack .zip uses Android's document picker in Settings → Pets."
        )
        else -> WebSyncActionResult(ok = false, message = "Unknown Pets action: $itemId", refreshPage = false)
    }

    private suspend fun handlePetsChange(itemId: String, value: JsonElement?): WebSyncActionResult = when (itemId) {
        "gemmy_enabled" -> {
            val on = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            adapter.setGemmyEnabled(on)
            WebSyncActionResult(ok = true, message = if (on) "Companion pet enabled" else "Companion pet hidden")
        }
        "pet_kind" -> {
            val raw = value.strOrNull()?.trim().orEmpty()
            if (raw.isEmpty()) return WebSyncActionResult(ok = false, message = "Pet kind is required", refreshPage = false)
            if (raw.startsWith("pack:")) {
                val packId = raw.removePrefix("pack:")
                adapter.updatePetSettings { it.withPack(packId) }
                WebSyncActionResult(ok = true, message = "Active pet switched to pack '$packId'")
            } else {
                val kind = PetKind.entries.firstOrNull { it.id == raw }
                    ?: return WebSyncActionResult(ok = false, message = "Unknown pet kind: $raw", refreshPage = false)
                adapter.updatePetSettings { it.copy(kind = kind) }
                WebSyncActionResult(ok = true, message = "Active pet set to ${kind.displayName}")
            }
        }
        "pet_power" -> {
            val p = runCatching { PetPower.valueOf(value.strOrNull()?.uppercase().orEmpty()) }.getOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Invalid power preset", refreshPage = false)
            adapter.updatePetSettings { it.withPower(p) }
            WebSyncActionResult(ok = true, message = "Power preset set to ${p.name.lowercase()}")
        }
        "pet_size" -> {
            val size = value.strOrNull()?.toFloatOrNull()?.coerceIn(PetSettings.SIZES.start, PetSettings.SIZES.endInclusive)
                ?: return WebSyncActionResult(ok = false, message = "Invalid pet size", refreshPage = false)
            adapter.updatePetSettings { it.copy(size = size) }
            WebSyncActionResult(ok = true, message = "Pet size updated")
        }
        "pet_opacity" -> {
            val opacity = value.strOrNull()?.toFloatOrNull()?.coerceIn(PetSettings.OPACITIES.start, PetSettings.OPACITIES.endInclusive)
                ?: return WebSyncActionResult(ok = false, message = "Invalid pet opacity", refreshPage = false)
            adapter.updatePetSettings { it.copy(opacity = opacity) }
            WebSyncActionResult(ok = true, message = "Pet opacity updated")
        }
        "pet_activity" -> {
            val act = value.strOrNull()?.toIntOrNull()?.coerceIn(0, 3)
                ?: return WebSyncActionResult(ok = false, message = "Invalid activity level", refreshPage = false)
            adapter.updatePetSettings { it.copy(activity = act) }
            WebSyncActionResult(ok = true, message = "Pet activity updated")
        }
        "pet_wander" -> togglePetBool("wander", value) { s, on -> s.copy(wander = on) }
        "pet_speech" -> togglePetBool("speech", value) { s, on -> s.copy(speech = on) }
        "pet_agent_react" -> togglePetBool("agentReact", value) { s, on -> s.copy(agentReact = on) }
        "pet_haptics" -> togglePetBool("haptics", value) { s, on -> s.copy(haptics = on) }
        "pet_effects" -> togglePetBool("effects", value) { s, on -> s.copy(effects = on) }
        "pet_outside" -> {
            val on = value.boolOrNull()
                ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
            adapter.updatePetSettings { it.copy(outside = on) }
            if (on && !adapter.netcapCanOverlay()) {
                WebSyncActionResult(
                    ok = true,
                    message = "Saved. Grant 'Display over other apps' in the AntiGem Android app to show the pet outside AntiGem.",
                    level = "warning"
                )
            } else {
                WebSyncActionResult(ok = true, message = if (on) "Outside overlay enabled" else "Outside overlay disabled")
            }
        }
        else -> WebSyncActionResult(ok = false, message = "Unsupported change on PETS/$itemId", refreshPage = false)
    }

    private suspend fun togglePetBool(
        label: String,
        value: JsonElement?,
        transform: (PetSettings, Boolean) -> PetSettings
    ): WebSyncActionResult {
        val on = value.boolOrNull()
            ?: return WebSyncActionResult(ok = false, message = "Expected boolean for $label", refreshPage = false)
        adapter.updatePetSettings { transform(it, on) }
        return WebSyncActionResult(ok = true, message = "Saved")
    }

    private sealed interface PetEditTarget {
        data class Drawn(val kind: PetKind) : PetEditTarget
        data class Pack(val packId: String) : PetEditTarget
    }

    private fun resolvePetEditTarget(pageId: String, settings: PetSettings): PetEditTarget {
        val suffix = pageId.substringAfter(':', "").trim()
        if (suffix.isEmpty()) {
            return if (settings.usesPack) PetEditTarget.Pack(settings.packId) else PetEditTarget.Drawn(settings.kind)
        }
        if (suffix.startsWith("pack:")) {
            return PetEditTarget.Pack(suffix.removePrefix("pack:"))
        }
        val drawn = PetKind.drawn.firstOrNull { it.id.equals(suffix, ignoreCase = true) }
        if (drawn != null) return PetEditTarget.Drawn(drawn)
        return PetEditTarget.Pack(suffix)
    }

    private suspend fun buildPetEditPage(pageId: String): JsonObject {
        val s = adapter.getPetSettings()
        return when (val target = resolvePetEditTarget(pageId, s)) {
            is PetEditTarget.Drawn -> {
                val kind = target.kind
                val look = s.look(kind)
                val items = mutableListOf<JsonObject>(
                    WebSyncPageSchema.infoItem("pet_edit_about", kind.displayName, kind.about),
                    WebSyncPageSchema.textItem("pet_nickname", "Nickname", look.nickname, placeholder = kind.displayName),
                    WebSyncPageSchema.selectItem(
                        id = "pet_palette",
                        label = "Color Palette",
                        value = look.palette.coerceIn(0, (kind.lookNames.size - 1).coerceAtLeast(0)).toString(),
                        options = kind.lookNames.mapIndexed { i, n -> SettingOptionData(i.toString(), n) }
                    )
                )
                val optLabel = kind.optionLabel
                if (optLabel != null && kind.optionValues.isNotEmpty()) {
                    items += WebSyncPageSchema.selectItem(
                        id = "pet_option",
                        label = optLabel,
                        value = look.option(kind).toString(),
                        options = kind.optionValues.mapIndexed { i, v -> SettingOptionData(i.toString(), v) }
                    )
                }
                items += WebSyncPageSchema.buttonItem(
                    id = "pet_use_this",
                    label = if (s.kind == kind) "Active Pet" else "Set as Active Pet",
                    style = "primary",
                    disabled = s.kind == kind
                )
                WebSyncPageSchema.page(
                    id = pageId,
                    title = "Customize ${kind.displayName}",
                    sections = listOf(WebSyncPageSchema.section("pet_edit_sec", kind.displayName, items))
                )
            }
            is PetEditTarget.Pack -> {
                val packId = target.packId
                val info = adapter.petPackInfo(packId)
                val look = s.packLook(packId)
                val lookOptions = listOf(SettingOptionData("0", "Original")) +
                    info?.looks.orEmpty().mapIndexed { i, name -> SettingOptionData((i + 1).toString(), name) }
                val items = listOf(
                    WebSyncPageSchema.textItem("pack_nickname", "Nickname", look.nickname, placeholder = info?.name ?: packId),
                    WebSyncPageSchema.selectItem("pack_look", "Look Preset", look.look.toString(), lookOptions),
                    WebSyncPageSchema.selectItem(
                        id = "pack_hue",
                        label = "Hue Shift",
                        value = look.hue.roundToInt().toString(),
                        options = listOf(-180, -120, -60, 0, 60, 120, 180).map { SettingOptionData(it.toString(), "${it}°") }
                    ),
                    WebSyncPageSchema.selectItem(
                        id = "pack_sat",
                        label = "Saturation",
                        value = format1(look.sat),
                        options = listOf("0.0", "0.5", "1.0", "1.5", "2.0").map { SettingOptionData(it, "${(it.toFloat() * 100).roundToInt()}%") }
                    ),
                    WebSyncPageSchema.selectItem(
                        id = "pack_bright",
                        label = "Brightness",
                        value = format1(look.bright),
                        options = listOf("-0.4", "-0.2", "0.0", "0.2", "0.4").map { SettingOptionData(it, "${(it.toFloat() * 100).roundToInt()}%") }
                    ),
                    WebSyncPageSchema.selectItem(
                        id = "pack_speed",
                        label = "Animation Speed",
                        value = format2(look.speed),
                        options = listOf("0.50", "0.75", "1.00", "1.25", "1.50", "2.00").map { SettingOptionData(it, "${it}×") }
                    ),
                    WebSyncPageSchema.selectItem(
                        id = "pack_size",
                        label = "Scale",
                        value = format1(look.size),
                        options = listOf("0.6", "0.8", "1.0", "1.2", "1.5", "2.0").map { SettingOptionData(it, "${it}×") }
                    ),
                    WebSyncPageSchema.toggleItem("pack_mirror", "Mirror Horizontally", look.mirror),
                    WebSyncPageSchema.buttonItem(
                        id = "pet_use_this",
                        label = if (s.usesPack && s.packId == packId) "Active Pet" else "Set as Active Pet",
                        style = "primary",
                        disabled = s.usesPack && s.packId == packId
                    ),
                    WebSyncPageSchema.buttonItem("export_pet_zip", "Export Pack (.zip)"),
                    WebSyncPageSchema.buttonItem(
                        id = "delete_pet_pack",
                        label = "Delete Pack",
                        style = "danger",
                        confirm = "Delete picture pet pack '${info?.name ?: packId}'?"
                    )
                )
                WebSyncPageSchema.page(
                    id = pageId,
                    title = "Customize ${info?.name ?: packId}",
                    sections = listOf(WebSyncPageSchema.section("pet_edit_pack_sec", info?.name ?: packId, items))
                )
            }
        }
    }

    private suspend fun handlePetEditAction(pageId: String, itemId: String): WebSyncActionResult {
        val current = adapter.getPetSettings()
        return when (val target = resolvePetEditTarget(pageId, current)) {
            is PetEditTarget.Drawn -> when (itemId) {
                "pet_use_this" -> {
                    adapter.updatePetSettings { it.copy(kind = target.kind) }
                    WebSyncActionResult(ok = true, message = "Active pet set to ${target.kind.displayName}")
                }
                else -> WebSyncActionResult(ok = false, message = "Unknown Pet Edit action: $itemId", refreshPage = false)
            }
            is PetEditTarget.Pack -> when (itemId) {
                "pet_use_this" -> {
                    adapter.updatePetSettings { it.withPack(target.packId) }
                    WebSyncActionResult(ok = true, message = "Active pet set to '${target.packId}'")
                }
                "export_pet_zip" -> WebSyncPageSchema.androidOnly(
                    "Export Pet Pack (.zip)",
                    "Exporting a pet pack .zip uses Android's 'Create document' picker in Settings → Pets."
                )
                "delete_pet_pack" -> {
                    adapter.deletePetPack(target.packId)
                    adapter.updatePetSettings { s ->
                        if (s.kind == PetKind.PACK && s.packId == target.packId) s.copy(kind = PetKind.GEMMY, packId = "") else s
                    }
                    WebSyncActionResult(ok = true, message = "Deleted pack '${target.packId}'")
                }
                else -> WebSyncActionResult(ok = false, message = "Unknown Pet Edit action: $itemId", refreshPage = false)
            }
        }
    }

    private suspend fun handlePetEditChange(pageId: String, itemId: String, value: JsonElement?): WebSyncActionResult {
        val current = adapter.getPetSettings()
        return when (val target = resolvePetEditTarget(pageId, current)) {
            is PetEditTarget.Drawn -> {
                val kind = target.kind
                when (itemId) {
                    "pet_nickname" -> {
                        val nick = value.strOrNull().orEmpty().trim().take(24)
                        adapter.updatePetSettings { s -> s.withLook(kind, s.look(kind).copy(nickname = nick)) }
                        WebSyncActionResult(ok = true, message = "Nickname updated")
                    }
                    "pet_palette" -> {
                        val idx = value.strOrNull()?.toIntOrNull()?.coerceIn(0, (kind.lookNames.size - 1).coerceAtLeast(0))
                            ?: return WebSyncActionResult(ok = false, message = "Invalid palette", refreshPage = false)
                        adapter.updatePetSettings { s -> s.withLook(kind, s.look(kind).copy(palette = idx)) }
                        WebSyncActionResult(ok = true, message = "Palette updated")
                    }
                    "pet_option" -> {
                        val idx = value.strOrNull()?.toIntOrNull()?.coerceIn(0, (kind.optionValues.size - 1).coerceAtLeast(0))
                            ?: return WebSyncActionResult(ok = false, message = "Invalid option", refreshPage = false)
                        adapter.updatePetSettings { s -> s.withLook(kind, s.look(kind).copy(option = idx)) }
                        WebSyncActionResult(ok = true, message = "Option updated")
                    }
                    else -> WebSyncActionResult(ok = false, message = "Unsupported change on PET_EDIT/$itemId", refreshPage = false)
                }
            }
            is PetEditTarget.Pack -> {
                val id = target.packId
                when (itemId) {
                    "pack_nickname" -> {
                        val nick = value.strOrNull().orEmpty().trim().take(24)
                        adapter.updatePetSettings { s -> s.withPackLook(id, s.packLook(id).copy(nickname = nick)) }
                        WebSyncActionResult(ok = true, message = "Nickname updated")
                    }
                    "pack_look" -> {
                        val idx = value.strOrNull()?.toIntOrNull()?.coerceIn(0, 8)
                            ?: return WebSyncActionResult(ok = false, message = "Invalid look", refreshPage = false)
                        adapter.updatePetSettings { s -> s.withPackLook(id, s.packLook(id).copy(look = idx)) }
                        WebSyncActionResult(ok = true, message = "Look updated")
                    }
                    "pack_hue" -> {
                        val hue = value.strOrNull()?.toFloatOrNull()?.coerceIn(-180f, 180f)
                            ?: return WebSyncActionResult(ok = false, message = "Invalid hue", refreshPage = false)
                        adapter.updatePetSettings { s -> s.withPackLook(id, s.packLook(id).copy(hue = hue)) }
                        WebSyncActionResult(ok = true, message = "Hue updated")
                    }
                    "pack_sat" -> {
                        val sat = value.strOrNull()?.toFloatOrNull()?.coerceIn(0f, 2f)
                            ?: return WebSyncActionResult(ok = false, message = "Invalid saturation", refreshPage = false)
                        adapter.updatePetSettings { s -> s.withPackLook(id, s.packLook(id).copy(sat = sat)) }
                        WebSyncActionResult(ok = true, message = "Saturation updated")
                    }
                    "pack_bright" -> {
                        val bright = value.strOrNull()?.toFloatOrNull()?.coerceIn(-0.5f, 0.5f)
                            ?: return WebSyncActionResult(ok = false, message = "Invalid brightness", refreshPage = false)
                        adapter.updatePetSettings { s -> s.withPackLook(id, s.packLook(id).copy(bright = bright)) }
                        WebSyncActionResult(ok = true, message = "Brightness updated")
                    }
                    "pack_speed" -> {
                        val speed = value.strOrNull()?.toFloatOrNull()?.coerceIn(0.25f, 3f)
                            ?: return WebSyncActionResult(ok = false, message = "Invalid speed", refreshPage = false)
                        adapter.updatePetSettings { s -> s.withPackLook(id, s.packLook(id).copy(speed = speed)) }
                        WebSyncActionResult(ok = true, message = "Speed updated")
                    }
                    "pack_size" -> {
                        val size = value.strOrNull()?.toFloatOrNull()?.coerceIn(0.5f, 2f)
                            ?: return WebSyncActionResult(ok = false, message = "Invalid size", refreshPage = false)
                        adapter.updatePetSettings { s -> s.withPackLook(id, s.packLook(id).copy(size = size)) }
                        WebSyncActionResult(ok = true, message = "Scale updated")
                    }
                    "pack_mirror" -> {
                        val mirror = value.boolOrNull()
                            ?: return WebSyncActionResult(ok = false, message = "Expected boolean", refreshPage = false)
                        adapter.updatePetSettings { s -> s.withPackLook(id, s.packLook(id).copy(mirror = mirror)) }
                        WebSyncActionResult(ok = true, message = "Mirror updated")
                    }
                    else -> WebSyncActionResult(ok = false, message = "Unsupported change on PET_EDIT/$itemId", refreshPage = false)
                }
            }
        }
    }

    private fun buildPetStorePage(): JsonObject {
        val sources = adapter.petStoreSources()
        val catalogs = adapter.petStoreCatalogs()
        val sourceRows = sources.map { src ->
            WebSyncPageSchema.listRow(
                id = src.key,
                title = src.name,
                subtitle = src.page,
                status = if (src.builtIn) "Built-in" else "Custom",
                statusTone = "muted",
                actions = if (src.builtIn) emptyList() else listOf(
                    WebSyncPageSchema.rowAction("remove_source", "Remove", danger = true, confirm = "Remove source '${src.name}'?")
                )
            )
        }
        val allEntries = sources.flatMap { catalogs[it.key]?.entries.orEmpty() }
        val entryRows = allEntries.map { e ->
            val st = adapter.petStoreStateOf(e)
            val (statusLabel, statusTone) = when (st) {
                PetStore.State.GET -> "Available" to "muted"
                PetStore.State.INSTALLED -> "Installed" to "ok"
                PetStore.State.UPDATE -> "Update" to "warn"
                PetStore.State.OTHER -> "Installed (Other)" to "ok"
            }
            val actions = buildList {
                if (st == PetStore.State.GET || st == PetStore.State.UPDATE) {
                    add(WebSyncPageSchema.rowAction("install", if (st == PetStore.State.UPDATE) "Update" else "Install"))
                }
                if (st != PetStore.State.GET) {
                    add(WebSyncPageSchema.rowAction("use", "Use Pet"))
                    add(WebSyncPageSchema.rowAction("uninstall", "Uninstall", danger = true, confirm = "Uninstall '${e.name}'?"))
                }
            }
            WebSyncPageSchema.listRow(
                id = e.key,
                title = "${e.emoji.ifBlank { "🐾" }} ${e.name}",
                subtitle = listOfNotNull(
                    e.authors.firstOrNull(),
                    e.version.takeIf { it.isNotBlank() },
                    e.description.take(80)
                ).joinToString(" · "),
                status = statusLabel,
                statusTone = statusTone,
                actions = actions
            )
        }

        val entryItems = mutableListOf<JsonObject>()
        sources.forEachIndexed { idx, src ->
            catalogs[src.key]?.error?.takeIf { it.isNotBlank() }?.let { err ->
                entryItems += WebSyncPageSchema.infoItem("pet_store_err_$idx", src.name, err, tone = "warn")
            }
        }
        entryItems += WebSyncPageSchema.listItem(
            id = "pet_store_entries",
            label = "Store Pets",
            rows = entryRows,
            emptyText = "Tap Refresh Store to load community pets."
        )

        return WebSyncPageSchema.page(
            id = "PET_STORE",
            title = "Pet Store",
            sections = listOf(
                WebSyncPageSchema.section(
                    id = "pet_store_controls_sec",
                    title = "Store Sources",
                    items = listOf(
                        WebSyncPageSchema.buttonItem("pet_store_refresh", "Refresh Store", style = "primary"),
                        WebSyncPageSchema.listItem(
                            id = "pet_store_sources",
                            label = "Sources",
                            rows = sourceRows,
                            emptyText = "No store sources configured.",
                            addLabel = "Add Store Repository",
                            addForm = listOf(
                                WebSyncPageSchema.formField(
                                    id = "source",
                                    label = "GitHub Repo or index.json URL",
                                    kind = "text",
                                    placeholder = "owner/repo or https://.../index.json",
                                    required = true
                                )
                            )
                        )
                    )
                ),
                WebSyncPageSchema.section("pet_store_entries_sec", "Available Pets", entryItems)
            )
        )
    }

    private suspend fun handlePetStoreAction(
        itemId: String,
        rowId: String?,
        actionId: String?,
        values: JsonObject?
    ): WebSyncActionResult = when (itemId) {
        "pet_store_refresh" -> {
            adapter.petStoreRefresh()
            WebSyncActionResult(ok = true, message = "Pet Store refreshed")
        }
        "pet_store_sources" -> when (actionId) {
            "add" -> {
                val src = values.str("source").trim()
                if (src.isEmpty()) return WebSyncActionResult(ok = false, message = "Source URL or owner/repo is required", refreshPage = false)
                adapter.petStoreAddSource(src).fold(
                    onSuccess = { WebSyncActionResult(ok = true, message = "Added source '${it.name}'") },
                    onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Failed to add source") }
                )
            }
            "remove_source" -> {
                val key = rowId ?: return WebSyncActionResult(ok = false, message = "Missing source key", refreshPage = false)
                adapter.petStoreRemoveSource(key)
                WebSyncActionResult(ok = true, message = "Removed source")
            }
            else -> WebSyncActionResult(ok = false, message = "Unknown Pet Store source action: $actionId", refreshPage = false)
        }
        "pet_store_entries" -> {
            val key = rowId ?: return WebSyncActionResult(ok = false, message = "Missing pet entry", refreshPage = false)
            val entryId = key.substringAfter('#', key)
            when (actionId) {
                "install" -> adapter.petStoreInstall(key).fold(
                    onSuccess = { name -> WebSyncActionResult(ok = true, message = "Installed '$name'") },
                    onFailure = { WebSyncActionResult(ok = false, message = it.message ?: "Install failed") }
                )
                "use" -> {
                    adapter.updatePetSettings { it.withPack(entryId) }
                    adapter.setGemmyEnabled(true)
                    WebSyncActionResult(ok = true, message = "Active pet set to '$entryId'")
                }
                "uninstall" -> {
                    adapter.deletePetPack(entryId)
                    adapter.updatePetSettings { s ->
                        if (s.kind == PetKind.PACK && s.packId == entryId) s.copy(kind = PetKind.GEMMY, packId = "") else s
                    }
                    WebSyncActionResult(ok = true, message = "Uninstalled '$entryId'")
                }
                else -> WebSyncActionResult(ok = false, message = "Unknown Pet Store entry action: $actionId", refreshPage = false)
            }
        }
        else -> WebSyncActionResult(ok = false, message = "Unknown Pet Store action: $itemId", refreshPage = false)
    }

    // =========================================================================
    // Pure Kotlin JSON / Validation Helpers (no org.json)
    // =========================================================================

    private fun JsonObject?.str(key: String): String =
        (this?.get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonElement?.strOrNull(): String? =
        (this as? JsonPrimitive)?.contentOrNull

    private fun JsonElement?.boolOrNull(): Boolean? {
        val p = this as? JsonPrimitive ?: return null
        return p.booleanOrNull ?: when (p.contentOrNull?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }

    private fun format1(v: Float): String = String.format(Locale.US, "%.1f", v)
    private fun format2(v: Float): String = String.format(Locale.US, "%.2f", v)

    companion object {
        fun isValidHttpUrl(raw: String): Boolean {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return false
            val lower = trimmed.lowercase(Locale.US)
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
            return runCatching {
                val uri = URI(trimmed)
                val scheme = uri.scheme?.lowercase(Locale.US)
                (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
            }.getOrDefault(false)
        }

        fun parseHostAndPort(
            rawHost: String,
            rawPort: String,
            requirePort: Boolean
        ): Result<Pair<String, Int?>> {
            val hostInput = rawHost.trim()
            val portInput = rawPort.trim()
            if (hostInput.isEmpty()) {
                return Result.failure(IllegalArgumentException("Host is required"))
            }
            if (hostInput.any { it.isWhitespace() }) {
                return Result.failure(IllegalArgumentException("Host must not contain spaces"))
            }
            var host = hostInput
            var inlinePort: String? = null
            if (hostInput.startsWith("[")) {
                val close = hostInput.indexOf(']')
                if (close <= 1) {
                    return Result.failure(IllegalArgumentException("Invalid IPv6 host"))
                }
                val rest = hostInput.substring(close + 1)
                host = hostInput.substring(1, close)
                if (rest.startsWith(":")) {
                    inlinePort = rest.substring(1)
                } else if (rest.isNotEmpty()) {
                    return Result.failure(IllegalArgumentException("Invalid host format"))
                }
            } else if (hostInput.count { it == ':' } == 1) {
                val idx = hostInput.indexOf(':')
                host = hostInput.substring(0, idx)
                inlinePort = hostInput.substring(idx + 1)
            }
            if (host.isEmpty()) {
                return Result.failure(IllegalArgumentException("Host is required"))
            }
            val effectivePortStr = portInput.ifEmpty { inlinePort.orEmpty() }
            if (effectivePortStr.isEmpty()) {
                return if (requirePort) {
                    Result.failure(IllegalArgumentException("Port is required (1–65535)"))
                } else {
                    Result.success(host to null)
                }
            }
            val port = effectivePortStr.toIntOrNull()
                ?: return Result.failure(IllegalArgumentException("Port must be an integer from 1 to 65535"))
            if (port !in 1..65535) {
                return Result.failure(IllegalArgumentException("Port must be an integer from 1 to 65535"))
            }
            return Result.success(host to port)
        }
    }

    // =========================================================================
    // Production Android Adapter
    // =========================================================================

    // =========================================================================
    // 12. Themes, Appearance & File Picker
    // =========================================================================

    private fun okResult(message: String) = WebSyncActionResult(ok = true, message = message, level = "success", refreshPage = true)

    private fun errResult(message: String) = WebSyncActionResult(ok = false, message = message, level = "error", refreshPage = false)

    private fun percent(value: Float): String = "${(value * 100).roundToInt()}%"

    private suspend fun buildThemesPage(): JsonObject {
        val s = adapter.themeState()
        val modeOptions = listOf(
            SettingOptionData("SYSTEM", "System", "Follow the phone's light or dark mode"),
            SettingOptionData("LIGHT", "Light"),
            SettingOptionData("DARK", "Dark")
        )
        val sections = listOf(
            WebSyncPageSchema.section(
                id = "themes_mode",
                title = "Theme mode",
                items = listOf(
                    WebSyncPageSchema.selectItem("themes.mode", "Mode", s.mode.uppercase(), modeOptions)
                )
            ),
            WebSyncPageSchema.section(
                id = "themes_light",
                title = "Light theme",
                description = "Used in light mode and by the app's light parts",
                items = listOf(
                    WebSyncPageSchema.selectItem(
                        "themes.light", "Light theme", s.lightId,
                        s.lightThemes.map { SettingOptionData(it.first, it.second) }
                    )
                )
            ),
            WebSyncPageSchema.section(
                id = "themes_dark",
                title = "Dark theme",
                description = "Used in dark mode and by the app's dark parts",
                items = listOf(
                    WebSyncPageSchema.selectItem(
                        "themes.dark", "Dark theme", s.darkId,
                        s.darkThemes.map { SettingOptionData(it.first, it.second) }
                    )
                )
            )
        )
        return WebSyncPageSchema.page("THEMES", "Themes", sections)
    }

    private suspend fun handleThemesChange(itemId: String, value: JsonElement?): WebSyncActionResult = when (itemId) {
        "themes.mode" -> {
            val mode = value?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty()
            if (mode !in setOf("SYSTEM", "LIGHT", "DARK")) errResult("Unknown theme mode: $mode")
            else runCatching { adapter.setThemeMode(mode) }
                .fold({ okResult("Theme mode set to ${mode.lowercase()}") }, { errResult(it.message ?: "Could not set the theme mode") })
        }
        "themes.light", "themes.dark" -> {
            val id = value?.jsonPrimitive?.contentOrNull.orEmpty()
            adapter.selectTheme(id)
                .fold({ okResult("Theme selected") }, { errResult(it.message ?: "Could not select the theme") })
        }
        else -> errResult("Unsupported change on THEMES/$itemId")
    }

    private suspend fun buildAppearancePage(): JsonObject {
        val s = adapter.appearanceState()
        val appScaleOptions = (15..26).map { n ->
            val v = n / 20f
            SettingOptionData(v.toString(), percent(v))
        }
        val chatScaleOptions = listOf(0.85f, 1.00f, 1.15f, 1.30f, 1.50f).map { v ->
            SettingOptionData(v.toString(), percent(v))
        }
        val headerOptions = listOf(
            "newchat" to "New chat",
            "run" to "Run",
            "ide" to "IDE",
            "terminal" to "Terminal",
            "browser" to "Browser",
            "notes" to "Notes",
            "files" to "Files"
        ).map { (id, label) -> SettingOptionData(id, label) }
        val sections = listOf(
            WebSyncPageSchema.section(
                id = "appearance_text",
                title = "Text size",
                items = listOf(
                    WebSyncPageSchema.selectItem(
                        "appearance.app_font_scale", "App text size", s.appFontScale.toString(), appScaleOptions,
                        description = "The app's screens, menus and dialogs, not chat messages. Takes effect after the app restarts"
                    ),
                    WebSyncPageSchema.selectItem(
                        "appearance.chat_font_scale", "Chat text size", s.chatFontScale.toString(), chatScaleOptions,
                        description = "Messages, markdown and code blocks in chats"
                    )
                )
            ),
            WebSyncPageSchema.section(
                id = "appearance_chat",
                title = "Chat",
                items = listOf(
                    WebSyncPageSchema.toggleItem(
                        "appearance.group_agent_steps", "Group agent steps", s.groupAgentSteps,
                        "Fold runs of thinking and tool calls into one progress pill"
                    ),
                    WebSyncPageSchema.selectItem(
                        "appearance.group_steps_min", "Fold after N steps", s.groupStepsMin.toString(),
                        (0..10).map { n -> SettingOptionData(n.toString(), if (n == 0) "0+ (always)" else "$n+") }
                    ),
                    WebSyncPageSchema.toggleItem(
                        "appearance.show_message_stats", "Show message stats", s.showMessageStats,
                        "Token counts, cache percentage and time under a reply"
                    ),
                    WebSyncPageSchema.toggleItem(
                        "appearance.show_reply_cost", "Show reply cost", s.showReplyCost,
                        "What each reply cost, when message stats are on"
                    ),
                    WebSyncPageSchema.checklistItem(
                        "appearance.chat_header_items", "Top bar shortcuts", s.headerItems, headerOptions,
                        "Icons in the chat's top bar"
                    )
                )
            ),
            WebSyncPageSchema.section(
                id = "appearance_jump",
                title = "Jump-to-bottom button",
                items = listOf(
                    WebSyncPageSchema.selectItem(
                        "appearance.jump_position", "Position", s.jumpPosition,
                        listOf(
                            SettingOptionData("LEFT", "Left"),
                            SettingOptionData("CENTER", "Center"),
                            SettingOptionData("RIGHT", "Right")
                        ),
                        description = "Where the down arrow sits when you scroll up"
                    ),
                    WebSyncPageSchema.infoItem("appearance.jump_offset", "Side offset", "${s.jumpSideOffset} dp"),
                    WebSyncPageSchema.buttonItem(
                        "appearance.jump_reset", "Reset to default", "Position, opacity and offsets back to their defaults",
                        style = "secondary"
                    )
                )
            )
        )
        return WebSyncPageSchema.page("APPEARANCE", "Appearance", sections)
    }

    private suspend fun handleAppearanceChange(itemId: String, value: JsonElement?): WebSyncActionResult {
        if (!itemId.startsWith("appearance.")) return errResult("Unsupported change on APPEARANCE/$itemId")
        if (value == null) return errResult("Missing value")
        val key = itemId.removePrefix("appearance.")
        return adapter.setAppearance(key, value)
            .fold({ okResult("Saved") }, { errResult(it.message ?: "Could not save the setting") })
    }

    private suspend fun handleAppearanceAction(itemId: String): WebSyncActionResult = when (itemId) {
        "appearance.jump_reset" -> adapter.setAppearance("jump_reset", JsonPrimitive(true))
            .fold({ okResult("Jump button reset") }, { errResult(it.message ?: "Could not reset the jump button") })
        else -> errResult("Unknown action: $itemId")
    }

    private fun buildFilePickerPage(): JsonObject {
        val s = adapter.filePickerState()
        val sections = listOf(
            WebSyncPageSchema.section(
                id = "file_picker",
                title = "Files in other apps",
                description = "What AntiGem shows in other apps' file pickers",
                items = listOf(
                    WebSyncPageSchema.toggleItem(
                        "file_picker.enabled", "Show AntiGem in the system file picker", s.enabled,
                        "AntiGem's folders appear when another app asks for a file"
                    ),
                    WebSyncPageSchema.toggleItem(
                        "file_picker.chroot", "Show the Ubuntu chroot home", s.chrootShown,
                        disabled = !s.hasChroot
                    ),
                    WebSyncPageSchema.toggleItem(
                        "file_picker.hidden", "Show hidden files and folders", s.hiddenShown
                    ),
                    WebSyncPageSchema.infoItem("file_picker.home", "Home folder", s.homePath)
                )
            )
        )
        return WebSyncPageSchema.page("FILE_PICKER", "Files in other apps", sections)
    }

    private fun handleFilePickerChange(itemId: String, value: JsonElement?): WebSyncActionResult {
        val on = value?.jsonPrimitive?.booleanOrNull ?: return errResult("Missing value")
        val key = itemId.removePrefix("file_picker.")
        if (key !in setOf("enabled", "chroot", "hidden")) return errResult("Unsupported change on FILE_PICKER/$itemId")
        adapter.setFilePickerOption(key, on)
        return okResult(if (on) "Turned on" else "Turned off")
    }

    class DefaultAdapter(
        private val application: Application,
        private val viewModelProvider: (() -> ChatViewModel)? = null
    ) : Adapter {

        private fun vm(): ChatViewModel? = runCatching { viewModelProvider?.invoke() }.getOrNull()
        private val authPrefs by lazy { AuthPreferences(application) }

        override fun mcpServers(): List<McpServerState> = vm()?.mcpServers?.value.orEmpty()
        override fun mcpError(): String? = vm()?.mcpErrorMessage?.value

        override suspend fun refreshMcpServers(): Result<Unit> {
            val viewModel = vm() ?: return Result.failure(IllegalStateException("ChatViewModel unavailable"))
            viewModel.clearMcpStatus()
            viewModel.refreshMcpServers()
            delay(50)
            withTimeoutOrNull(15_000L) { viewModel.isMcpRefreshing.first { !it } }
            val err = viewModel.mcpErrorMessage.value
            return if (err.isNullOrBlank()) Result.success(Unit) else Result.failure(IllegalStateException(err))
        }

        override suspend fun toggleMcpServer(serverName: String, enabled: Boolean): Result<Unit> {
            val viewModel = vm() ?: return Result.failure(IllegalStateException("ChatViewModel unavailable"))
            viewModel.clearMcpStatus()
            viewModel.toggleMcpServer(serverName, enabled)
            delay(150)
            val err = viewModel.mcpErrorMessage.value
            return if (err.isNullOrBlank()) Result.success(Unit) else Result.failure(IllegalStateException(err))
        }

        override suspend fun saveMcpServer(spec: McpServerSpec): Result<Unit> {
            val viewModel = vm() ?: return Result.failure(IllegalStateException("ChatViewModel unavailable"))
            viewModel.clearMcpStatus()
            viewModel.saveMcpServer(spec)
            delay(50)
            withTimeoutOrNull(15_000L) { viewModel.isMcpLoading.first { !it } }
            val err = viewModel.mcpErrorMessage.value
            return if (err.isNullOrBlank()) Result.success(Unit) else Result.failure(IllegalStateException(err))
        }

        override suspend fun deleteMcpServer(serverName: String): Result<Unit> {
            val viewModel = vm() ?: return Result.failure(IllegalStateException("ChatViewModel unavailable"))
            viewModel.clearMcpStatus()
            viewModel.deleteMcpServer(serverName)
            delay(50)
            withTimeoutOrNull(15_000L) { viewModel.isMcpLoading.first { !it } }
            val err = viewModel.mcpErrorMessage.value
            return if (err.isNullOrBlank()) Result.success(Unit) else Result.failure(IllegalStateException(err))
        }

        override fun localBridgePort(): Int = AndroidLocalBridgeServer.DEFAULT_PORT
        override fun localDeviceId(): String = LocalServerAuth.key(application)
        override fun extensionMcpServerName(extensionId: String): String =
            BrowserExtensionManager.instance.mcpServerName(extensionId)
        override fun extensionMcpUrl(extensionId: String): String =
            BrowserExtensionManager.instance.mcpUrl(extensionId)

        override fun skillsFilterScope(): String = vm()?.skillsFilterScope?.value ?: "GLOBAL"
        override fun setSkillsFilterScope(scope: String) {
            vm()?.setSkillsFilterScope(scope)
        }
        override fun allSkills(): List<SkillDefinitionDto> = vm()?.allSkills?.value.orEmpty()

        override suspend fun refreshSkills(): Result<Unit> {
            val viewModel = vm() ?: return Result.failure(IllegalStateException("ChatViewModel unavailable"))
            viewModel.clearPluginActionStatus()
            viewModel.loadAllSkills()
            delay(50)
            withTimeoutOrNull(15_000L) { viewModel.isSkillsLoading.first { !it } }
            val err = viewModel.pluginActionErrorMessage.value
            return if (err.isNullOrBlank()) Result.success(Unit) else Result.failure(IllegalStateException(err))
        }

        override fun installedPlugins(): List<InstalledPluginDto> = vm()?.installedPlugins?.value.orEmpty()
        override fun googlePluginsCatalog(): List<BuildWithGooglePluginItemDto> = vm()?.googlePluginsCatalog?.value.orEmpty()

        override suspend fun refreshPlugins(): Result<Unit> {
            val viewModel = vm() ?: return Result.failure(IllegalStateException("ChatViewModel unavailable"))
            viewModel.clearPluginActionStatus()
            viewModel.loadAllInstalledPlugins()
            viewModel.loadGooglePluginsCatalog()
            delay(50)
            withTimeoutOrNull(15_000L) {
                viewModel.isInstalledPluginsLoading.first { !it }
                viewModel.isGooglePluginsLoading.first { !it }
            }
            val err = viewModel.pluginActionErrorMessage.value
            return if (err.isNullOrBlank()) Result.success(Unit) else Result.failure(IllegalStateException(err))
        }

        override suspend fun installGooglePlugin(pluginId: String, pluginName: String): Result<Unit> {
            val viewModel = vm() ?: return Result.failure(IllegalStateException("ChatViewModel unavailable"))
            viewModel.clearPluginActionStatus()
            viewModel.installGooglePlugin(pluginId, pluginName)
            delay(50)
            withTimeoutOrNull(30_000L) { viewModel.installingGooglePluginId.first { it == null } }
            val err = viewModel.pluginActionErrorMessage.value
            return if (err.isNullOrBlank()) Result.success(Unit) else Result.failure(IllegalStateException(err))
        }

        override suspend fun deleteInstalledPlugin(pluginId: String, pluginName: String): Result<Unit> {
            val viewModel = vm() ?: return Result.failure(IllegalStateException("ChatViewModel unavailable"))
            viewModel.clearPluginActionStatus()
            viewModel.deleteInstalledPlugin(pluginId, pluginName)
            delay(50)
            withTimeoutOrNull(15_000L) { viewModel.deletingPluginId.first { it == null } }
            val err = viewModel.pluginActionErrorMessage.value
            return if (err.isNullOrBlank()) Result.success(Unit) else Result.failure(IllegalStateException(err))
        }

        override suspend fun listAgyGitHubSkills(): Result<List<AgentSkillDto>> =
            AgentSkillsClient.list(AgentKind.AGY).map { it.skills }

        override suspend fun installAgyGitHubSkill(source: String, subpath: String?): Result<List<String>> =
            AgentSkillsClient.install(AgentKind.AGY, source, listOfNotNull(subpath), replace = false).map { it.installed }

        override suspend fun updateAgyGitHubSkill(id: String): Result<Unit> =
            AgentSkillsClient.update(AgentKind.AGY, id)

        override suspend fun removeAgyGitHubSkill(id: String): Result<Unit> =
            AgentSkillsClient.remove(AgentKind.AGY, id)

        override suspend fun setAgyGitHubSkillEnabled(id: String, enabled: Boolean): Result<Unit> =
            AgentSkillsClient.setEnabled(AgentKind.AGY, id, enabled)

        override fun extensions(): List<BrowserExtension> {
            BrowserExtensionManager.instance.init(application)
            return BrowserExtensionManager.instance.extensions.toList()
        }
        override fun isExtensionHostRunning(): Boolean = BrowserExtensionManager.instance.isHostRunning()
        override fun extensionHostError(): String? = BrowserExtensionManager.instance.lastError

        override suspend fun refreshExtensions(): Result<Unit> = runCatching {
            BrowserExtensionManager.instance.init(application)
            BrowserExtensionManager.instance.loadExtensions()
            Unit
        }

        override suspend fun setExtensionEnabled(id: String, enabled: Boolean): Result<Unit> = runCatching {
            BrowserExtensionManager.instance.setEnabled(id, enabled)
            Unit
        }

        override suspend fun reloadExtension(id: String): Result<Unit> = runCatching {
            BrowserExtensionManager.instance.reload(id)
            Unit
        }

        override suspend fun uninstallExtension(id: String, deleteData: Boolean): Result<Unit> = runCatching {
            BrowserExtensionManager.instance.uninstall(id, deleteData)
            Unit
        }

        override fun pluginRepos(): List<PluginRepo> {
            PluginRepositories.init(application)
            return PluginRepositories.repos.toList()
        }

        override fun pluginRepoListings(): Map<String, RepoListing> {
            PluginRepositories.init(application)
            return PluginRepositories.listings.toMap()
        }

        override fun pluginRepoErrors(): Map<String, String> {
            PluginRepositories.init(application)
            return PluginRepositories.errors.toMap()
        }

        override fun findPluginUpdate(ext: BrowserExtension): RepoPlugin? = PluginRepositories.updateFor(ext)

        override fun isRepoPluginInstalled(repo: PluginRepo, plugin: RepoPlugin): Boolean =
            PluginRepositories.installedFor(repo, plugin) != null

        override suspend fun refreshPluginRepos(): Result<Unit> = runCatching {
            PluginRepositories.init(application)
            PluginRepositories.refreshAll()
            Unit
        }

        override fun addPluginRepo(input: String): Result<PluginRepo> = runCatching {
            PluginRepositories.init(application)
            val parsed = PluginRepositories.parse(input)
            PluginRepositories.add(parsed)
            parsed
        }

        override fun removePluginRepo(label: String): Boolean {
            PluginRepositories.init(application)
            val target = PluginRepositories.repos.firstOrNull { it.label == label } ?: return false
            PluginRepositories.remove(target)
            return true
        }

        override suspend fun installRepoPlugin(repoLabel: String, pluginPath: String): Result<BrowserExtension> = runCatching {
            PluginRepositories.init(application)
            val repo = PluginRepositories.repos.firstOrNull { it.label == repoLabel }
                ?: error("Repository not found: $repoLabel")
            val plugin = PluginRepositories.listings[repo.label]?.plugins?.firstOrNull { it.path == pluginPath }
                ?: error("Plugin not found in listing: $pluginPath")
            val existing = PluginRepositories.installedFor(repo, plugin)
            val folder = existing?.folderName ?: plugin.path.substringAfterLast('/').ifBlank { plugin.id }
            PluginRepositories.install(repo, plugin, folder, existing?.id)
        }

        override fun activeServerModeLabel(): String {
            PcConnect.init(application)
            val pc = PcConnect.active()
            return when {
                pc != null -> "Connect to PC (${pc.name})"
                AuthPreferences.currentRemoteMode -> "Remote Server"
                ChrootManager.isActive(application) -> "Ubuntu Chroot"
                else -> "Phone (Termux)"
            }
        }

        override fun localServerStatus(): LocalServerStatus = LocalServerManager.status.value
        override fun isRemoteMode(): Boolean = AuthPreferences.currentRemoteMode
        override fun setRemoteMode(enabled: Boolean) {
            authPrefs.saveRemoteModeSync(enabled)
        }
        override fun currentBridgeHttpUrl(): String = AuthPreferences.currentBridgeHttpUrl
        override fun currentHubUrl(): String = AuthPreferences.currentHubUrl
        override suspend fun saveBridgeHttpUrl(url: String) {
            authPrefs.saveAgyBridgeHttpUrl(url)
        }
        override suspend fun saveHubUrl(url: String) {
            authPrefs.saveAgyHubUrl(url)
        }
        override fun securityTokenLength(): Int = AuthPreferences.currentSecurityToken.length
        override fun pcPhoneName(): String = PcConnect.phoneName()
        override fun restartLocalServer() {
            LocalServerManager.restartServer(application)
        }

        override suspend fun githubStatusNow(): GitHubManager.State = GitHubManager.statusNow(application)
        override fun githubState(): GitHubManager.State = GitHubManager.state.value
        override fun isGithubRemote(): Boolean = GitHubManager.remote
        override fun githubInstallGh() {
            GitHubManager.init(application)
            GitHubManager.installGh()
        }
        override suspend fun githubStartBrowserLogin(): GitHubManager.State {
            GitHubManager.init(application)
            GitHubManager.startBrowserLogin()
            withTimeoutOrNull(3_000L) {
                GitHubManager.state.first {
                    it.login is GitHubManager.Login.WaitingForBrowser || it.login is GitHubManager.Login.Failed
                }
            }
            return GitHubManager.state.value
        }
        override fun githubCancelLogin() {
            GitHubManager.cancelLogin()
        }
        override suspend fun githubLoginWithToken(token: String): GitHubManager.State {
            GitHubManager.init(application)
            GitHubManager.loginWithToken(token)
            withTimeoutOrNull(30_000L) {
                GitHubManager.state.first { it.login !is GitHubManager.Login.Finishing }
            }
            return GitHubManager.statusNow(application)
        }
        override suspend fun githubLogout(): GitHubManager.State {
            GitHubManager.init(application)
            GitHubManager.logout()
            delay(50)
            withTimeoutOrNull(15_000L) { GitHubManager.state.first { it.busy == null } }
            return GitHubManager.statusNow(application)
        }
        override suspend fun githubSetupGit(): GitHubManager.State {
            GitHubManager.init(application)
            GitHubManager.setupGit()
            delay(50)
            withTimeoutOrNull(15_000L) { GitHubManager.state.first { it.busy == null } }
            return GitHubManager.statusNow(application)
        }
        override suspend fun githubSetGitIdentity(name: String, email: String): GitHubManager.State {
            GitHubManager.init(application)
            GitHubManager.setGitIdentity(name, email)
            delay(50)
            withTimeoutOrNull(15_000L) { GitHubManager.state.first { it.busy == null } }
            return GitHubManager.statusNow(application)
        }
        override suspend fun githubReposNow(reload: Boolean): Result<List<GitHubManager.Repo>> {
            GitHubManager.init(application)
            return GitHubManager.reposNow(reload)
        }
        override suspend fun githubCloneNow(cloneUrl: String, folder: String?): Result<String> {
            GitHubManager.init(application)
            return GitHubManager.cloneNow(application, cloneUrl, folder)
        }

        override fun isNetcapFeatureOn(): Boolean = NetcapFeature.isOn(application)
        override fun setNetcapFeatureOn(on: Boolean) {
            NetcapFeature.setOn(application, on)
        }
        override fun netcapState(): NetcapManager.State {
            NetcapManager.init(application)
            return NetcapManager.state.value
        }
        override suspend fun ensureNetcapStarted(): Boolean = NetcapManager.ensureStarted(application)
        override fun netcapRootOffered(): Boolean = NetcapRootCapture.rootOffered(application)
        override fun netcapMode(): NetcapRootCapture.Mode = NetcapRootCapture.mode(application)
        override fun setNetcapMode(mode: NetcapRootCapture.Mode) {
            NetcapRootCapture.setMode(application, mode)
        }
        override fun netcapAgentsMayStart(): Boolean = NetcapManager.Prefs.agentsMayStart(application)
        override fun setNetcapAgentsMayStart(on: Boolean) {
            NetcapManager.Prefs.setAgentsMayStart(application, on)
        }
        override fun netcapShowSecrets(): Boolean = NetcapManager.Prefs.showSecrets(application)
        override fun setNetcapShowSecrets(on: Boolean) {
            NetcapManager.Prefs.setShowSecrets(application, on)
        }
        override fun netcapDevServers(): List<String> = NetcapManager.Prefs.devServers(application)
        override fun setNetcapDevServers(text: String) {
            NetcapManager.Prefs.setDevServers(application, text)
        }
        override fun netcapLastApps(): List<String> = NetcapManager.Prefs.lastApps(application)
        override fun netcapProxyPort(): Int = NetcapManager.proxyPort
        override fun netcapCertStatus(): String = NetcapCert.statusText(application)
        override fun netcapCanOverlay(): Boolean = NetFloating.canOverlay(application)
        override fun netcapHomeIconEnabled(): Boolean = InterceptorLauncher.isEnabled(application)
        override fun setNetcapHomeIconEnabled(on: Boolean) {
            InterceptorLauncher.setEnabled(application, on)
        }
        override fun needsVpnConsent(): Boolean = VpnService.prepare(application) != null
        override suspend fun startNetcapCapture(apps: List<String>): Result<Unit> =
            NetcapVpnService.startCapture(application, apps)
        override fun stopNetcapCapture() {
            NetcapVpnService.stop()
        }

        override fun isAccessibilityServiceRunning(): Boolean = AndroidAutomation.isServiceRunning()
        override fun isAccessibilityEnabledInSettings(): Boolean = AndroidAutomation.isServiceEnabledInSettings(application)
        override fun canTakeAccessibilityScreenshots(): Boolean = AndroidAutomation.canTakeScreenshots()
        override fun deviceAccessDescription(): String {
            DeviceAccess.init(application)
            return DeviceAccess.describe()
        }
        override fun automationTools(): List<String> {
            val arr = AndroidAutomation.tools(application)
            return (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
            }
        }
        override suspend fun enableAccessibilityViaShell(): Result<Unit> = AndroidAutomation.enableViaShell(application)
        override fun isVScreenSupported(): Boolean = VScreen.isSupported()
        override fun isVScreenEnabled(): Boolean = VScreen.isEnabled(application)
        override fun setVScreenEnabled(on: Boolean) {
            VScreen.setEnabled(application, on)
        }
        override fun vscreenSize(): VScreen.Size = VScreen.size(application)
        override fun setVScreenSize(size: VScreen.Size) {
            VScreen.setSize(application, size)
        }
        override fun vscreenState(): VScreen.State = VScreen.state.value

        override fun deviceAccessMode(): DeviceAccess.Mode {
            DeviceAccess.init(application)
            return DeviceAccess.mode.value
        }
        override fun setDeviceAccessMode(mode: DeviceAccess.Mode) {
            DeviceAccess.init(application)
            DeviceAccess.setMode(mode)
        }
        override fun adbState(): AdbConnectManager.State {
            AdbConnectManager.init(application)
            return AdbConnectManager.state.value
        }
        override fun adbSetHost(host: String) {
            AdbConnectManager.init(application)
            AdbConnectManager.setHost(host)
        }
        override fun adbSetAutoReconnect(enabled: Boolean) {
            AdbConnectManager.init(application)
            AdbConnectManager.setAutoReconnect(enabled)
        }
        override fun adbConnect(port: Int?) {
            AdbConnectManager.init(application)
            AdbConnectManager.connect(port)
        }
        override fun adbPairManually(port: Int, code: String) {
            AdbConnectManager.init(application)
            AdbConnectManager.pairManually(port, code)
        }
        override fun adbDisconnect(serial: String) {
            AdbConnectManager.init(application)
            AdbConnectManager.disconnect(serial)
        }
        override fun adbDisconnectAll() {
            AdbConnectManager.init(application)
            AdbConnectManager.disconnectAll()
        }
        override fun adbInstall() {
            AdbConnectManager.init(application)
            AdbConnectManager.installAdb()
        }
        override suspend fun adbRefresh() {
            AdbConnectManager.init(application)
            AdbConnectManager.refresh(quiet = false).join()
        }
        override fun shizukuStatus(): ShizukuShell.Status {
            ShizukuShell.init(application)
            return ShizukuShell.status.value
        }
        override fun rootState(): RootShell.State {
            RootShell.init(application)
            return RootShell.state.value
        }
        override suspend fun refreshShellStatus() {
            ShizukuShell.init(application)
            RootShell.init(application)
            ShizukuShell.refresh()
            RootShell.check()
        }

        override fun reaState(): ReaManager.State {
            ReaManager.init(application)
            return ReaManager.state.value
        }
        override fun reaLauncher(): String = ReaManager.LAUNCHER
        override fun reaServerEnv(groupIds: List<String>, mode: ReaManager.Mode): Map<String, String> =
            ReaManager.serverEnv(groupIds, fullOutputSchemas = false, mode = mode)
        override suspend fun reaRefresh(force: Boolean) {
            ReaManager.init(application)
            ReaManager.refresh(force).join()
        }
        override fun reaDownloadSetupFiles() {
            ReaManager.init(application)
            ReaManager.downloadSetupFiles()
        }
        override fun reaInstallComponent(step: String) {
            ReaManager.init(application)
            val comp = ReaManager.Component.entries.firstOrNull { it.step == step } ?: return
            ReaManager.install(comp)
        }
        override fun reaInstallRequired() {
            ReaManager.init(application)
            val plan = ReaManager.plan(ReaManager.Component.entries.filter { it.required })
            ReaManager.installAll(plan)
        }
        override fun reaRunDoctor() {
            ReaManager.init(application)
            ReaManager.runDoctor()
        }
        override fun reaUninstall() {
            ReaManager.init(application)
            ReaManager.uninstallRea()
        }
        override fun reaSetWebEnabled(on: Boolean) {
            ReaManager.init(application)
            ReaManager.setWebEnabled(on)
        }
        override fun reaRefreshTools() {
            ReaManager.init(application)
            ReaManager.refreshTools()
        }
        override fun reaResetAllGroups() {
            ReaManager.init(application)
            ReaManager.resetAllGroups()
        }
        override fun reaCreateGroup(name: String, description: String): String {
            ReaManager.init(application)
            return ReaManager.createGroup(name, description)
        }
        override fun reaUpdateGroup(id: String, name: String, description: String) {
            ReaManager.init(application)
            ReaManager.updateGroup(id, name, description)
        }
        override fun reaSetGroupTools(id: String, tools: List<String>) {
            ReaManager.init(application)
            ReaManager.setGroupTools(id, tools)
        }
        override fun reaDeleteGroup(id: String) {
            ReaManager.init(application)
            ReaManager.deleteGroup(id)
        }
        override fun reaResetGroup(id: String) {
            ReaManager.init(application)
            ReaManager.resetGroup(id)
        }

        override fun targetAbi(): String = BuildConfig.TARGET_ABI
        override fun androidDevState(): AndroidDevManager.State {
            AndroidDevManager.init(application)
            return AndroidDevManager.state.value
        }
        override suspend fun androidDevRefresh(force: Boolean) {
            AndroidDevManager.init(application)
            AndroidDevManager.refresh(force).join()
        }
        override fun androidDevInstallFramework(key: String) {
            AndroidDevManager.init(application)
            val fw = AndroidDevManager.Framework.entries.firstOrNull { it.key == key } ?: return
            val target = AndroidToolInspector.target() ?: return
            AndroidDevManager.installReviewed(target, AndroidDevManager.plan(AndroidDevManager.componentsFor(fw)))
        }
        override fun androidDevInstallComponent(step: String) {
            AndroidDevManager.init(application)
            val comp = AndroidDevManager.Component.entries.firstOrNull { it.step == step } ?: return
            val target = AndroidToolInspector.target() ?: return
            AndroidDevManager.installReviewed(target, listOf(comp))
        }
        override fun androidDevTestBuild(key: String) {
            AndroidDevManager.init(application)
            val fw = AndroidDevManager.Framework.entries.firstOrNull { it.key == key } ?: return
            val target = AndroidToolInspector.target() ?: return
            AndroidDevManager.testBuild(fw, target)
        }
        override fun androidDevRunDoctor() {
            AndroidDevManager.init(application)
            AndroidDevManager.runDoctor()
        }

        override suspend fun isGemmyEnabled(): Boolean = authPrefs.isGemmyEnabled.first()
        override suspend fun setGemmyEnabled(enabled: Boolean) {
            authPrefs.setGemmyEnabled(enabled)
            authPrefs.setHasSeenGemmyIntro(true)
        }
        override suspend fun getPetSettings(): PetSettings = withContext(Dispatchers.IO) {
            PetSettings.fromJson(authPrefs.petSettingsJson.first())
        }
        override suspend fun updatePetSettings(transform: (PetSettings) -> PetSettings) {
            withContext(Dispatchers.IO) {
                authPrefs.updatePetSettingsJson { old -> transform(PetSettings.fromJson(old)).toJson() }
            }
        }
        override fun installedPetPacks(): List<PackInfo> {
            PetPacks.init(application)
            return PetPacks.packs.value
        }
        override fun petPackInfo(id: String): PackInfo? {
            PetPacks.init(application)
            return PetPacks.info(id)
        }
        override suspend fun deletePetPack(id: String): Boolean {
            PetPacks.init(application)
            return PetPacks.delete(id)
        }
        override fun petStoreSources(): List<PetStore.Source> {
            PetStore.init(application)
            return PetStore.sources.value
        }
        override fun petStoreCatalogs(): Map<String, PetStore.Catalog> {
            PetStore.init(application)
            return PetStore.catalogs.value
        }
        override fun petStoreStateOf(entry: PetStore.Entry): PetStore.State {
            PetPacks.init(application)
            return PetStore.stateOf(entry, PetPacks.packs.value)
        }
        override suspend fun petStoreRefresh() {
            PetStore.init(application)
            PetStore.refresh()
        }
        override suspend fun petStoreAddSource(text: String): Result<PetStore.Source> {
            PetStore.init(application)
            return PetStore.addSource(text)
        }
        override fun petStoreRemoveSource(key: String) {
            PetStore.init(application)
            PetStore.removeSource(key)
        }
        override suspend fun petStoreInstall(key: String): Result<String> {
            PetStore.init(application)
            val entry = PetStore.all(PetStore.catalogs.value, PetStore.sources.value).firstOrNull { it.key == key }
                ?: return Result.failure(IllegalArgumentException("Store entry not found: $key"))
            return PetStore.install(entry).map { it.info.name }
        }

        // ---- Themes, Appearance & File Picker ----

        override fun themeState(): ThemeState {
            ThemeManager.init(application)
            val all = ThemeManager.all()
            return ThemeState(
                mode = authPrefs.getThemeModeSync(),
                lightThemes = all.filter { !it.dark }.map { it.id to it.name },
                darkThemes = all.filter { it.dark }.map { it.id to it.name },
                lightId = ThemeManager.lightId,
                darkId = ThemeManager.darkId
            )
        }

        override suspend fun setThemeMode(mode: String) {
            authPrefs.saveThemeMode(mode.uppercase())
        }

        override suspend fun selectTheme(themeId: String): Result<Unit> = runCatching {
            ThemeManager.init(application)
            val theme = ThemeManager.all().firstOrNull { it.id == themeId }
                ?: error("Unknown theme: $themeId")
            ThemeManager.select(theme)
        }

        override suspend fun appearanceState(): AppearanceState {
            JumpButtonSetting.init(application)
            val jump = JumpButtonSetting.config.value
            return AppearanceState(
                appFontScale = AppFontScale.read(application),
                chatFontScale = authPrefs.chatFontScale.first(),
                groupAgentSteps = authPrefs.getGroupAgentStepsSync(),
                groupStepsMin = authPrefs.getGroupStepsMinSync(),
                showMessageStats = authPrefs.getShowMessageStatsSync(),
                showReplyCost = ReplyCostSetting.show.value,
                jumpPosition = jump.position.name,
                jumpSideOffset = jump.sideOffsetDp,
                headerItems = authPrefs.getChatHeaderItemsSync()
            )
        }

        override suspend fun setAppearance(key: String, value: JsonElement?): Result<Unit> = runCatching {
            when (key) {
                "app_font_scale" -> {
                    val v = (value?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: error("Missing size"))
                        .coerceIn(AppFontScale.MIN, AppFontScale.MAX)
                    authPrefs.saveAppFontScaleSync(v)
                    authPrefs.saveAppFontScale(v)
                    AppFontScale.restart(application)
                }
                "chat_font_scale" ->
                    authPrefs.saveChatFontScale(value?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: error("Missing size"))
                "group_agent_steps" ->
                    authPrefs.saveGroupAgentSteps(value?.jsonPrimitive?.booleanOrNull ?: error("Missing value"))
                "group_steps_min" ->
                    authPrefs.saveGroupStepsMin((value?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: error("Missing number")).coerceIn(0, 10))
                "show_message_stats" ->
                    authPrefs.saveShowMessageStats(value?.jsonPrimitive?.booleanOrNull ?: error("Missing value"))
                "show_reply_cost" ->
                    ReplyCostSetting.set(value?.jsonPrimitive?.booleanOrNull ?: error("Missing value"))
                "jump_position" -> {
                    JumpButtonSetting.init(application)
                    val pos = JumpButtonPosition.entries.firstOrNull {
                        it.name == value?.jsonPrimitive?.contentOrNull?.uppercase()
                    } ?: error("Unknown position")
                    JumpButtonSetting.update(JumpButtonSetting.config.value.copy(position = pos))
                }
                "jump_reset" -> {
                    JumpButtonSetting.init(application)
                    JumpButtonSetting.reset()
                }
                "chat_header_items" -> {
                    val items = (value as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
                        ?: error("Missing list")
                    authPrefs.saveChatHeaderItems(items)
                }
                else -> error("Unsupported setting: $key")
            }
        }

        override fun filePickerState(): FilePickerState {
            ChrootManager.init(application)
            return FilePickerState(
                enabled = AntiGemDocumentsProvider.isEnabled(application),
                chrootShown = AntiGemDocumentsProvider.isChrootShown(application),
                hiddenShown = AntiGemDocumentsProvider.isHiddenShown(application),
                hasChroot = ChrootManager.installs.value.isNotEmpty(),
                homePath = ai.antigem.data.local.LocalEnvironmentManager.getHomeDir(application).absolutePath
            )
        }

        override fun setFilePickerOption(key: String, on: Boolean) {
            when (key) {
                "enabled" -> AntiGemDocumentsProvider.setEnabled(application, on)
                "chroot" -> AntiGemDocumentsProvider.setChrootShown(application, on)
                "hidden" -> AntiGemDocumentsProvider.setHiddenShown(application, on)
            }
        }
    }
}
