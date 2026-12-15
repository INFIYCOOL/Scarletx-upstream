package ai.antigem.data.agent.jev

import org.json.JSONArray
import org.json.JSONObject

/**
 * JevResult - the one place that reads what a Jev call returned.
 *
 * Every Jev tool answers in the MCP envelope JevMcp.ok()/err() builds:
 *   { "content": [ { "type": "text", "text": "<json>" } ] }        (or { "isError": true, ... })
 * and the inner json differs per tool (probability_yes, answers, results, choice, score ...).
 * Backends used to guess those keys on the envelope itself (always wrong), so every result was
 * shown as "not confident" and thrown away. This unwraps the envelope once and reads the real shapes.
 */
object JevResult {

    /** The text of an error envelope, or null when [result] is not an error. */
    fun errorText(result: JSONObject?): String? {
        if (result == null || !result.optBoolean("isError", false)) return null
        return contentText(result) ?: "Jev error"
    }

    /** The first text of the content array (the tool's answer json, pretty printed, or an error message). */
    fun contentText(result: JSONObject?): String? {
        val arr = result?.optJSONArray("content") ?: return null
        for (i in 0 until arr.length()) {
            val part = arr.optJSONObject(i) ?: continue
            if (part.optString("type") == "text") {
                val text = part.optString("text", "")
                if (text.isNotBlank()) return text
            }
        }
        return null
    }

    /** The tool's answer as a JSON object: the parsed content text when it is json, else the envelope itself. */
    fun unwrap(result: JSONObject?): JSONObject {
        if (result == null) return JSONObject()
        if (result.has("probability_yes") || result.has("answers") || result.has("results")) return result
        val text = contentText(result) ?: return result
        return runCatching { JSONObject(text) }.getOrElse { JSONObject().put("text", text) }
    }

    /** Every answer object a result holds: top-level answers, a single answer, and each batch item's answers. */
    private fun answerObjects(result: JSONObject): List<JSONObject> {
        val body = unwrap(result)
        val out = mutableListOf<JSONObject>()
        body.optJSONObject("answers")?.let { addAnswers(it, out) }
        body.optJSONObject("answer")?.let { out += it }
        body.optJSONArray("results")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optJSONObject("answers")?.let { addAnswers(it, out) }
            }
        }
        // a bare choice/score answer (jev_choice / jev_rate return the answer object itself)
        if (out.isEmpty() && (body.has("choice") || body.has("score") || body.has("noul"))) out += body
        return out
    }

    private fun addAnswers(answers: JSONObject, out: MutableList<JSONObject>) {
        val keys = answers.keys()
        while (keys.hasNext()) {
            val answer = answers.optJSONObject(keys.next()) ?: continue
            out += answer
        }
    }

    /**
     * True when any answer is confident enough to act on: noul near 1 or 0, or a choice/score confidence
     * above [threshold]. This is the gate backends use to decide whether to act without the main model.
     */
    fun isConfident(result: JSONObject?, threshold: Double = 0.75): Boolean {
        if (result == null || errorText(result) != null) return false
        for (ans in answerObjects(result)) {
            if (ans.has("noul")) {
                val noul = ans.optDouble("noul", -1.0)
                if (noul >= 0.85 || noul <= 0.15) return true
            }
            if (ans.has("confidence") && ans.optDouble("confidence", -1.0) >= threshold) return true
        }
        return false
    }

    /** A short, human-readable line for a result (used by the chat backends' jev toasts). */
    fun summary(result: JSONObject?): String {
        errorText(result)?.let { return "Jev error: $it" }
        val body = unwrap(result)
        body.optDouble("probability_yes", Double.NaN).takeIf { !it.isNaN() }?.let {
            return "Yes: ${fmt(it)}"
        }
        body.optString("choice", "").takeIf { it.isNotBlank() }?.let { choice ->
            val conf = body.optDouble("confidence", Double.NaN)
            return if (conf.isNaN()) "Choice: $choice" else "Choice: $choice (${fmt(conf)})"
        }
        body.optDouble("score", Double.NaN).takeIf { !it.isNaN() }?.let {
            return "Score: ${fmt(it)}"
        }
        body.optJSONArray("results")?.let { arr ->
            val ok = (0 until arr.length()).count { arr.optJSONObject(it)?.optBoolean("ok", false) == true }
            return "Batch: $ok / ${arr.length()} done"
        }
        body.optJSONObject("answers")?.let { answers ->
            val parts = answerLines(answers)
            if (parts.isNotEmpty()) return parts.joinToString("; ")
        }
        return contentText(result) ?: body.toString(2)
    }

    private fun answerLines(answers: JSONObject): List<String> {
        val out = mutableListOf<String>()
        val keys = answers.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val ans = answers.optJSONObject(id) ?: continue
            val text = when {
                ans.has("noul") -> "${fmt(ans.optDouble("noul", 0.0))}"
                ans.has("choice") -> ans.optString("choice")
                ans.has("score") -> fmt(ans.optDouble("score", 0.0))
                else -> continue
            }
            out += "$id=$text"
        }
        return out
    }

    /** Convenience for the batch tool: the per-item answer objects, in the order jev returned them. */
    fun batchItems(result: JSONObject?): JSONArray = unwrap(result).optJSONArray("results") ?: JSONArray()

    /** Two decimals, always with a dot (the text must not change with the device's locale). */
    private fun fmt(value: Double): String = String.format(java.util.Locale.US, "%.2f", value)
}
