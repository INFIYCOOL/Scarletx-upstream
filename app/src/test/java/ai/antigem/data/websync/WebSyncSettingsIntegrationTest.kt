package ai.antigem.data.websync

import android.app.Application
import ai.antigem.data.adb.AdbConnectManager
import ai.antigem.data.adb.DeviceAccess
import ai.antigem.data.adb.RootShell
import ai.antigem.data.adb.ShizukuShell
import ai.antigem.data.agent.codex.CodexPreferences
import ai.antigem.data.agent.opencode.OpenCodePreferences
import ai.antigem.data.androiddev.AndroidDevManager
import ai.antigem.data.checkpoint.CheckpointDeleteResult
import ai.antigem.data.checkpoint.CheckpointPreview
import ai.antigem.data.checkpoint.CheckpointProjectInfo
import ai.antigem.data.checkpoint.CheckpointSettings
import ai.antigem.data.checkpoint.CheckpointSummary
import ai.antigem.data.context.GlobalContext
import ai.antigem.data.debug.Troubleshoot
import ai.antigem.data.github.GitHubManager
import ai.antigem.data.local.LocalServerStatus
import ai.antigem.data.memory.MemoryBridgeClient
import ai.antigem.data.netcap.NetcapManager
import ai.antigem.data.netcap.NetcapRootCapture
import ai.antigem.data.rea.ReaManager
import ai.antigem.data.remote.CustomSlashCommand
import ai.antigem.data.remote.CustomSlashCommands
import ai.antigem.data.remote.core.DiagnosticsSnapshot
import ai.antigem.data.remote.dto.BuildWithGooglePluginDto
import ai.antigem.data.remote.dto.BuildWithGooglePluginItemDto
import ai.antigem.data.remote.dto.InstalledPluginDto
import ai.antigem.data.remote.dto.SkillDefinitionDto
import ai.antigem.data.skills.AgentSkillDto
import ai.antigem.data.updater.AppUpdateInfo
import ai.antigem.data.updater.BackgroundUpdateCheck
import ai.antigem.data.vscreen.VScreen
import ai.antigem.data.websync.sync.Phase1InfoPageHandler
import ai.antigem.data.websync.sync.Phase2ContextPageHandler
import ai.antigem.data.websync.sync.Phase3AgentsJarvisPageHandler
import ai.antigem.data.websync.sync.Phase4ToolsDevicePageHandler
import ai.antigem.data.websync.sync.Phase5CommandsPageHandler
import ai.antigem.data.websync.sync.WebSyncActionResult
import ai.antigem.data.websync.sync.WebSyncPageSchema
import ai.antigem.data.websync.sync.WebSyncSettingsPageBuilder
import ai.antigem.domain.model.AgentKind
import ai.antigem.domain.model.McpServerSpec
import ai.antigem.domain.model.McpServerState
import ai.antigem.ui.browser.BrowserExtension
import ai.antigem.ui.browser.PluginRepo
import ai.antigem.ui.browser.RepoListing
import ai.antigem.ui.browser.RepoPlugin
import ai.antigem.ui.components.pet.PetKind
import ai.antigem.ui.components.pet.PetSettings
import ai.antigem.ui.components.pet.pack.PackInfo
import ai.antigem.ui.components.pet.pack.PetStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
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
 * Pure-JVM integration and acceptance tests for [WebSyncSettingsPageBuilder]
 * wiring Phases 1–4 handlers, alias resolution, parameterized subpages,
 * schema compliance (no `kind = "action"`), unknown routes, and Android-only fallbacks.
 *
 * Uses `kotlinx.coroutines.test` and `kotlinx.serialization.json` with no Robolectric
 * and no `org.json` runtime dependency.
 */
class WebSyncSettingsIntegrationTest {

    // ------------------------------------------------------------------ Fake Adapters

    private class FakePhase1Adapter : Phase1InfoPageHandler.Adapter {
        var buildInfo = Phase1InfoPageHandler.AppBuildInfo(
            versionName = "2.5.0",
            versionCode = 250,
            applicationId = "antigem.ai",
            buildType = "debug",
            targetAbi = "arm64",
            hasChroot = true,
            isBeta = false,
            supportedAbis = listOf("arm64-v8a"),
            manufacturer = "Google",
            model = "Pixel 9",
            androidRelease = "15"
        )
        var betaEnabled = false
        var bgInterval = BackgroundUpdateCheck.Interval(
            enabled = true,
            every = 12,
            unit = BackgroundUpdateCheck.IntervalUnit.HOURS
        )
        var netInspectorEnabled = false
        var floatingNetEnabled = false
        var floatingDiagEnabled = false

        override fun appBuildInfo() = buildInfo
        override fun bridgeVersion(): String? = "2.5.0"
        override fun compareBridgeToApp(bridgeVersion: String): Int = 0
        override fun bridgeExportStatus() = Phase1InfoPageHandler.BridgeExportStatus(
            exists = false,
            path = "/storage/emulated/0/Download/agy_ide_bridge"
        )
        override suspend fun saveBridgeToDownloads(): String? = "/storage/emulated/0/Download/agy_ide_bridge"
        override fun changelogVersions(): List<Phase1InfoPageHandler.ChangelogVersionData> = listOf(
            Phase1InfoPageHandler.ChangelogVersionData(
                versionCode = 250,
                versionName = "2.5.0",
                dateLabel = "2026-12-01",
                relativeLabel = "Today",
                isInstalled = true,
                isLatest = true,
                lines = listOf(Phase1InfoPageHandler.ChangelogLineData("New", "Wired Web Sync Settings")),
                countsSummary = "1 New"
            )
        )
        override fun isBetaUpdatesEnabled(): Boolean = betaEnabled
        override fun setBetaUpdatesEnabled(enabled: Boolean) { betaEnabled = enabled }
        override fun isBetaTurnedOffByStable(): Boolean = false
        override fun getBackgroundUpdateInterval() = bgInterval
        override fun setBackgroundUpdateInterval(interval: BackgroundUpdateCheck.Interval) { bgInterval = interval }
        override suspend fun checkForUpdates(forceCheck: Boolean): Result<AppUpdateInfo?> = Result.success(null)
        override suspend fun isNetworkInspectorEnabled(): Boolean = netInspectorEnabled
        override fun setNetworkInspectorEnabled(enabled: Boolean) { netInspectorEnabled = enabled }
        override suspend fun isFloatingNetworkInspectorEnabled(): Boolean = floatingNetEnabled
        override fun setFloatingNetworkInspectorEnabled(enabled: Boolean) { floatingNetEnabled = enabled }
        override suspend fun isFloatingDiagnosticsEnabled(): Boolean = floatingDiagEnabled
        override suspend fun setFloatingDiagnosticsEnabled(enabled: Boolean) { floatingDiagEnabled = enabled }
        override fun networkInspectorStats() = Phase1InfoPageHandler.NetworkInspectorStats(2, 0)
        override fun liveDiagnosticsSnapshot() = DiagnosticsSnapshot(
            activeJvmThreads = 12,
            threadGroupSummary = "OkHttp: 2",
            agyRunning = 0,
            agyQueued = 0,
            agyConns = 1,
            agyIdleConns = 1,
            ideRunning = 0,
            ideQueued = 0,
            ideConns = 1,
            ideIdleConns = 1,
            ioLagMs = 2,
            isLagging = false
        )
        override fun startLiveDiagnosticsIfNeeded() = Unit
        override fun memoryStats() = Phase1InfoPageHandler.MemoryStats(usedMb = 32, maxMb = 512)
        override suspend fun runTroubleshoot() = Troubleshoot.Result(
            startedMs = 1_700_000_000_000L,
            tookMs = 150L,
            findings = listOf(Troubleshoot.Finding(Troubleshoot.Level.OK, "All clear", "Healthy")),
            sections = emptyList(),
            logs = emptyList(),
            bridgeJson = null
        )
        override suspend fun clearSafeCache() = Phase1InfoPageHandler.CacheClearResult(0, 0L)
        override fun mask(text: String): String = text
        override fun reportMarkdown(result: Troubleshoot.Result): String = "# Report"
        override fun restartServer() = Unit
        override suspend fun stopAgyProcessesAndRestart(pids: List<Int>): Int = pids.size
    }

    private class FakePhase2Adapter : Phase2ContextPageHandler.Adapter {
        // Adapter exposes Java-style getX()/setX(); the backing properties keep their own JVM names so the two
        // don't collide (Platform declaration clash).
        @get:kotlin.jvm.JvmName("builtInEnabledState")
        @set:kotlin.jvm.JvmName("setBuiltInEnabledState")
        var builtInEnabled = true
        val gcEntries = mutableListOf<GlobalContext.Entry>()
        @set:kotlin.jvm.JvmName("setMemoryEnabledState")
        var memoryEnabled = true
        @get:kotlin.jvm.JvmName("memoryAgentsState")
        val memoryAgents = mutableSetOf(AgentKind.AGY, AgentKind.CLAUDE)
        @get:kotlin.jvm.JvmName("memoryListLimitState")
        @set:kotlin.jvm.JvmName("setMemoryListLimitState")
        var memoryListLimit = 10
        @get:kotlin.jvm.JvmName("saveHistoryState")
        @set:kotlin.jvm.JvmName("setSaveHistoryState")
        var saveHistory = true
        val memories = mutableListOf<MemoryBridgeClient.Memory>()
        val historyChats = mutableListOf<MemoryBridgeClient.HistoryChat>()
        val historyBodies = mutableMapOf<String, String>()
        @get:kotlin.jvm.JvmName("slashCommandsState")
        val slashCommands = mutableListOf<CustomSlashCommand>()
        @get:kotlin.jvm.JvmName("checkpointSettingsState")
        var checkpointSettings: CheckpointSettings? = CheckpointSettings(
            mode = CheckpointSettings.MODE_SELECTED,
            retentionDays = 30,
            maxPerChat = 100,
            maxProjectMb = 500,
            maxFileMb = 20
        )
        @get:kotlin.jvm.JvmName("checkpointProjectsState")
        val checkpointProjects = mutableListOf(
            CheckpointProjectInfo(
                path = "/storage/emulated/0/MyRepo",
                exists = true,
                isGit = true,
                mode = CheckpointSettings.MODE_SELECTED,
                decision = "on",
                tracked = true,
                count = 1,
                sizeBytes = 1024,
                hasData = true
            )
        )
        val checkpointHistoryByProject = mutableMapOf(
            "/storage/emulated/0/MyRepo" to mutableListOf(
                CheckpointSummary(id = "cp1", time = 1_700_000_000_000L, agent = "codex", title = "Initial checkpoint")
            )
        )
        val restoredCheckpoints = mutableListOf<Pair<String, String>>()

        override fun initGlobalContext() = Unit
        override fun getBuiltInEnabled(): Boolean = builtInEnabled
        override fun setBuiltInEnabled(enabled: Boolean) { builtInEnabled = enabled }
        override fun getRunPlace() = GlobalContext.RunPlace.ANTIGEM
        override fun getBuiltInText(): String = "## Context"
        override fun getGlobalContextEntries(): List<GlobalContext.Entry> = gcEntries.toList()
        override fun upsertGlobalContextEntry(entry: GlobalContext.Entry) {
            gcEntries.removeAll { it.id == entry.id }
            gcEntries += entry
        }
        override fun deleteGlobalContextEntry(id: String) { gcEntries.removeAll { it.id == id } }

        override fun initAgentMemory() = Unit
        override fun isMemoryEnabled(): Boolean = memoryEnabled
        override fun setMemoryEnabled(enabled: Boolean) { memoryEnabled = enabled }
        override fun getMemoryAgents(): Set<AgentKind> = memoryAgents.toSet()
        override fun setMemoryAgent(agent: AgentKind, enabled: Boolean) {
            if (enabled) memoryAgents += agent else memoryAgents -= agent
        }
        override fun getMemoryListLimit(): Int = memoryListLimit
        override fun setMemoryListLimit(limit: Int) { memoryListLimit = limit }
        override fun getSaveHistory(): Boolean = saveHistory
        override fun setSaveHistory(enabled: Boolean) { saveHistory = enabled }
        override fun notifyMemoryChanged() = Unit
        override suspend fun listMemories(): Result<Pair<String, List<MemoryBridgeClient.Memory>>> =
            Result.success("/tmp/memory" to memories.toList())
        override suspend fun saveMemory(
            id: String?,
            file: String,
            scope: String,
            project: String?,
            mode: String,
            description: String,
            text: String
        ): Result<MemoryBridgeClient.Memory> {
            val saved = MemoryBridgeClient.Memory(
                id = id ?: "mem_1",
                file = file,
                scope = scope,
                project = project.orEmpty(),
                mode = mode,
                description = description,
                text = text,
                updated = 1000L,
                agent = "user"
            )
            memories += saved
            return Result.success(saved)
        }
        override suspend fun deleteMemory(id: String): Result<Unit> {
            memories.removeAll { it.id == id }
            return Result.success(Unit)
        }
        override suspend fun listHistory(): Result<List<MemoryBridgeClient.HistoryChat>> =
            Result.success(historyChats.toList())
        override suspend fun getHistoryChat(chatId: String): Result<Pair<MemoryBridgeClient.HistoryChat, String>> {
            val chat = historyChats.firstOrNull { it.chatId == chatId }
                ?: return Result.failure(RuntimeException("Not found"))
            return Result.success(chat to historyBodies[chatId].orEmpty())
        }
        override suspend fun saveHistoryChat(chatId: String, text: String): Result<MemoryBridgeClient.HistoryChat> {
            val chat = historyChats.firstOrNull { it.chatId == chatId }
                ?: return Result.failure(RuntimeException("Not found"))
            historyBodies[chatId] = text
            return Result.success(chat.copy(edited = true))
        }
        override suspend fun deleteHistoryChat(chatId: String): Result<Unit> {
            historyChats.removeAll { it.chatId == chatId }
            return Result.success(Unit)
        }
        override suspend fun clearHistory(): Result<Int> {
            val count = historyChats.size
            historyChats.clear()
            return Result.success(count)
        }

        override fun initSlashCommands() = Unit
        override fun getSlashCommands(): List<CustomSlashCommand> = slashCommands.toList()
        override fun isDefaultSlashCommand(name: String): Boolean = CustomSlashCommands.isDefault(name)
        override fun restoreDefaultSlashCommands() = Unit
        override fun saveSlashCommand(command: CustomSlashCommand, previousName: String?) {
            slashCommands.removeAll { it.name == previousName || it.name == command.name }
            slashCommands += command
        }
        override fun deleteSlashCommand(name: String) { slashCommands.removeAll { it.name == name } }
        override fun getBrowserExtensions(): List<BrowserExtension> = emptyList()

        override fun getCheckpointSettings(): CheckpointSettings? = checkpointSettings
        override suspend fun refreshCheckpointSettings(): Result<CheckpointSettings> =
            Result.success(checkpointSettings ?: CheckpointSettings())
        override suspend fun updateCheckpointSettings(
            mode: String?,
            retentionDays: Int?,
            maxPerChat: Int?,
            maxProjectMb: Int?,
            maxFileMb: Int?
        ): Result<CheckpointSettings> {
            val cur = checkpointSettings ?: CheckpointSettings()
            val updated = cur.copy(
                mode = mode ?: cur.mode,
                retentionDays = retentionDays ?: cur.retentionDays,
                maxPerChat = maxPerChat ?: cur.maxPerChat,
                maxProjectMb = maxProjectMb ?: cur.maxProjectMb,
                maxFileMb = maxFileMb ?: cur.maxFileMb
            )
            checkpointSettings = updated
            return Result.success(updated)
        }
        override suspend fun getCheckpointProjects(): Result<List<CheckpointProjectInfo>> =
            Result.success(checkpointProjects.toList())
        override suspend fun setCheckpointDecision(path: String, decision: String): Result<Unit> =
            Result.success(Unit)
        override suspend fun getCheckpointHistory(path: String): Result<List<CheckpointSummary>> =
            Result.success(checkpointHistoryByProject[path].orEmpty().toList())
        override suspend fun restoreCheckpoint(path: String, id: String): Result<CheckpointPreview> {
            restoredCheckpoints += path to id
            return Result.success(CheckpointPreview(checkpoint = CheckpointSummary(id = id), modified = 1))
        }
        override suspend fun deleteCheckpoints(
            path: String,
            ids: List<String>?,
            olderThanDays: Int?,
            all: Boolean,
            forget: Boolean
        ): Result<CheckpointDeleteResult> = Result.success(CheckpointDeleteResult(deleted = 1))
    }

    private class FakePhase3Adapter : Phase3AgentsJarvisPageHandler.Adapter {
        @set:kotlin.jvm.JvmName("setEnabledAgentsState")
        var enabledAgents = setOf(AgentKind.AGY, AgentKind.OPENCODE)
        @set:kotlin.jvm.JvmName("setVibrateDoneState")
        var vibrateDone = true
        var agyActions = mutableListOf<String>()
        var ocMcp = mutableListOf(
            Phase3AgentsJarvisPageHandler.McpServerView("browser_mcp", true, true, "http://127.0.0.1:7890", "", "", "", "connected", null, true)
        )
        var codexMcp = mutableListOf(
            Phase3AgentsJarvisPageHandler.McpServerView("notes_mcp", true, true, "http://127.0.0.1:7890", "", "", "", "connected", null, true)
        )
        @get:kotlin.jvm.JvmName("jarvisStateValue")
        var jarvisState = Phase3AgentsJarvisPageHandler.JarvisStateSnapshot(
            attached = true,
            enabled = true,
            voiceAssistant = true,
            jarvisInAll = "none",
            agent = AgentKind.CLAUDE.name,
            modelId = "",
            availableModels = listOf("claude-sonnet-4" to "Claude Sonnet 4"),
            enabledAgents = setOf(AgentKind.AGY, AgentKind.CLAUDE),
            persona = "neutral",
            aboutUser = "",
            mcpAdded = false,
            mcpStatus = null,
            claudeRuleAllowed = false,
            hasMic = false,
            skillInstalled = false,
            hotword = "phrase",
            wakePhrase = "hey jarvis",
            wakeMatch = "phrase",
            handsFree = false,
            headsetButton = true,
            autoSend = true,
            sendMode = "smart",
            silenceMs = 1500,
            answerSend = "same",
            sendPhrasesOn = false,
            sendPhrases = "",
            cancelPhrasesOn = false,
            cancelPhrases = "",
            listenAfter = "auto",
            followUpSeconds = 8,
            maxListenSeconds = 90,
            sideTalk = "smart",
            busyBehavior = "smart",
            earcons = true,
            sttEngine = "auto",
            sttLanguage = "en",
            cmdStop = "",
            cmdBye = "",
            cmdRepeat = "",
            cmdSlower = "",
            cmdFaster = "",
            cmdQuietOn = "",
            cmdQuietOff = "",
            cmdNewSession = "",
            interruptPhrases = "",
            quietMode = false,
            ttsEngine = "device",
            ttsLanguage = "en-US",
            ttsVoice = "",
            hasTtsApiKey = false,
            ttsBaseUrl = "",
            ttsModel = "",
            ttsRate = 1.0f,
            ttsPitch = 1.0f,
            speakProgress = false,
            deviceVoices = emptyList(),
            eventRouting = "model",
            taskApprovals = "policy",
            stallMinutes = 10,
            announceDone = false,
            announceOffscreenOnly = true,
            announceSummary = false,
            announceUsageLow = false,
            managerSpeakDefault = false,
            waitGuard = "interrupt",
            eventBatchMs = 2000,
            autopilotMaxNudges = 4,
            permissionPolicy = "ask_each",
            allowSettingChanges = false,
            keepScreenOn = "always",
            allowAgentWhenLocked = false,
            orbSize = "small",
            orbStyle = "floating",
            floating = false,
            canDrawOverlays = false,
            haptics = true,
            showActivity = true,
            showTranscript = true,
            avatarEnabled = false,
            avatarScale = 1.0f,
            contextInPrompt = true,
            rotateIdleMinutes = 0,
            rotateMaxMessages = 0,
            carryOver = true,
            currentChatMessages = 0,
            memory = "",
            inChatEnabled = false,
            inChatTrigger = "/jarvis",
            inChatAgent = "chat",
            inChatSpeak = false,
            inChatBusy = "queue"
        )

        override suspend fun getAgentsState() = Phase3AgentsJarvisPageHandler.AgentsState(
            enabledAgents, null, vibrateDone, true, true, true, true, true
        )
        override suspend fun setEnabledAgents(agents: Set<AgentKind>) { enabledAgents = agents }
        override suspend fun setVibrateDone(on: Boolean) { vibrateDone = on }
        override suspend fun setVibrateNeedsYou(on: Boolean) = Unit
        override suspend fun setNotificationsOn(on: Boolean) = Unit
        override suspend fun setNotifyNeedsYou(on: Boolean) = Unit
        override suspend fun setNotifyFinished(on: Boolean) = Unit
        override suspend fun setInAppBanner(on: Boolean) = Unit

        override suspend fun getAntigravityOverview() = Phase3AgentsJarvisPageHandler.AntigravityOverview(
            "1.5.0", true, true, false, 1, 1, 1, 1, "Ask first"
        )
        override suspend fun getAgyCliState() = Phase3AgentsJarvisPageHandler.AgyCliState(
            cli = Phase3AgentsJarvisPageHandler.CliSnapshot("missing", null, null, null, null),
            signedIn = false,
            email = "",
            displayName = "",
            authChecking = false,
            accountsSupported = true,
            currentAccountSaved = false,
            savedAccounts = emptyList(),
            accountsError = null,
            hubWsMode = false,
            webAccessEnabled = false,
            isRemoteMode = false,
            isX86 = false
        )
        override suspend fun refreshAgyCli() { agyActions += "refresh" }
        override suspend fun installAgy() { agyActions += "install" }
        override suspend fun updateAgy() { agyActions += "update" }
        override suspend fun agySignIn(): String? = null
        override suspend fun agySignOut(): Result<Unit> = Result.success(Unit)
        override suspend fun agySaveCurrentAccount(): Result<Unit> = Result.success(Unit)
        override suspend fun agySwitchAccount(email: String): Result<Unit> = Result.success(Unit)
        override suspend fun agyDeleteAccount(email: String): Result<Unit> = Result.success(Unit)
        override suspend fun setHubWsMode(ws: Boolean) = Unit
        override suspend fun setAgyWebAccess(on: Boolean): Result<Boolean> = Result.success(on)

        override suspend fun getAgyCloudState() = Phase3AgentsJarvisPageHandler.AgyCloudState(
            true, emptyList(), emptyList(), emptyList(), null
        )
        override suspend fun setAgyCloudEnabled(on: Boolean) = Unit
        override suspend fun refreshAgyCloudProjects(): Result<Unit> = Result.success(Unit)
        override suspend fun createAgyCloudProject(name: String, repoIds: List<String>): Result<String> = Result.success("p1")
        override suspend fun renameAgyCloudProject(id: String, name: String): Result<Unit> = Result.success(Unit)
        override suspend fun deleteAgyCloudProject(id: String): Result<Unit> = Result.success(Unit)
        override suspend fun getAgyCloudConnectUrl(pluginId: String): Result<String> = Result.success("https://example.com")
        override suspend fun disconnectAgyCloudPlugin(pluginId: String): Result<Unit> = Result.success(Unit)

        override suspend fun getAgyVoiceState() = Phase3AgentsJarvisPageHandler.AgyVoiceState(
            "Fola", listOf("Fola" to "Clear"), 1.0, listOf(1.0), "en-US",
            listOf(Triple("en-US", "English", "English")), true, true, false, false
        )
        override suspend fun setAgyVoiceName(name: String) = Unit
        override suspend fun setAgyVoiceSpeed(speed: Double) = Unit
        override suspend fun setAgyVoiceLanguage(tag: String) = Unit
        override suspend fun setAgyVoiceSpeaker(on: Boolean) = Unit
        override suspend fun setAgyVoiceCaptions(on: Boolean) = Unit
        override suspend fun setAgyVoiceBubble(on: Boolean) = Unit

        override suspend fun getOpenCodeOverview() = Phase3AgentsJarvisPageHandler.OpenCodeOverview(
            "Ready", "0.5.0", true, OpenCodePreferences.MODE_ASK, 1, 0, ocMcp.size
        )
        override suspend fun getOpenCodeServerCli() = Phase3AgentsJarvisPageHandler.CliSnapshot("installed", "0.5.0", "/usr/bin/opencode")
        override suspend fun refreshOpenCodeStatus() = Unit
        override suspend fun startOpenCodeCliJob(action: String) = Unit
        override suspend fun restartOpenCodeServer(): Result<Unit> = Result.success(Unit)
        override suspend fun getOpenCodePermissionMode() = OpenCodePreferences.MODE_ASK
        override suspend fun setOpenCodePermissionMode(mode: String) = Unit
        override suspend fun getOpenCodeDefaultAgent() = "build"
        override suspend fun setOpenCodeDefaultAgent(agent: String) = Unit
        override suspend fun getOpenCodeAgents() = listOf("build" to "Build")
        override suspend fun getOpenCodeIntegrations() = Result.success(emptyList<Phase3AgentsJarvisPageHandler.OpenCodeIntegrationView>())
        override suspend fun getOpenCodeCustomEndpoints() = Result.success(emptyList<Phase3AgentsJarvisPageHandler.OpenCodeCustomEndpointView>())
        override suspend fun getOpenCodeModels() = emptyList<Phase3AgentsJarvisPageHandler.OpenCodeModelView>()
        override suspend fun getOpenCodeHiddenProviders() = emptySet<String>()
        override suspend fun setOpenCodeProviderEnabled(providerId: String, enabled: Boolean) = Unit
        override suspend fun setOpenCodeModelEnabled(modelId: String, enabled: Boolean) = Unit
        override suspend fun setOpenCodeProviderModelsEnabled(providerId: String, enabled: Boolean) = Unit
        override suspend fun connectOpenCodeKey(integrationId: String, key: String): Result<Unit> = Result.success(Unit)
        override suspend fun connectOpenCodeExternal(integrationId: String, methodId: String): Result<Unit> = Result.success(Unit)
        override suspend fun startOpenCodeOAuth(integrationId: String, methodId: String): Result<Pair<String, String?>> =
            Result.success("https://example.com" to null)
        override suspend fun removeOpenCodeCredential(credentialId: String): Result<Unit> = Result.success(Unit)
        override suspend fun activateOpenCodeCredential(credentialId: String): Result<Unit> = Result.success(Unit)
        override suspend fun saveOpenCodeCustomEndpoint(
            id: String, name: String, kind: String, baseUrl: String, apiKey: String?, modelsCsv: String
        ): Result<Unit> = Result.success(Unit)
        override suspend fun deleteOpenCodeCustomEndpoint(id: String): Result<Unit> = Result.success(Unit)
        override suspend fun getOpenCodeMcpServers() = Result.success(ocMcp.toList())
        override suspend fun setOpenCodeMcpEnabled(name: String, enabled: Boolean): Result<Unit> {
            ocMcp = ocMcp.map { if (it.name == name) it.copy(enabled = enabled) else it }.toMutableList()
            return Result.success(Unit)
        }
        override suspend fun addOpenCodeRemoteMcp(name: String, url: String, headers: Map<String, String>): Result<Unit> = Result.success(Unit)
        override suspend fun addOpenCodeLocalMcp(name: String, command: List<String>, env: Map<String, String>): Result<Unit> = Result.success(Unit)
        override suspend fun removeOpenCodeMcp(name: String): Result<Unit> = Result.success(Unit)

        override suspend fun getCodexOverview() = Phase3AgentsJarvisPageHandler.CodexOverview(
            "Ready", "Plus", 10, 0, CodexPreferences.MODE_AUTO, codexMcp.size
        )
        override suspend fun getCodexAccountView() = Phase3AgentsJarvisPageHandler.CodexAccountView(
            Phase3AgentsJarvisPageHandler.CliSnapshot("installed", "0.30.0"), "Ready", false, "dev@example.com", "plus", null, null
        )
        override suspend fun refreshCodexStatus() = Unit
        override suspend fun startCodexCliJob(action: String) = Unit
        override suspend fun restartCodexServer(): Result<Unit> = Result.success(Unit)
        override suspend fun startCodexLogin(deviceCode: Boolean): String? = null
        override suspend fun cancelCodexLogin() = Unit
        override suspend fun logoutCodex() = Unit
        override suspend fun getCodexUsage() = Phase3AgentsJarvisPageHandler.CodexUsageView("plus", true, null, null)
        override suspend fun refreshCodexRateLimits() = Unit
        override suspend fun getCodexProviders() = emptyList<Phase3AgentsJarvisPageHandler.CodexCustomProviderView>()
        override suspend fun saveCodexProvider(
            id: String, name: String, baseUrl: String, apiKey: String?, envKey: String, modelsCsv: String
        ): Result<Unit> = Result.success(Unit)
        override suspend fun testCodexProvider(id: String): Result<String> = Result.success("OK")
        override suspend fun deleteCodexProvider(id: String): Result<Unit> = Result.success(Unit)
        override suspend fun getCodexPermissionMode() = CodexPreferences.MODE_AUTO
        override suspend fun setCodexPermissionMode(mode: String) = Unit
        override suspend fun getCodexMcpServers() = Result.success(codexMcp.toList())
        override suspend fun setCodexMcpEnabled(name: String, enabled: Boolean): Result<Unit> {
            codexMcp = codexMcp.map { if (it.name == name) it.copy(enabled = enabled) else it }.toMutableList()
            return Result.success(Unit)
        }
        override suspend fun addCodexRemoteMcp(name: String, url: String, headers: Map<String, String>): Result<Unit> = Result.success(Unit)
        override suspend fun addCodexLocalMcp(name: String, command: List<String>, env: Map<String, String>): Result<Unit> = Result.success(Unit)
        override suspend fun removeCodexMcp(name: String): Result<Unit> = Result.success(Unit)
        override suspend fun listCodexPlugins() = Phase3AgentsJarvisPageHandler.CodexPluginsList(emptyList(), emptyList(), null)
        override suspend fun installCodexPlugin(name: String, marketplace: String, marketplacePath: String?): Result<String> = Result.success("ok")
        override suspend fun uninstallCodexPlugin(pluginId: String): Result<Unit> = Result.success(Unit)
        override suspend fun setCodexPluginEnabled(pluginId: String, enabled: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun addCodexMarketplace(source: String): Result<String> = Result.success("ok")

        override suspend fun getMcpPresetContext() = Phase3AgentsJarvisPageHandler.McpPresetContext("", 7890, false, emptyList())
        override suspend fun listSkills(agent: AgentKind) = Result.success(emptyList<Phase3AgentsJarvisPageHandler.SkillView>())
        override suspend fun installSkillsFromRepo(agent: AgentKind, repo: String): Result<String> = Result.success("ok")
        override suspend fun updateSkill(agent: AgentKind, id: String): Result<Unit> = Result.success(Unit)
        override suspend fun removeSkill(agent: AgentKind, id: String): Result<Unit> = Result.success(Unit)
        override suspend fun setSkillEnabled(agent: AgentKind, id: String, enabled: Boolean): Result<Unit> = Result.success(Unit)

        override suspend fun getJarvisState() = jarvisState
        override fun setJarvisEnabled(on: Boolean) { jarvisState = jarvisState.copy(enabled = on) }
        override fun setJarvisVoiceAssistant(on: Boolean) { jarvisState = jarvisState.copy(voiceAssistant = on) }
        override fun setJarvisInAll(mode: String) { jarvisState = jarvisState.copy(jarvisInAll = mode) }
        override fun setJarvisAgent(agent: String) { jarvisState = jarvisState.copy(agent = agent) }
        override fun setJarvisModelId(modelId: String) { jarvisState = jarvisState.copy(modelId = modelId) }
        override fun setJarvisPersona(persona: String) { jarvisState = jarvisState.copy(persona = persona) }
        override fun setJarvisAboutUser(about: String) { jarvisState = jarvisState.copy(aboutUser = about) }
        override suspend fun addJarvisMcp(agent: AgentKind): Result<String> = Result.success("ok")
        override suspend fun allowJarvisClaudeTools(): Result<Unit> = Result.success(Unit)
        override suspend fun installJarvisSkill(agent: AgentKind): Result<String> = Result.success("ok")
        override fun setJarvisHotword(hotword: String) { jarvisState = jarvisState.copy(hotword = hotword) }
        override fun setJarvisWakePhrase(phrase: String) { jarvisState = jarvisState.copy(wakePhrase = phrase) }
        override fun setJarvisWakeMatch(match: String) { jarvisState = jarvisState.copy(wakeMatch = match) }
        override fun setJarvisHandsFree(on: Boolean) { jarvisState = jarvisState.copy(handsFree = on) }
        override fun setJarvisHeadsetButton(on: Boolean) { jarvisState = jarvisState.copy(headsetButton = on) }
        override fun setJarvisAutoSend(on: Boolean) { jarvisState = jarvisState.copy(autoSend = on) }
        override fun setJarvisSendMode(mode: String) { jarvisState = jarvisState.copy(sendMode = mode) }
        override fun setJarvisSilenceMs(ms: Int) { jarvisState = jarvisState.copy(silenceMs = ms) }
        override fun setJarvisAnswerSend(mode: String) { jarvisState = jarvisState.copy(answerSend = mode) }
        override fun setJarvisSendPhrasesOn(on: Boolean) { jarvisState = jarvisState.copy(sendPhrasesOn = on) }
        override fun setJarvisSendPhrases(raw: String) { jarvisState = jarvisState.copy(sendPhrases = raw) }
        override fun setJarvisCancelPhrasesOn(on: Boolean) { jarvisState = jarvisState.copy(cancelPhrasesOn = on) }
        override fun setJarvisCancelPhrases(raw: String) { jarvisState = jarvisState.copy(cancelPhrases = raw) }
        override fun setJarvisListenAfter(mode: String) { jarvisState = jarvisState.copy(listenAfter = mode) }
        override fun setJarvisFollowUpSeconds(sec: Int) { jarvisState = jarvisState.copy(followUpSeconds = sec) }
        override fun setJarvisMaxListenSeconds(sec: Int) { jarvisState = jarvisState.copy(maxListenSeconds = sec) }
        override fun setJarvisSideTalk(mode: String) { jarvisState = jarvisState.copy(sideTalk = mode) }
        override fun setJarvisBusyBehavior(mode: String) { jarvisState = jarvisState.copy(busyBehavior = mode) }
        override fun setJarvisEarcons(on: Boolean) { jarvisState = jarvisState.copy(earcons = on) }
        override fun setJarvisSttEngine(engine: String) { jarvisState = jarvisState.copy(sttEngine = engine) }
        override fun setJarvisSttLanguage(lang: String) { jarvisState = jarvisState.copy(sttLanguage = lang) }
        override fun setJarvisShortcut(prefId: String, raw: String) = Unit
        override fun setJarvisQuietMode(on: Boolean) { jarvisState = jarvisState.copy(quietMode = on) }
        override fun setJarvisTtsEngine(engine: String) { jarvisState = jarvisState.copy(ttsEngine = engine) }
        override fun setJarvisTtsLanguage(lang: String) { jarvisState = jarvisState.copy(ttsLanguage = lang) }
        override fun setJarvisTtsVoice(voice: String) { jarvisState = jarvisState.copy(ttsVoice = voice) }
        override fun setJarvisTtsApiKey(key: String) = Unit
        override fun setJarvisTtsBaseUrl(url: String) = Unit
        override fun setJarvisTtsModel(model: String) = Unit
        override fun setJarvisTtsRate(rate: Float) = Unit
        override fun setJarvisTtsPitch(pitch: Float) = Unit
        override suspend fun testJarvisVoice() = Unit
        override fun setJarvisSpeakProgress(on: Boolean) = Unit
        override fun setJarvisEventRouting(routing: String) = Unit
        override fun setJarvisTaskApprovals(mode: String) = Unit
        override fun setJarvisStallMinutes(minutes: Int) = Unit
        override fun setJarvisAnnounceDone(on: Boolean) = Unit
        override fun setJarvisAnnounceOffscreenOnly(on: Boolean) = Unit
        override fun setJarvisAnnounceSummary(on: Boolean) = Unit
        override fun setJarvisAnnounceUsageLow(on: Boolean) = Unit
        override fun setJarvisManagerSpeakDefault(on: Boolean) = Unit
        override fun setJarvisWaitGuard(mode: String) = Unit
        override fun setJarvisEventBatchMs(ms: Int) = Unit
        override fun setJarvisAutopilotMaxNudges(nudges: Int) = Unit
        override fun setJarvisPermissionPolicy(policy: String) = Unit
        override fun setJarvisAllowSettingChanges(on: Boolean) = Unit
        override fun setJarvisKeepScreenOn(mode: String) = Unit
        override fun setJarvisAllowAgentWhenLocked(on: Boolean) = Unit
        override fun setJarvisOrbSize(size: String) = Unit
        override fun setJarvisOrbStyle(style: String) = Unit
        override fun setJarvisFloating(on: Boolean) = Unit
        override fun setJarvisHaptics(on: Boolean) = Unit
        override fun setJarvisShowActivity(on: Boolean) = Unit
        override fun setJarvisShowTranscript(on: Boolean) = Unit
        override fun setJarvisAvatarEnabled(on: Boolean) = Unit
        override fun setJarvisAvatarScale(scale: Float) = Unit
        override fun setJarvisContextInPrompt(on: Boolean) = Unit
        override fun setJarvisRotateIdleMinutes(minutes: Int) = Unit
        override fun setJarvisRotateMaxMessages(maxMsgs: Int) = Unit
        override fun setJarvisCarryOver(on: Boolean) = Unit
        override fun newJarvisSession() = Unit
        override fun setJarvisMemory(memory: String) = Unit
        override fun setJarvisInChatEnabled(on: Boolean) { jarvisState = jarvisState.copy(inChatEnabled = on) }
        override fun setJarvisInChatTrigger(trigger: String) { jarvisState = jarvisState.copy(inChatTrigger = trigger) }
        override fun setJarvisInChatAgent(agent: String) { jarvisState = jarvisState.copy(inChatAgent = agent) }
        override fun setJarvisInChatSpeak(on: Boolean) { jarvisState = jarvisState.copy(inChatSpeak = on) }
        override fun setJarvisInChatBusy(mode: String) { jarvisState = jarvisState.copy(inChatBusy = mode) }
    }

    private class FakePhase4Adapter : Phase4ToolsDevicePageHandler.Adapter {
        var mcpList = mutableListOf(
            McpServerState(
                name = "browser_mcp",
                spec = McpServerSpec(serverName = "browser_mcp", serverUrl = "http://127.0.0.1:8767/browser"),
                status = "MCP_SERVER_STATUS_CONNECTED",
                isEnabled = true
            )
        )
        @get:kotlin.jvm.JvmName("petSettingsState")
        var petSettings = PetSettings()
        val packs = mutableListOf(
            PackInfo(
                id = "my_pack", name = "Pixel Fox", author = "Tester", license = "MIT",
                source = "", about = "A pixel fox", emoji = "🦊", pixelArt = true,
                animations = 5, frames = 20, cells = 20, bakedBytes = 1024L, diskBytes = 2048L,
                states = setOf("idle"), reactions = emptySet(), warnings = emptyList(), thumb = null,
                origin = "store", importedAt = 100L, looks = listOf("Autumn"), specialName = "Spark",
                treat = "Berry", storeSource = "antigem/antigem_pets", storeVersion = "1.0.0", storeSha = "abc"
            )
        )

        override fun mcpServers(): List<McpServerState> = mcpList.toList()
        override fun mcpError(): String? = null
        override suspend fun refreshMcpServers(): Result<Unit> = Result.success(Unit)
        override suspend fun toggleMcpServer(serverName: String, enabled: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun saveMcpServer(spec: McpServerSpec): Result<Unit> = Result.success(Unit)
        override suspend fun deleteMcpServer(serverName: String): Result<Unit> = Result.success(Unit)
        override fun localBridgePort(): Int = 8767
        override fun localDeviceId(): String = "dev-123"
        override fun extensionMcpServerName(extensionId: String): String = "extension_$extensionId"
        override fun extensionMcpUrl(extensionId: String): String = "http://127.0.0.1:8867/mcp?extension=$extensionId"

        override fun skillsFilterScope(): String = "GLOBAL"
        override fun setSkillsFilterScope(scope: String) = Unit
        override fun allSkills(): List<SkillDefinitionDto> = emptyList()
        override suspend fun refreshSkills(): Result<Unit> = Result.success(Unit)
        override fun installedPlugins(): List<InstalledPluginDto> = emptyList()
        override fun googlePluginsCatalog(): List<BuildWithGooglePluginItemDto> = listOf(
            BuildWithGooglePluginItemDto(plugin = BuildWithGooglePluginDto(name = "Firebase", uid = "firebase"))
        )
        override suspend fun refreshPlugins(): Result<Unit> = Result.success(Unit)
        override suspend fun installGooglePlugin(pluginId: String, pluginName: String): Result<Unit> = Result.success(Unit)
        override suspend fun deleteInstalledPlugin(pluginId: String, pluginName: String): Result<Unit> = Result.success(Unit)
        override suspend fun listAgyGitHubSkills(): Result<List<AgentSkillDto>> = Result.success(emptyList())
        override suspend fun installAgyGitHubSkill(source: String, subpath: String?): Result<List<String>> = Result.success(emptyList())
        override suspend fun updateAgyGitHubSkill(id: String): Result<Unit> = Result.success(Unit)
        override suspend fun removeAgyGitHubSkill(id: String): Result<Unit> = Result.success(Unit)
        override suspend fun setAgyGitHubSkillEnabled(id: String, enabled: Boolean): Result<Unit> = Result.success(Unit)

        override fun extensions(): List<BrowserExtension> = emptyList()
        override fun isExtensionHostRunning(): Boolean = true
        override fun extensionHostError(): String? = null
        override suspend fun refreshExtensions(): Result<Unit> = Result.success(Unit)
        override suspend fun setExtensionEnabled(id: String, enabled: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun reloadExtension(id: String): Result<Unit> = Result.success(Unit)
        override suspend fun uninstallExtension(id: String, deleteData: Boolean): Result<Unit> = Result.success(Unit)
        override fun pluginRepos(): List<PluginRepo> = emptyList()
        override fun pluginRepoListings(): Map<String, RepoListing> = emptyMap()
        override fun pluginRepoErrors(): Map<String, String> = emptyMap()
        override fun findPluginUpdate(ext: BrowserExtension): RepoPlugin? = null
        override fun isRepoPluginInstalled(repo: PluginRepo, plugin: RepoPlugin): Boolean = false
        override suspend fun refreshPluginRepos(): Result<Unit> = Result.success(Unit)
        override fun addPluginRepo(input: String): Result<PluginRepo> = Result.success(PluginRepo("a", "b"))
        override fun removePluginRepo(label: String): Boolean = false
        override suspend fun installRepoPlugin(repoLabel: String, pluginPath: String): Result<BrowserExtension> =
            Result.success(BrowserExtension(id = pluginPath, name = pluginPath, version = "1.0", description = ""))

        override fun activeServerModeLabel(): String = "Phone (Termux)"
        override fun localServerStatus(): LocalServerStatus = LocalServerStatus.Running(1000L)
        override fun isRemoteMode(): Boolean = false
        override fun setRemoteMode(enabled: Boolean) = Unit
        override fun currentBridgeHttpUrl(): String = "http://127.0.0.1:1236"
        override fun currentHubUrl(): String = "http://127.0.0.1:1237"
        override suspend fun saveBridgeHttpUrl(url: String) = Unit
        override suspend fun saveHubUrl(url: String) = Unit
        override fun securityTokenLength(): Int = 16
        override fun pcPhoneName(): String = "Pixel Test"
        override fun restartLocalServer() = Unit

        override suspend fun githubStatusNow() = GitHubManager.State()
        override fun githubState() = GitHubManager.State()
        override fun isGithubRemote(): Boolean = false
        override fun githubInstallGh() = Unit
        override suspend fun githubStartBrowserLogin() = GitHubManager.State()
        override fun githubCancelLogin() = Unit
        override suspend fun githubLoginWithToken(token: String) = GitHubManager.State()
        override suspend fun githubLogout() = GitHubManager.State()
        override suspend fun githubSetupGit() = GitHubManager.State()
        override suspend fun githubSetGitIdentity(name: String, email: String) = GitHubManager.State()
        override suspend fun githubReposNow(reload: Boolean): Result<List<GitHubManager.Repo>> = Result.success(emptyList())
        override suspend fun githubCloneNow(cloneUrl: String, folder: String?): Result<String> = Result.success("/tmp")

        override fun isNetcapFeatureOn(): Boolean = false
        override fun setNetcapFeatureOn(on: Boolean) = Unit
        override fun netcapState() = NetcapManager.State()
        override suspend fun ensureNetcapStarted(): Boolean = true
        override fun netcapRootOffered(): Boolean = false
        override fun netcapMode() = NetcapRootCapture.Mode.VPN
        override fun setNetcapMode(mode: NetcapRootCapture.Mode) = Unit
        override fun netcapAgentsMayStart(): Boolean = false
        override fun setNetcapAgentsMayStart(on: Boolean) = Unit
        override fun netcapShowSecrets(): Boolean = false
        override fun setNetcapShowSecrets(on: Boolean) = Unit
        override fun netcapDevServers(): List<String> = emptyList()
        override fun setNetcapDevServers(text: String) = Unit
        override fun netcapLastApps(): List<String> = emptyList()
        override fun netcapProxyPort(): Int = 8787
        override fun netcapCertStatus(): String = "Not installed"
        override fun netcapCanOverlay(): Boolean = false
        override fun netcapHomeIconEnabled(): Boolean = false
        override fun setNetcapHomeIconEnabled(on: Boolean) = Unit
        override fun needsVpnConsent(): Boolean = true
        override suspend fun startNetcapCapture(apps: List<String>): Result<Unit> = Result.success(Unit)
        override fun stopNetcapCapture() = Unit

        override fun isAccessibilityServiceRunning(): Boolean = false
        override fun isAccessibilityEnabledInSettings(): Boolean = false
        override fun canTakeAccessibilityScreenshots(): Boolean = false
        override fun deviceAccessDescription(): String = "ADB"
        override fun automationTools(): List<String> = listOf("android_get_status")
        override suspend fun enableAccessibilityViaShell(): Result<Unit> = Result.success(Unit)
        override fun isVScreenSupported(): Boolean = true
        override fun isVScreenEnabled(): Boolean = false
        override fun setVScreenEnabled(on: Boolean) = Unit
        override fun vscreenSize() = VScreen.Size.BALANCED
        override fun setVScreenSize(size: VScreen.Size) = Unit
        override fun vscreenState() = VScreen.State(phase = VScreen.Phase.OFF)

        override fun deviceAccessMode() = DeviceAccess.Mode.ADB
        override fun setDeviceAccessMode(mode: DeviceAccess.Mode) = Unit
        override fun adbState() = AdbConnectManager.State()
        override fun adbSetHost(host: String) = Unit
        override fun adbSetAutoReconnect(enabled: Boolean) = Unit
        override fun adbConnect(port: Int?) = Unit
        override fun adbPairManually(port: Int, code: String) = Unit
        override fun adbDisconnect(serial: String) = Unit
        override fun adbDisconnectAll() = Unit
        override fun adbInstall() = Unit
        override suspend fun adbRefresh() = Unit
        override fun shizukuStatus() = ShizukuShell.Status()
        override fun rootState() = RootShell.State()
        override suspend fun refreshShellStatus() = Unit

        override fun reaState() = ReaManager.State()
        override fun reaLauncher(): String = "/usr/bin/rea-mcp"
        override fun reaServerEnv(groupIds: List<String>, mode: ReaManager.Mode): Map<String, String> = emptyMap()
        override suspend fun reaRefresh(force: Boolean) = Unit
        override fun reaDownloadSetupFiles() = Unit
        override fun reaInstallComponent(step: String) = Unit
        override fun reaInstallRequired() = Unit
        override fun reaRunDoctor() = Unit
        override fun reaUninstall() = Unit
        override fun reaSetWebEnabled(on: Boolean) = Unit
        override fun reaRefreshTools() = Unit
        override fun reaResetAllGroups() = Unit
        override fun reaCreateGroup(name: String, description: String): String = "g1"
        override fun reaUpdateGroup(id: String, name: String, description: String) = Unit
        override fun reaSetGroupTools(id: String, tools: List<String>) = Unit
        override fun reaDeleteGroup(id: String) = Unit
        override fun reaResetGroup(id: String) = Unit

        override fun targetAbi(): String = "arm64-v8a"
        override fun androidDevState() = AndroidDevManager.State()
        override suspend fun androidDevRefresh(force: Boolean) = Unit
        override fun androidDevInstallFramework(key: String) = Unit
        override fun androidDevInstallComponent(step: String) = Unit
        override fun androidDevTestBuild(key: String) = Unit
        override fun androidDevRunDoctor() = Unit

        override suspend fun isGemmyEnabled(): Boolean = true
        override suspend fun setGemmyEnabled(enabled: Boolean) = Unit
        override suspend fun getPetSettings(): PetSettings = petSettings
        override suspend fun updatePetSettings(transform: (PetSettings) -> PetSettings) {
            petSettings = transform(petSettings)
        }
        override fun installedPetPacks(): List<PackInfo> = packs.toList()
        override fun petPackInfo(id: String): PackInfo? = packs.firstOrNull { it.id == id }
        override suspend fun deletePetPack(id: String): Boolean = packs.removeAll { it.id == id }
        override fun petStoreSources(): List<PetStore.Source> = emptyList()
        override fun petStoreCatalogs(): Map<String, PetStore.Catalog> = emptyMap()
        override fun petStoreStateOf(entry: PetStore.Entry): PetStore.State = PetStore.State.GET
        override suspend fun petStoreRefresh() = Unit
        override suspend fun petStoreAddSource(text: String): Result<PetStore.Source> =
            Result.failure(IllegalStateException("unsupported"))
        override fun petStoreRemoveSource(key: String) = Unit
        override suspend fun petStoreInstall(key: String): Result<String> = Result.success("ok")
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

    private class FakePhase5Adapter : Phase5CommandsPageHandler.Adapter {
        var autoExecution = "CASCADE_COMMANDS_AUTO_EXECUTION_OFF"
        var fileAccess = "AGENT_SETTING_POLICY_ASK"
        var artifactReview = "ARTIFACT_REVIEW_MODE_ALWAYS"
        var sandboxEnabled = false
        var requireApprovalForFileEdits = false
        var approvalScope = "PERMISSION_SCOPE_ONCE"
        var daemonConnected = true

        override suspend fun getCommandsState() = Phase5CommandsPageHandler.CommandsState(
            autoExecution = autoExecution,
            fileAccess = fileAccess,
            artifactReview = artifactReview,
            sandboxEnabled = sandboxEnabled,
            requireApprovalForFileEdits = requireApprovalForFileEdits,
            approvalScope = approvalScope,
            daemonConnected = daemonConnected
        )

        override suspend fun setSecurityPreset(autoExecution: String, fileAccess: String): Boolean {
            if (!daemonConnected) return false
            this.autoExecution = autoExecution
            this.fileAccess = fileAccess
            return true
        }

        override suspend fun setAutoExecution(policy: String): Boolean {
            autoExecution = policy
            return true
        }

        override suspend fun setFileAccess(policy: String): Boolean {
            if (!daemonConnected) return false
            fileAccess = policy
            return true
        }

        override suspend fun setArtifactReviewMode(mode: String): Boolean {
            if (!daemonConnected) return false
            artifactReview = mode
            return true
        }

        override suspend fun setSandboxEnabled(on: Boolean): Boolean {
            sandboxEnabled = on
            return true
        }

        override suspend fun setRequireApprovalForFileEdits(on: Boolean): Boolean {
            requireApprovalForFileEdits = on
            return true
        }

        override suspend fun setApprovalScope(scope: String): Boolean {
            approvalScope = scope
            return true
        }
    }

    // ------------------------------------------------------------------ Helpers

    private val phase1CanonicalPages = listOf(
        "ABOUT", "CHANGELOG", "UPDATES", "DIAGNOSTICS", "UTILITIES", "TROUBLESHOOT"
    )

    private val phase2CanonicalPages = listOf(
        "GLOBAL_CONTEXT", "AGENT_MEMORY", "AGENT_HISTORY", "SLASH_COMMANDS", "PROJECT_CHECKPOINTS"
    )

    private val phase3CanonicalPages = listOf(
        "AGENTS",
        "ANTIGRAVITY", "AGY_CLI", "AGY_CLOUD", "AGY_VOICE",
        "OPENCODE",
        "OPENCODE_PAGE", "OPENCODE_PAGE:SERVER", "OPENCODE_PAGE:DEFAULTS",
        "OPENCODE_PAGE:PROVIDERS", "OPENCODE_PAGE:MCP", "OPENCODE_PAGE:SKILLS",
        "CODEX",
        "CODEX_PAGE", "CODEX_PAGE:ACCOUNT", "CODEX_PAGE:USAGE", "CODEX_PAGE:PROVIDERS",
        "CODEX_PAGE:PERMISSIONS", "CODEX_PAGE:MCP", "CODEX_PAGE:PLUGINS", "CODEX_PAGE:SKILLS",
        "JARVIS",
        "JARVIS_AGENT", "JARVIS_PERSONALITY", "JARVIS_SETUP", "JARVIS_WAKE", "JARVIS_LISTEN",
        "JARVIS_VOICE", "JARVIS_TASKS", "JARVIS_APPROVALS", "JARVIS_SCREEN", "JARVIS_CHAT", "JARVIS_IN_CHAT"
    )

    private val phase4CanonicalPages = listOf(
        "MCP", "SKILLS_PLUGINS", "WEBVIEW_EXTENSIONS", "SERVERS", "GITHUB",
        "NETWORK_INTERCEPTOR", "ANDROID_AUTOMATION", "ADB_CONNECT",
        "REA", "REA_GROUPS", "ANDROID_DEV", "PETS", "PET_EDIT", "PET_STORE"
    )

    private val allCanonicalPages =
        phase1CanonicalPages + phase2CanonicalPages + phase3CanonicalPages + phase4CanonicalPages + "COMMANDS"

    private fun createWiredBuilder(): Triple<WebSyncSettingsPageBuilder, FakeAdapters, Application> {
        val app = object : Application() {}
        val p1 = FakePhase1Adapter()
        val p2 = FakePhase2Adapter()
        val p3 = FakePhase3Adapter()
        val p4 = FakePhase4Adapter()
        val p5 = FakePhase5Adapter()
        val builder = WebSyncSettingsPageBuilder(
            application = app,
            viewModelProvider = null,
            handlers = listOf(
                Phase1InfoPageHandler(app, p1),
                Phase2ContextPageHandler(app, p2),
                Phase3AgentsJarvisPageHandler(p3),
                Phase4ToolsDevicePageHandler(p4),
                Phase5CommandsPageHandler(p5)
            )
        )
        return Triple(builder, FakeAdapters(p1, p2, p3, p4, p5), app)
    }

    private data class FakeAdapters(
        val p1: FakePhase1Adapter,
        val p2: FakePhase2Adapter,
        val p3: FakePhase3Adapter,
        val p4: FakePhase4Adapter,
        val p5: FakePhase5Adapter
    )

    private fun assertNoActionKindAnywhere(element: JsonElement, context: String) {
        when (element) {
            is JsonObject -> {
                val kind = element["kind"]?.jsonPrimitive?.content
                assertNotEquals("Found forbidden kind=\"action\" in $context", "action", kind)
                element.values.forEach { child -> assertNoActionKindAnywhere(child, context) }
            }
            is JsonArray -> element.forEach { child -> assertNoActionKindAnywhere(child, context) }
            else -> Unit
        }
    }

    private fun assertValidBuiltPage(page: JsonObject?, expectedId: String? = null) {
        assertNotNull("Expected non-null SettingsPage for $expectedId", page)
        val p = page!!
        val id = p["id"]!!.jsonPrimitive.content
        assertTrue("Page id must be non-blank", id.isNotBlank())
        if (expectedId != null) {
            // A bare sub-page enum (OPENCODE_PAGE, CODEX_PAGE) builds its default sub-page, so the page carries
            // the precise id ("OPENCODE_PAGE:SERVER") while the request named only the enum.
            assertTrue(
                "Page id '$id' must be the requested '$expectedId' or one of its sub-pages",
                id == expectedId || id.startsWith("$expectedId:")
            )
        }
        assertTrue("Page title must be non-blank for $id", p["title"]!!.jsonPrimitive.content.isNotBlank())
        val sections = p["sections"]!!.jsonArray
        assertTrue("Expected at least one section for $id", sections.isNotEmpty())
        sections.forEach { secEl ->
            val items = secEl.jsonObject["items"]!!.jsonArray
            items.forEach { itemEl ->
                val itemKind = itemEl.jsonObject["kind"]!!.jsonPrimitive.content
                assertNotEquals("Must never emit kind=action on $id", "action", itemKind)
                assertTrue(
                    "Invalid item kind '$itemKind' on $id",
                    itemKind in WebSyncPageSchema.VALID_SETTING_ITEM_KINDS
                )
            }
        }
        assertNoActionKindAnywhere(p, id)
    }

    private fun assertAndroidOnlyFallback(res: WebSyncActionResult, context: String) {
        assertFalse("Expected ok=false for Android-only fallback ($context)", res.ok)
        assertTrue("Expected androidOnlyFallback=true ($context)", res.androidOnlyFallback)
        assertEquals("Expected level='info' ($context)", "info", res.level)
        assertFalse("Expected refreshPage=false ($context)", res.refreshPage)
        val msg = res.message.orEmpty()
        assertTrue(
            "Expected clear Android app message ($context), got: $msg",
            msg.contains("AntiGem Android app", ignoreCase = true) ||
                msg.contains("Android", ignoreCase = true)
        )
    }

    // ------------------------------------------------------------------ Tests

    @Test
    fun defaultHandlersWireAllFourPhasesWithoutMissingAnyCanonicalPage() {
        val app = object : Application() {}
        val handlers = WebSyncSettingsPageBuilder.defaultHandlers(app, null)

        assertEquals(5, handlers.size)
        assertTrue(handlers[0] is Phase1InfoPageHandler)
        assertTrue(handlers[1] is Phase2ContextPageHandler)
        assertTrue(handlers[2] is Phase3AgentsJarvisPageHandler)
        assertTrue(handlers[3] is Phase4ToolsDevicePageHandler)
        assertTrue(handlers[4] is Phase5CommandsPageHandler)

        for (pageId in allCanonicalPages) {
            val matching = handlers.filter { it.supports(pageId) }
            assertEquals("Expected exactly 1 default handler for canonical page $pageId", 1, matching.size)
        }

        // Parameterized pages
        assertTrue(handlers.any { it.supports("PROJECT_CHECKPOINTS:/storage/emulated/0/MyRepo") })
        assertTrue(handlers.any { it.supports("PET_EDIT:kitsu") })
        assertTrue(handlers.any { it.supports("PET_EDIT:my_pack") })
    }

    @Test
    fun allPhase1To4AndClaudePagesBuildValidSchemasAndNeverEmitKindAction() = runTest {
        val (builder, _, _) = createWiredBuilder()

        for (pageId in allCanonicalPages) {
            assertValidBuiltPage(builder.buildPageJson(pageId), expectedId = pageId)
        }

        // Parameterized & Claude fallback pages
        val parameterized = listOf(
            "PROJECT_CHECKPOINTS:/storage/emulated/0/MyRepo",
            Phase2ContextPageHandler.encodeCheckpointSubpage("/storage/emulated/0/MyRepo"),
            "PET_EDIT:kitsu",
            "PET_EDIT:my_pack",
            "CLAUDE",
            "CLAUDE_PAGE:CLI",
            "CLAUDE_PAGE:MCP"
        )
        for (pageId in parameterized) {
            assertValidBuiltPage(builder.buildPageJson(pageId), expectedId = pageId)
        }
    }

    @Test
    fun aliasesAndParameterizedRoutesResolveAndMutateEndToEnd() = runTest {
        val (builder, adapters, _) = createWiredBuilder()

        val aliasExpectations = mapOf(
            "agents" to "AGENTS",
            "agy" to "ANTIGRAVITY",
            "agy.cli" to "AGY_CLI",
            "agy.cloud" to "AGY_CLOUD",
            "agy.voice" to "AGY_VOICE",
            "agy.mcp" to "MCP",
            "agy.skills" to "SKILLS_PLUGINS",
            "opencode" to "OPENCODE",
            "opencode.cli" to "OPENCODE_PAGE:SERVER",
            "opencode.mcp" to "OPENCODE_PAGE:MCP",
            "codex" to "CODEX",
            "codex.cli" to "CODEX_PAGE:ACCOUNT",
            "codex.mcp" to "CODEX_PAGE:MCP",
            "jarvis" to "JARVIS",
            "jarvis.setup" to "JARVIS_SETUP",
            "claude" to "CLAUDE",
            "claude.cli" to "CLAUDE_PAGE:CLI",
            "claude.mcp" to "CLAUDE_PAGE:MCP",
            "context" to "GLOBAL_CONTEXT",
            "slash" to "SLASH_COMMANDS",
            "project_checkpoints:/storage/emulated/0/MyRepo" to "PROJECT_CHECKPOINTS:/storage/emulated/0/MyRepo",
            "pet_edit:kitsu" to "PET_EDIT:kitsu"
        )

        aliasExpectations.forEach { (alias, canonical) ->
            assertEquals(canonical, builder.resolvePageId(alias))
            assertValidBuiltPage(builder.buildPageJson(alias), expectedId = canonical)
        }

        // Phase 3 alias mutations
        assertTrue(builder.handleChangeJson("agents", "vibrate_done", null, JsonPrimitive(false)).ok)
        assertFalse(adapters.p3.vibrateDone)

        assertTrue(builder.handleActionJson("agy.cli", "install", null, null, null).ok)
        assertTrue("install" in adapters.p3.agyActions)

        assertTrue(builder.handleChangeJson("opencode.mcp", "oc_mcp_servers", "browser_mcp", JsonPrimitive(false)).ok)
        assertFalse(adapters.p3.ocMcp.first { it.name == "browser_mcp" }.enabled)

        assertTrue(builder.handleChangeJson("codex.mcp", "codex_mcp_servers", "notes_mcp", JsonPrimitive(false)).ok)
        assertFalse(adapters.p3.codexMcp.first { it.name == "notes_mcp" }.enabled)

        assertTrue(builder.handleChangeJson("jarvis", "jarvis_enabled", null, JsonPrimitive(false)).ok)
        assertFalse(adapters.p3.jarvisState.enabled)

        // Phase 2 parameterized PROJECT_CHECKPOINTS:<path>
        val cpSubpage = "project_checkpoints:/storage/emulated/0/MyRepo"
        assertTrue(builder.handleActionJson(cpSubpage, "cp_history_list", "cp1", "restore", null).ok)
        assertEquals(listOf("/storage/emulated/0/MyRepo" to "cp1"), adapters.p2.restoredCheckpoints)

        // Phase 4 parameterized PET_EDIT:<id>
        assertTrue(builder.handleChangeJson("pet_edit:kitsu", "pet_nickname", null, JsonPrimitive("Foxy")).ok)
        assertEquals("Foxy", adapters.p4.petSettings.look(PetKind.KITSU).nickname)
    }

    @Test
    fun unknownPagesItemsAndActionsReturnNullOrOkFalse() = runTest {
        val (builder, _, _) = createWiredBuilder()

        assertNull(builder.buildPageJson(""))
        assertNull(builder.buildPageJson("   "))
        assertNull(builder.buildPageJson("NON_EXISTENT_PAGE"))

        val unknownPageAction = builder.handleActionJson("NON_EXISTENT_PAGE", "btn", null, null, null)
        assertFalse(unknownPageAction.ok)
        assertFalse(unknownPageAction.androidOnlyFallback)
        assertEquals("error", unknownPageAction.level)

        val unknownPageChange = builder.handleChangeJson("NON_EXISTENT_PAGE", "toggle", null, JsonPrimitive(true))
        assertFalse(unknownPageChange.ok)
        assertEquals("error", unknownPageChange.level)

        // Unknown items/actions across valid Phase 1–4 pages
        assertFalse(builder.handleActionJson("ABOUT", "unknown_item", null, null, null).ok)
        assertFalse(builder.handleChangeJson("UPDATES", "unknown_toggle", null, JsonPrimitive(true)).ok)
        assertFalse(builder.handleActionJson("GLOBAL_CONTEXT", "unknown_item", null, null, null).ok)
        assertFalse(builder.handleChangeJson("AGENT_MEMORY", "unknown_toggle", null, JsonPrimitive(true)).ok)
        assertFalse(builder.handleActionJson("AGENTS", "unknown_item", null, null, null).ok)
        assertFalse(builder.handleChangeJson("JARVIS", "unknown_toggle", null, JsonPrimitive(true)).ok)
        assertFalse(builder.handleActionJson("PETS", "unknown_item", null, null, null).ok)
        assertFalse(builder.handleChangeJson("SERVERS", "unknown_field", null, JsonPrimitive("abc")).ok)
    }

    @Test
    fun androidOnlyFallbackContractAcrossPhasesAndClaude() = runTest {
        val (builder, _, _) = createWiredBuilder()

        val androidOnlyActions = listOf(
            "ABOUT" to "view_downloads",
            "DIAGNOSTICS" to "open_network_inspector",
            "TROUBLESHOOT" to "share_report",
            "AGENTS" to "open_notification_settings",
            "AGY_VOICE" to "add_voice_tile",
            "JARVIS_SETUP" to "jarvis_request_mic",
            "ADB_CONNECT" to "open_wireless_debugging",
            "PETS" to "import_pet_zip",
            "PET_EDIT:my_pack" to "export_pet_zip",
            "claude" to "claude.signin",
            "claude.cli" to "install",
            "claude.mcp" to "claude.signin"
        )

        for ((page, item) in androidOnlyActions) {
            val res = builder.handleActionJson(page, item, null, null, null)
            assertAndroidOnlyFallback(res, "$page/$item")
        }

        val claudeChange = builder.handleChangeJson("claude", "any_setting", null, JsonPrimitive(true))
        assertAndroidOnlyFallback(claudeChange, "claude/change")
    }

    @Test
    fun malformedBoundaryAndParameterizedEdgeCasesAreHandledSafely() = runTest {
        val (builder, adapters, _) = createWiredBuilder()

        // 1. values = null on form-backed actions never throws and returns ok=false
        val nullFormActions = listOf(
            Triple("GLOBAL_CONTEXT", "gc_list", "add"),
            Triple("AGENT_MEMORY", "mem_list", "add"),
            Triple("SLASH_COMMANDS", "commands_list", "add"),
            Triple("GITHUB", "login_token", null),
            Triple("ADB_CONNECT", "adb_connect", null),
            Triple("ADB_CONNECT", "adb_pair", null),
            Triple("MCP", "agy_mcp_presets", "stitch"),
            Triple("MCP", "agy_mcp_servers", "add")
        )
        for ((page, item, action) in nullFormActions) {
            val res = builder.handleActionJson(page, item, null, action, null)
            assertFalse("Expected ok=false for null values on $page/$item/$action", res.ok)
        }

        // 2. rowId = null on row-targeted actions & toggles returns ok=false
        assertFalse(builder.handleActionJson("GLOBAL_CONTEXT", "gc_list", null, "edit", buildJsonObject { put("text", "x") }).ok)
        assertFalse(builder.handleActionJson("GLOBAL_CONTEXT", "gc_list", null, "delete", null).ok)
        assertFalse(builder.handleChangeJson("GLOBAL_CONTEXT", "gc_list", null, JsonPrimitive(false)).ok)
        assertFalse(builder.handleActionJson("AGENT_MEMORY", "mem_list", null, "delete", null).ok)
        assertFalse(builder.handleActionJson("AGENT_HISTORY", "history_chats", null, "open", null).ok)
        assertFalse(builder.handleActionJson("MCP", "agy_mcp_servers", null, "delete", null).ok)
        assertFalse(builder.handleChangeJson("MCP", "agy_mcp_servers", null, JsonPrimitive(false)).ok)
        assertFalse(builder.handleChangeJson("OPENCODE_PAGE:MCP", "oc_mcp_servers", null, JsonPrimitive(false)).ok)

        // 3. Non-numeric and out-of-range inputs rejected cleanly
        assertFalse(builder.handleChangeJson("UPDATES", "bg_every", null, JsonPrimitive("abc")).ok)
        assertFalse(builder.handleChangeJson("UPDATES", "bg_every", null, JsonPrimitive("0")).ok)
        assertFalse(builder.handleChangeJson("AGENT_MEMORY", "mem_list_limit", null, JsonPrimitive("nan")).ok)
        assertFalse(builder.handleChangeJson("AGENT_MEMORY", "mem_list_limit", null, JsonPrimitive("-1")).ok)
        assertFalse(builder.handleChangeJson("PETS", "pet_size", null, JsonPrimitive("not_a_float")).ok)
        assertFalse(builder.handleChangeJson("PETS", "pet_opacity", null, JsonPrimitive("invalid")).ok)
        assertFalse(builder.handleChangeJson("PETS", "pet_activity", null, JsonPrimitive("high")).ok)
        assertFalse(builder.handleChangeJson("JARVIS_LISTEN", "jarvis_silence_ms", null, JsonPrimitive("fast")).ok)
        assertFalse(builder.handleChangeJson("JARVIS_VOICE", "jarvis_tts_rate", null, JsonPrimitive("fast")).ok)
        assertFalse(builder.handleChangeJson("UPDATES", "bg_enabled", null, JsonNull).ok)

        // 4. Unsafe URL schemes rejected on SERVERS and MCP
        for (badUrl in listOf("javascript:alert(1)", "ftp://files.example.com/mcp", "file:///etc/passwd", "")) {
            assertFalse(builder.handleChangeJson("SERVERS", "remote_bridge_url", null, JsonPrimitive(badUrl)).ok)
            assertFalse(builder.handleChangeJson("SERVERS", "remote_hub_url", null, JsonPrimitive(badUrl)).ok)
            assertFalse(
                builder.handleActionJson(
                    "MCP",
                    "agy_mcp_servers",
                    null,
                    "add",
                    buildJsonObject { put("name", "bad"); put("transport", "remote"); put("url", badUrl) }
                ).ok
            )
            assertFalse(
                builder.handleActionJson(
                    "OPENCODE_PAGE:MCP",
                    "oc_mcp_servers",
                    null,
                    "add",
                    buildJsonObject { put("name", "bad"); put("transport", "remote"); put("url", badUrl) }
                ).ok
            )
            assertFalse(
                builder.handleActionJson(
                    "CODEX_PAGE:MCP",
                    "codex_mcp_servers",
                    null,
                    "add",
                    buildJsonObject { put("name", "bad"); put("transport", "remote"); put("url", badUrl) }
                ).ok
            )
        }

        // 5. Unknown sub-pages & malformed parameterized suffixes
        assertNull(builder.buildPageJson("OPENCODE_PAGE:UNKNOWN"))
        assertNull(builder.buildPageJson("CODEX_PAGE:UNKNOWN"))
        assertFalse(builder.handleActionJson("OPENCODE_PAGE:UNKNOWN", "btn", null, null, null).ok)
        assertFalse(builder.handleChangeJson("CODEX_PAGE:UNKNOWN", "toggle", null, JsonPrimitive(true)).ok)

        assertValidBuiltPage(builder.buildPageJson("PROJECT_CHECKPOINTS:invalid_base64"), expectedId = "PROJECT_CHECKPOINTS:invalid_base64")
        assertValidBuiltPage(builder.buildPageJson("PROJECT_CHECKPOINTS:%ZZ"), expectedId = "PROJECT_CHECKPOINTS:%ZZ")
        assertValidBuiltPage(builder.buildPageJson("PET_EDIT:missing_pack"), expectedId = "PET_EDIT:missing_pack")

        // 5b. Regression: agy.permissions resolves to COMMANDS info/link page and handles actions/changes safely
        assertEquals("COMMANDS", builder.resolvePageId("agy.permissions"))
        val commandsPage = builder.buildPageJson("agy.permissions")
        assertValidBuiltPage(commandsPage, expectedId = "COMMANDS")
        val commandsItemIds = commandsPage!!["sections"]!!.jsonArray
            .flatMap { it.jsonObject["items"]!!.jsonArray }
            .map { it.jsonObject["id"]!!.jsonPrimitive.content }
        assertTrue(commandsItemIds.contains("commands_security_preset"))
        assertTrue(commandsItemIds.contains("commands_terminal_commands"))
        assertTrue(commandsItemIds.contains("commands_file_access"))
        assertTrue(commandsItemIds.contains("commands_artifact_review"))
        assertTrue(commandsItemIds.contains("commands_terminal_sandbox"))
        assertTrue(commandsItemIds.contains("commands_require_file_edit_approval"))
        assertTrue(commandsItemIds.contains("commands_approval_scope"))
        val cmdActionRes = builder.handleActionJson("COMMANDS", "any_btn", null, null, null)
        assertFalse(cmdActionRes.ok)
        assertFalse(cmdActionRes.refreshPage)
        val cmdChangeRes = builder.handleChangeJson("COMMANDS", "any_toggle", null, JsonPrimitive(true))
        assertFalse(cmdChangeRes.ok)
        assertFalse(cmdChangeRes.refreshPage)

        // 6. No raw secrets exposed on SERVERS / JARVIS_VOICE / TROUBLESHOOT
        val serversJson = builder.buildPageJson("SERVERS")!!.toString()
        assertTrue(serversJson.contains("Configured (16 chars)"))

        assertEquals("http://127.0.0.1:1236", adapters.p4.currentBridgeHttpUrl())
        assertTrue(serversJson.contains(adapters.p4.currentBridgeHttpUrl()))
    }
}
