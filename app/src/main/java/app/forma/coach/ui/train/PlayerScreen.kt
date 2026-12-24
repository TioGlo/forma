@file:OptIn(ExperimentalLayoutApi::class)

package app.forma.coach.ui.train

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.forma.coach.AppContainer
import app.forma.coach.data.EquipmentItem
import app.forma.coach.data.LiftEntry
import app.forma.coach.data.SetLog
import app.forma.coach.data.Workout
import app.forma.coach.data.WorkoutStatus
import app.forma.coach.data.WorkoutStep
import app.forma.coach.data.durationLabel
import app.forma.coach.data.exerciseKey
import app.forma.coach.data.formatSeconds
import app.forma.coach.data.formatWeight
import app.forma.coach.data.hasLoad
import app.forma.coach.data.liftHistory
import app.forma.coach.data.loadLabel
import app.forma.coach.data.mergeWeights
import app.forma.coach.data.ownedWeightsKg
import app.forma.coach.data.parseWeightKg
import app.forma.coach.data.sameWeight
import app.forma.coach.data.stepWeightKg
import app.forma.coach.data.steps
import app.forma.coach.data.usedKg
import app.forma.coach.data.usesWeight
import app.forma.coach.data.weightKg
import app.forma.coach.data.weightNumberText
import app.forma.coach.data.weightUnit
import app.forma.coach.ui.components.ProgressBar
import app.forma.coach.ui.components.RingProgress
import app.forma.coach.ui.components.SectionCard
import app.forma.coach.ui.nav.appViewModel
import app.forma.coach.ui.theme.NumberStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class Phase { WORK, PREP, REST, DONE }

enum class Cue { TICK, GO, DONE }

data class PlayerState(
    val loaded: Boolean = false,
    val missing: Boolean = false,
    val title: String = "",
    val steps: List<WorkoutStep> = emptyList(),
    val index: Int = 0,
    val phase: Phase = Phase.WORK,
    val prepLabel: String = "Get ready",
    val timerRunning: Boolean = false,
    val secondsLeft: Int = 0,
    /** Length of the countdown in progress, for drawing the ring. */
    val phaseSeconds: Int = 0,
    /** 1 or 2, for timed work done on each side. */
    val side: Int = 1,
    val reps: Int = 0,
    /** The weight in use on this step, in kilograms. 0 when none has been set. */
    val weightKg: Double = 0.0,
    /** Weights offered for this step with one tap: the ones the user owns and has used on it. */
    val weightChoices: List<Double> = emptyList(),
    /** What was lifted on this exercise the last time it was logged. */
    val lastTime: LiftEntry? = null,
    val imperial: Boolean = false,
    val elapsed: Int = 0,
    val sounds: Boolean = true,
) {
    val step: WorkoutStep? get() = steps.getOrNull(index)
    val next: WorkoutStep? get() = steps.getOrNull(index + 1)
}

/**
 * Runs a session one step at a time. Countdowns are measured against the monotonic clock rather
 * than counted in ticks, so they stay accurate if the UI stalls. Every finished step is saved at
 * once, which is what lets a session be resumed after leaving the screen.
 */
class PlayerViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val id: Long = handle.get<Long>("id") ?: 0L
    private val _state = MutableStateFlow(PlayerState())
    val state = _state.asStateFlow()
    private val _cues = MutableSharedFlow<Cue>(extraBufferCapacity = 8)
    val cues: SharedFlow<Cue> = _cues

    private var logs: List<SetLog> = emptyList()
    private var equipment: List<EquipmentItem> = emptyList()
    private var history: Map<String, List<LiftEntry>> = emptyMap()
    /** The weight last used on each exercise in this session, which carries on to its next set. */
    private val chosen = HashMap<String, Double>()
    private var deadline = 0L
    private var remainingMs = 0L
    private var elapsedMs = 0L
    private var lastTick = SystemClock.elapsedRealtime()
    /** True while the user has paused a countdown, which also stops the session clock. */
    private var paused = false
    private val saveLock = Mutex()

    private enum class Entry { MANUAL, AFTER_REST, DIRECT }

    init {
        viewModelScope.launch {
            val workout = c.workouts.get(id)
            // Gone, or already rated: there is nothing to play, so the screen closes itself.
            if (workout == null || workout.status == WorkoutStatus.DONE) {
                _state.update { it.copy(missing = true) }
                return@launch
            }
            c.workouts.start(id)
            val steps = workout.plan.steps()
            logs = workout.logs.take(steps.size)
            logs.forEach { log -> if (!log.skipped) log.weightKg?.let { chosen[exerciseKey(log.exercise)] = it } }
            equipment = c.settings.equipment.first()
            history = liftHistory(c.workouts.allDone())
            elapsedMs = workout.durationSeconds * 1000L
            _state.value = PlayerState(
                loaded = true,
                title = workout.plan.title,
                steps = steps,
                imperial = c.settings.profile.first().useImperial,
                elapsed = workout.durationSeconds,
                sounds = c.settings.sounds.first(),
            )
            if (steps.isEmpty() || logs.size >= steps.size) {
                _state.update { it.copy(index = (steps.size - 1).coerceAtLeast(0), phase = Phase.DONE) }
            } else {
                enterStep(logs.size, Entry.MANUAL)
            }
            lastTick = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(200)
                tick()
            }
        }
    }

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        val s = _state.value
        if (!s.loaded || s.phase == Phase.DONE) {
            lastTick = now
            return
        }
        // Session time counts while the player is open and not paused. A long gap between ticks
        // means the app was in the background, which does not count either.
        if (!paused) elapsedMs += (now - lastTick).coerceAtMost(1_000)
        lastTick = now
        val elapsed = (elapsedMs / 1000).toInt()
        if (s.timerRunning) {
            val leftMs = deadline - now
            val left = ((leftMs + 999) / 1000).toInt().coerceAtLeast(0)
            if (left != s.secondsLeft && left in 1..3) _cues.tryEmit(Cue.TICK)
            _state.update { it.copy(secondsLeft = left, elapsed = elapsed) }
            if (leftMs <= 0) onCountdownEnd()
        } else if (elapsed != s.elapsed) {
            _state.update { it.copy(elapsed = elapsed) }
        }
    }

    private fun startCountdown(phase: Phase, seconds: Int, prepLabel: String = "Get ready") {
        paused = false
        deadline = SystemClock.elapsedRealtime() + seconds * 1000L
        _state.update {
            it.copy(phase = phase, timerRunning = true, secondsLeft = seconds, phaseSeconds = seconds, prepLabel = prepLabel)
        }
    }

    private fun enterStep(index: Int, entry: Entry) {
        val step = _state.value.steps.getOrNull(index) ?: return
        val exercise = step.exercise
        paused = false
        val key = exerciseKey(exercise.name)
        val before = if (exercise.usesWeight) history[key].orEmpty() else emptyList()
        _state.update {
            it.copy(
                index = index, side = 1, reps = exercise.reps,
                // What they chose earlier in the session, else what the trainer asked for, else what they lifted last time.
                weightKg = if (!exercise.usesWeight) 0.0 else chosen[key] ?: exercise.weightKg.takeIf { kg -> kg > 0 } ?: before.firstOrNull()?.topKg ?: 0.0,
                weightChoices = if (!exercise.usesWeight) emptyList() else mergeWeights(
                    ownedWeightsKg(exercise, equipment),
                    listOf(exercise.weightKg).filter { kg -> kg > 0 } + before.take(3).flatMap { entry -> entry.sets.map { set -> set.weightKg } },
                ),
                lastTime = before.firstOrNull(),
            )
        }
        if (!exercise.isTimed) {
            _state.update { it.copy(phase = Phase.WORK, timerRunning = false, secondsLeft = 0, phaseSeconds = 0) }
            return
        }
        when (entry) {
            // First step, a resumed session or stepping back: wait for the user to press start.
            Entry.MANUAL -> {
                remainingMs = exercise.durationSeconds * 1000L
                _state.update {
                    it.copy(
                        phase = Phase.WORK, timerRunning = false,
                        secondsLeft = exercise.durationSeconds, phaseSeconds = exercise.durationSeconds,
                    )
                }
            }
            // The rest was the lead-in.
            Entry.AFTER_REST -> {
                _cues.tryEmit(Cue.GO)
                startCountdown(Phase.WORK, exercise.durationSeconds)
            }
            // Straight from the previous step: give a few seconds to get into position.
            Entry.DIRECT -> startCountdown(Phase.PREP, PREP_SECONDS)
        }
    }

    private fun onCountdownEnd() {
        val s = _state.value
        val step = s.step ?: return
        when (s.phase) {
            Phase.PREP -> {
                _cues.tryEmit(Cue.GO)
                startCountdown(Phase.WORK, step.exercise.durationSeconds)
            }
            Phase.WORK -> {
                _cues.tryEmit(Cue.DONE)
                if (step.exercise.perSide && s.side == 1) {
                    _state.update { it.copy(side = 2) }
                    startCountdown(Phase.PREP, PREP_SECONDS, "Switch sides")
                } else {
                    complete(skipped = false)
                }
            }
            Phase.REST -> enterStep(s.index + 1, Entry.AFTER_REST)
            Phase.DONE -> Unit
        }
    }

    private fun complete(skipped: Boolean) {
        val s = _state.value
        val step = s.step ?: return
        val exercise = step.exercise
        logs = logs.take(s.index) + SetLog(
            stepIndex = s.index,
            exercise = exercise.name,
            set = step.setNumber,
            targetReps = exercise.reps,
            reps = if (skipped || exercise.isTimed) 0 else s.reps,
            seconds = if (skipped || !exercise.isTimed) 0 else exercise.durationSeconds * (if (exercise.perSide) 2 else 1),
            load = exercise.load,
            weightKg = if (skipped) null else if (exercise.usesWeight) s.weightKg else 0.0,
            skipped = skipped,
        )
        val last = s.index >= s.steps.lastIndex
        persist(ended = last)
        if (last) {
            _state.update { it.copy(phase = Phase.DONE, timerRunning = false) }
            return
        }
        val rest = if (skipped) 0 else exercise.restSeconds
        if (rest > 0) startCountdown(Phase.REST, rest) else enterStep(s.index + 1, Entry.DIRECT)
    }

    /** [ended] marks the moment training stopped, which becomes the session's end time. */
    private fun persist(ended: Boolean) {
        val snapshot = logs
        val seconds = (elapsedMs / 1000).toInt()
        // On the app scope so the final save still lands if the screen is closed straight after.
        c.appScope.launch { saveLock.withLock { c.workouts.saveProgress(id, snapshot, seconds, ended) } }
    }

    // --- User actions ---------------------------------------------------------------------------

    fun done() {
        val s = _state.value
        if (s.phase == Phase.WORK) complete(skipped = false)
    }

    fun skip() {
        val s = _state.value
        when (s.phase) {
            Phase.REST -> enterStep(s.index + 1, Entry.AFTER_REST)
            Phase.WORK, Phase.PREP -> complete(skipped = true)
            Phase.DONE -> Unit
        }
    }

    fun previous() {
        val s = _state.value
        val target = if (s.phase == Phase.REST) s.index else s.index - 1
        if (target < 0) return
        logs = logs.take(target)
        persist(ended = false)
        enterStep(target, Entry.MANUAL)
    }

    fun toggleTimer() {
        val s = _state.value
        val now = SystemClock.elapsedRealtime()
        when {
            s.phase == Phase.DONE -> Unit
            s.timerRunning -> {
                remainingMs = (deadline - now).coerceAtLeast(0)
                paused = true
                _state.update { it.copy(timerRunning = false) }
            }
            s.phase == Phase.WORK && s.step?.exercise?.isTimed != true -> Unit
            else -> {
                deadline = now + remainingMs
                paused = false
                _state.update { it.copy(timerRunning = true) }
            }
        }
    }

    fun addRest(seconds: Int) {
        val s = _state.value
        if (s.phase != Phase.REST) return
        if (s.timerRunning) deadline += seconds * 1000L else remainingMs += seconds * 1000L
        _state.update { it.copy(secondsLeft = it.secondsLeft + seconds, phaseSeconds = it.phaseSeconds + seconds) }
    }

    fun changeReps(delta: Int) = _state.update { it.copy(reps = (it.reps + delta).coerceIn(0, 999)) }

    /** Sets the weight in use on this exercise. 0 means none. */
    fun setWeight(kg: Double) {
        val exercise = _state.value.step?.exercise ?: return
        val weight = kg.coerceAtLeast(0.0)
        chosen[exerciseKey(exercise.name)] = weight
        _state.update { it.copy(weightKg = weight) }
    }

    /** Moves to the next weight up or down: the next one the user owns when the app knows them. */
    fun stepWeight(up: Boolean) {
        val s = _state.value
        val exercise = s.step?.exercise ?: return
        setWeight(stepWeightKg(s.weightKg, up, ownedWeightsKg(exercise, equipment), s.imperial))
    }

    fun finishEarly() {
        if (_state.value.phase == Phase.DONE) return
        persist(ended = true)
        _state.update { it.copy(phase = Phase.DONE, timerRunning = false) }
    }

    override fun onCleared() {
        // Leaving mid-session keeps the clock up to date. Once done, the final save has been made.
        val s = _state.value
        if (s.loaded && s.phase != Phase.DONE) persist(ended = false)
    }

    private companion object {
        const val PREP_SECONDS = 5
    }
}

@Composable
fun PlayerScreen(onExit: () -> Unit, onFinished: () -> Unit) {
    val vm = appViewModel { c, handle -> PlayerViewModel(c, handle) }
    val state by vm.state.collectAsStateWithLifecycle()
    var confirmFinish by remember { mutableStateOf(false) }

    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull() }
    DisposableEffect(tone) { onDispose { tone?.release() } }
    LaunchedEffect(vm, state.sounds) {
        vm.cues.collect { cue ->
            if (state.sounds) {
                when (cue) {
                    Cue.TICK -> tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 90)
                    Cue.GO -> tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 260)
                    Cue.DONE -> tone?.startTone(ToneGenerator.TONE_PROP_ACK, 320)
                }
            }
            if (cue != Cue.TICK) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    LaunchedEffect(state.phase, state.missing) {
        if (state.missing) onExit()
        if (state.loaded && state.phase == Phase.DONE) onFinished()
    }
    BackHandler { onExit() }

    val step = state.step
    if (!state.loaded || step == null || state.phase == Phase.DONE) {
        Box(Modifier.fillMaxSize())
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
    ) {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onExit) { Icon(Icons.Rounded.Close, "Leave session") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(step.blockName, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "${state.index + 1} of ${state.steps.size} · ${clock(state.elapsed)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { confirmFinish = true }) { Icon(Icons.Rounded.Flag, "Finish early") }
        }
        Spacer(Modifier.height(8.dp))
        ProgressBar(state.index.toFloat() / state.steps.size, MaterialTheme.colorScheme.primary, height = 6.dp)

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (state.phase) {
                Phase.REST -> RestContent(state, vm)
                Phase.PREP -> PrepContent(state, step)
                else -> WorkContent(state, step, vm)
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = vm::previous, enabled = state.index > 0 || state.phase == Phase.REST) {
                Icon(Icons.Rounded.SkipPrevious, null, Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("Back")
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = vm::skip) {
                Text(if (state.phase == Phase.REST) "Skip rest" else "Skip")
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Rounded.SkipNext, null, Modifier.size(20.dp))
            }
        }
    }

    if (confirmFinish) {
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish here?") },
            text = { Text("What you've done so far is saved, and your trainer will plan the next session around it.") },
            confirmButton = { TextButton(onClick = { confirmFinish = false; vm.finishEarly() }) { Text("Finish session") } },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
        )
    }
}

private fun clock(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)

@Composable
private fun CountdownRing(state: PlayerState, caption: String, color: androidx.compose.ui.graphics.Color) {
    RingProgress(
        progress = if (state.phaseSeconds > 0) state.secondsLeft.toFloat() / state.phaseSeconds else 0f,
        modifier = Modifier.size(220.dp),
        color = color,
        strokeWidth = 14.dp,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(clock(state.secondsLeft), style = NumberStyle.copy(fontSize = 56.sp), color = MaterialTheme.colorScheme.onSurface)
            Text(caption, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StepTitle(step: WorkoutStep) {
    Text(step.exercise.name, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    Spacer(Modifier.height(4.dp))
    Text(
        when {
            step.isCircuit -> "Round ${step.setNumber} of ${step.totalSets}"
            step.totalSets > 1 -> "Set ${step.setNumber} of ${step.totalSets}"
            else -> step.blockName
        },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun WorkContent(state: PlayerState, step: WorkoutStep, vm: PlayerViewModel) {
    val exercise = step.exercise
    StepTitle(step)
    Spacer(Modifier.height(20.dp))

    if (exercise.isTimed) {
        CountdownRing(
            state,
            caption = if (exercise.perSide) "side ${state.side} of 2" else if (state.timerRunning) "keep going" else "ready",
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = vm::toggleTimer,
            modifier = Modifier
                .width(200.dp)
                .height(56.dp),
        ) {
            Icon(if (state.timerRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null)
            Spacer(Modifier.width(8.dp))
            Text(if (state.timerRunning) "Pause" else "Start")
        }
        if (exercise.usesWeight) {
            Spacer(Modifier.height(16.dp))
            WeightControl(state, step, vm)
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = { vm.changeReps(-1) }, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Rounded.Remove, "One rep fewer")
            }
            Column(Modifier.width(170.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${state.reps}", style = NumberStyle.copy(fontSize = 88.sp), color = MaterialTheme.colorScheme.onSurface)
                Text(
                    if (exercise.perSide) "reps each side" else "reps",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalIconButton(onClick = { vm.changeReps(1) }, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Rounded.Add, "One rep more")
            }
        }
        if (state.reps != exercise.reps) {
            Text(
                "Target was ${exercise.reps}. Logging what you actually did helps your trainer.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (exercise.usesWeight) {
            Spacer(Modifier.height(16.dp))
            WeightControl(state, step, vm)
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = vm::done,
            modifier = Modifier
                .width(220.dp)
                .height(60.dp),
        ) {
            Icon(Icons.Rounded.Check, null)
            Spacer(Modifier.width(8.dp))
            Text("Done", style = MaterialTheme.typography.titleMedium)
        }
    }

    if (exercise.hasLoad && !exercise.usesWeight) {
        Spacer(Modifier.height(14.dp))
        Text(exercise.load, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
    }
    Spacer(Modifier.height(20.dp))
    HowTo(step)
}

/**
 * The weight in use on a weighted exercise. It starts at what the trainer asked for (or what was
 * lifted last time) and is logged with every set, which is what the trainer progresses from.
 */
@Composable
private fun WeightControl(state: PlayerState, step: WorkoutStep, vm: PlayerViewModel) {
    val exercise = step.exercise
    var editing by rememberSaveable(step.blockIndex, step.exerciseIndex) { mutableStateOf(false) }

    if (state.weightKg > 0) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = { vm.stepWeight(false) }, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.Remove, "Lighter weight")
            }
            Column(
                Modifier
                    .padding(horizontal = 8.dp)
                    .width(150.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = "Type the weight") { editing = true }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(formatWeight(state.weightKg, state.imperial), style = MaterialTheme.typography.headlineSmall)
                Text("weight · tap to type", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalIconButton(onClick = { vm.stepWeight(true) }, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.Add, "Heavier weight")
            }
        }
    } else {
        FilledTonalButton(onClick = { editing = true }) {
            Icon(Icons.Rounded.FitnessCenter, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("What weight are you using?")
        }
    }

    val asked = exercise.weightKg
    val changed = asked > 0 && state.weightKg > 0 && !sameWeight(asked, state.weightKg)
    // The trainer's wording names the weight asked for, so it goes once another weight is in use.
    val words = exercise.load.takeIf { exercise.hasLoad && !(changed && it.any(Char::isDigit)) }
    val notes = buildList {
        if (changed) add("Your trainer suggested ${formatWeight(asked, state.imperial)}")
        state.lastTime?.let { add("Last time: ${it.text(state.imperial)}") }
        if (state.weightKg <= 0 && state.lastTime == null) add("Log it once and your trainer builds on it from here.")
    }
    words?.let {
        Text(
            it,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.secondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    notes.forEach { note ->
        Text(
            note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }

    if (editing) {
        WeightDialog(
            currentKg = state.weightKg,
            imperial = state.imperial,
            choices = state.weightChoices,
            onSet = { kg ->
                editing = false
                vm.setWeight(kg)
            },
            onDismiss = { editing = false },
        )
    }
}

@Composable
private fun WeightDialog(currentKg: Double, imperial: Boolean, choices: List<Double>, onSet: (Double) -> Unit, onDismiss: () -> Unit) {
    // Opens with the keyboard up and the current number selected, so typing replaces it: this is used mid-set.
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val start = if (currentKg > 0) weightNumberText(currentKg, imperial) else ""
        mutableStateOf(TextFieldValue(start, TextRange(0, start.length)))
    }
    val text = field.text
    val parsed = parseWeightKg(text, imperial)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Weight you're using") },
        text = {
            Column {
                Text(
                    "For dumbbells or kettlebells, enter the weight of one. Your trainer moves you up from what you log here.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = field,
                    onValueChange = { if (it.text.length <= 7) field = it },
                    label = { Text("Weight") },
                    suffix = { Text(weightUnit(imperial)) },
                    singleLine = true,
                    isError = text.isNotBlank() && parsed == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { parsed?.let(onSet) }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus),
                )
                if (choices.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices.forEach { kg -> AssistChip(onClick = { onSet(kg) }, label = { Text(formatWeight(kg, imperial)) }) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { parsed?.let(onSet) }, enabled = parsed != null) { Text("Set") } },
        dismissButton = {
            Row {
                if (currentKg > 0) TextButton(onClick = { onSet(0.0) }) { Text("No weight") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** Guidance opens by itself the first time an exercise appears and stays out of the way after. */
@Composable
private fun HowTo(step: WorkoutStep) {
    var open by remember(step.blockIndex, step.exerciseIndex) { mutableStateOf(step.setNumber == 1) }
    SectionCard(padding = 14.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("How to do it", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(top = 10.dp)) { ExerciseGuidance(step.exercise) }
        }
    }
}

@Composable
private fun PrepContent(state: PlayerState, step: WorkoutStep) {
    Text(state.prepLabel, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
    Spacer(Modifier.height(4.dp))
    Text(step.exercise.name, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    Spacer(Modifier.height(20.dp))
    CountdownRing(state, caption = step.exercise.targetLabel(), color = MaterialTheme.colorScheme.secondary)
    Spacer(Modifier.height(20.dp))
    if (state.side == 1) HowTo(step)
}

@Composable
private fun RestContent(state: PlayerState, vm: PlayerViewModel) {
    Text("Rest", style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(20.dp))
    CountdownRing(state, caption = "breathe", color = MaterialTheme.colorScheme.tertiary)
    Spacer(Modifier.height(20.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = { vm.addRest(15) }) { Text("+15 s") }
        FilledIconButton(onClick = vm::toggleTimer) {
            Icon(if (state.timerRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Pause or resume")
        }
    }
    state.next?.let { next ->
        Spacer(Modifier.height(24.dp))
        SectionCard(padding = 14.dp) {
            Text("UP NEXT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(next.exercise.name, style = MaterialTheme.typography.titleMedium)
            Text(
                buildString {
                    append(next.exercise.targetLabel())
                    if (next.totalSets > 1) append(" · ${if (next.isCircuit) "round" else "set"} ${next.setNumber} of ${next.totalSets}")
                    next.exercise.loadLabel(state.imperial).takeIf { it.isNotEmpty() }?.let { append(" · $it") }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Finish
// ---------------------------------------------------------------------------------------------

data class FinishState(
    val loaded: Boolean = false,
    val title: String = "",
    val duration: String = "",
    val setsDone: Int = 0,
    val setsTotal: Int = 0,
    val rpe: Int = 6,
    val feel: String = "just right",
    val notes: String = "",
    /** The weighted exercises of the session, for a last check of what was lifted. */
    val lifts: List<FinishLift> = emptyList(),
    val imperial: Boolean = false,
    val saving: Boolean = false,
    /** The session was deleted while this screen was open. */
    val missing: Boolean = false,
)

/** One weighted exercise on the finish screen. [text] is what the field shows, [logged] what the session holds. */
data class FinishLift(
    val key: String,
    val name: String,
    val text: String,
    val logged: String,
    /** The weights used, when the sets were not all done at the same one: "8 kg and 9 kg". */
    val varied: String?,
    val lastTime: String?,
)

/** The exercises of [workout] that were done with a weight, or should have one, outside warm-up and cool-down. */
internal fun finishLifts(workout: Workout, history: Map<String, List<LiftEntry>>, imperial: Boolean): List<FinishLift> {
    val steps = workout.plan.steps()
    return workout.logs.filter { log ->
        val kind = steps.getOrNull(log.stepIndex)?.blockKind
        !log.skipped && kind != "warmup" && kind != "cooldown"
    }.groupBy { exerciseKey(it.exercise) }.mapNotNull { (key, logs) ->
        val weights = logs.map { it.usedKg }
        val top = weights.max()
        if (top <= 0 && steps.getOrNull(logs.first().stepIndex)?.exercise?.usesWeight != true) return@mapNotNull null
        val shown = if (top > 0) weightNumberText(top, imperial) else ""
        FinishLift(
            key = key,
            name = logs.first().exercise,
            text = shown,
            logged = shown,
            varied = mergeWeights(emptyList(), weights.filter { it > 0 }).takeIf { it.size > 1 || (top > 0 && weights.any { it <= 0 }) }
                ?.joinToString(" and ") { formatWeight(it, imperial) },
            lastTime = history[key]?.firstOrNull()?.text(imperial),
        )
    }
}

class FinishViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val id: Long = handle.get<Long>("id") ?: 0L
    val state = MutableStateFlow(FinishState())

    init {
        viewModelScope.launch {
            val imperial = c.settings.profile.first().useImperial
            val history = liftHistory(c.workouts.allDone())
            // Followed rather than read once: the player's last set may still be on its way to disk.
            c.workouts.observe(id).collect { w ->
                if (w == null) {
                    state.update { it.copy(missing = true) }
                    return@collect
                }
                if (w.status == WorkoutStatus.DONE) return@collect
                state.update { current ->
                    val typed = current.lifts.filter { it.text != it.logged }.associate { it.key to it.text }
                    current.copy(
                        loaded = true,
                        title = w.plan.title,
                        duration = durationLabel(w.durationSeconds),
                        setsDone = w.completedSets,
                        setsTotal = w.totalSteps,
                        imperial = imperial,
                        lifts = finishLifts(w, history, imperial).map { lift -> typed[lift.key]?.let { lift.copy(text = it) } ?: lift },
                    )
                }
            }
        }
    }

    fun setLiftWeight(key: String, text: String) = state.update { s ->
        s.copy(lifts = s.lifts.map { if (it.key == key) it.copy(text = text.take(7)) else it })
    }

    fun setRpe(value: Int) = state.update { it.copy(rpe = value.coerceIn(1, 10)) }
    fun setFeel(value: String) = state.update { it.copy(feel = value) }
    fun setNotes(value: String) = state.update { it.copy(notes = value.take(500)) }

    fun save(onDone: () -> Unit) {
        val s = state.value
        if (s.saving) return
        state.update { it.copy(saving = true) }
        viewModelScope.launch {
            // Only what was changed here is written, so sets logged at different weights stay as they are.
            val corrected = s.lifts.filter { it.text != it.logged }.mapNotNull { lift ->
                val kg = if (lift.text.isBlank()) 0.0 else parseWeightKg(lift.text, s.imperial) ?: return@mapNotNull null
                lift.key to kg
            }.toMap()
            c.workouts.setWeights(id, corrected)
            c.finishWorkout(id, s.rpe, s.feel, s.notes)
            // The day changed, so the home screen insight should be regenerated on request.
            c.settings.setInsight(null)
            onDone()
        }
    }
}

fun effortLabel(rpe: Int): String = when (rpe) {
    in 1..2 -> "Very light. Could do this all day."
    in 3..4 -> "Light. Breathing easy."
    in 5..6 -> "Moderate. Working, but comfortable."
    in 7..8 -> "Hard. A few reps left in the tank."
    9 -> "Very hard. Almost nothing left."
    else -> "All out."
}

@Composable
fun FinishScreen(onBackToPlayer: () -> Unit, onDone: () -> Unit) {
    val vm = appViewModel { c, handle -> FinishViewModel(c, handle) }
    val state by vm.state.collectAsStateWithLifecycle()
    BackHandler { onBackToPlayer() }
    LaunchedEffect(state.missing) { if (state.missing) onBackToPlayer() }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column {
            Text("Session done", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
            Text(
                "${state.title} · ${state.duration} · ${state.setsDone} of ${state.setsTotal} sets",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.lifts.isNotEmpty()) {
            SectionCard {
                Text("Weights you used", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Check these before you save. Your trainer plans the next step up from them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.lifts.forEach { lift ->
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(lift.name, style = MaterialTheme.typography.bodyLarge)
                            val note = when {
                                lift.varied != null -> "Logged at ${lift.varied}. Typing here sets every set."
                                lift.lastTime != null -> "Last time: ${lift.lastTime}"
                                else -> null
                            }
                            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        Spacer(Modifier.width(12.dp))
                        OutlinedTextField(
                            value = lift.text,
                            onValueChange = { vm.setLiftWeight(lift.key, it) },
                            suffix = { Text(weightUnit(state.imperial)) },
                            placeholder = { Text("–") },
                            singleLine = true,
                            isError = lift.text.isNotBlank() && parseWeightKg(lift.text, state.imperial) == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.width(124.dp),
                        )
                    }
                }
            }
        }

        SectionCard {
            Text("How hard was that?", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${state.rpe}", style = NumberStyle.copy(fontSize = 44.sp))
                Text(" / 10", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.Slider(
                value = state.rpe.toFloat(),
                onValueChange = { vm.setRpe(it.toInt()) },
                valueRange = 1f..10f,
                steps = 8,
            )
            Text(effortLabel(state.rpe), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionCard {
            Text("Overall it felt…", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("too easy" to "Too easy", "just right" to "Just right", "too hard" to "Too hard").forEach { (value, label) ->
                    androidx.compose.material3.FilterChip(
                        selected = state.feel == value,
                        onClick = { vm.setFeel(value) },
                        label = { Text(label) },
                    )
                }
            }
        }

        androidx.compose.material3.OutlinedTextField(
            value = state.notes,
            onValueChange = vm::setNotes,
            label = { Text("Notes for your trainer (optional)") },
            placeholder = { Text("e.g. push-ups felt strong, left knee twinged on lunges") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = { vm.save(onDone) },
            enabled = state.loaded && !state.saving,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
        ) { Text("Save session") }
        Text(
            "Your answers shape the next session: easy sessions get progressed, hard ones get eased back.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
