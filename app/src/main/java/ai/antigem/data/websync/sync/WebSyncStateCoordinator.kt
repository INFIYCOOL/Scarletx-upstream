package ai.antigem.data.websync.sync

import android.app.Application
import ai.antigem.data.daemon.IdeDaemonManager
import ai.antigem.data.notes.NotesRepository
import ai.antigem.data.pc.PcConnect
import ai.antigem.data.preferences.PinnedChats
import ai.antigem.data.websync.server.WebSyncServer
import ai.antigem.ui.chat.ChatViewModel
import ai.antigem.ui.chat.ChatViewModelHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates live bidirectional state sync between the Android app ([ChatViewModel],
 * [IdeDaemonManager], [PinnedChats], [WebSyncSettingsRegistry]) and connected Web Sync browsers.
 *
 * Uses monotonic `seq` numbers and a 40 ms debounce window for streaming message deltas so
 * rapid token updates don't flood Wi-Fi or browser renders.
 */
class WebSyncStateCoordinator(
    private val application: Application,
    private val server: WebSyncServer
) : WebSyncServer.SyncBridge {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val seqCounter = AtomicLong(0L)
    private val eventBuffer = ArrayDeque<Pair<Long, String>>(200)
    private val eventBufferLock = Any()

    private val settingsRegistry = WebSyncSettingsRegistry(application)
    private val viewModel: ChatViewModel by lazy { ChatViewModelHolder.get(application) }
    private val commandRouter = WebSyncCommandRouter(
        application = application,
        viewModelProvider = { viewModel },
        settingsRegistry = settingsRegistry,
        onSettingsChanged = { scope.launch { broadcastEvent("settings", JSONObject().put("settings", settingsRegistry.exportAllJson())) } }
    )

    private var observersJob: Job? = null
    private var messageDebounceJob: Job? = null

    fun start() {
        if (observersJob != null) return
        PinnedChats.init(application)
        NotesRepository.init(application)
        server.syncBridge = this
        server.terminalBridge = WebSyncTerminalRelay(application)

        observersJob = scope.launch {
            launch {
                viewModel.allConversations.collectLatest { list ->
                    val arr = JSONArray(json.encodeToString(list))
                    broadcastEvent("conversations", JSONObject().put("conversations", arr))
                }
            }
            launch {
                viewModel.messages.collectLatest { msgs ->
                    // Batch rapid streaming updates (~40 ms)
                    messageDebounceJob?.cancel()
                    messageDebounceJob = launch {
                        delay(40)
                        val arr = JSONArray(json.encodeToString(msgs))
                        broadcastEvent("messages", JSONObject().put("messages", arr))
                    }
                }
            }
            launch {
                viewModel.isStreaming.collectLatest { streaming ->
                    broadcastEvent("streaming", JSONObject().put("isStreaming", streaming))
                }
            }
            launch {
                combine(viewModel.isLoadingConversation, viewModel.conversationError) { loading, error ->
                    JSONObject().put("isLoadingConversation", loading).put("conversationError", error ?: JSONObject.NULL)
                }.collectLatest { state -> broadcastEvent("load_state", state) }
            }
            launch {
                viewModel.thinkingPreference.collectLatest { preference ->
                    broadcastEvent("thinking", JSONObject().put("thinkingPreference", preference.level.name))
                }
            }
            launch {
                viewModel.pendingApprovals.collectLatest { approvals ->
                    val arr = JSONArray().apply {
                        approvals.forEach { item ->
                            put(JSONObject().apply {
                                put("messageId", item.messageId)
                                put("toolCall", JSONObject(json.encodeToString(item.toolCall)))
                            })
                        }
                    }
                    broadcastEvent("approvals", JSONObject().put("pendingApprovals", arr))
                }
            }
            launch {
                // backend-native queues plus the app message queue (Web Sync queued list)
                combine(viewModel.queuedMessages, viewModel.messageQueue.view) { _, _ -> viewModel.websyncQueuedMessages() }
                    .collectLatest { queued ->
                        broadcastEvent("queued", JSONObject().put("queuedMessages", JSONArray(json.encodeToString(queued))))
                    }
            }
            launch {
                NotesRepository.notes.collectLatest { notes ->
                    val arr = JSONArray().apply { notes.forEach { put(NotesRepository.toJson(it)) } }
                    broadcastEvent("notes", JSONObject().put("notes", arr))
                }
            }
            launch {
                combine(viewModel.activeAgent, viewModel.availableModels, viewModel.selectedModelId) { agent, models, selectedId ->
                    JSONObject()
                        .put("agent", agent.name)
                        .put("models", JSONArray(json.encodeToString(models)))
                        .put("selectedModelId", selectedId)
                }.collectLatest { modelState ->
                    broadcastEvent("model_state", modelState)
                }
            }
            launch {
                PinnedChats.ids.collectLatest { ids ->
                    broadcastEvent("pinned", JSONObject().put("pinnedIds", JSONArray(ids.toList())))
                }
            }
            launch {
                IdeDaemonManager.projects.collectLatest { projects ->
                    val arr = JSONArray().apply {
                        projects.forEach { p ->
                            put(JSONObject().put("name", p.name).put("path", p.path))
                        }
                    }
                    broadcastEvent("projects", JSONObject().put("projects", arr))
                }
            }
            launch {
                IdeDaemonManager.activeProject.collectLatest { active ->
                    val obj = active?.let { JSONObject().put("name", it.name).put("path", it.path) } ?: JSONObject.NULL
                    broadcastEvent("active_project", JSONObject().put("activeProject", obj))
                }
            }
            launch {
                IdeDaemonManager.openTabs.collectLatest { tabs ->
                    val arr = JSONArray().apply {
                        tabs.forEach { t ->
                            put(JSONObject().apply {
                                put("path", t.path)
                                put("name", t.name)
                                put("isModified", t.isModified)
                                put("isDiff", t.isDiff)
                                put("isReadOnly", t.isReadOnly)
                            })
                        }
                    }
                    broadcastEvent("tabs", JSONObject().put("openTabs", arr))
                }
            }
            launch {
                IdeDaemonManager.activeTabPath.collectLatest { path ->
                    broadcastEvent("active_tab", JSONObject().put("activeTabPath", path ?: JSONObject.NULL))
                }
            }
        }
    }

    fun stop() {
        observersJob?.cancel()
        observersJob = null
        messageDebounceJob?.cancel()
        messageDebounceJob = null
    }

    override suspend fun buildSnapshotJson(): JSONObject {
        val vm = viewModel
        val seq = seqCounter.get()
        return JSONObject().apply {
            put("type", "snapshot")
            put("seq", seq)
            put("phoneName", PcConnect.phoneName())
            put("activeAgent", vm.activeAgent.value.name)
            put("newChatAgent", vm.newChatAgent.value.name)
            put("enabledAgents", JSONArray(vm.enabledAgents.value.map { it.name }))
            put("conversations", JSONArray(json.encodeToString(vm.allConversations.value)))
            put("pinnedIds", JSONArray(PinnedChats.ids.value.toList()))
            put("messages", JSONArray(json.encodeToString(vm.messages.value)))
            put("isStreaming", vm.isStreaming.value)
            put("isLoadingConversation", vm.isLoadingConversation.value)
            put("conversationError", vm.conversationError.value ?: JSONObject.NULL)
            put("availableModels", JSONArray(json.encodeToString(vm.availableModels.value)))
            put("selectedModelId", vm.selectedModelId.value)
            put("thinkingPreference", vm.thinkingPreference.value.level.name)
            put("attachments", JSONArray(json.encodeToString(vm.attachments.value)))
            put("pendingApprovals", JSONArray().apply {
                vm.pendingApprovals.value.forEach { item ->
                    put(JSONObject().apply {
                        put("messageId", item.messageId)
                        put("toolCall", JSONObject(json.encodeToString(item.toolCall)))
                    })
                }
            })
            put("queuedMessages", JSONArray(json.encodeToString(vm.websyncQueuedMessages())))
            put("notes", JSONArray().apply { NotesRepository.notes.value.forEach { put(NotesRepository.toJson(it)) } })
            put("projects", JSONArray().apply {
                IdeDaemonManager.projects.value.forEach { p ->
                    put(JSONObject().put("name", p.name).put("path", p.path))
                }
            })
            put("activeProject", IdeDaemonManager.activeProject.value?.let {
                JSONObject().put("name", it.name).put("path", it.path)
            } ?: JSONObject.NULL)
            put("openTabs", JSONArray().apply {
                IdeDaemonManager.openTabs.value.forEach { t ->
                    put(JSONObject().apply {
                        put("path", t.path)
                        put("name", t.name)
                        put("isModified", t.isModified)
                        put("isDiff", t.isDiff)
                        put("isReadOnly", t.isReadOnly)
                    })
                }
            })
            put("activeTabPath", IdeDaemonManager.activeTabPath.value ?: JSONObject.NULL)
            put("settings", settingsRegistry.exportAllJson())
        }
    }

    override suspend fun handleCommand(action: String, payload: JSONObject): WebSyncServer.CommandResult =
        commandRouter.dispatchSuspend(action, payload)

    override fun onClientConnected(client: WebSyncServer.WsClient) {
        val helloAck = JSONObject().apply {
            put("type", "hello_ack")
            put("seq", seqCounter.get())
            put("phoneName", PcConnect.phoneName())
            put("protocolVersion", 1)
        }
        client.sendText(helloAck.toString())
        scope.launch {
            val snap = runCatching { buildSnapshotJson() }.getOrDefault(
                JSONObject().apply {
                    put("type", "snapshot")
                    put("seq", seqCounter.get())
                    put("conversationError", "Snapshot build failed")
                }
            )
            client.sendText(snap.toString())
        }
    }

    override fun onClientDisconnected(client: WebSyncServer.WsClient) = Unit

    override fun onClientMessage(client: WebSyncServer.WsClient, text: String) {
        val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
        when (msg.optString("type")) {
            "ping" -> {
                client.sendText(JSONObject().put("type", "pong").toString())
            }
            "hello" -> {
                val lastSeq = msg.optLong("lastSeq", 0L)
                val replayed = if (lastSeq > 0L) replayEventsSince(lastSeq) else null
                if (replayed != null) {
                    replayed.forEach { client.sendText(it) }
                } else {
                    scope.launch {
                        val snap = runCatching { buildSnapshotJson() }.getOrDefault(
                            JSONObject().apply {
                                put("type", "snapshot")
                                put("seq", seqCounter.get())
                                put("conversationError", "Snapshot build failed")
                            }
                        )
                        client.sendText(snap.toString())
                    }
                }
            }
            "cmd" -> {
                val reqId = msg.optString("reqId")
                val action = msg.optString("action")
                val payload = msg.optJSONObject("payload") ?: JSONObject()
                scope.launch(Dispatchers.IO) {
                    val res = runCatching {
                        commandRouter.dispatchSuspend(action, payload)
                    }.getOrElse { e ->
                        WebSyncServer.CommandResult(false, e.message ?: "Command failed")
                    }
                    val ack = JSONObject().apply {
                        put("type", "ack")
                        put("reqId", reqId)
                        put("ok", res.ok)
                        if (res.error != null) put("error", res.error)
                        if (res.data != null) put("data", res.data)
                    }
                    client.sendText(ack.toString())
                }
            }
        }
    }

    private fun replayEventsSince(lastSeq: Long): List<String>? {
        val currentSeq = seqCounter.get()
        if (lastSeq > currentSeq) return null
        if (lastSeq == currentSeq) return emptyList()
        synchronized(eventBufferLock) {
            val oldest = eventBuffer.firstOrNull()?.first ?: return null
            if (lastSeq + 1 < oldest) return null
            return eventBuffer.filter { it.first > lastSeq }.map { it.second }
        }
    }

    private fun broadcastEvent(topic: String, payload: JSONObject) {
        if (server.activeClientCount.value == 0) return
        val seq = seqCounter.incrementAndGet()
        val envelope = JSONObject().apply {
            put("type", "event")
            put("seq", seq)
            put("topic", topic)
            put("payload", payload)
        }
        val raw = envelope.toString()
        synchronized(eventBufferLock) {
            if (eventBuffer.size >= 200) eventBuffer.removeFirst()
            eventBuffer.addLast(seq to raw)
        }
        server.broadcastText(raw)
    }
}
