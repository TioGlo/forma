@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package app.forma.coach.ui.train

import kotlinx.coroutines.flow.map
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.forma.coach.AppContainer
import app.forma.coach.data.durationLabel
import app.forma.coach.data.Exercise
import app.forma.coach.data.LiftComparison
import app.forma.coach.data.LiftEntry
import app.forma.coach.data.Workout
import app.forma.coach.data.WorkoutBlock
import app.forma.coach.data.WorkoutStatus
import app.forma.coach.data.compareLifts
import app.forma.coach.data.exerciseKey
import app.forma.coach.data.formatSeconds
import app.forma.coach.data.formatWeight
import app.forma.coach.data.liftHistory
import app.forma.coach.data.loadLabel
import app.forma.coach.data.sameWeight
import app.forma.coach.data.steps
import app.forma.coach.data.usedKg
import app.forma.coach.data.usesWeight
import app.forma.coach.ui.components.ErrorNotice
import app.forma.coach.ui.components.FormaTopBar
import app.forma.coach.ui.components.SectionCard
import app.forma.coach.ui.components.SectionLabel
import app.forma.coach.ui.components.StatTile
import app.forma.coach.ui.meals.CoachNote
import app.forma.coach.ui.nav.appViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SwapUi(
    /** Block and exercise index currently being replaced, if a request is running. */
    val busy: Pair<Int, Int>? = null,
    val error: String? = null,
    val lastWhy: String? = null,
)

/** What the session screen knows about weights: the last time each lift was done, and how this session compares. */
data class LiftsUi(
    val imperial: Boolean = false,
    /** For a session still to do: what was lifted last time, by exercise. */
    val lastTime: Map<String, LiftEntry> = emptyMap(),
    /** For a finished session: each lift against the time before. */
    val comparisons: Map<String, LiftComparison> = emptyMap(),
)

class WorkoutViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    val id: Long = handle.get<Long>("id") ?: 0L
    val workout = c.workouts.observe(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    /** Whether an AI provider is set up. Assumed so until the settings have loaded. */
    val hasKey = c.ai.ready.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val swap = MutableStateFlow(SwapUi())

    val lifts = combine(workout, c.workouts.observeAll(), c.settings.profile) { w, all, profile ->
        val done = all.filter { it.status == WorkoutStatus.DONE }
        when {
            w == null -> LiftsUi(profile.useImperial)
            w.status == WorkoutStatus.DONE -> LiftsUi(profile.useImperial, comparisons = compareLifts(w, done))
            else -> LiftsUi(profile.useImperial, lastTime = liftHistory(done).mapValues { it.value.first() })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LiftsUi())

    /** True while the trainer is writing this session's debrief. */
    val debriefing = c.debriefing.map { id in it }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val debriefError = MutableStateFlow<String?>(null)
    private var starting = false

    fun start(onStarted: () -> Unit) {
        // Not while a swap is being written into the plan, and only once per tap burst.
        if (starting || swap.value.busy != null) return
        starting = true
        viewModelScope.launch {
            c.workouts.start(id)
            onStarted()
            starting = false
        }
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            c.workouts.delete(id)
            onDone()
        }
    }

    /** Asks the trainer for a replacement and writes it into the stored plan. */
    fun swapExercise(blockIndex: Int, exerciseIndex: Int, reason: String) {
        val current = workout.value ?: return
        val exercise = current.plan.blocks.getOrNull(blockIndex)?.exercises?.getOrNull(exerciseIndex) ?: return
        if (swap.value.busy != null || starting || current.status != WorkoutStatus.PLANNED) return
        swap.value = SwapUi(busy = blockIndex to exerciseIndex)
        viewModelScope.launch {
            runCatching {
                c.ai.swapExercise(current.plan, blockIndex, exercise, reason)
            }.onSuccess { result ->
                val latest = c.workouts.get(id)?.plan ?: current.plan
                val blocks = latest.blocks.mapIndexed { bi, block ->
                    if (bi != blockIndex) block
                    else block.copy(
                        exercises = block.exercises.mapIndexed { ei, ex ->
                            if (ei != exerciseIndex) ex
                            // Keep the slot's structure so the rest of the plan still adds up.
                            else result.exercise.copy(sets = if (block.rounds > 1) 1 else result.exercise.sets.coerceAtLeast(1))
                        },
                    )
                }
                // The plan is only rewritten while the session has not started.
                val applied = c.workouts.updatePlan(id, latest.copy(blocks = blocks))
                swap.value = if (applied) SwapUi(lastWhy = "${result.exercise.name}: ${result.why}") else SwapUi()
            }.onFailure { e ->
                swap.value = SwapUi(error = e.message ?: "Couldn't swap that exercise.")
            }
        }
    }

    fun clearSwapMessage() = swap.update { it.copy(error = null, lastWhy = null) }

    fun requestDebrief() {
        debriefError.value = null
        viewModelScope.launch {
            runCatching { c.debriefWorkout(id) }
                .onFailure { e -> debriefError.value = e.message ?: "Couldn't reach your trainer. Try again." }
        }
    }
}

private val swapReasons = listOf(
    "Too hard today",
    "Too easy",
    "It's uncomfortable or hurts",
    "Not enough space / too noisy",
    "I don't have that equipment",
    "Just want something different",
)

@Composable
fun WorkoutScreen(onBack: () -> Unit, onStart: () -> Unit) {
    val vm = appViewModel { c, handle -> WorkoutViewModel(c, handle) }
    val workout by vm.workout.collectAsStateWithLifecycle()
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    val swap by vm.swap.collectAsStateWithLifecycle()
    val lifts by vm.lifts.collectAsStateWithLifecycle()
    val debriefing by vm.debriefing.collectAsStateWithLifecycle()
    val debriefError by vm.debriefError.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    var swapTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    val w = workout
    Column(Modifier.fillMaxSize()) {
        FormaTopBar(
            title = w?.plan?.title ?: "Session",
            onBack = onBack,
            actions = {
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, "Delete session") }
            },
        )
        if (w == null) return@Column
        val done = w.status == WorkoutStatus.DONE
        val scroll = rememberScrollState()
        // Coming back from a finished session: show the result, not wherever the plan was left.
        LaunchedEffect(done) { if (done) scroll.scrollTo(0) }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(workoutIcon(w.plan.type), null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(
                    "${w.plan.type.replaceFirstChar { it.uppercase() }} · ${w.plan.estimatedMinutes} min · ${w.plan.intensity}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (w.plan.focus.isNotBlank()) Text(w.plan.focus, style = MaterialTheme.typography.titleMedium)

            if (done) ResultSection(w, hasKey, debriefing, debriefError, vm::requestDebrief)
            else if (w.plan.coachIntro.isNotBlank()) CoachNote(w.plan.coachIntro, label = "Your trainer")

            if (w.status == WorkoutStatus.PLANNED) {
                swap.error?.let { ErrorNotice(it, actionLabel = "OK", onAction = vm::clearSwapMessage) }
                swap.lastWhy?.let { CoachNote(it, label = "Swapped in") }
            }

            w.plan.blocks.forEachIndexed { bi, block ->
                BlockCard(
                    block = block,
                    lifts = lifts,
                    busyExercise = swap.busy?.takeIf { it.first == bi }?.second,
                    onSwap = if (!done && hasKey && w.status == WorkoutStatus.PLANNED) { ei -> swapTarget = bi to ei } else null,
                )
            }

            if (!done && w.plan.progressionNote.isNotBlank()) {
                SectionCard {
                    SectionLabel("Where this is heading")
                    Spacer(Modifier.height(6.dp))
                    Text(w.plan.progressionNote, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (done) LoggedSets(w, lifts)
        }

        if (!done) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Button(
                    onClick = { vm.start(onStart) },
                    enabled = swap.busy == null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (w.status == WorkoutStatus.ACTIVE) "Continue session" else "Start session")
                }
            }
        }
    }

    swapTarget?.let { (bi, ei) ->
        val name = w?.plan?.blocks?.getOrNull(bi)?.exercises?.getOrNull(ei)?.name.orEmpty()
        SwapSheet(
            exerciseName = name,
            onDismiss = { swapTarget = null },
            onConfirm = { reason ->
                swapTarget = null
                vm.swapExercise(bi, ei, reason)
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this session?") },
            text = { Text("It will be removed from your history, and your trainer will no longer take it into account.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete(onBack) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ResultSection(w: Workout, hasKey: Boolean, debriefing: Boolean, debriefError: String?, onRequestDebrief: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile(durationLabel(w.durationSeconds), "duration", Icons.Rounded.Timer, Modifier.weight(1f))
        StatTile("${w.completedSets}/${w.totalSteps}", "sets done", Icons.Rounded.EmojiEvents, Modifier.weight(1f), MaterialTheme.colorScheme.secondary)
        StatTile("${w.rpe ?: "–"}/10", w.feel ?: "effort", Icons.Rounded.Speed, Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
    }
    val debrief = w.debrief
    when {
        !debrief.isNullOrBlank() -> CoachNote(debrief, label = "Trainer's debrief")
        debriefing -> SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text("Your trainer is writing up the session…", style = MaterialTheme.typography.bodyMedium)
            }
        }
        // No debrief yet and none on its way: it failed, or the session was closed without one.
        hasKey -> SectionCard {
            Text(
                debriefError ?: "No debrief for this session yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = if (debriefError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onRequestDebrief) { Text("Ask your trainer for a debrief") }
        }
    }
    if (w.notes.isNotBlank()) {
        SectionCard {
            SectionLabel("Your notes")
            Spacer(Modifier.height(6.dp))
            Text(w.notes, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun BlockCard(block: WorkoutBlock, lifts: LiftsUi, busyExercise: Int?, onSwap: ((Int) -> Unit)?) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(block.name, Modifier.weight(1f))
            if (block.rounds > 1) {
                Text(
                    "${block.rounds} rounds",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
        block.exercises.forEachIndexed { index, exercise ->
            if (index > 0) HorizontalDivider(Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ExerciseRow(
                exercise,
                isCircuit = block.rounds > 1,
                imperial = lifts.imperial,
                lastTime = lifts.lastTime[exerciseKey(exercise.name)]?.takeIf { exercise.usesWeight && block.kind != "warmup" && block.kind != "cooldown" },
                busy = busyExercise == index,
                onSwap = onSwap?.let { { it(index) } },
            )
        }
    }
}

@Composable
private fun ExerciseRow(exercise: Exercise, isCircuit: Boolean, imperial: Boolean, lastTime: LiftEntry?, busy: Boolean, onSwap: (() -> Unit)?) {
    var expanded by rememberSaveable(exercise.name) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(top = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(exercise.name, style = MaterialTheme.typography.titleMedium)
                Text(prescription(exercise, isCircuit, imperial), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                lastTime?.let {
                    Text("Last time: ${it.text(imperial)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
            }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(top = 8.dp)) {
                ExerciseGuidance(exercise)
                if (onSwap != null && !busy) {
                    TextButton(onClick = onSwap) {
                        Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Swap this exercise")
                    }
                }
            }
        }
    }
}

fun prescription(exercise: Exercise, isCircuit: Boolean, imperial: Boolean = false): String = buildString {
    if (!isCircuit && exercise.sets > 1) append("${exercise.sets} × ")
    append(exercise.targetLabel())
    exercise.loadLabel(imperial).takeIf { it.isNotEmpty() }?.let { append(" · $it") }
    if (exercise.restSeconds > 0) append(" · rest ${formatSeconds(exercise.restSeconds)}")
}

/** How-to text shared by the overview and the player. */
@Composable
fun ExerciseGuidance(exercise: Exercise) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (exercise.instructions.isNotBlank()) Text(exercise.instructions, style = MaterialTheme.typography.bodyMedium)
        exercise.formCues.filter { it.isNotBlank() }.forEach { cue ->
            Row {
                Text("•", Modifier.width(16.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                Text(cue, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (exercise.easier.isNotBlank()) LabelledLine("Easier", exercise.easier)
        if (exercise.harder.isNotBlank()) LabelledLine("Harder", exercise.harder)
    }
}

@Composable
private fun LabelledLine(label: String, text: String) {
    Row {
        Text(
            label,
            Modifier.width(60.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.secondary,
        )
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** What was actually performed, grouped by exercise, with the weight lifted and how it compares with last time. */
@Composable
private fun LoggedSets(w: Workout, lifts: LiftsUi) {
    if (w.logs.isEmpty()) return
    val steps = remember(w.plan) { w.plan.steps() }
    SectionCard {
        SectionLabel("What you did")
        w.logs.groupBy { it.exercise }.forEach { (name, logs) ->
            Row(Modifier.padding(top = 10.dp)) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(12.dp))
                Text(
                    logs.joinToString("  ") { log ->
                        when {
                            log.skipped -> "–"
                            log.reps > 0 -> "${log.reps}"
                            else -> formatSeconds(log.seconds)
                        }
                    } + (if (logs.any { it.reps > 0 }) " reps" else ""),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            val weights = logs.filter { !it.skipped }.map { it.usedKg }
            val load = when {
                weights.none { it > 0 } -> logs.lastOrNull { it.load.isNotBlank() }?.load
                    ?: steps.getOrNull(logs.first().stepIndex)?.exercise?.load.orEmpty()
                weights.all { sameWeight(it, weights.first()) } -> formatWeight(weights.first(), lifts.imperial)
                // Set by set, in the same order as the reps above.
                else -> weights.joinToString("  ") { if (it > 0) formatWeight(it, lifts.imperial) else "–" }
            }
            if (load.isNotBlank() && !load.equals("bodyweight", ignoreCase = true)) {
                Text(load, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            lifts.comparisons[exerciseKey(name)]?.let { comparison ->
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (comparison.isProgress) {
                        Icon(Icons.AutoMirrored.Rounded.TrendingUp, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        comparison.label(lifts.imperial),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (comparison.isProgress) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
fun SwapSheet(exerciseName: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var reason by remember { mutableStateOf(swapReasons.first()) }
    var detail by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Text("Swap $exerciseName", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "Tell your trainer why and they'll find something that fills the same slot.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                swapReasons.forEach { option ->
                    FilterChip(selected = reason == option, onClick = { reason = option }, label = { Text(option) })
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = detail,
                onValueChange = { detail = it.take(200) },
                label = { Text("Anything else? (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { onConfirm(if (detail.isBlank()) reason else "$reason. $detail") },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) { Text("Find a replacement") }
        }
    }
}
