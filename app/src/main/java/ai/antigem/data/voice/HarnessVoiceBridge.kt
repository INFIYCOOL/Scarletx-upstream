package ai.antigem.data.voice

import ai.antigem.data.agent.AgentChatBackend
import ai.antigem.data.jev.JevMcp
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Bridges a single active [AgyVoiceCall] session to a non-AGY [AgentChatBackend]
 * (Codex, OpenCode, Claude Code, DeepSeek Harness, or Local).
 *
 * Spoken user prompts go straight to [Target.backend].sendMessage without routing
 * through Jarvis or AGY task tokens. When the backend finishes streaming, a short
 * spoken summary is echoed back via [AgyVoiceCall.sendText].
 */
object HarnessVoiceBridge {
    private const val TAG = "HarnessVoiceBridge"
    private const val DUPLICATE_WINDOW_MS = 1_500L
    private const val MAX_SUMMARY_CHARS = 700
    private const val JEV_TIMEOUT_MS = 1_500L
    private const val JEV_ROUTE_THRESHOLD = 0.35
    private const val JEV_ROUTE_QUESTION =
        "Does this request need coding, files, shell commands, project context, or Android device control? Answer no for simple trivia, math, greetings, or chitchat."
    private const val READBACK_PREFIX =
        "Summarize this update aloud to the user in 2 to 3 short sentences without mentioning handoffs: "
    private const val TRUNCATION_CUE = "Full details are in the chat."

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
    private var lastPromptText: String = ""
    private var lastPromptAtMs: Long = 0L
    private var lastSpokenMessageId: String? = null
    private var wasStreaming: Boolean = false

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
        _activeTarget.value = null
        lastPromptText = ""
        lastPromptAtMs = 0L
        lastSpokenMessageId = null
        wasStreaming = false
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

            val shouldRoute = shouldRouteToHarness(target, prompt)
            if (!shouldRoute) {
                AgyVoiceCall.openBridgeAudio()
                AgyVoiceCall.noteBridgeEvent("Bridge (Jev): kept on Gemini -> \"${prompt.take(60)}\"")
                return@collect
            }
            AgyVoiceCall.closeBridgeAudio()

            runCatching {
                AgyVoiceCall.noteBridgeEvent("Bridge -> ${target.agent.name}: \"${prompt.take(80)}\"")
                AgyVoiceCall.playBridgeAck()
                target.backend.sendMessage(prompt)
            }.onFailure { err ->
                Log.w(TAG, "Failed to forward prompt to ${target.agent.name}: ${err.message}")
                AgyVoiceCall.noteBridgeEvent("Bridge -> ${target.agent.name} failed: ${err.message}")
            }
        }
    }

    private suspend fun shouldRouteToHarness(target: Target, prompt: String): Boolean {
        val recent = target.backend.messages.value
            .filter { it.conversationId == target.chatId && it.content.isNotBlank() }
            .takeLast(2)
            .joinToString("\n") { "${it.role.name}: ${it.content.take(160)}" }
        val stateText = if (recent.isNotBlank()) "Recent chat:\n$recent\n\nNew utterance: $prompt" else prompt
        val result = withTimeoutOrNull(JEV_TIMEOUT_MS) {
            runCatching {
                val args = JSONObject()
                    .put("state", stateText)
                    .put("question", JEV_ROUTE_QUESTION)
                JevMcp.call("jev_yes_no", args)
            }.getOrNull()
        } ?: return true // fail open: route to harness if Jev is slow or unreachable

        if (result.optBoolean("isError", false)) return true
        val text = result.optJSONArray("content")
            ?.optJSONObject(0)
            ?.optString("text")
            .orEmpty()
        val prob = runCatching {
            JSONObject(text).optDouble("probability_yes", Double.NaN)
        }.getOrDefault(Double.NaN)
        if (prob.isNaN()) return true
        return prob >= JEV_ROUTE_THRESHOLD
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
            val modelTag = message.modelId?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
            val shadowId = shadowCascadeId
            val client = shadowHubClient
            val wroteRelay = if (!shadowId.isNullOrBlank() && client != null) {
                writeReplyForHook(client, shadowId, summary)
            } else {
                false
            }
            if (wroteRelay) {
                AgyVoiceCall.openBridgeAudio(20_000L)
                AgyVoiceCall.noteBridgeEvent("Bridge <- ${target.agent.name}$modelTag: readback queued (${summary.length} chars)")
            } else {
                val sent = AgyVoiceCall.sendText("$READBACK_PREFIX$summary", forwardToChat = false)
                if (sent) {
                    AgyVoiceCall.noteBridgeEvent("Bridge <- ${target.agent.name}$modelTag: readback (${summary.length} chars)")
                } else {
                    Log.w(TAG, "Voice call not ready to read summary for ${target.agent.name}")
                    AgyVoiceCall.noteBridgeEvent("Bridge <- ${target.agent.name}$modelTag: readback skipped (call not ready)")
                }
            }
        }
    }

    private suspend fun writeReplyForHook(client: AgyHubClient, shadowId: String, summary: String): Boolean {
        val hub = AuthPreferences.currentHubUrl
        val homeUri = client.getLocalUserInfo(hub).getOrNull()?.second
            ?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: return false
        val replyUri = "$homeUri/.antigem/voice-bridge-ws/reply-$shadowId.txt"
        val b64 = Base64.encodeToString(summary.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return client.writeFile(uri = replyUri, base64Content = b64, overwrite = true, hubUrl = hub).isSuccess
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
        val hadCodeBlock = FENCED_CODE_RE.containsMatchIn(raw)
        val cleaned = raw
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
