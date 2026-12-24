@file:OptIn(ExperimentalLayoutApi::class)

package app.forma.coach.ui.train

import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.forma.coach.AppContainer
import app.forma.coach.data.durationLabel
import app.forma.coach.data.Days
import app.forma.coach.data.EquipmentItem
import app.forma.coach.data.LiftSummary
import app.forma.coach.data.formatWeight
import app.forma.coach.data.liftSummaries
import app.forma.coach.data.mergeWeights
import app.forma.coach.data.needsWeights
import app.forma.coach.data.parseWeightListKg
import app.forma.coach.data.sameWeight
import app.forma.coach.data.weightUnit
import app.forma.coach.data.weightsLabel
import app.forma.coach.data.Profile
import app.forma.coach.data.TrainingStats
import app.forma.coach.data.Workout
import app.forma.coach.data.WorkoutRequest
import app.forma.coach.data.WorkoutStatus
import app.forma.coach.data.trainingStats
import app.forma.coach.ui.components.ApiKeyNotice
import app.forma.coach.ui.components.ErrorNotice
import app.forma.coach.ui.components.SectionCard
import app.forma.coach.ui.components.SectionLabel
import app.forma.coach.ui.components.StatTile
import app.forma.coach.ui.components.ThinkingIndicator
import app.forma.coach.ui.nav.appViewModel
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TrainState(
    val loaded: Boolean = false,
    val hasKey: Boolean = true,
    val profile: Profile = Profile(),
    val equipment: List<EquipmentItem> = emptyList(),
    /** Sessions not finished yet: the one in progress first, then a plan that has not been started. */
    val unfinished: List<Workout> = emptyList(),
    val history: List<Workout> = emptyList(),
    val stats: TrainingStats? = null,
    /** Progress on each weighted lift, the most recently trained first. */
    val lifts: List<LiftSummary> = emptyList(),
    val request: WorkoutRequest = WorkoutRequest(),
    val generating: Boolean = false,
    val error: String? = null,
    val createdId: Long? = null,
)

private data class TrainLocal(
    val request: WorkoutRequest = WorkoutRequest(),
    val generating: Boolean = false,
    val error: String? = null,
    val createdId: Long? = null,
)

class TrainViewModel(private val c: AppContainer) : ViewModel() {
    private val local = MutableStateFlow(TrainLocal())

    init {
        viewModelScope.launch {
            val minutes = c.settings.profile.first().sessionMinutes
            local.update { it.copy(request = it.request.copy(minutes = minutes)) }
        }
    }

    // Week counts follow the calendar, since this screen can outlive the day it was opened on.
    @OptIn(ExperimentalCoroutinesApi::class)
    val state = Days.flow().flatMapLatest { today ->
        combine(
            c.settings.profile,
            c.settings.equipment,
            c.workouts.observeAll(),
            c.ai.ready,
            local,
        ) { profile, equipment, workouts, hasKey, l ->
            val done = workouts.filter { it.status == WorkoutStatus.DONE }.sortedByDescending { it.completedAt ?: 0 }
            TrainState(
                loaded = true,
                hasKey = hasKey,
                profile = profile,
                equipment = equipment,
                unfinished = workouts.filter { it.status == WorkoutStatus.ACTIVE } +
                    workouts.filter { it.status == WorkoutStatus.PLANNED },
                history = done,
                stats = trainingStats(done, today),
                lifts = liftSummaries(done),
                request = l.request,
                generating = l.generating,
                error = l.error,
                createdId = l.createdId,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrainState())

    fun setRequest(change: (WorkoutRequest) -> WorkoutRequest) = local.update { it.copy(request = change(it.request)) }

    fun consumeCreated() = local.update { it.copy(createdId = null) }

    fun discard(id: Long) {
        viewModelScope.launch { c.workouts.delete(id) }
    }

    fun generate() {
        if (local.value.generating) return
        local.update { it.copy(generating = true, error = null) }
        viewModelScope.launch {
            runCatching {
                val request = local.value.request
                val plan = c.ai.generateWorkout(request)
                c.workouts.addPlanned(plan, request)
            }.onSuccess { id ->
                local.update { it.copy(generating = false, createdId = id, request = it.request.copy(note = "")) }
            }.onFailure { e ->
                local.update { it.copy(generating = false, error = e.message ?: "Couldn't build a session. Try again.") }
            }
        }
    }
}

fun workoutIcon(type: String): ImageVector = when (type) {
    "hiit" -> Icons.Rounded.Bolt
    "yoga" -> Icons.Rounded.SelfImprovement
    "mobility" -> Icons.Rounded.AccessibilityNew
    "cardio" -> Icons.AutoMirrored.Rounded.DirectionsRun
    else -> Icons.Rounded.FitnessCenter
}

private val typeOptions = listOf(
    "auto" to "Coach's pick",
    "strength" to "Strength",
    "hiit" to "HIIT",
    "yoga" to "Yoga",
    "mobility" to "Mobility",
    "cardio" to "Cardio",
)
private val energyOptions = listOf("low" to "Low", "normal" to "Normal", "high" to "High")
private val focusOptions = listOf(
    "auto" to "Coach decides",
    "full body" to "Full body",
    "upper body" to "Upper",
    "lower body" to "Lower",
    "core" to "Core",
)
private val minuteOptions = listOf(10, 15, 20, 30, 45, 60)

@Composable
fun TrainScreen(onOpenWorkout: (Long) -> Unit, onEditEquipment: () -> Unit, onOpenSettings: () -> Unit) {
    val vm = appViewModel { c, _ -> TrainViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    var confirmDiscard by remember { mutableStateOf<Workout?>(null) }

    confirmDiscard?.let { workout ->
        AlertDialog(
            onDismissRequest = { confirmDiscard = null },
            title = { Text("Discard this session?") },
            text = {
                Text(
                    "You've logged ${workout.completedSets} of ${workout.totalSteps} sets in \"${workout.plan.title}\". " +
                        "Discarding removes them, and your trainer won't count this session.",
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.discard(workout.id); confirmDiscard = null }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = null }) { Text("Keep it") } },
        )
    }

    LaunchedEffect(state.createdId) {
        state.createdId?.let { id ->
            vm.consumeCreated()
            onOpenWorkout(id)
        }
    }

    if (state.generating) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            ThinkingIndicator(
                listOf(
                    "Reading your training history…",
                    "Checking what equipment you have…",
                    "Choosing today's movements…",
                    "Setting sets, reps and rests…",
                    "Writing your coaching cues…",
                ),
                Modifier.padding(32.dp),
            )
        }
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text("Train", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Your trainer builds each session around your kit and how the last one went.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.loaded && !state.hasKey) ApiKeyNotice(onOpenSettings)

        state.stats?.takeIf { it.totalSessions > 0 }?.let { stats ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("${stats.totalSessions}", "sessions", Icons.Rounded.EmojiEvents, Modifier.weight(1f))
                StatTile(
                    "${stats.sessionsThisWeek}/${state.profile.sessionsPerWeek}", "this week", Icons.Rounded.FitnessCenter,
                    Modifier.weight(1f),
                )
                StatTile(
                    "${stats.weekStreak} wk", "streak", Icons.Rounded.LocalFireDepartment, Modifier.weight(1f),
                    MaterialTheme.colorScheme.secondary,
                )
                StatTile("${stats.totalMinutes}", "minutes", Icons.Rounded.Timer, Modifier.weight(1f), MaterialTheme.colorScheme.tertiary)
            }
        }

        state.unfinished.forEach { workout ->
            val active = workout.status == WorkoutStatus.ACTIVE
            SectionCard(color = MaterialTheme.colorScheme.primaryContainer) {
                val on = MaterialTheme.colorScheme.onPrimaryContainer
                Text(if (active) "IN PROGRESS" else "READY WHEN YOU ARE", style = MaterialTheme.typography.labelSmall, color = on)
                Spacer(Modifier.height(6.dp))
                Text(workout.plan.title, style = MaterialTheme.typography.titleLarge, color = on)
                Text(
                    buildString {
                        append("${workout.plan.estimatedMinutes} min · ${workout.plan.focus}")
                        if (active && workout.completedSets > 0) append(" · ${workout.completedSets} of ${workout.totalSteps} sets done")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = on,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onOpenWorkout(workout.id) }) { Text(if (active) "Continue" else "View session") }
                    TextButton(
                        // Logged sets are only thrown away on purpose.
                        onClick = { if (workout.completedSets > 0) confirmDiscard = workout else vm.discard(workout.id) },
                    ) { Text("Discard", color = on) }
                }
            }
        }

        SectionCard {
            SectionLabel(if (state.unfinished.isEmpty()) "Build today's session" else "Or build a different one")
            Spacer(Modifier.height(14.dp))

            ChoiceRow("What kind?", typeOptions, state.request.type) { v -> vm.setRequest { it.copy(type = v) } }
            Spacer(Modifier.height(14.dp))
            ChoiceRow("How long?", minuteOptions.map { it to "$it min" }, state.request.minutes) { v ->
                vm.setRequest { it.copy(minutes = v) }
            }
            Spacer(Modifier.height(14.dp))
            ChoiceRow("Energy today", energyOptions, state.request.energy) { v -> vm.setRequest { it.copy(energy = v) } }
            if (state.request.type in setOf("auto", "strength", "hiit")) {
                Spacer(Modifier.height(14.dp))
                ChoiceRow("Focus", focusOptions, state.request.focus) { v -> vm.setRequest { it.copy(focus = v) } }
            }
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = state.request.note,
                onValueChange = { text -> vm.setRequest { it.copy(note = text.take(300)) } },
                label = { Text("Anything your trainer should know?") },
                placeholder = { Text("e.g. tight hamstrings, keep it quiet, slept badly") },
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            state.error?.let {
                Spacer(Modifier.height(12.dp))
                ErrorNotice(it)
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = vm::generate,
                enabled = state.hasKey,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Create my session")
            }
        }

        SectionCard(onClick = onEditEquipment) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SectionLabel("Your equipment")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (state.equipment.isEmpty()) "Bodyweight only. Tap to add what you have."
                        else state.equipment.joinToString(", ") { item ->
                            if (item.weightsKg.isEmpty()) item.name
                            else "${item.name} (${item.weightsKg.joinToString(", ") { formatWeight(it, state.profile.useImperial) }})"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    state.equipment.filter { it.needsWeights }.takeIf { it.isNotEmpty() }?.let { missing ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Add the weights you have for ${missing.joinToString(" and ") { it.name.lowercase() }}, so your trainer can set real loads and move you up.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (state.lifts.isNotEmpty()) LiftsCard(state.lifts, state.profile.useImperial)

        if (state.history.isNotEmpty()) {
            SectionLabel("History", Modifier.padding(top = 4.dp))
            state.history.take(30).forEach { workout -> HistoryRow(workout) { onOpenWorkout(workout.id) } }
        }
    }
}

@Composable
private fun <T> ChoiceRow(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Text(label, style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, text) ->
            FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(text) })
        }
    }
}

/** Where each weighted lift started and where it is now. */
@Composable
private fun LiftsCard(lifts: List<LiftSummary>, imperial: Boolean) {
    var all by rememberSaveable { mutableStateOf(false) }
    SectionCard {
        SectionLabel("Your lifts")
        Spacer(Modifier.height(2.dp))
        Text(
            "The weight you log on each set. Your trainer moves you up from here.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        (if (all) lifts else lifts.take(5)).forEach { lift ->
            val gained = lift.latest.topKg - lift.first.topKg
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(lift.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "Last: ${lift.latest.text(imperial)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        when {
                            lift.sessions < 2 -> formatWeight(lift.latest.topKg, imperial)
                            sameWeight(gained, 0.0) -> formatWeight(lift.latest.topKg, imperial)
                            else -> "${formatWeight(lift.first.topKg, imperial)} → ${formatWeight(lift.latest.topKg, imperial)}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = if (gained > 0 && !sameWeight(gained, 0.0)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        if (lift.sessions == 1) "1 session" else "${lift.sessions} sessions",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (lifts.size > 5) {
            TextButton(onClick = { all = !all }) { Text(if (all) "Show fewer" else "Show all ${lifts.size}") }
        }
    }
}

@Composable
private fun HistoryRow(workout: Workout, onClick: () -> Unit) {
    SectionCard(onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) { Icon(workoutIcon(workout.plan.type), null, tint = MaterialTheme.colorScheme.primary) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(workout.plan.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val date = Days.dateOf(workout.completedAt ?: workout.createdAt)
                Text(
                    "${date.format(DateTimeFormatter.ofPattern("EEE d MMM"))} · ${durationLabel(workout.durationSeconds)} · " +
                        "${workout.completedSets}/${workout.totalSteps} sets",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            workout.rpe?.let {
                Column(horizontalAlignment = Alignment.End) {
                    Text("$it/10", style = MaterialTheme.typography.titleSmall)
                    Text("effort", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Equipment
// ---------------------------------------------------------------------------------------------

@Composable
fun EquipmentScreen(onBack: () -> Unit) {
    val vm = appViewModel { c, _ -> EquipmentViewModel(c) }
    val items by vm.items.collectAsStateWithLifecycle()
    val custom by vm.customName.collectAsStateWithLifecycle()
    val imperial by vm.imperial.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        app.forma.coach.ui.components.FormaTopBar("Your equipment", onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Sessions only use what's listed here. For anything that comes in weights, add the ones you have: your trainer picks from them and moves you up to the next one when you're ready.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                app.forma.coach.data.EquipmentPresets.forEach { preset ->
                    FilterChip(
                        selected = items.any { it.id == preset.id },
                        onClick = { vm.toggle(preset.id, preset.name) },
                        label = { Text(preset.name) },
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = custom,
                    onValueChange = vm::setCustomName,
                    label = { Text("Something else") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                OutlinedButton(onClick = vm::addCustom, enabled = custom.isNotBlank()) { Text("Add") }
            }

            if (items.isNotEmpty()) SectionLabel("Details", Modifier.padding(top = 6.dp))
            items.forEach { item ->
                val hint = app.forma.coach.data.EquipmentPresets.firstOrNull { it.id == item.id }?.detailHint.orEmpty()
                SectionCard(padding = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { vm.remove(item.id) }) { Text("Remove") }
                    }
                    item.weightsLabel()?.let { label -> WeightsEditor(item, label, imperial, vm) }
                    OutlinedTextField(
                        value = item.detail,
                        onValueChange = { vm.setDetail(item.id, it) },
                        label = { Text("Details (optional)") },
                        placeholder = { Text(hint.ifBlank { "Anything useful, e.g. size or resistance" }) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** The weights the user owns of one piece of kit: a chip each, and a field that takes one or several at once. */
@Composable
private fun WeightsEditor(item: EquipmentItem, label: String, imperial: Boolean, vm: EquipmentViewModel) {
    var text by rememberSaveable(item.id) { mutableStateOf("") }
    val unit = weightUnit(imperial)
    val add = {
        if (vm.addWeights(item.id, text)) text = ""
    }
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (item.weightsKg.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item.weightsKg.forEach { kg ->
                InputChip(
                    selected = false,
                    onClick = { vm.removeWeight(item.id, kg) },
                    label = { Text(formatWeight(kg, imperial)) },
                    trailingIcon = { Icon(Icons.Rounded.Close, "Remove ${formatWeight(kg, imperial)}", Modifier.size(16.dp)) },
                )
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(60) },
            label = { Text("Add weights ($unit)") },
            placeholder = { Text(if (imperial) "e.g. 10, 15, 20" else "e.g. 5, 8, 10") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        OutlinedButton(onClick = add, enabled = text.isNotBlank()) { Text("Add") }
    }
    Spacer(Modifier.height(10.dp))
}

class EquipmentViewModel(private val c: AppContainer) : ViewModel() {
    // Edited locally and written through, so typing never waits on a disk round trip.
    val items = MutableStateFlow<List<EquipmentItem>>(emptyList())
    val customName = MutableStateFlow("")
    val imperial = c.settings.profile.map { it.useImperial }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        viewModelScope.launch { items.value = c.settings.equipment.first() }
    }

    /** Adds the weights typed in [text], in the user's unit. False when it holds none. */
    fun addWeights(id: String, text: String): Boolean {
        val more = parseWeightListKg(text, imperial.value)
        if (more.isEmpty()) return false
        commit { list -> list.map { if (it.id == id) it.copy(weightsKg = mergeWeights(it.weightsKg, more).take(MAX_WEIGHTS)) else it } }
        return true
    }

    fun removeWeight(id: String, kg: Double) = commit { list ->
        list.map { item -> if (item.id == id) item.copy(weightsKg = item.weightsKg.filterNot { sameWeight(it, kg) }) else item }
    }

    private fun commit(change: (List<EquipmentItem>) -> List<EquipmentItem>) {
        val updated = change(items.value)
        items.value = updated
        viewModelScope.launch { c.settings.setEquipment(updated) }
    }

    fun toggle(id: String, name: String) = commit { list ->
        if (list.any { it.id == id }) list.filterNot { it.id == id } else list + EquipmentItem(id, name)
    }

    fun remove(id: String) = commit { list -> list.filterNot { it.id == id } }

    fun setDetail(id: String, detail: String) = commit { list ->
        list.map { if (it.id == id) it.copy(detail = detail.take(120)) else it }
    }

    fun setCustomName(name: String) {
        customName.value = name.take(40)
    }

    fun addCustom() {
        val name = customName.value.trim()
        if (name.isEmpty()) return
        commit { it + EquipmentItem("custom_${System.currentTimeMillis()}", name) }
        customName.value = ""
    }

    private companion object {
        const val MAX_WEIGHTS = 40
    }
}
