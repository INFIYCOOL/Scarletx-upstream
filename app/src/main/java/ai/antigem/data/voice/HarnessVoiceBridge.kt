package ai.antigem.data.voice

import ai.antigem.data.agent.AgentChatBackend
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.data.remote.AgyHubClient
import ai.antigem.domain.model.AgentKind
import ai.antigem.domain.model.MessageRole
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/**
 * Bridges a single active [AgyVoiceCall] session to a non-AGY [AgentChatBackend]
 * (Codex, OpenCode, Claude Code, DeepSeek Harness, or Local).
 *
 * Spoken user prompts go straight to [Target.backend].sendMessage without routing
 * through Jarvis or AGY task tokens. When the backend finishes streaming, a short
 * spoken summary is handed to the shadow AGY chat's PreInvocation relay.
 */
object HarnessVoiceBridge {
    private const val TAG = "HarnessVoiceBridge"
    private const val DUPLICATE_WINDOW_MS = 1_500L
    private const val MAX_SUMMARY_CHARS = 300
    private const val READBACK_PREFIX =
        "Summarize this update aloud to the user in 2 to 3 short sentences without mentioning handoffs: "
    private const val VOICE_PROMPT_SUFFIX =
        "\n\n[Voice call: you are Cleo's brain, the user is speaking to you live. Answer in 1 to 3 short sentences, " +
            "no code blocks, no internal reasoning. End with <voice>the exact short reply Cleo should speak</voice>.]"
    private const val PUSH_TRIGGER = "[voice-bridge] readback ready"
    private const val TRUNCATION_CUE = "Full details are in the chat."
    private const val REPLY_DIR = ".antigem/voice-bridge-ws"

    private val THOUGHT_BLOCK_RE = Regex("<!--\\s*thought(?:\\s*:[^>]*)?-->[\\s\\S]*?<!--\\s*/thought\\s*-->", RegexOption.IGNORE_CASE)
    private val DETAILS_BLOCK_RE = Regex("<details\\b[\\s\\S]*?</details>", RegexOption.IGNORE_CASE)
    private val HTML_COMMENT_RE = Regex("<!--[\\s\\S]*?-->")
    private val FENCED_CODE_RE = Regex("```[\\s\\S]*?```")
    private val INLINE_CODE_RE = Regex("`([^`]+)`")
    private val MARKDOWN_HEADER_RE = Regex("(?m)^\\s{0,3}#{1,6}\\s+")
    private val MARKDOWN_LINK_RE = Regex("\\[([^\\]]+)]\\([^)]+\\)")
    private val URL_RE = Regex("https?://\\S+")
    private val TABLE_SEP_RE = Regex("(?m)^\\s*\\|?[\\s:-]+\\|[\\s|:-]*$")
    private val UNIX_PATH_RE = Regex("(?:/[\\w.\\-]+){2,}")
    private val WHITESPACE_RE = Regex("\\s+")
    private val VOICE_BLOCK_RE = Regex("<voice>([\\s\\S]*?)</voice>", RegexOption.IGNORE_CASE)
    private val READBACK_REQUEST_RE = Regex(
        "(?i)\\b(read|say|speak|repeat)\\b[^.]{0,40}\\b(aloud|again|that|previous|last|answer)\\b" +
            "|\\bwhat did (the|your) model say\\b"
    )

    data class Target(
        val agent: AgentKind,
        val chatId: String,
        val workspaceUri: String,
        val backend: AgentChatBackend
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _activeTarget = MutableStateFlow<Target?>(null)
    val activeTarget: StateFlow<Target?> = _activeTarget.asStateFlow()

    private var bridgeJob: Job? = null
    private var gatePollJob: Job? = null
    private var lastPromptText: String = ""
    private var lastPromptAtMs: Long = 0L
    private var lastSpokenMessageId: String? = null
    private var lastSpokenSummary: String? = null
    private var wasStreaming: Boolean = false

    /** Prompts already handed to the harness, oldest first, so a finished reply can name the turn it answers. */
    private val pendingPrompts = ArrayDeque<String>()

    @Volatile
    private var shadowCascadeId: String? = null

    @Volatile
    private var shadowHubClient: AgyHubClient? = null

    /** Records the active shadow AGY cascade so finished replies are written for the PreInvocation relay hook. */
    fun setShadowContext(cascadeId: String, hubClient: AgyHubClient) {
        shadowCascadeId = cascadeId.takeIf { it.isNotBlank() }
        shadowHubClient = hubClient
    }

    /** Resolves the real conversation ID so brand-new chats (`codex-new` / `opencode-new`) still match after creation. */
    private fun activeChatId(target: Target): String =
        target.backend.currentConversation.value?.id?.takeIf { it.isNotBlank() } ?: target.chatId

    fun attach(
        agent: AgentKind,
        chatId: String,
        workspaceUri: String,
        backend: AgentChatBackend
    ) {
        detach()
        val target = Target(
            agent = agent,
            chatId = chatId,
            workspaceUri = workspaceUri,
            backend = backend
        )
        _activeTarget.value = target
        lastPromptText = ""
        lastPromptAtMs = 0L
        lastSpokenMessageId = latestAssistantMessage(target)?.id
        wasStreaming = target.backend.isStreaming.value
        synchronized(pendingPrompts) { pendingPrompts.clear() }

        bridgeJob = scope.launch {
            launch { observeUserSpeech(target) }
            launch { observeCompletion(target) }
        }
        Log.i(TAG, "Attached voice bridge to ${agent.name} chat=$chatId")
        AgyVoiceCall.noteBridgeEvent("Bridge target: ${agent.name} (chat ${chatId.take(8)})")
    }

    fun detach() {
        val prev = _activeTarget.value
        bridgeJob?.cancel()
        bridgeJob = null
        gatePollJob?.cancel()
        gatePollJob = null
        _activeTarget.value = null
        lastPromptText = ""
        lastPromptAtMs = 0L
        lastSpokenMessageId = null
        lastSpokenSummary = null
        wasStreaming = false
        synchronized(pendingPrompts) { pendingPrompts.clear() }
        shadowCascadeId = null
        shadowHubClient = null
        if (prev != null) {
            Log.i(TAG, "Detached voice bridge from ${prev.agent.name} chat=${prev.chatId}")
        }
    }

    private suspend fun observeUserSpeech(target: Target) {
        AgyVoiceCall.finalUserSpeech.collect { raw ->
            if (_activeTarget.value?.chatId != target.chatId) return@collect
            val prompt = raw.trim()
            if (prompt.isEmpty() || prompt.startsWith(READBACK_PREFIX)) return@collect

            val now = SystemClock.elapsedRealtime()
            if (prompt == lastPromptText && (now - lastPromptAtMs) < DUPLICATE_WINDOW_MS) {
                return@collect
            }
            lastPromptText = prompt
            lastPromptAtMs = now

            // Barge-in: a finalized utterance cancels the tail of a readback, but the summary is
            // remembered so "read that again" can replay it.
            if (AgyVoiceCall.state.value.agentSpeaking) AgyVoiceCall.stopSpeaking()

            val lastSummary = lastSpokenSummary
            if (lastSummary != null && READBACK_REQUEST_RE.containsMatchIn(prompt)) {
                val shadowId = shadowCascadeId
                val client = shadowHubClient
                if (shadowId != null && client != null &&
                    writeReplyForHook(client, shadowId, prompt, lastSummary)
                ) {
                    AgyVoiceCall.noteBridgeEvent("Bridge: replaying last readback")
                    pushReadbackTurn(client, shadowId)
                    startGatePolling(client, shadowId, target.agent, "")
                }
                return@collect
            }

            // Every utterance is a task for now; Jev gating (task vs trivia) is intentionally removed.
            AgyVoiceCall.closeBridgeAudio()

            runCatching {
                AgyVoiceCall.noteBridgeEvent("Bridge -> ${target.agent.name}: \"${prompt.take(80)}\"")
                AgyVoiceCall.playBridgeAck()
                synchronized(pendingPrompts) { pendingPrompts.addLast(prompt) }
                target.backend.sendMessage(prompt + VOICE_PROMPT_SUFFIX)
            }.onFailure { err ->
                synchronized(pendingPrompts) { pendingPrompts.remove(prompt) }
                Log.w(TAG, "Failed to forward prompt to ${target.agent.name}: ${err.message}")
                AgyVoiceCall.noteBridgeEvent("Bridge -> ${target.agent.name} failed: ${err.message}")
            }
        }
    }

    private suspend fun observeCompletion(target: Target) {
        target.backend.isStreaming.collect { streaming ->
            if (_activeTarget.value?.chatId != target.chatId) return@collect
            val finished = wasStreaming && !streaming
            wasStreaming = streaming
            if (!finished) return@collect

            val message = latestAssistantMessage(target) ?: return@collect
            if (message.id == lastSpokenMessageId) return@collect
            val summary = toSpokenSummary(message.content)
            if (summary.isBlank()) return@collect

            lastSpokenMessageId = message.id
            lastSpokenSummary = summary
            val modelTag = message.modelId?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
            val prompt = synchronized(pendingPrompts) { pendingPrompts.removeFirstOrNull() } ?: lastPromptText
            val shadowId = shadowCascadeId
            val client = shadowHubClient
            if (shadowId != null) migrateShadowKey(target, shadowId)
            val wroteRelay = if (!shadowId.isNullOrBlank() && client != null) {
                writeReplyForHook(client, shadowId, prompt, summary)
            } else {
                false
            }
            if (wroteRelay && shadowId != null && client != null) {
                AgyVoiceCall.noteBridgeEvent("Bridge <- ${target.agent.name}$modelTag: readback written (${summary.length} chars)")
                pushReadbackTurn(client, shadowId)
                startGatePolling(client, shadowId, target.agent, modelTag)
            } else {
                Log.w(TAG, "No shadow voice context, readback skipped for ${target.agent.name}")
                AgyVoiceCall.noteBridgeEvent("Bridge <- ${target.agent.name}$modelTag: readback skipped (no shadow context)")
            }
        }
    }

    private suspend fun writeReplyForHook(
        client: AgyHubClient,
        shadowId: String,
        prompt: String,
        summary: String
    ): Boolean {
        val hub = AuthPreferences.currentHubUrl
        val homeUri = client.getLocalUserInfo(hub).getOrNull()?.second
            ?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: return false
        val now = System.currentTimeMillis()
        val name = "$now-${UUID.randomUUID().toString().take(8)}.json"
        val replyUri = "$homeUri/$REPLY_DIR/reply-$name"
        val payload = JSONObject()
            .put("cascade", shadowId)
            .put("prompt", prompt)
            .put("summary", summary)
            .put("ts", now)
            .toString()
        val b64 = Base64.encodeToString(payload.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return client.writeFile(uri = replyUri, base64Content = b64, overwrite = false, hubUrl = hub).isSuccess
    }

    /**
     * A brand-new harness chat starts under a placeholder id; once the real id exists, move its
     * shadow mapping there so deleting the chat later actually clears it.
     */
    private fun migrateShadowKey(target: Target, shadowId: String) {
        val realId = activeChatId(target)
        if (realId == target.chatId) return
        val hub = AuthPreferences.currentHubUrl
        val entry = AgyVoicePreferences.shadowCascade(hub, target.agent.name, target.chatId) ?: return
        AgyVoicePreferences.putShadowCascade(hub, target.agent.name, realId, shadowId, entry.hookVersion)
        AgyVoicePreferences.clearShadowCascade(hub, target.agent.name, target.chatId)
    }

    /**
     * Wakes the shadow AGY chat so the readback turn happens right away instead of waiting for the
     * user's next utterance. The hook turns the trigger into the pending readback (or terminates).
     */
    private suspend fun pushReadbackTurn(client: AgyHubClient, shadowId: String) {
        val hub = AuthPreferences.currentHubUrl
        val res = runCatching {
            client.sendUserPrompt(cascadeId = shadowId, text = PUSH_TRIGGER, hubUrl = hub)
        }.getOrNull()
        if (res?.isSuccess == true) {
            AgyVoiceCall.noteBridgeEvent("Bridge: readback turn pushed")
        } else {
            val why = res?.exceptionOrNull()?.message ?: "send failed"
            AgyVoiceCall.noteBridgeEvent("Bridge: readback push failed ($why)")
        }
    }

    /**
     * Waits for the relay hook to pick a readback up (it writes `speaking-<shadowId>.txt` just before
     * injecting it), then opens the audio gate only for that readback and closes it when the voice
     * finishes speaking. A fixed window opened at write time used to expire before the hook ran.
     */
    private fun startGatePolling(client: AgyHubClient, shadowId: String, agent: AgentKind, modelTag: String) {
        gatePollJob?.cancel()
        gatePollJob = scope.launch {
            val hub = AuthPreferences.currentHubUrl
            val homeUri = client.getLocalUserInfo(hub).getOrNull()?.second
                ?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: return@launch
            val markerUri = "$homeUri/$REPLY_DIR/speaking-$shadowId.txt"
            val started = System.currentTimeMillis()
            val pickupDeadline = SystemClock.elapsedRealtime() + 90_000L
            var pickedUp = false
            while (!pickedUp && SystemClock.elapsedRealtime() < pickupDeadline) {
                val markerTs = runCatching {
                    val b64 = client.readFileAsBase64(markerUri, hub).getOrNull() ?: return@runCatching null
                    String(Base64.decode(b64, Base64.NO_WRAP), Charsets.UTF_8).trim().toLongOrNull()
                }.getOrNull()
                if (markerTs != null && markerTs >= started - 2_000L) {
                    pickedUp = true
                } else {
                    delay(500L)
                }
            }
            if (!pickedUp) {
                AgyVoiceCall.noteBridgeEvent("Bridge <- $agent$modelTag: readback not picked up, gate stays closed")
                return@launch
            }
            AgyVoiceCall.openBridgeAudio(120_000L)
            AgyVoiceCall.noteBridgeEvent("Bridge <- $agent$modelTag: gate open (readback started)")
            var spoke = false
            val playDeadline = SystemClock.elapsedRealtime() + 120_000L
            while (SystemClock.elapsedRealtime() < playDeadline) {
                if (AgyVoiceCall.state.value.agentSpeaking) {
                    spoke = true
                } else if (spoke) {
                    break
                }
                delay(250L)
            }
            AgyVoiceCall.closeBridgeAudio()
            AgyVoiceCall.noteBridgeEvent("Bridge <- $agent$modelTag: gate closed")
        }
    }

    private fun latestAssistantMessage(target: Target) =
        activeChatId(target).let { currentId ->
            target.backend.messages.value.lastOrNull {
                it.conversationId == currentId &&
                    it.role == MessageRole.ASSISTANT &&
                    it.author == null &&
                    it.content.isNotBlank()
            }
        }

    internal fun toSpokenSummary(raw: String, maxChars: Int = MAX_SUMMARY_CHARS): String {
        // The harness is asked to end with <voice>...</voice>; when present that block is the only
        // thing Cleo should read. The cap and cleanup below still apply, so a long block cannot leak.
        val voiced = VOICE_BLOCK_RE.findAll(raw).lastOrNull()?.groupValues?.get(1)?.trim()
        val source = if (!voiced.isNullOrBlank()) voiced else raw
        val hadCodeBlock = FENCED_CODE_RE.containsMatchIn(source)
        val cleaned = source
            .replace(THOUGHT_BLOCK_RE, " ")
            .replace(DETAILS_BLOCK_RE, " ")
            .replace(HTML_COMMENT_RE, " ")
            .replace(FENCED_CODE_RE, " ")
            .replace(TABLE_SEP_RE, " ")
            .replace(MARKDOWN_HEADER_RE, "")
            .replace(MARKDOWN_LINK_RE, "$1")
            .replace(URL_RE, "")
            .replace(INLINE_CODE_RE, "$1")
            .replace("|", " ")
            .replace(UNIX_PATH_RE) { match -> match.value.substringAfterLast('/') }
            .replace(WHITESPACE_RE, " ")
            .trim()

        if (cleaned.isBlank()) {
            return if (hadCodeBlock) TRUNCATION_CUE else ""
        }

        val wasTruncated = cleaned.length > maxChars
        val body = if (wasTruncated) {
            val budget = (maxChars - TRUNCATION_CUE.length - 2).coerceAtLeast(1)
            cleaned.take(budget).substringBeforeLast(' ').ifBlank {
                cleaned.take(budget)
            }.trimEnd(',', ';', ':', '-') + "…"
        } else {
            cleaned
        }

        val needsCue = hadCodeBlock || wasTruncated
        return if (needsCue && !body.contains("in the chat", ignoreCase = true)) {
            "$body $TRUNCATION_CUE"
        } else {
            body
        }
    }
}
