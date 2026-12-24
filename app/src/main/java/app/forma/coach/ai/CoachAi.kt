package app.forma.coach.ai

import app.forma.coach.data.AppJson
import app.forma.coach.data.Exercise
import app.forma.coach.data.MealAnalysis
import app.forma.coach.data.MealType
import app.forma.coach.data.SecureStore
import app.forma.coach.data.SettingsStore
import app.forma.coach.data.WorkoutDebrief
import app.forma.coach.data.WorkoutPlan
import app.forma.coach.data.WorkoutRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

@Serializable
internal data class SwapResult(val exercise: Exercise = Exercise(), val why: String = "")

data class ExerciseSwap(val exercise: Exercise, val why: String)

/**
 * Everything the app asks an AI to do. It writes the prompts, attaches what the coach knows about
 * the user, and decodes the replies; the model behind it is whichever provider the user chose:
 * Claude, Gemini's API, or Gemini Nano on the phone.
 */
class CoachAi(
    private val settings: SettingsStore,
    secure: SecureStore,
    private val context: CoachContextBuilder,
    val onDevice: OnDeviceAi,
) {
    private val claude = ClaudeBackend(secure, settings)
    private val gemini = GeminiBackend(secure, settings)

    val provider: Flow<AiProvider> = settings.providerId.map(AiProvider::from).distinctUntilChanged()

    /** Whether the chosen provider has what it needs: a key, or a downloaded on-device model. */
    val ready: Flow<Boolean> = combine(provider, secure.claude.has, secure.gemini.has, onDevice.status) { chosen, claudeKey, geminiKey, device ->
        when (chosen) {
            AiProvider.CLAUDE -> claudeKey
            AiProvider.GEMINI -> geminiKey
            AiProvider.ON_DEVICE -> device == OnDeviceStatus.READY
        }
    }.distinctUntilChanged()

    private suspend fun backend(): AiBackend = when (provider.first()) {
        AiProvider.CLAUDE -> claude
        AiProvider.GEMINI -> gemini
        AiProvider.ON_DEVICE -> onDevice
    }

    // --- Public operations ----------------------------------------------------------------------

    /** Checks the chosen provider end to end and returns a sentence to show the user. */
    suspend fun testConnection(): String = backend().test()

    suspend fun analyzeMeal(photoJpeg: ByteArray?, description: String, mealType: MealType, timeLabel: String): MealAnalysis {
        val ai = backend()
        val text = buildString {
            append("Meal: ${mealType.label}, logged at $timeLabel.\n")
            if (photoJpeg == null) append("There is no photo for this meal, only the description.\n")
            if (description.isBlank()) append("The user gave no description.")
            else append("The user's description: ${description.trim()}")
        }
        return structured(ai, system(ai, Prompts.meal, Prompts.Small.meal), text, photoJpeg, Schemas.meal, Effort.MEDIUM) {
            AppJson.decodeFromString<MealAnalysis>(it)
        }
    }

    suspend fun generateWorkout(request: WorkoutRequest): WorkoutPlan {
        val ai = backend()
        val text = buildString {
            append("Plan today's session.\n")
            append("Type: ${request.type}\n")
            append("Time available: ${request.minutes} minutes\n")
            append("Energy today: ${request.energy}\n")
            append("Focus: ${request.focus}\n")
            if (request.note.isNotBlank()) append("Note from the user: ${request.note.trim()}\n")
        }
        val plan = structured(ai, system(ai, Prompts.workout, Prompts.Small.workout), text, null, Schemas.workout, Effort.MEDIUM) {
            AppJson.decodeFromString<WorkoutPlan>(it)
        }.playable()
        if (plan.blocks.isEmpty()) throw AiException.BadOutput("The plan came back empty. Try again.")
        return plan
    }

    suspend fun swapExercise(plan: WorkoutPlan, blockIndex: Int, exercise: Exercise, reason: String): ExerciseSwap {
        val ai = backend()
        val block = plan.blocks.getOrNull(blockIndex)
        val text = buildString {
            if (ai.small) {
                // The whole plan would crowd out the answer, and the names are what matter here.
                append("The session \"${plan.title}\" contains: ")
                append(plan.blocks.flatMap { it.exercises }.joinToString(", ") { it.name })
                append(".\n\nThe exercise to replace: ${AppJson.encodeToString(exercise.copy(instructions = "", formCues = emptyList(), easier = "", harder = ""))}")
            } else {
                append("The session:\n")
                append(AppJson.encodeToString(plan))
            }
            append("\n\nReplace \"${exercise.name}\" in the block \"${block?.name.orEmpty()}\"")
            append(" (rounds = ${block?.rounds ?: 1}).\n")
            append("Reason: ${reason.ifBlank { "I'd like something different." }}")
        }
        val result = structured(ai, system(ai, Prompts.swap, Prompts.Small.swap), text, null, Schemas.swap, Effort.LOW) {
            AppJson.decodeFromString<SwapResult>(it)
        }
        if (result.exercise.name.isBlank()) throw AiException.BadOutput()
        return ExerciseSwap(result.exercise.playable(), result.why)
    }

    suspend fun debrief(sessionSummary: String): WorkoutDebrief {
        val ai = backend()
        return structured(ai, system(ai, Prompts.debrief, Prompts.Small.debrief), sessionSummary, null, Schemas.debrief, Effort.LOW) {
            AppJson.decodeFromString<WorkoutDebrief>(it)
        }
    }

    suspend fun dailyInsight(): String {
        val ai = backend()
        return ai.text(system(ai, Prompts.insight, Prompts.Small.insight), "Write today's insight.", Effort.LOW).trim()
    }

    /** Streams the coach's reply as text chunks. [history] ends with the user's newest message. */
    fun chat(history: List<ChatTurn>): Flow<String> = flow {
        val ai = backend()
        val turns = if (ai.small) {
            history.takeLast(SMALL_CHAT_TURNS).dropWhile { !it.fromUser }.map { it.copy(text = it.text.take(SMALL_CHAT_CHARS)) }
        } else {
            history
        }
        emitAll(ai.stream(system(ai, Prompts.chat, Prompts.Small.chat), turns))
    }

    // --- Plumbing -------------------------------------------------------------------------------

    private suspend fun system(ai: AiBackend, full: String, small: String): String =
        Prompts.withContext(if (ai.small) small else full, context.build(compact = ai.small))

    private suspend fun <T> structured(
        ai: AiBackend,
        system: String,
        user: String,
        imageJpeg: ByteArray?,
        schema: Map<String, Any?>,
        effort: Effort,
        decode: (String) -> T,
    ): T {
        // A reply that doesn't decode gets one more try. That matters for models that are only
        // asked for the shape, not held to it.
        repeat(2) { attempt ->
            val reply = ai.json(system, user, imageJpeg, schema, effort)
            try {
                return decode(extractJsonObject(reply) ?: reply)
            } catch (e: Exception) {
                if (attempt == 1) throw AiException.BadOutput()
            }
        }
        throw AiException.BadOutput()
    }

    private companion object {
        const val SMALL_CHAT_TURNS = 6
        const val SMALL_CHAT_CHARS = 600
    }
}

/**
 * Makes a plan safe for the guided player whatever model wrote it: at least one set and one
 * round, no negative numbers, and every exercise either counted or timed.
 */
internal fun WorkoutPlan.playable(): WorkoutPlan = copy(
    blocks = blocks
        .map { block -> block.copy(rounds = block.rounds.coerceAtLeast(1), exercises = block.exercises.filter { it.name.isNotBlank() }.map { it.playable() }) }
        .filter { it.exercises.isNotEmpty() },
)

internal fun Exercise.playable(): Exercise {
    val counted = reps.coerceAtLeast(0)
    val timed = durationSeconds.coerceAtLeast(0)
    return copy(
        sets = sets.coerceAtLeast(1),
        reps = counted,
        // Something with neither reps nor a time would have nothing to show, so it becomes a short hold.
        durationSeconds = if (counted == 0 && timed == 0) 30 else timed,
        weight = if (weight.isFinite()) weight.coerceIn(0.0, 1000.0) else 0.0,
        weightUnit = if (weightUnit.trim().lowercase().let { it.startsWith("lb") || it.startsWith("pound") }) "lb" else "kg",
        restSeconds = restSeconds.coerceAtLeast(0),
    )
}
