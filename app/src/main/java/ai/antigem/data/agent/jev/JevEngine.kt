package ai.antigem.data.agent.jev

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import ai.antigem.data.jev.JevMcp

/**
 * JevEngine - Native Type 1 (System One) decision engine for AGY Hub.
 *
 * Wraps JevMcp.call() directly in-process: no MCP, no JSON-RPC, no HTTP framing,
 * no port binding. Agents call Jev as a native tool through the orchestrator.
 *
 * Jev is designed for fast, deterministic decisions:
 * - jev_yes_no: either/or judgments with probability (0 to 1)
 * - jev_choice: pick one option from a defined set
 * - jev_rate: rate along ordered levels
 * - jev_ask: evaluate multiple typed questions in one call
 * - jev_batch: evaluate arrays of items with bounded concurrency
 *
 * Confidence gating: auto-act when confidence >= 0.75 (noul >= 0.85 / <= 0.15).
 * Escalate borderline items to the main agent.
 */
object JevEngine {

    /** The MCP server name jev is registered under (AndroidLocalBridgeServer's JEV_MCP_NAME is the same). */
    const val MCP_NAME = "jev_mcp"

    /** The preset tile's title and subtitle in every agent's MCP settings. */
    const val PRESET_NAME = "Jev"
    const val PRESET_SUBTITLE = "Fast batch triage, tagging and scoring decisions"

    /** Whether Jev is available (network reachable, not rate-limited). */
    var isAvailable: Boolean = true

    /** Consecutive failed calls; after [UNAVAILABLE_AFTER] the engine is marked unavailable until a health check passes. */
    private var consecutiveFailures: Int = 0
    private const val UNAVAILABLE_AFTER = 3

    /** Last Jev call latency in milliseconds, for observability. */
    var lastLatencyMs: Long = 0

    /** Total Jev calls made this session. */
    var callCount: Long = 0

    /** Total Jev calls that succeeded. */
    var successCount: Long = 0

    /**
     * Check if Jev endpoint is reachable.
     */
    suspend fun health(): JSONObject = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val result = JevMcp.call("jev_health", JSONObject())
            lastLatencyMs = System.currentTimeMillis() - start
            isAvailable = true
            consecutiveFailures = 0
            successCount++
            Log.d("Jev", "health ok (${lastLatencyMs}ms)")
            result
        } catch (e: Exception) {
            isAvailable = false
            lastLatencyMs = System.currentTimeMillis() - start
            Log.w("Jev", "health failed: ${e.message}")
            JevMcp.err(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Ask Jev a yes/no question about some state.
     * Returns probability_yes (0 to 1).
     *
     * @param state Context to judge (string, object, or array of facts)
     * @param question The yes/no question
     * @param yesMeans Optional: what "yes" means
     * @param noMeans Optional: what "no" means
     * @param model Optional model override
     */
    suspend fun yesNo(
        state: Any,
        question: String,
        yesMeans: String? = null,
        noMeans: String? = null,
        model: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val args = JSONObject().apply {
            put("state", state)
            put("question", question)
            yesMeans?.let { put("yes_means", it) }
            noMeans?.let { put("no_means", it) }
            model?.let { put("model", it) }
        }
        call("jev_yes_no", args)
    }

    /**
     * Ask Jev to pick one option from a defined set.
     * Returns the chosen option with probabilities and confidence.
     *
     * @param state Context to decide from
     * @param question What to decide
     * @param options Candidate options (2 to 255)
     * @param descriptions Optional option -> rubric mapping
     * @param model Optional model override
     */
    suspend fun choice(
        state: Any,
        question: String,
        options: List<String>,
        descriptions: Map<String, String>? = null,
        model: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val args = JSONObject().apply {
            put("state", state)
            put("question", question)
            put("options", JSONArray(options))
            descriptions?.let { descs ->
                val dObj = JSONObject()
                descs.forEach { (k, v) -> dObj.put(k, v) }
                put("descriptions", dObj)
            }
            model?.let { put("model", it) }
        }
        call("jev_choice", args)
    }

    /**
     * Ask Jev to rate state along ordered levels.
     * Returns probability-weighted score, level legend, probabilities, confidence.
     *
     * @param state Context to rate
     * @param question What to rate
     * @param levels Ordered levels from lowest to highest (2 to 10)
     * @param model Optional model override
     */
    suspend fun rate(
        state: Any,
        question: String,
        levels: List<String>,
        model: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val args = JSONObject().apply {
            put("state", state)
            put("question", question)
            put("levels", JSONArray(levels))
            model?.let { put("model", it) }
        }
        call("jev_rate", args)
    }

    /**
     * Evaluate one state against multiple typed questions in a single call.
     * Questions map: id -> { type: "noul"|"choice"|"score", instructions, criteria? }
     *
     * @param state Context to judge
     * @param questions Map of question id -> question object
     * @param compact If true, omit full probability distributions
     * @param model Optional model override
     */
    suspend fun ask(
        state: Any,
        questions: Map<String, JSONObject>,
        compact: Boolean = false,
        model: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val qObj = JSONObject()
        questions.forEach { (id, q) -> qObj.put(id, q) }
        val args = JSONObject().apply {
            put("state", state)
            put("questions", qObj)
            put("compact", compact)
            model?.let { put("model", it) }
        }
        call("jev_ask", args)
    }

    /**
     * Evaluate an array of items against the same questions in one call.
     * Ideal for triaging emails, screening CVs, tagging scraped rows.
     *
     * @param items Items to evaluate (1 to 100), each with id and state
     * @param questions Map of question id -> question object
     * @param includeProbabilities If true, include full probability maps
     * @param model Optional model override
     */
    suspend fun batch(
        items: List<JSONObject>,
        questions: Map<String, JSONObject>,
        includeProbabilities: Boolean = false,
        model: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val itemsArray = JSONArray()
        items.forEach { item ->
            itemsArray.put(item)
        }
        val qObj = JSONObject()
        questions.forEach { (id, q) -> qObj.put(id, q) }
        val args = JSONObject().apply {
            put("items", itemsArray)
            put("questions", qObj)
            put("include_probabilities", includeProbabilities)
            model?.let { put("model", it) }
        }
        call("jev_batch", args)
    }

    /**
     * Get Jev tool schemas for injection into agent backends.
     * Returns the raw JSONArray from JevMcp.tools().
     */
    fun getToolSchemas(): JSONArray = JevMcp.tools()

    /**
     * Get Jev tool names for schema injection.
     */
    fun getToolNames(): List<String> {
        val tools = JevMcp.tools()
        return (0 until tools.length()).mapNotNull { i ->
                tools.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
            }
    }

    /**
     * Internal: route a Jev tool call through JevMcp.
     */
    private suspend fun call(toolName: String, args: JSONObject): JSONObject {
        callCount++
        val start = System.currentTimeMillis()
        try {
            val result = JevMcp.call(toolName, args)
            lastLatencyMs = System.currentTimeMillis() - start
            successCount++
            consecutiveFailures = 0
            Log.d("Jev", "$toolName ok (${lastLatencyMs}ms)")
            return result
        } catch (e: Exception) {
            lastLatencyMs = System.currentTimeMillis() - start
            consecutiveFailures++
            if (consecutiveFailures >= UNAVAILABLE_AFTER) isAvailable = false
            Log.w("Jev", "$toolName failed (${consecutiveFailures}x): ${e.message}")
            return JevMcp.err(e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Reset statistics.
     */
    fun resetStats() {
        callCount = 0
        successCount = 0
        lastLatencyMs = 0
    }
}
