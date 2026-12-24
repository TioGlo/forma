package app.forma.coach.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class OnDeviceStatus {
    /** Not asked yet. */
    CHECKING,

    /** This phone doesn't offer Gemini Nano to apps (or hasn't been set up for it yet). */
    UNAVAILABLE,

    /** Supported, but the model has to be downloaded first. */
    DOWNLOADABLE,
    DOWNLOADING,
    READY,
}

/** Bytes of the model fetched so far. [total] is 0 until the phone says how big the download is. */
data class ModelDownload(val done: Long = 0, val total: Long = 0)

/**
 * Gemini Nano on the phone itself, through ML Kit's Prompt API. Nothing leaves the device and
 * nothing is billed, but it only exists on recent flagship phones and the model is far smaller
 * than a cloud one: it has about 4,000 tokens for prompt and reply together and is not held to a
 * schema, so the coach sends it short prompts and reads its JSON leniently.
 */
class OnDeviceAi : AiBackend {
    override val small: Boolean get() = true

    private val _status = MutableStateFlow(OnDeviceStatus.CHECKING)
    val status: StateFlow<OnDeviceStatus> = _status

    private val _download = MutableStateFlow(ModelDownload())
    val download: StateFlow<ModelDownload> = _download

    /** Why the model can't be used, in the phone's own words, when it gave a reason. For Settings. */
    private val _detail = MutableStateFlow<String?>(null)
    val detail: StateFlow<String?> = _detail

    private var startError: Throwable? = null
    private val model: GenerativeModel? by lazy {
        try {
            Generation.getClient()
        } catch (e: Throwable) {
            startError = e
            null
        }
    }

    /** The phone runs one request at a time and answers BUSY to a second. */
    private val oneAtATime = Mutex()

    suspend fun refresh(): OnDeviceStatus {
        val client = model
        var reason: String? = null
        var cause: Throwable? = null
        val found = if (client == null) {
            cause = startError
            reason = describe(startError)
            OnDeviceStatus.UNAVAILABLE
        } else {
            try {
                // A phone without the system service can take its time to say so.
                when (withTimeoutOrNull(10_000) { client.checkStatus() }) {
                    FeatureStatus.AVAILABLE -> OnDeviceStatus.READY
                    FeatureStatus.DOWNLOADABLE -> OnDeviceStatus.DOWNLOADABLE
                    FeatureStatus.DOWNLOADING -> OnDeviceStatus.DOWNLOADING
                    FeatureStatus.UNAVAILABLE -> OnDeviceStatus.UNAVAILABLE
                    null -> {
                        reason = "The phone didn't answer the check in time."
                        OnDeviceStatus.UNAVAILABLE
                    }
                    else -> OnDeviceStatus.UNAVAILABLE
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                cause = e
                reason = describe(e)
                OnDeviceStatus.UNAVAILABLE
            }
        }
        Log.i(TAG, "On-device model: $found" + reason?.let { " ($it)" }.orEmpty(), cause)
        _detail.value = reason
        _status.value = found
        return found
    }

    /** What went wrong, kept short. The phone's error codes are more use here than a friendly sentence. */
    private fun describe(e: Throwable?): String? = when (e) {
        null -> null
        is GenAiException -> "The phone reported error ${e.errorCode}" + e.message?.let { ": ${it.take(160)}" }.orEmpty()
        else -> (e.message ?: e.javaClass.simpleName).take(200)
    }

    /** Fetches the model. Returns when it is ready; throws with a readable reason if it fails. */
    suspend fun downloadModel() {
        val client = model ?: throw AiException.NotReady(NOT_ON_THIS_PHONE)
        _status.value = OnDeviceStatus.DOWNLOADING
        _download.value = ModelDownload()
        try {
            client.download().collect { step ->
                when (step) {
                    is DownloadStatus.DownloadStarted -> _download.value = ModelDownload(0, step.bytesToDownload)
                    is DownloadStatus.DownloadProgress -> _download.value = _download.value.copy(done = step.totalBytesDownloaded)
                    is DownloadStatus.DownloadFailed -> throw step.e
                    else -> Unit // completed
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            refresh()
            throw e.toAiException()
        }
        refresh()
    }

    override suspend fun test(): String {
        val reply = run("Reply with the single word OK.", null)
        return if (reply.isNotBlank()) "Ready. Gemini Nano answered on this phone." else throw AiException.BadOutput()
    }

    override suspend fun json(system: String, user: String, imageJpeg: ByteArray?, schema: Map<String, Any?>, effort: Effort): String {
        // Instructions go in the prompt itself: system instructions need a newer Nano than some phones have.
        val reply = run("$system\n\n$user\n\n${jsonOnlyInstruction(schema)}", imageJpeg)
        return extractJsonObject(reply) ?: throw AiException.BadOutput()
    }

    override suspend fun text(system: String, user: String, effort: Effort): String = run("$system\n\n$user", null)

    override fun stream(system: String, history: List<ChatTurn>): Flow<String> = channelFlow {
        try {
            val client = client()
            // Each request stands alone, so the recent conversation is written out as a transcript.
            val transcript = history.joinToString("\n") { turn -> (if (turn.fromUser) "User: " else "Coach: ") + turn.text }
            val request = request(
                "$system\n\nConversation so far:\n$transcript\n\nWrite the coach's next reply only.", null, replyBudget(client),
            )
            var wrote = false
            oneAtATime.withLock {
                client.generateContentStream(request).collect { chunk ->
                    val piece = chunk.candidates.firstOrNull()?.text
                    if (!piece.isNullOrEmpty()) {
                        wrote = true
                        send(piece)
                    }
                }
            }
            if (!wrote) throw AiException.BadOutput()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw e.toAiException()
        }
    }.flowOn(Dispatchers.Default)

    private suspend fun client(): GenerativeModel {
        val state = if (_status.value == OnDeviceStatus.READY) OnDeviceStatus.READY else refresh()
        val client = model
        if (state == OnDeviceStatus.READY && client != null) return client
        throw AiException.NotReady(
            when (state) {
                OnDeviceStatus.DOWNLOADABLE -> "The on-device model isn't downloaded yet. Download it in Settings."
                OnDeviceStatus.DOWNLOADING -> "The on-device model is still downloading. Try again when it has finished."
                else -> NOT_ON_THIS_PHONE
            },
        )
    }

    /**
     * How many tokens to allow for a reply: half of what the model can hold, so a plan or a meal's
     * JSON isn't cut short by a small default. Null leaves the choice to the phone.
     */
    private suspend fun replyBudget(client: GenerativeModel): Int? {
        budget?.let { return it }
        val limit = try {
            client.getTokenLimit()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return null
        }
        return limit.takeIf { it > 0 }?.let { (it / 2).coerceIn(256, 2048) }.also { budget = it }
    }

    @Volatile
    private var budget: Int? = null

    private fun request(prompt: String, imageJpeg: ByteArray?, maxReplyTokens: Int?): GenerateContentRequest {
        val text = TextPart(prompt)
        val image = imageJpeg?.let(::smallBitmap)?.let(::ImagePart)
        // A low temperature keeps numbers and JSON steady.
        return if (image != null) {
            generateContentRequest(image, text) {
                temperature = 0.2f
                topK = 16
                maxOutputTokens = maxReplyTokens
            }
        } else {
            generateContentRequest(text) {
                temperature = 0.2f
                topK = 16
                maxOutputTokens = maxReplyTokens
            }
        }
    }

    private suspend fun run(prompt: String, imageJpeg: ByteArray?): String = withContext(Dispatchers.Default) {
        try {
            val client = client()
            val budget = replyBudget(client)
            val response = oneAtATime.withLock {
                try {
                    client.generateContent(request(prompt, imageJpeg, budget))
                } catch (e: GenAiException) {
                    // If the phone won't take the request with room reserved for the reply, let it choose.
                    if (budget == null || e.errorCode !in setOf(GenAiException.ErrorCode.REQUEST_TOO_LARGE, GenAiException.ErrorCode.REQUEST_PROCESSING_ERROR)) throw e
                    client.generateContent(request(prompt, imageJpeg, null))
                }
            }
            response.candidates.firstOrNull()?.text?.takeIf { it.isNotBlank() } ?: throw AiException.BadOutput()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw e.toAiException()
        }
    }

    /** The photo at a size that leaves the small model room for its answer. */
    private fun smallBitmap(jpeg: ByteArray): Bitmap? {
        val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return null
        val longEdge = maxOf(decoded.width, decoded.height)
        if (longEdge <= IMAGE_EDGE) return decoded
        val scale = IMAGE_EDGE.toFloat() / longEdge
        return Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
    }

    private fun Throwable.toAiException(): AiException = when (this) {
        is AiException -> this
        is GenAiException -> when (errorCode) {
            GenAiException.ErrorCode.BUSY -> AiException.Overloaded("The on-device model", this)
            GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED ->
                AiException.RateLimited("This phone is limiting on-device AI for now to save battery. Try again later.", this)
            GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED ->
                AiException.Api("On-device AI only runs while the app is open on screen.", this)
            GenAiException.ErrorCode.REQUEST_TOO_LARGE ->
                AiException.Api("That was too much for the on-device model. Try a shorter request.", this)
            GenAiException.ErrorCode.REQUEST_PROCESSING_ERROR,
            GenAiException.ErrorCode.RESPONSE_PROCESSING_ERROR,
            GenAiException.ErrorCode.RESPONSE_GENERATION_ERROR,
            -> AiException.Refused("The on-device model")
            GenAiException.ErrorCode.INVALID_INPUT_IMAGE -> AiException.Api("The on-device model couldn't read that photo.", this)
            GenAiException.ErrorCode.NOT_ENOUGH_DISK_SPACE -> AiException.Api("There isn't enough free storage for the on-device model.", this)
            GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE,
            GenAiException.ErrorCode.AICORE_INCOMPATIBLE,
            -> AiException.Api("On-device AI needs a system update on this phone first.", this)
            GenAiException.ErrorCode.NOT_AVAILABLE,
            GenAiException.ErrorCode.NOT_SUPPORTED,
            GenAiException.ErrorCode.FEATURE_NOT_FOUND,
            -> AiException.NotReady(NOT_ON_THIS_PHONE)
            else -> AiException.Api(message?.take(200) ?: "The on-device model couldn't do that.", this)
        }
        else -> AiException.Api(message?.take(200) ?: "The on-device model couldn't do that.", this)
    }

    private companion object {
        const val TAG = "FormaOnDevice"
        const val IMAGE_EDGE = 768
        const val NOT_ON_THIS_PHONE = "On-device AI isn't available on this phone. Pick another provider in Settings."
    }
}
