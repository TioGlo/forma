package app.forma.coach.ai

import app.forma.coach.BuildConfig
import app.forma.coach.data.SecureStore
import app.forma.coach.data.SettingsStore
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** The ways the Gemini API has taken a response schema, newest first. The backend steps down on a 400. */
internal enum class GeminiSchemaMode {
    /** generationConfig.responseFormat.text.schema: the form Google's REST guide documents today. */
    FORMAT,

    /** generationConfig.responseMimeType plus responseJsonSchema: the form before it. */
    JSON_SCHEMA,

    /** JSON output asked for by MIME type only, with the shape described in the prompt. */
    PROMPT,
}

internal data class GeminiReply(val text: String, val finishReason: String?, val blockReason: String?, val error: GeminiError?)

internal data class GeminiError(val httpStatus: Int, val status: String, val message: String) {
    fun toAiException(): AiException {
        val text = message.lowercase()
        val aboutKey = "api key" in text || "api_key" in text
        return when {
            httpStatus == 401 || (aboutKey && httpStatus in setOf(400, 403)) -> AiException.Auth(WHO)
            httpStatus == 402 ->
                AiException.Billing("Your Google AI account has no credit for this request. Check billing in Google AI Studio.")
            httpStatus == 403 -> AiException.Api("Google didn't allow that with this key: ${message.take(180)}")
            httpStatus == 404 -> AiException.Api("That Gemini model isn't available to this key. Pick another in Settings.")
            httpStatus == 429 -> AiException.RateLimited(
                "You've reached Gemini's limit for now. The free tier allows only so many requests a minute and a day. " +
                    "Wait a little and try again.",
            )
            httpStatus >= 500 -> AiException.Overloaded(WHO)
            else -> AiException.Api(message.ifBlank { "Gemini couldn't process that request ($httpStatus)." }.take(220))
        }
    }

    private companion object {
        const val WHO = "Gemini"
    }
}

/** The JSON that goes to and comes back from generateContent, kept free of Android so it can be unit tested. */
internal object GeminiWire {
    private val json = Json { ignoreUnknownKeys = true }

    /** Finish reasons that mean Google's filters stopped the reply. */
    val refusals = setOf(
        "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "IMAGE_SAFETY", "IMAGE_PROHIBITED_CONTENT", "IMAGE_RECITATION",
    )

    fun request(
        system: String?,
        turns: List<ChatTurn>,
        imageJpeg: ByteArray?,
        schema: Map<String, Any?>?,
        schemaMode: GeminiSchemaMode,
        thinkingLevel: String?,
    ): JsonObject = buildJsonObject {
        if (!system.isNullOrBlank()) {
            putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", system) } } }
        }
        // One entry per speaker change: a reply the user stopped can leave two user messages in a row.
        val merged = mutableListOf<Pair<Boolean, MutableList<String>>>()
        for (turn in turns) {
            if (merged.lastOrNull()?.first == turn.fromUser) merged.last().second += turn.text
            else merged += turn.fromUser to mutableListOf(turn.text)
        }
        putJsonArray("contents") {
            merged.forEachIndexed { index, (fromUser, texts) ->
                addJsonObject {
                    put("role", if (fromUser) "user" else "model")
                    putJsonArray("parts") {
                        // The image belongs to the newest message and goes ahead of the text about it.
                        if (imageJpeg != null && index == merged.lastIndex) {
                            addJsonObject {
                                putJsonObject("inlineData") {
                                    put("mimeType", "image/jpeg")
                                    put("data", Base64.getEncoder().encodeToString(imageJpeg))
                                }
                            }
                        }
                        texts.forEach { text -> addJsonObject { put("text", text) } }
                    }
                }
            }
        }
        val config = buildJsonObject {
            if (schema != null) {
                when (schemaMode) {
                    GeminiSchemaMode.FORMAT -> putJsonObject("responseFormat") {
                        putJsonObject("text") {
                            put("mimeType", "APPLICATION_JSON")
                            put("schema", schema.toJsonElement())
                        }
                    }
                    GeminiSchemaMode.JSON_SCHEMA -> {
                        put("responseMimeType", "application/json")
                        put("responseJsonSchema", schema.toJsonElement())
                    }
                    GeminiSchemaMode.PROMPT -> put("responseMimeType", "application/json")
                }
            }
            if (thinkingLevel != null) putJsonObject("thinkingConfig") { put("thinkingLevel", thinkingLevel) }
        }
        if (config.isNotEmpty()) put("generationConfig", config)
    }

    /** Reads one response body, or one event of a streamed response. Thought summaries are left out. */
    fun parse(body: String): GeminiReply {
        val root = json.parseToJsonElement(body) as? JsonObject ?: return GeminiReply("", null, null, null)
        val error = (root["error"] as? JsonObject)?.let { errorOf(0, it) }
        val candidate = (root["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject
        val parts = (candidate?.get("content") as? JsonObject)?.get("parts") as? JsonArray
        val text = parts.orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { (it["thought"] as? JsonPrimitive)?.booleanOrNull != true }
            .mapNotNull { (it["text"] as? JsonPrimitive)?.contentOrNull }
            .joinToString("")
        return GeminiReply(
            text = text,
            finishReason = (candidate?.get("finishReason") as? JsonPrimitive)?.contentOrNull,
            blockReason = ((root["promptFeedback"] as? JsonObject)?.get("blockReason") as? JsonPrimitive)?.contentOrNull,
            error = error,
        )
    }

    /** Reads an error body. The API has used both a numeric code with a status and a single text code. */
    fun parseError(httpStatus: Int, body: String): GeminiError {
        val error = runCatching { (json.parseToJsonElement(body) as? JsonObject)?.get("error") as? JsonObject }.getOrNull()
        return if (error != null) errorOf(httpStatus, error) else GeminiError(httpStatus, "", body.trim().take(300))
    }

    private fun errorOf(httpStatus: Int, error: JsonObject): GeminiError {
        val code = error["code"] as? JsonPrimitive
        val status = (error["status"] as? JsonPrimitive)?.contentOrNull ?: code?.takeIf { it.isString }?.content.orEmpty()
        val numeric = code?.takeIf { !it.isString }?.content?.toIntOrNull()
        return GeminiError(
            httpStatus = if (httpStatus > 0) httpStatus else numeric ?: 500,
            status = status,
            message = (error["message"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        )
    }

    /** The usable text of a finished reply, or the reason there is none. */
    fun textOf(reply: GeminiReply, structured: Boolean): String {
        reply.error?.let { throw it.toAiException() }
        if (reply.finishReason in refusals || (reply.blockReason != null && reply.text.isBlank())) throw AiException.Refused("Gemini")
        if (structured && reply.finishReason == "MAX_TOKENS") {
            throw AiException.BadOutput("The response was cut off before it finished. Try again.")
        }
        return reply.text.takeIf { it.isNotBlank() } ?: throw AiException.BadOutput()
    }
}

/** Added to the prompt for a model that is asked for JSON but can't be given the schema itself. */
internal fun jsonOnlyInstruction(schema: Map<String, Any?>): String =
    "Reply with one JSON object and nothing else, with no code fence and no commentary, in exactly this shape " +
        "(keep every key, and replace the placeholder values with real ones):\n" + schemaOutline(schema)

private class GeminiHttpException(val error: GeminiError) : IOException(error.message)

/**
 * Google's Gemini API over REST with a key from Google AI Studio. There is no SDK here on purpose:
 * the app needs three calls, and Google's mobile SDKs want a Firebase project that a key typed
 * into the app doesn't have.
 */
internal class GeminiBackend(private val secure: SecureStore, private val settings: SettingsStore) : AiBackend {
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .build()
    }

    // Always the real API in release builds; debug builds can point at a local test server.
    private val baseUrl = BuildConfig.API_BASE_URL.ifEmpty { "https://generativelanguage.googleapis.com" }.trimEnd('/')

    /** How this API version takes a schema, learned from its answers and remembered while the app runs. */
    @Volatile
    private var schemaMode = GeminiSchemaMode.FORMAT

    /** Models that turned down a thinking level, so it isn't sent to them again. */
    private val noThinking = ConcurrentHashMap.newKeySet<String>()

    private fun key(): String = secure.gemini.get() ?: throw AiException.MissingKey(WHO)

    private suspend fun model(): GeminiModel = geminiModel(settings.geminiModelId.first())

    private fun thinkingLevel(model: GeminiModel, effort: Effort): String? {
        val wanted = if (effort == Effort.MEDIUM) "MEDIUM" else "LOW"
        return wanted.takeIf { it in model.thinkingLevels && model.id !in noThinking }
    }

    /** Sends one small real request: listing models would only prove the key exists, not that it can generate. */
    override suspend fun test(): String {
        val model = model()
        val reply = generate(null, listOf(ChatTurn(true, "Reply with the single word OK.")), null, null, Effort.LOW)
        GeminiWire.textOf(reply, structured = false)
        return "Connected. ${model.label} answered."
    }

    override suspend fun json(system: String, user: String, imageJpeg: ByteArray?, schema: Map<String, Any?>, effort: Effort): String =
        GeminiWire.textOf(generate(system, listOf(ChatTurn(true, user)), imageJpeg, schema, effort), structured = true)

    override suspend fun text(system: String, user: String, effort: Effort): String =
        GeminiWire.textOf(generate(system, listOf(ChatTurn(true, user)), null, null, effort), structured = false)

    private suspend fun generate(
        system: String?,
        turns: List<ChatTurn>,
        imageJpeg: ByteArray?,
        schema: Map<String, Any?>?,
        effort: Effort,
    ): GeminiReply = withContext(Dispatchers.IO) {
        try {
            val model = model()
            val key = key()
            var mode = schemaMode
            var thinking = thinkingLevel(model, effort)
            var retries = 0
            while (true) {
                // With no way to send the schema itself, the shape is spelled out in the instructions.
                val described = schema?.takeIf { mode == GeminiSchemaMode.PROMPT }
                    ?.let { listOfNotNull(system, jsonOnlyInstruction(it)).joinToString("\n\n") }
                val body = GeminiWire.request(
                    system = described ?: system,
                    turns = turns,
                    imageJpeg = imageJpeg,
                    schema = schema,
                    schemaMode = mode,
                    thinkingLevel = thinking,
                )
                try {
                    val response = http.newCall(request(model.id, "generateContent", key, body)).await()
                    val text = response.use { it.body?.string().orEmpty() }
                    if (!response.isSuccessful) throw GeminiHttpException(GeminiWire.parseError(response.code, text))
                    return@withContext GeminiWire.parse(text)
                } catch (e: GeminiHttpException) {
                    val status = e.error.httpStatus
                    val said = e.error.message.lowercase()
                    when {
                        // Each of these changes what is sent, so the loop cannot repeat a request.
                        status == 400 && thinking != null && "thinking" in said -> {
                            noThinking += model.id
                            thinking = null
                        }
                        status == 400 && schema != null && mode == GeminiSchemaMode.FORMAT &&
                            ("responseformat" in said || "response_format" in said) -> {
                            mode = GeminiSchemaMode.JSON_SCHEMA
                            schemaMode = mode
                        }
                        status == 400 && schema != null && mode == GeminiSchemaMode.JSON_SCHEMA &&
                            ("responsejsonschema" in said || "response_json_schema" in said) -> {
                            mode = GeminiSchemaMode.PROMPT
                            schemaMode = mode
                        }
                        // The field is understood but this schema is not: describe the shape in words, this once.
                        status == 400 && schema != null && mode != GeminiSchemaMode.PROMPT && "schema" in said ->
                            mode = GeminiSchemaMode.PROMPT
                        status in setOf(500, 503, 504) && retries < 2 -> {
                            retries++
                            delay(1_000L * retries * retries)
                        }
                        else -> throw e
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            throw AiException.BadOutput()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw e.toAiException()
        }
    }

    override fun stream(system: String, history: List<ChatTurn>): Flow<String> = channelFlow {
        try {
            val model = model()
            val key = key()
            var thinking = thinkingLevel(model, Effort.LOW)
            var response: Response
            while (true) {
                val body = GeminiWire.request(system, history, null, null, schemaMode, thinking)
                response = http.newCall(request(model.id, "streamGenerateContent?alt=sse", key, body)).await()
                if (response.isSuccessful) break
                val error = GeminiWire.parseError(response.code, response.use { it.body?.string().orEmpty() })
                if (error.httpStatus == 400 && thinking != null && "thinking" in error.message.lowercase()) {
                    noThinking += model.id
                    thinking = null
                    continue
                }
                throw GeminiHttpException(error)
            }

            // Reading blocks its thread; closing the connection is what makes a stopped reply stop at once.
            val open = response
            val closeOnCancel = launch {
                try {
                    awaitCancellation()
                } finally {
                    runCatching { open.close() }
                }
            }

            var finish: String? = null
            var blocked: String? = null
            var wrote = false
            open.use { live ->
                val source = live.body?.source() ?: return@use
                while (true) {
                    ensureActive()
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue
                    val event = runCatching { GeminiWire.parse(data) }.getOrNull() ?: continue
                    event.error?.let { throw GeminiHttpException(it) }
                    if (event.text.isNotEmpty()) {
                        wrote = true
                        send(event.text)
                    }
                    event.finishReason?.let { finish = it }
                    event.blockReason?.let { blocked = it }
                }
            }
            closeOnCancel.cancel()
            ensureActive()
            when {
                finish in GeminiWire.refusals || (blocked != null && !wrote) -> throw AiException.Refused(WHO)
                finish == "MAX_TOKENS" -> send(CUT_OFF_NOTE)
                !wrote -> throw AiException.BadOutput()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // A stream closed to stop it fails with an I/O error: report the cancellation, not that.
            ensureActive()
            throw e.toAiException()
        }
    }.flowOn(Dispatchers.IO)

    private fun request(modelId: String, method: String, key: String, body: JsonObject): Request =
        Request.Builder()
            .url("$baseUrl/v1beta/models/$modelId:$method")
            .header("x-goog-api-key", key)
            .post(body.toString().toRequestBody(JSON))
            .build()

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (continuation.isActive) continuation.resume(response) else response.close()
                }
            },
        )
    }

    private fun Throwable.toAiException(): AiException = when (this) {
        is AiException -> this
        is GeminiHttpException -> error.toAiException()
        is IOException -> AiException.Network(WHO, this)
        else -> AiException.Api(message?.take(220) ?: "Something went wrong talking to Gemini.", this)
    }

    private companion object {
        const val WHO = "Gemini"
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
