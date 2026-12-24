package app.forma.coach.ai

import app.forma.coach.BuildConfig
import app.forma.coach.data.SecureStore
import app.forma.coach.data.SettingsStore
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.BadRequestException
import com.anthropic.errors.NotFoundException
import com.anthropic.errors.OverloadedException
import com.anthropic.errors.PaymentRequiredException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.helpers.BetaMessageAccumulator
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import java.time.Duration
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Claude through the official Anthropic Java SDK with the user's own API key: structured outputs
 * for anything the app parses, and streaming for chat.
 */
internal class ClaudeBackend(private val secure: SecureStore, private val settings: SettingsStore) : AiBackend {
    @Volatile
    private var cachedClient: Pair<String, AnthropicClient>? = null

    /** Set once if the API rejects the fallbacks beta for this key, so later calls skip it. */
    @Volatile
    private var fallbacksRejected = false

    private fun client(): AnthropicClient {
        val key = secure.claude.get() ?: throw AiException.MissingKey(WHO)
        cachedClient?.let { (cachedKey, client) -> if (cachedKey == key) return client }
        val builder = AnthropicOkHttpClient.builder()
            .apiKey(key)
            .timeout(Duration.ofMinutes(5))
            .maxRetries(2)
        // Always empty in release builds; debug builds can point at a local test server.
        if (BuildConfig.API_BASE_URL.isNotEmpty()) builder.baseUrl(BuildConfig.API_BASE_URL)
        val client = builder.build()
        cachedClient = key to client
        return client
    }

    private suspend fun model(): AiModel = aiModel(settings.modelId.first())

    /** Checks the key by looking up the selected model. Makes no billable request. */
    override suspend fun test(): String = guarded {
        val model = model()
        "Connected. ${client().models().retrieve(model.id).displayName()} is ready."
    }

    override suspend fun json(system: String, user: String, imageJpeg: ByteArray?, schema: Map<String, Any?>, effort: Effort): String =
        guarded {
            val model = model()
            // The image goes before the text that talks about it.
            val content = buildList {
                if (imageJpeg != null) {
                    add(
                        BetaContentBlockParam.ofImage(
                            BetaBase64ImageSource.builder()
                                .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                                .data(Base64.getEncoder().encodeToString(imageJpeg))
                                .build(),
                        ),
                    )
                }
                add(BetaContentBlockParam.ofText(user))
            }
            // A schema_enforcement_failed stop means the output never matched the schema; the API's
            // guidance is to discard it and resend, which usually succeeds.
            repeat(2) {
                val message = send(model) { useFallbacks ->
                    baseParams(model, system, effort, schema, useFallbacks)
                        .addUserMessageOfContentBlockParams(content)
                        .build()
                }
                if (message.stopReason().orElse(null) == BetaStopReason.SCHEMA_ENFORCEMENT_FAILED) return@repeat
                checkStop(message)
                return@guarded message.finalText() ?: throw AiException.BadOutput()
            }
            throw AiException.BadOutput()
        }

    override suspend fun text(system: String, user: String, effort: Effort): String = guarded {
        val model = model()
        val message = send(model) { useFallbacks ->
            baseParams(model, system, effort, null, useFallbacks).addUserMessage(user).build()
        }
        checkStop(message)
        message.finalText() ?: throw AiException.BadOutput()
    }

    /** Only text is replayed between turns; Claude's reasoning is not stored, which the API allows. */
    override fun stream(system: String, history: List<ChatTurn>): Flow<String> = channelFlow {
        try {
            val model = model()
            val client = client()
            fun params(useFallbacks: Boolean): MessageCreateParams {
                val builder = baseParams(model, system, Effort.LOW, null, useFallbacks, maxTokens = STREAM_MAX_TOKENS)
                for (turn in history) {
                    if (turn.fromUser) builder.addUserMessage(turn.text) else builder.addAssistantMessage(turn.text)
                }
                return builder.build()
            }

            val useFallbacks = model.serverFallback && !fallbacksRejected
            val response = try {
                client.beta().messages().createStreaming(params(useFallbacks))
            } catch (e: BadRequestException) {
                if (!useFallbacks || !e.mentionsFallbacks()) throw e
                fallbacksRejected = true
                client.beta().messages().createStreaming(params(false))
            }

            // Reading the stream blocks its thread, and Claude can think for a while before the first
            // text arrives. Closing the connection is what makes a cancelled reply stop straight away.
            val closeOnCancel = launch {
                try {
                    awaitCancellation()
                } finally {
                    runCatching { response.close() }
                }
            }

            val accumulator = BetaMessageAccumulator.create()
            response.use { stream ->
                val events = stream.stream().iterator()
                while (events.hasNext()) {
                    ensureActive()
                    val event = events.next()
                    accumulator.accumulate(event)
                    val delta = event.contentBlockDelta().orElse(null)?.delta()?.text()?.orElse(null)?.text()
                    if (!delta.isNullOrEmpty()) send(delta)
                }
            }
            closeOnCancel.cancel()
            ensureActive()
            when (accumulator.message().stopReason().orElse(null)) {
                BetaStopReason.REFUSAL -> throw AiException.Refused(WHO, accumulator.message().refusalExplanation())
                BetaStopReason.MAX_TOKENS -> send(CUT_OFF_NOTE)
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // A stream closed to stop it fails with an I/O error: report the cancellation, not that.
            ensureActive()
            throw e.toAiException()
        }
    }.flowOn(Dispatchers.IO)

    private fun baseParams(
        model: AiModel,
        system: String,
        effort: Effort,
        schema: Map<String, Any?>?,
        useFallbacks: Boolean,
        maxTokens: Long = MAX_TOKENS,
    ): MessageCreateParams.Builder {
        // Thinking is adaptive (and always on) for the models offered here, so it is left unset
        // and depth is steered with effort, which defaults to medium and is set explicitly.
        val output = BetaOutputConfig.builder().effort(
            when (effort) {
                Effort.LOW -> BetaOutputConfig.Effort.LOW
                Effort.MEDIUM -> BetaOutputConfig.Effort.MEDIUM
            },
        )
        if (schema != null) {
            val schemaBuilder = BetaJsonOutputFormat.Schema.builder()
            for ((key, value) in schema) schemaBuilder.putAdditionalProperty(key, JsonValue.from(value))
            output.format(BetaJsonOutputFormat.builder().schema(schemaBuilder.build()).build())
        }
        val builder = MessageCreateParams.builder()
            .model(model.id)
            .maxTokens(maxTokens)
            .system(system)
            .outputConfig(output.build())
        if (useFallbacks) {
            // If a safety classifier declines the request, let the API retry it on another model
            // instead of handing the user a refusal.
            builder.addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01).fallbacksDefault()
        }
        return builder
    }

    private fun send(model: AiModel, build: (useFallbacks: Boolean) -> MessageCreateParams): BetaMessage {
        val client = client()
        val useFallbacks = model.serverFallback && !fallbacksRejected
        return try {
            client.beta().messages().create(build(useFallbacks))
        } catch (e: BadRequestException) {
            if (!useFallbacks || !e.mentionsFallbacks()) throw e
            fallbacksRejected = true
            client.beta().messages().create(build(false))
        }
    }

    private fun checkStop(message: BetaMessage) {
        when (message.stopReason().orElse(null)) {
            BetaStopReason.REFUSAL -> throw AiException.Refused(WHO, message.refusalExplanation())
            BetaStopReason.MAX_TOKENS -> throw AiException.BadOutput("The response was cut off before it finished. Try again.")
            else -> Unit
        }
    }

    private fun BetaMessage.finalText(): String? =
        content().mapNotNull { block -> block.text().orElse(null)?.text() }.lastOrNull()?.takeIf { it.isNotBlank() }

    private fun BetaMessage.refusalExplanation(): String? =
        stopDetails().orElse(null)?.refusal()?.orElse(null)?.explanation()?.orElse(null)

    private fun BadRequestException.mentionsFallbacks(): Boolean {
        val text = apiMessage().orElse(null) ?: message.orEmpty()
        return text.contains("fallback", ignoreCase = true)
    }

    private suspend fun <T> guarded(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw e.toAiException()
        }
    }

    private fun Throwable.toAiException(): AiException = when (this) {
        is AiException -> this
        is UnauthorizedException -> AiException.Auth(WHO, this)
        is PaymentRequiredException -> AiException.Billing(NO_CREDIT, this)
        is PermissionDeniedException -> AiException.Api("This API key isn't allowed to do that. Check its workspace and model access.", this)
        is NotFoundException -> AiException.Api("That model isn't available to this API key. Pick another in Settings.", this)
        is RateLimitException -> AiException.RateLimited(cause = this)
        is OverloadedException -> AiException.Overloaded(WHO, this)
        is BadRequestException -> {
            val detail = apiMessage().orElse(null).orEmpty()
            if (detail.contains("credit balance", ignoreCase = true)) AiException.Billing(NO_CREDIT, this)
            else AiException.Api(detail.ifBlank { "Claude couldn't process that request." }.take(220), this)
        }
        is AnthropicServiceException ->
            if (statusCode() >= 500) AiException.Overloaded(WHO, this)
            else AiException.Api(apiMessage().orElse(null)?.take(220) ?: "Claude returned an error (${statusCode()}).", this)
        is AnthropicIoException -> AiException.Network(WHO, this)
        is AnthropicException -> AiException.Api(message?.take(220) ?: "Something went wrong talking to Claude.", this)
        is java.io.IOException -> AiException.Network(WHO, this)
        else -> AiException.Api(message?.take(220) ?: "Something went wrong.", this)
    }

    private companion object {
        const val WHO = "Claude"
        const val MAX_TOKENS = 16_000L
        const val STREAM_MAX_TOKENS = 32_000L
        const val NO_CREDIT = "Your Claude account has no credit available for this request. Add credit in the Claude Console."
    }
}

internal const val CUT_OFF_NOTE = "\n\n(That reply hit the length limit. Ask me to continue.)"
