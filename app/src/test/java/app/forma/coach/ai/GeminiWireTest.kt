package app.forma.coach.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The JSON the app sends to and reads from Gemini's generateContent, checked without a network. */
class GeminiWireTest {
    private fun request(
        turns: List<ChatTurn> = listOf(ChatTurn(true, "What is this?")),
        image: ByteArray? = null,
        schema: Map<String, Any?>? = null,
        mode: GeminiSchemaMode = GeminiSchemaMode.FORMAT,
        thinking: String? = null,
        system: String? = "Be brief.",
    ): JsonObject = GeminiWire.request(system, turns, image, schema, mode, thinking)

    private fun JsonObject.parts(turn: Int): JsonArray = getValue("contents").jsonArray[turn].jsonObject.getValue("parts").jsonArray

    @Test
    fun `system instruction and user text go where the API expects them`() {
        val body = request()
        val system = body.getValue("systemInstruction").jsonObject.getValue("parts").jsonArray.single().jsonObject
        assertEquals("Be brief.", system.getValue("text").jsonPrimitive.content)
        val turn = body.getValue("contents").jsonArray.single().jsonObject
        assertEquals("user", turn.getValue("role").jsonPrimitive.content)
        assertEquals("What is this?", body.parts(0).single().jsonObject.getValue("text").jsonPrimitive.content)
        assertFalse("nothing to configure, so no generationConfig", "generationConfig" in body)
    }

    @Test
    fun `a photo is sent as base64 jpeg ahead of the text about it`() {
        val parts = request(image = byteArrayOf(1, 2, 3)).parts(0)
        val inline = parts[0].jsonObject.getValue("inlineData").jsonObject
        assertEquals("image/jpeg", inline.getValue("mimeType").jsonPrimitive.content)
        assertEquals("AQID", inline.getValue("data").jsonPrimitive.content)
        assertEquals("What is this?", parts[1].jsonObject.getValue("text").jsonPrimitive.content)
    }

    @Test
    fun `chat roles are user and model and repeated speakers are merged`() {
        val body = request(
            turns = listOf(ChatTurn(true, "Hi"), ChatTurn(false, "Hello"), ChatTurn(true, "First"), ChatTurn(true, "Second")),
        )
        val contents = body.getValue("contents").jsonArray
        assertEquals(listOf("user", "model", "user"), contents.map { it.jsonObject.getValue("role").jsonPrimitive.content })
        assertEquals(listOf("First", "Second"), body.parts(2).map { it.jsonObject.getValue("text").jsonPrimitive.content })
    }

    @Test
    fun `each schema mode uses its own fields`() {
        val schema = mapOf("type" to "object", "properties" to mapOf("ok" to mapOf("type" to "boolean")))

        val format = request(schema = schema, mode = GeminiSchemaMode.FORMAT).getValue("generationConfig").jsonObject
        val text = format.getValue("responseFormat").jsonObject.getValue("text").jsonObject
        assertEquals("APPLICATION_JSON", text.getValue("mimeType").jsonPrimitive.content)
        assertEquals("object", text.getValue("schema").jsonObject.getValue("type").jsonPrimitive.content)
        assertFalse("responseMimeType" in format)

        val older = request(schema = schema, mode = GeminiSchemaMode.JSON_SCHEMA).getValue("generationConfig").jsonObject
        assertEquals("application/json", older.getValue("responseMimeType").jsonPrimitive.content)
        assertTrue("responseJsonSchema" in older)
        assertFalse("responseFormat" in older)

        val prompt = request(schema = schema, mode = GeminiSchemaMode.PROMPT).getValue("generationConfig").jsonObject
        assertEquals(setOf("responseMimeType"), prompt.keys)
    }

    @Test
    fun `a thinking level is sent only when one is chosen`() {
        val config = request(thinking = "LOW").getValue("generationConfig").jsonObject
        assertEquals("LOW", config.getValue("thinkingConfig").jsonObject.getValue("thinkingLevel").jsonPrimitive.content)
        assertFalse("generationConfig" in request(thinking = null))
    }

    @Test
    fun `reply text leaves out thought summaries`() {
        val reply = GeminiWire.parse(
            """{"candidates":[{"content":{"role":"model","parts":[{"text":"Let me think.","thought":true},{"text":"Hello "},{"text":"there"}]},
               "finishReason":"STOP"}],"usageMetadata":{"totalTokenCount":9}}""",
        )
        assertEquals("Hello there", reply.text)
        assertEquals("STOP", reply.finishReason)
        assertNull(reply.blockReason)
        assertEquals("Hello there", GeminiWire.textOf(reply, structured = false))
    }

    @Test
    fun `a blocked prompt and a filtered reply are refusals`() {
        val blocked = GeminiWire.parse("""{"promptFeedback":{"blockReason":"SAFETY"}}""")
        assertEquals("SAFETY", blocked.blockReason)
        assertThrows(AiException.Refused::class.java) { GeminiWire.textOf(blocked, structured = true) }

        val filtered = GeminiWire.parse("""{"candidates":[{"content":{"parts":[{"text":"Partly"}]},"finishReason":"PROHIBITED_CONTENT"}]}""")
        assertThrows(AiException.Refused::class.java) { GeminiWire.textOf(filtered, structured = false) }
    }

    @Test
    fun `a cut-off reply is unusable as JSON but kept as prose`() {
        val cut = GeminiWire.parse("""{"candidates":[{"content":{"parts":[{"text":"{\"a\":"}]},"finishReason":"MAX_TOKENS"}]}""")
        assertThrows(AiException.BadOutput::class.java) { GeminiWire.textOf(cut, structured = true) }
        assertEquals("{\"a\":", GeminiWire.textOf(cut, structured = false))
    }

    @Test
    fun `an empty reply is reported, not returned`() {
        val empty = GeminiWire.parse("""{"candidates":[{"content":{"parts":[]},"finishReason":"STOP"}]}""")
        assertThrows(AiException.BadOutput::class.java) { GeminiWire.textOf(empty, structured = false) }
    }

    @Test
    fun `errors are read in both shapes the API has used`() {
        val classic = GeminiWire.parseError(429, """{"error":{"code":429,"message":"Quota exceeded","status":"RESOURCE_EXHAUSTED"}}""")
        assertEquals(GeminiError(429, "RESOURCE_EXHAUSTED", "Quota exceeded"), classic)

        val newer = GeminiWire.parseError(400, """{"error":{"code":"invalid_request","message":"Bad field"}}""")
        assertEquals(GeminiError(400, "invalid_request", "Bad field"), newer)

        val notJson = GeminiWire.parseError(502, "<html>Bad gateway</html>")
        assertEquals(502, notJson.httpStatus)
        assertTrue(notJson.toAiException() is AiException.Overloaded)
    }

    @Test
    fun `an error inside a streamed event is surfaced with its status`() {
        val event = GeminiWire.parse("""{"error":{"code":503,"message":"The model is overloaded.","status":"UNAVAILABLE"}}""")
        assertEquals(503, event.error?.httpStatus)
        assertThrows(AiException.Overloaded::class.java) { GeminiWire.textOf(event, structured = false) }
    }

    @Test
    fun `HTTP statuses map to the messages the user should see`() {
        fun kind(status: Int, message: String = "") = GeminiError(status, "", message).toAiException()
        assertTrue(kind(400, "API key not valid. Please pass a valid API key.") is AiException.Auth)
        assertTrue(kind(401) is AiException.Auth)
        assertTrue(kind(403, "Method doesn't allow unregistered callers. Please use API Key.") is AiException.Auth)
        assertTrue(kind(403, "Verification required") is AiException.Api)
        assertTrue(kind(402) is AiException.Billing)
        assertTrue(kind(404) is AiException.Api)
        assertTrue(kind(429) is AiException.RateLimited)
        assertTrue(kind(503) is AiException.Overloaded)
        assertTrue(kind(400, "Unknown name \"responseFormat\"") is AiException.Api)
    }

    @Test
    fun `JSON is pulled out of a fenced or chatty reply`() {
        assertEquals("""{"a":{"b":1}}""", extractJsonObject("Sure!\n```json\n{\"a\":{\"b\":1}}\n```\nHope that helps."))
        assertEquals("""{"a":1}""", extractJsonObject("""{"a":1}"""))
        assertNull(extractJsonObject("no object here"))
        assertNull(extractJsonObject("} backwards {"))
    }

    @Test
    fun `the outline of every schema is valid JSON with every key`() {
        for (schema in listOf(Schemas.meal, Schemas.workout, Schemas.swap, Schemas.debrief)) {
            val outline = Json.parseToJsonElement(schemaOutline(schema)).jsonObject
            @Suppress("UNCHECKED_CAST")
            assertEquals((schema["properties"] as Map<String, Any?>).keys, outline.keys)
        }
        val item = Json.parseToJsonElement(schemaOutline(Schemas.meal)).jsonObject.getValue("items").jsonArray.single().jsonObject
        assertTrue("calories" in item.getValue("nutrients").jsonObject)
        assertEquals("0", item.getValue("grams").toString())
        // Enums are shown as their choices, so a model without schema enforcement knows the options.
        assertTrue("|" in Json.parseToJsonElement(schemaOutline(Schemas.meal)).jsonObject.getValue("confidence").jsonPrimitive.content)
    }
}
