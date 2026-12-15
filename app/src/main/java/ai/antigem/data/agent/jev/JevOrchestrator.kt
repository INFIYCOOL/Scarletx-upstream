package ai.antigem.data.agent.jev

import ai.antigem.domain.chat.TrajectoryEngine
import ai.antigem.data.jev.JevMcp
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * JevOrchestrator - Native Type 1 (System One) decision orchestrator for AGY Hub.
 *
 * Integrates Jev directly into the agent orchestrator (TrajectoryEngine) without MCP overhead.
 * Jev tools appear as first-class native tools in the agent's schema, and the orchestrator
 * can auto-route deterministic tasks to Jev without agent intervention.
 *
 * Architecture:
 *   Agent → TrajectoryEngine → JevOrchestrator → JevEngine → Jev API
 *
 * No JSON-RPC, no port binding, no HTTP framing between orchestrator and Jev.
 * Only the final Jev API call goes over HTTP (to opencode.ai/inference/v1/systemone).
 */
class JevOrchestrator private constructor(
    private val engine: TrajectoryEngine,
    private val scope: CoroutineScope
) {

    companion object {
        @Volatile
        private var instance: JevOrchestrator? = null

        fun init(engine: TrajectoryEngine, scope: CoroutineScope): JevOrchestrator {
            return instance ?: synchronized(this) {
                instance ?: JevOrchestrator(engine, scope).also { instance = it }
            }
        }

        fun get(): JevOrchestrator = instance ?: throw IllegalStateException("JevOrchestrator not initialized. Call init() first.")
    }

    /** Whether Jev auto-routing is enabled. */
    var autoRouteEnabled: Boolean = true

    /** Confidence threshold for auto-acting on Jev results (default 0.75). */
    var confidenceThreshold: Double = 0.75

    /**
     * Confidence a routing decision itself needs before jev is tried (default 0.5).
     * Kept separate from [confidenceThreshold]: routing decisions score 0.6-0.8, while auto-acting needs
     * a much higher confidence in jev's answer. Using one threshold for both meant only batch could ever route.
     */
    var routingThreshold: Double = 0.5

    /** Minimum items for automatic jev_batch routing (default 5). */
    var minBatchItems: Int = 5

    /** Whether Jev is currently available. */
    val isAvailable: Boolean
        get() = JevEngine.isAvailable

    /** Jev call statistics. */
    val stats: JevEngineStats
        get() = JevEngineStats(
            callCount = JevEngine.callCount,
            successCount = JevEngine.successCount,
            lastLatencyMs = JevEngine.lastLatencyMs
        )

    /**
     * Get Jev tool schemas for injection into agent backends.
     * Each backend calls this when building its tool list for an agent turn.
     */
    fun getToolSchemas(): JSONArray = JevEngine.getToolSchemas()

    /**
     * Get Jev tool names (e.g. "jev_yes_no", "jev_batch").
     */
    fun getToolNames(): List<String> = JevEngine.getToolNames()

    /**
     * Check if a tool name belongs to Jev.
     */
    fun isJevTool(toolName: String): Boolean = JevToolSchema.isJevTool(toolName)

    /**
     * Strip MCP prefix from a Jev tool name to get the base name.
     * e.g. "mcp__jev_mcp__jev_yes_no" -> "jev_yes_no"
     */
    fun stripMcpPrefix(toolName: String): String = JevToolSchema.stripMcpPrefix(toolName)

    /**
     * Heuristic: should this agent turn use Jev?
     * Called by agent backends before sending a message to determine if Jev
     * should be pre-injected or highlighted in the tool schema.
     *
     * @param userPrompt The user's message
     * @param context Additional context (previous turns, attached files, etc.)
     * @return JevRoutingDecision with recommended tool and reasoning
     */
    suspend fun shouldUseJev(userPrompt: String, context: String = ""): JevRoutingDecision {
        val lower = userPrompt.lowercase()
        val combined = (userPrompt + " " + context).lowercase()

        // Batch signals: multiple items, lists, arrays
        val batchSignals = listOf(
            "list of", "items", "array", "batch", "multiple", "several", "many",
            "all of these", "each of", "every one", "screen", "triage", "tag",
            "classify", "categorize", "label", "tag each", "review each"
        )

        // Yes/no signals: binary judgments
        val yesNoSignals = listOf(
            "should we", "is this", "does this", "is it safe", "is this a",
            "will this", "can this", "should i", "approve", "reject",
            "accept", "decline", "pass", "fail", "valid", "invalid"
        )

        // Choice signals: pick from options
        val choiceSignals = listOf(
            "which", "choose", "pick", "select", "option", "alternative",
            "route to", "assign to", "team should", "best option"
        )

        // Rating signals: scale evaluation
        val ratingSignals = listOf(
            "rate", "score", "how", "frustrated", "satisfied", "urgent",
            "priority", "severity", "importance", "level"
        )

        val hasBatchSignal = batchSignals.any { combined.contains(it) }
        val hasYesNoSignal = yesNoSignals.any { combined.contains(it) }
        val hasChoiceSignal = choiceSignals.any { combined.contains(it) }
        val hasRatingSignal = ratingSignals.any { combined.contains(it) }

        // Count potential list items (comma-separated, numbered, bullet points)
        val potentialItems = userPrompt.split(Regex("[,;•-]|\n")).filter { it.trim().isNotEmpty() }.size
        val isLikelyBatch = potentialItems >= minBatchItems || hasBatchSignal

        return when {
            isLikelyBatch && hasBatchSignal -> JevRoutingDecision(
                shouldUse = true,
                recommendedTool = "jev_batch",
                reasoning = "Multiple items detected - batch classification via jev_batch",
                confidence = 0.8
            )
            hasYesNoSignal -> JevRoutingDecision(
                shouldUse = true,
                recommendedTool = "jev_yes_no",
                reasoning = "Binary judgment detected - yes/no decision via jev_yes_no",
                confidence = 0.7
            )
            hasChoiceSignal -> JevRoutingDecision(
                shouldUse = true,
                recommendedTool = "jev_choice",
                reasoning = "Option selection detected - choice via jev_choice",
                confidence = 0.7
            )
            hasRatingSignal -> JevRoutingDecision(
                shouldUse = true,
                recommendedTool = "jev_rate",
                reasoning = "Scale evaluation detected - rating via jev_rate",
                confidence = 0.6
            )
            else -> JevRoutingDecision(
                shouldUse = false,
                recommendedTool = null,
                reasoning = "No Jev-suitable pattern detected",
                confidence = 0.0
            )
        }
    }

    /**
     * Execute a Jev tool call directly (no MCP overhead).
     * Called by agent backends when the agent invokes a Jev tool.
     *
     * @param toolName The Jev tool name (with or without MCP prefix)
     * @param args The tool arguments as JSONObject
     * @return Jev result as JSONObject
     */
    suspend fun executeJevTool(toolName: String, args: JSONObject): JSONObject {
        val baseName = stripMcpPrefix(toolName)
        return when (baseName) {
            "jev_health" -> JevEngine.health()
            "jev_yes_no" -> {
                val state = args.opt("state") ?: JSONObject()
                val question = args.optString("question", "")
                val yesMeans = args.optString("yes_means", null)
                val noMeans = args.optString("no_means", null)
                val model = args.optString("model", null)
                JevEngine.yesNo(state, question, yesMeans, noMeans, model)
            }
            "jev_choice" -> {
                val state = args.opt("state") ?: JSONObject()
                val question = args.optString("question", "")
                val options = args.optJSONArray("options")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                } ?: emptyList()
                val descriptions = args.optJSONObject("descriptions")?.let { obj ->
                    obj.keys().asSequence().map { key -> key to obj.optString(key) }.toMap()
                } ?: null
                val model = args.optString("model", null)
                JevEngine.choice(state, question, options, descriptions, model)
            }
            "jev_rate" -> {
                val state = args.opt("state") ?: JSONObject()
                val question = args.optString("question", "")
                val levels = args.optJSONArray("levels")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                } ?: emptyList()
                val model = args.optString("model", null)
                JevEngine.rate(state, question, levels, model)
            }
            "jev_ask" -> {
                val state = args.opt("state") ?: JSONObject()
                val questions = args.optJSONObject("questions")?.let { obj ->
                    obj.keys().asSequence().map { key -> key to obj.optJSONObject(key) }.toMap()
                } ?: emptyMap()
                val compact = args.optBoolean("compact", false)
                val model = args.optString("model", null)
                JevEngine.ask(state, questions, compact, model)
            }
            "jev_batch" -> {
                val items = args.optJSONArray("items")?.let { arr ->
                    (0 until arr.length()).map { arr.optJSONObject(it) ?: JSONObject() }
                } ?: emptyList()
                val questions = args.optJSONObject("questions")?.let { obj ->
                    obj.keys().asSequence().map { key -> key to obj.optJSONObject(key) }.toMap()
                } ?: emptyMap()
                val includeProbabilities = args.optBoolean("include_probabilities", false)
                val model = args.optString("model", null)
                JevEngine.batch(items, questions, includeProbabilities, model)
            }
            else -> JevMcp.err("Unknown Jev tool: $toolName")
        }
    }

    /**
     * Auto-route a deterministic task to Jev without agent intervention.
     * Used by TrajectoryEngine when a turn matches Jev's sweet spot.
     *
     * @param userPrompt The user's message
     * @param context Additional context
     * @return JevAutoRouteResult with the Jev result or null if not routed
     */
    suspend fun autoRoute(userPrompt: String, context: String = ""): JevAutoRouteResult? {
        if (!autoRouteEnabled || !isAvailable) return null

        val decision = shouldUseJev(userPrompt, context)
        if (!decision.shouldUse || decision.confidence < routingThreshold) {
            Log.d("Jev", "autoRoute: no route (tool=${decision.recommendedTool}, confidence=${decision.confidence})")
            return null
        }

        val routed = when (decision.recommendedTool) {
            "jev_yes_no" -> {
                // Extract a yes/no question from the prompt
                val question = extractYesNoQuestion(userPrompt)
                if (question.isNotBlank()) {
                    val result = JevEngine.yesNo(userPrompt, question)
                    JevAutoRouteResult(
                        tool = "jev_yes_no",
                        result = result,
                        autoActed = isAutoAct(result),
                        reasoning = decision.reasoning
                    )
                } else null
            }
            "jev_batch" -> {
                // Extract items from the prompt
                val items = extractItems(userPrompt)
                if (items.isNotEmpty()) {
                    val questions = extractQuestions(userPrompt)
                    if (questions.isNotEmpty()) {
                        val result = JevEngine.batch(items, questions)
                        JevAutoRouteResult(
                            tool = "jev_batch",
                            result = result,
                            autoActed = isAutoAct(result),
                            reasoning = decision.reasoning
                        )
                    } else null
                } else null
            }
            "jev_choice" -> null // Requires explicit options - don't auto-route
            "jev_rate" -> null // Requires explicit levels - don't auto-route
            else -> null
        }
        Log.d("Jev", "autoRoute: tool=${decision.recommendedTool} routed=${routed != null} autoActed=${routed?.autoActed}")
        return routed
    }

    /**
     * Check if a Jev result indicates high confidence (auto-act threshold met).
     * Reads the real answer shapes through JevResult (the result is an MCP envelope, not the answers themselves).
     */
    private fun isAutoAct(result: JSONObject): Boolean = JevResult.isConfident(result, confidenceThreshold)

    /**
     * Extract a yes/no question from a user prompt (simple heuristic).
     */
    private fun extractYesNoQuestion(prompt: String): String {
        val lower = prompt.lowercase()
        val markers = listOf("should i", "should we", "is this", "is it", "does this", "can this", "will this")
        for (marker in markers) {
            val idx = lower.indexOf(marker)
            if (idx >= 0) {
                val end = prompt.indexOfAny(charArrayOf('?', '.', '!'), idx + marker.length)
                return if (end > idx) prompt.substring(idx, end + 1) else prompt.substring(idx)
            }
        }
        return ""
    }

    /**
     * Extract potential list items from a prompt (simple heuristic).
     */
    private fun extractItems(prompt: String): List<JSONObject> {
        val items = mutableListOf<JSONObject>()
        val lines = prompt.split("\n").filter { it.trim().isNotEmpty() }
        val numbered = Regex("^\\d+[.)]\\s+(.+)$")
        for ((i, line) in lines.withIndex()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("-") || trimmed.startsWith("•") || trimmed.startsWith("*")) {
                val itemText = trimmed.dropWhile { it == '-' || it == '•' || it == '*' || it == ' ' }.trim()
                if (itemText.isNotEmpty()) {
                    items.add(JSONObject().put("id", "item_$i").put("state", itemText))
                }
            } else {
                // "1. text" / "1) text": the number is a marker, not part of the item
                val m = numbered.find(trimmed)
                if (m != null) {
                    val itemText = m.groupValues[1].trim()
                    if (itemText.isNotEmpty()) {
                        items.add(JSONObject().put("id", "item_$i").put("state", itemText))
                    }
                }
            }
        }
        return items
    }

    /**
     * Extract questions from a prompt for batch evaluation (simple heuristic).
     */
    private fun extractQuestions(prompt: String): Map<String, JSONObject> {
        val questions = mutableMapOf<String, JSONObject>()
        val lower = prompt.lowercase()
        if (lower.contains("urgent") || lower.contains("priority")) {
            questions["urgency"] = JSONObject().put("type", "choice").put("instructions", "Rate urgency").put("criteria", listOf("low", "medium", "high", "critical"))
        }
        if (lower.contains("safe") || lower.contains("risk") || lower.contains("danger")) {
            questions["safety"] = JSONObject().put("type", "choice").put("instructions", "Assess safety").put("criteria", listOf("safe", "caution", "unsafe"))
        }
        if (lower.contains("category") || lower.contains("type") || lower.contains("kind")) {
            questions["category"] = JSONObject().put("type", "choice").put("instructions", "Categorize item").put("criteria", listOf("general", "technical", "billing", "other"))
        }
        return questions
    }
}

/**
 * Result of a Jev routing decision.
 */
data class JevRoutingDecision(
    val shouldUse: Boolean,
    val recommendedTool: String?,
    val reasoning: String,
    val confidence: Double
)

/**
 * Result of an auto-routed Jev call.
 */
data class JevAutoRouteResult(
    val tool: String,
    val result: JSONObject,
    val autoActed: Boolean,
    val reasoning: String
)

/**
 * Jev orchestrator statistics.
 */
data class JevEngineStats(
    val callCount: Long,
    val successCount: Long,
    val lastLatencyMs: Long
)
