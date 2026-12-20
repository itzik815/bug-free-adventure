package app.lifeos

import app.lifeos.ai.AssistantEngine
import app.lifeos.ai.ClaudeDirect
import app.lifeos.domain.Assistant
import app.lifeos.domain.Snapshot
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/** The direct Claude connection, against a local fake of the API (no real key, no network). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ClaudeDirectTest {
    private val server = MockWebServer().apply { start() }
    @After fun stop() = server.shutdown()

    private val snap = Snapshot(Instant.parse("2026-12-20T07:00:00Z"), ZoneId.of("Asia/Jerusalem"),
        emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

    private fun reply(json: String) = JSONObject()
        .put("id", "msg_1").put("type", "message").put("role", "assistant").put("model", ClaudeDirect.MODEL)
        .put("content", org.json.JSONArray().put(JSONObject().put("type", "text").put("text", json)))
        .put("stop_reason", "end_turn").put("stop_sequence", JSONObject.NULL)
        .put("usage", JSONObject().put("input_tokens", 10).put("output_tokens", 10)).toString()

    @Test fun freeHebrewBecomesAProposedTask() = runBlocking {
        val answer = """{"reply":"רשמתי הצעה: לקנות מתנה לאמא מחר בבוקר.","actions":[{"type":"create_task","summary":"משימה: לקנות מתנה לאמא, מחר 09:00","title":"לקנות מתנה לאמא","date":"2026-12-21","time":"09:00","start":"","end":""},{"type":"delete_everything","summary":"x","title":"x","date":"","time":"","start":"","end":""}]}"""
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(reply(answer)))
        val history = listOf(ClaudeDirect.Turn(true, "היי"), ClaudeDirect.Turn(false, "היי! במה לעזור?"))
        val r = ClaudeDirect.ask("sk-ant-test-key-000000000000", "אל תיתן לי לשכוח מחר לקנות מתנה לאמא", snap, history, server.url("/").toString())

        assertEquals("רשמתי הצעה: לקנות מתנה לאמא מחר בבוקר.", r.text)
        assertEquals(1, r.actions.size) // unknown action type dropped
        val a = r.actions.single()
        assertEquals("create_task", a.type)
        assertEquals(mapOf("title" to "לקנות מתנה לאמא", "date" to "2026-12-21", "time" to "09:00"), a.payload)

        val req = server.takeRequest()
        assertEquals("/v1/messages", req.path?.substringBefore('?'))
        assertEquals("Bearer sk-ant-test-key-000000000000", req.getHeader("Authorization"))
        assertTrue(req.getHeader("anthropic-beta")!!.contains("server-side-fallback-2026-07-01"))
        val body = JSONObject(req.body.readUtf8())
        assertEquals(ClaudeDirect.MODEL, body.getString("model"))
        assertEquals("default", body.get("fallbacks"))
        assertEquals("low", body.getJSONObject("output_config").getString("effort"))
        assertEquals("json_schema", body.getJSONObject("output_config").getJSONObject("format").getString("type"))
        val msgs = body.getJSONArray("messages")
        assertEquals(3, msgs.length()) // 2 history turns + the new one
        val last = msgs.getJSONObject(2).toString()
        assertTrue(last.contains("אל תיתן לי לשכוח"))
        assertTrue("local time sent: $last", last.contains("2026-12-20T09:00"))
    }

    @Test fun badKeyGivesHebrewMessage() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setHeader("Content-Type", "application/json")
            .setBody("""{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}"""))
        try {
            ClaudeDirect.ask("sk-ant-bad-000000000000000000", "שלום", snap, emptyList(), server.url("/").toString())
            fail("expected failure")
        } catch (e: ClaudeDirect.Failure) {
            assertTrue(e.message!!.contains("מפתח"))
        }
    }

    @Test fun localModeUnderstandsMoreAndDoesNotRepeatHelp() {
        assertEquals("create_task", Assistant.respond("לקנות חלב מחר", snap).actions.single().type)
        assertEquals("לקנות חלב", Assistant.respond("אני צריך לקנות חלב מחר", snap).actions.single().payload["title"])
        val first = AssistantEngine.local("מה מזג האוויר", snap, emptyList())
        assertEquals(Assistant.HELP, first.text)
        val second = AssistantEngine.local("ספר לי בדיחה", snap, listOf(ClaudeDirect.Turn(true, "מה מזג האוויר"), ClaudeDirect.Turn(false, first.text)))
        assertFalse(second.text == Assistant.HELP)
        assertTrue(second.text.contains("ספר לי בדיחה"))
        assertTrue(second.text.contains("Claude"))
    }
}
