package ai.antigem.data.jev

import ai.antigem.data.agent.jev.JevResult
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JevResultTest {

    /** The MCP envelope JevMcp.ok() builds, with [text] as the tool's answer json. */
    private fun envelope(text: String): JSONObject = JSONObject().put(
        "content",
        org.json.JSONArray().put(JSONObject().put("type", "text").put("text", text))
    )

    @Test
    fun unwrapsTheMcpEnvelope() {
        val raw = envelope("""{"model":"jev-1.13-free","answers":{"urgent":{"type":"noul","noul":0.91}}}""")
        val body = JevResult.unwrap(raw)
        assertEquals(0.91, body.getJSONObject("answers").getJSONObject("urgent").getDouble("noul"), 0.0001)
    }

    @Test
    fun confidentWhenNoulIsNearOneOrZero() {
        assertTrue(JevResult.isConfident(envelope("""{"answers":{"q":{"type":"noul","noul":0.92}}}""")))
        assertTrue(JevResult.isConfident(envelope("""{"answers":{"q":{"type":"noul","noul":0.05}}}""")))
        assertFalse(JevResult.isConfident(envelope("""{"answers":{"q":{"type":"noul","noul":0.55}}}""")))
    }

    @Test
    fun confidentWhenChoiceConfidencePassesThreshold() {
        assertTrue(JevResult.isConfident(envelope("""{"answers":{"team":{"type":"choice","choice":"support","confidence":0.88}}}""")))
        assertFalse(JevResult.isConfident(envelope("""{"answers":{"team":{"type":"choice","choice":"support","confidence":0.5}}}""")))
    }

    @Test
    fun batchItemsAreReadFromResults() {
        val raw = envelope(
            """{"results":[{"id":"a","ok":true,"answers":{"urgent":{"type":"noul","noul":0.9}}},{"id":"b","ok":true,"answers":{"urgent":{"type":"noul","noul":0.2}}}]}"""
        )
        assertEquals(2, JevResult.batchItems(raw).length())
        assertTrue(JevResult.isConfident(raw))
    }

    @Test
    fun errorEnvelopeIsNotConfident() {
        val err = JSONObject().put("isError", true)
            .put("content", org.json.JSONArray().put(JSONObject().put("type", "text").put("text", "boom")))
        assertFalse(JevResult.isConfident(err))
        assertEquals("boom", JevResult.errorText(err))
    }

    @Test
    fun summaryShowsTheRealAnswer() {
        assertEquals("Yes: 0.91", JevResult.summary(envelope("""{"probability_yes":0.91}""")))
        assertEquals("Choice: support (0.88)", JevResult.summary(envelope("""{"choice":"support","confidence":0.88}""")))
        assertEquals("Batch: 2 / 2 done", JevResult.summary(envelope("""{"results":[{"ok":true},{"ok":true}]}""")))
    }
}
