package app.forma.coach.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Where the app's AI runs. The user picks one in Settings. */
enum class AiProvider(val id: String, val label: String) {
    /** Anthropic's API with the user's own key. */
    CLAUDE("claude", "Claude"),

    /** Google's Gemini API with a key from Google AI Studio, which has a free tier. */
    GEMINI("gemini", "Gemini"),

    /** Gemini Nano running on the phone itself, on the devices that ship it. */
    ON_DEVICE("on_device", "Gemini Nano");

    companion object {
        fun from(id: String?): AiProvider = entries.firstOrNull { it.id == id } ?: CLAUDE
    }
}

/** How hard the model should think: light for chat and short notes, more for meals and plans. */
enum class Effort { LOW, MEDIUM }

data class AiModel(
    val id: String,
    val label: String,
    val blurb: String,
    /** Whether the API can reroute a declined request to another model on its own. */
    val serverFallback: Boolean,
)

val AiModels = listOf(
    AiModel("claude-opus-5-6", "Claude Opus 5.6", "Most capable. Best meal estimates and training plans.", serverFallback = true),
    AiModel("claude-sonnet-5-6", "Claude Sonnet 5.6", "Faster and about half the cost. Still very strong.", serverFallback = true),
    AiModel("claude-haiku-5-5", "Claude Haiku 5.5", "Fastest and by far the cheapest: a small fraction of the cost.", serverFallback = false),
)

fun aiModel(id: String?): AiModel = AiModels.firstOrNull { it.id == id } ?: AiModels.first()

data class GeminiModel(
    val id: String,
    val label: String,
    val blurb: String,
    /** The thinking levels this model accepts, in the API's spelling. Empty when unknown: none is sent. */
    val thinkingLevels: Set<String>,
)

/** Models Google lists with a free tier. Any other model ID can be typed in Settings. */
val GeminiModels = listOf(
    GeminiModel("gemini-3.8-flash", "Gemini 3.8 Flash", "Google's most capable Flash model.", setOf("LOW", "MEDIUM", "HIGH")),
    GeminiModel("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "Built for speed and low cost.", setOf("MINIMAL", "LOW", "MEDIUM", "HIGH")),
    GeminiModel("gemini-helium", "Gemini Helium", "Google's general-purpose model.", setOf("MINIMAL", "LOW", "MEDIUM", "HIGH", "XHIGH")),
)

fun geminiModel(id: String?): GeminiModel {
    val wanted = id?.trim().orEmpty()
    if (wanted.isEmpty()) return GeminiModels.first()
    return GeminiModels.firstOrNull { it.id == wanted } ?: GeminiModel(wanted, wanted, "Custom model ID.", emptySet())
}

/** Failures worded for the person holding the phone. */
sealed class AiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class MissingKey(who: String) : AiException("Add your $who API key in Settings to use the AI features.")
    class NotReady(message: String) : AiException(message)
    class Auth(who: String, cause: Throwable? = null) : AiException("$who didn't accept that API key. Check it in Settings.", cause)
    class Billing(message: String, cause: Throwable? = null) : AiException(message, cause)
    class RateLimited(
        message: String = "Too many requests right now. Give it a moment and try again.",
        cause: Throwable? = null,
    ) : AiException(message, cause)
    class Overloaded(who: String, cause: Throwable? = null) : AiException("$who is busy at the moment. Try again shortly.", cause)
    class Network(who: String, cause: Throwable? = null) : AiException("Couldn't reach $who. Check your connection and try again.", cause)
    class Refused(who: String, detail: String? = null) : AiException(detail?.takeIf { it.isNotBlank() } ?: "$who declined that request.")
    class BadOutput(message: String = "That response didn't come back in a usable form. Try again.") : AiException(message)
    class Api(message: String, cause: Throwable? = null) : AiException(message, cause)
}

data class ChatTurn(val fromUser: Boolean, val text: String)

/**
 * One way of reaching a model. [CoachAi] writes the prompts and decodes the replies; a backend only
 * carries them to its model and back, and turns its own errors into [AiException]s.
 */
interface AiBackend {
    /**
     * True for a model with only a few thousand tokens of room for prompt and reply together.
     * The coach then sends shorter instructions and a cut-down picture of the user.
     */
    val small: Boolean get() = false

    /**
     * Returns the text of a JSON object shaped like [schema]. Backends that can make the model
     * follow a schema do; the rest ask for it in the prompt, so the caller parses leniently.
     */
    suspend fun json(system: String, user: String, imageJpeg: ByteArray?, schema: Map<String, Any?>, effort: Effort): String

    suspend fun text(system: String, user: String, effort: Effort): String

    /** Streams a chat reply as text chunks. [history] ends with the user's newest message. */
    fun stream(system: String, history: List<ChatTurn>): Flow<String>

    /** Proves the provider is usable as configured and returns a short confirmation for the user. */
    suspend fun test(): String
}

// --- JSON helpers shared by the backends ---------------------------------------------------------

/** The app's schemas are plain maps so each SDK can take them; this is the same thing as a JSON tree. */
internal fun Any?.toJsonElement(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is Map<*, *> -> JsonObject(entries.associate { (k, v) -> k.toString() to v.toJsonElement() })
    is Iterable<*> -> JsonArray(map { it.toJsonElement() })
    is Boolean -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    else -> JsonPrimitive(toString())
}

/**
 * Pulls the JSON object out of a reply from a model that was only asked for JSON, not held to it:
 * drops a Markdown code fence and any words around the object.
 */
internal fun extractJsonObject(reply: String): String? {
    val start = reply.indexOf('{')
    val end = reply.lastIndexOf('}')
    return if (start in 0 until end) reply.substring(start, end + 1) else null
}

/**
 * A fill-in-the-blanks outline of [schema] for prompts, for models that can't be given the schema
 * itself: every key, with 0 for numbers, true for booleans, "" for text and the choices for enums.
 */
internal fun schemaOutline(schema: Map<String, Any?>): String = buildString { outline(schema) }

private fun StringBuilder.outline(node: Map<String, Any?>) {
    when (node["type"]) {
        "object" -> {
            append('{')
            val props = node["properties"] as? Map<*, *> ?: emptyMap<Any, Any>()
            props.entries.forEachIndexed { index, (key, value) ->
                if (index > 0) append(',')
                append('"').append(key).append("\":")
                @Suppress("UNCHECKED_CAST")
                outline(value as? Map<String, Any?> ?: emptyMap())
            }
            append('}')
        }
        "array" -> {
            append('[')
            @Suppress("UNCHECKED_CAST")
            outline(node["items"] as? Map<String, Any?> ?: emptyMap())
            append(']')
        }
        "number", "integer" -> append('0')
        "boolean" -> append("true")
        else -> {
            val choices = node["enum"] as? List<*>
            append('"').append(choices?.joinToString("|").orEmpty()).append('"')
        }
    }
}
