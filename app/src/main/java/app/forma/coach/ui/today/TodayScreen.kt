package app.forma.coach.ui.today

import java.time.LocalDate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.forma.coach.AppContainer
import app.forma.coach.data.durationLabel
import app.forma.coach.data.DailyInsight
import app.forma.coach.data.Days
import app.forma.coach.data.Nutrient
import app.forma.coach.data.NutrientValues
import app.forma.coach.data.Profile
import app.forma.coach.data.TrainingStats
import app.forma.coach.data.Workout
import app.forma.coach.data.WorkoutStatus
import app.forma.coach.data.formatAmount
import app.forma.coach.data.kgToLb
import app.forma.coach.data.of
import app.forma.coach.data.targetFor
import app.forma.coach.data.total
import app.forma.coach.data.trainingStats
import app.forma.coach.health.HealthSnapshot
import app.forma.coach.ui.components.ApiKeyNotice
import app.forma.coach.ui.components.ErrorNotice
import app.forma.coach.ui.components.MacroBar
import app.forma.coach.ui.components.ProgressBar
import app.forma.coach.ui.components.RingProgress
import app.forma.coach.ui.components.SectionCard
import app.forma.coach.ui.components.SectionLabel
import app.forma.coach.ui.components.StatTile
import app.forma.coach.ui.nav.appViewModel
import app.forma.coach.ui.theme.LocalDataColors
import app.forma.coach.ui.theme.NumberStyle
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TodayState(
    val loaded: Boolean = false,
    val today: LocalDate = Days.today(),
    val profile: Profile = Profile(),
    val totals: NutrientValues = emptyMap(),
    val mealCount: Int = 0,
    val stats: TrainingStats? = null,
    val upNext: Workout? = null,
    val doneToday: Workout? = null,
    val hasKey: Boolean = false,
    val insight: DailyInsight? = null,
    val insightLoading: Boolean = false,
    val insightError: String? = null,
    val health: HealthSnapshot? = null,
)

private data class Transient(
    val insightLoading: Boolean = false,
    val insightError: String? = null,
    val health: HealthSnapshot? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(private val c: AppContainer) : ViewModel() {
    private val transient = MutableStateFlow(Transient())

    // Follows the calendar: this screen can sit in the background across midnight.
    private val data = Days.flow().flatMapLatest { today ->
        combine(
            c.settings.profile,
            c.meals.observeDay(today),
            c.workouts.observeAll(),
            c.ai.ready,
            c.settings.insight,
        ) { profile, meals, workouts, hasKey, insight ->
            val done = workouts.filter { it.status == WorkoutStatus.DONE }
            TodayState(
                loaded = true,
                today = today,
                profile = profile,
                totals = meals.map { it.totals }.total(),
                mealCount = meals.size,
                stats = trainingStats(done, today),
                upNext = workouts.firstOrNull { it.status == WorkoutStatus.ACTIVE }
                    ?: workouts.firstOrNull { it.status == WorkoutStatus.PLANNED },
                doneToday = done.firstOrNull { it.dayKey == Days.key(today) },
                hasKey = hasKey,
                insight = insight?.takeIf { it.dayKey == Days.key(today) },
            )
        }
    }

    val state: StateFlow<TodayState> = combine(data, transient) { d, t ->
        d.copy(insightLoading = t.insightLoading, insightError = t.insightError, health = t.health)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayState())

    fun refreshHealth() {
        viewModelScope.launch {
            val snapshot = runCatching { c.health.snapshot() }.getOrNull()
            transient.update { it.copy(health = snapshot) }
        }
    }

    fun refreshInsight() {
        if (transient.value.insightLoading) return
        transient.update { it.copy(insightLoading = true, insightError = null) }
        viewModelScope.launch {
            runCatching { c.refreshInsight(force = true) }
                .onFailure { e -> transient.update { it.copy(insightError = e.message ?: "Couldn't get an insight.") } }
            transient.update { it.copy(insightLoading = false) }
        }
    }
}

@Composable
fun TodayScreen(
    onOpenSettings: () -> Unit,
    onOpenMeals: () -> Unit,
    onAddMeal: (String) -> Unit,
    onOpenTrain: () -> Unit,
    onOpenWorkout: (Long) -> Unit,
    onOpenCoach: () -> Unit,
) {
    val vm = appViewModel { c, _ -> TodayViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        vm.refreshHealth()
        onPauseOrDispose { }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    state.today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(greeting(state.profile.name), style = MaterialTheme.typography.headlineMedium)
            }
            IconButton(onClick = onOpenSettings) { Icon(Icons.Rounded.Settings, "Settings") }
        }

        if (state.loaded && !state.hasKey) ApiKeyNotice(onOpenSettings)

        NutritionCard(state, onOpenMeals) { onAddMeal(Days.todayKey()) }
        TrainingCard(state, onOpenTrain, onOpenWorkout)
        InsightCard(state, vm::refreshInsight, onOpenCoach)
        state.health?.takeIf { !it.isEmpty }?.let { HealthCard(it, state.profile.useImperial) }
    }
}

private fun greeting(name: String): String {
    val part = when (LocalTime.now().hour) {
        in 5..11 -> "Good morning"
        in 12..17 -> "Good afternoon"
        else -> "Good evening"
    }
    return if (name.isBlank()) part else "$part, $name"
}

@Composable
private fun NutritionCard(state: TodayState, onOpenMeals: () -> Unit, onAddMeal: () -> Unit) {
    val colors = LocalDataColors.current
    val targets = state.profile.targets
    val eaten = state.totals.of(Nutrient.CALORIES)
    val remaining = targets.calories - eaten
    SectionCard(onClick = onOpenMeals) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Nutrition")
            Spacer(Modifier.weight(1f))
            Text(
                if (state.mealCount == 0) "Nothing logged yet" else "${state.mealCount} logged",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            RingProgress(
                progress = (eaten / targets.calories).toFloat(),
                modifier = Modifier.size(128.dp),
                color = colors.calories,
                strokeWidth = 13.dp,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${eaten.roundToInt()}", style = NumberStyle.copy(fontSize = 30.sp), color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        "of ${targets.calories} kcal",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MacroBar("Protein", state.totals.of(Nutrient.PROTEIN), targets.proteinG.toDouble(), "g", colors.protein)
                MacroBar("Carbs", state.totals.of(Nutrient.CARBS), targets.carbsG.toDouble(), "g", colors.carbs)
                MacroBar("Fat", state.totals.of(Nutrient.FAT), targets.fatG.toDouble(), "g", colors.fat)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (remaining >= 0) "${remaining.roundToInt()} kcal left today" else "${(-remaining).roundToInt()} kcal over target",
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onAddMeal) {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Log meal")
            }
        }
        if (state.mealCount > 0) {
            Spacer(Modifier.height(14.dp))
            MicroHighlights(state)
        }
    }
}

/** The three micronutrients furthest from their daily value, so gaps are visible at a glance. */
@Composable
private fun MicroHighlights(state: TodayState) {
    val colors = LocalDataColors.current
    val targets = state.profile.targets
    val lowest = Nutrient.micros.filter { !it.isLimit }
        .map { it to state.totals.of(it) / targets.targetFor(it) }
        .sortedBy { it.second }
        .take(3)
    Text(
        "Lowest so far today",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        lowest.forEach { (nutrient, fraction) ->
            Column(Modifier.weight(1f)) {
                Text(nutrient.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                ProgressBar(fraction.toFloat(), colors.good, height = 5.dp)
                Spacer(Modifier.height(2.dp))
                Text(
                    "${(fraction * 100).roundToInt()}% of daily",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TrainingCard(state: TodayState, onOpenTrain: () -> Unit, onOpenWorkout: (Long) -> Unit) {
    val stats = state.stats
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Training")
            Spacer(Modifier.weight(1f))
            if (stats != null && stats.weekStreak > 1) {
                Icon(Icons.Rounded.LocalFireDepartment, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(4.dp))
                Text("${stats.weekStreak} week streak", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
            }
        }
        Spacer(Modifier.height(12.dp))

        val done = state.doneToday
        val next = state.upNext
        when {
            next != null -> {
                Text(next.plan.title, style = MaterialTheme.typography.titleLarge)
                Text(
                    "${next.plan.estimatedMinutes} min · ${next.plan.focus}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = { onOpenWorkout(next.id) }) {
                    Text(if (next.status == WorkoutStatus.ACTIVE) "Pick up where you left off" else "Open today's session")
                }
            }
            done != null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Done: ${done.plan.title}", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${durationLabel(done.durationSeconds)} · effort ${done.rpe ?: "–"}/10",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onOpenWorkout(done.id) }) { Text("Review") }
                }
            }
            else -> {
                Text("No session yet today", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Tell your trainer how much time you have and get a session built around your equipment.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = onOpenTrain) { Text("Build a session") }
            }
        }

        if (stats != null) {
            Spacer(Modifier.height(16.dp))
            WeekStrip(stats, state.profile.sessionsPerWeek)
        }
    }
}

@Composable
private fun WeekStrip(stats: TrainingStats, weeklyGoal: Int) {
    val todayIndex = Days.today().dayOfWeek.value - 1
    Row(verticalAlignment = Alignment.CenterVertically) {
        listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, label ->
            val trained = stats.weekDays.getOrElse(i) { false }
            Column(Modifier.width(34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                trained -> MaterialTheme.colorScheme.primary
                                i == todayIndex -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (trained) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
                Spacer(Modifier.height(4.dp))
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text("${stats.sessionsThisWeek} of $weeklyGoal", style = MaterialTheme.typography.titleMedium)
            Text("this week", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InsightCard(state: TodayState, onRefresh: () -> Unit, onOpenCoach: () -> Unit) {
    SectionCard(color = MaterialTheme.colorScheme.tertiaryContainer) {
        val onColor = MaterialTheme.colorScheme.onTertiaryContainer
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp), tint = onColor)
            Spacer(Modifier.width(8.dp))
            Text("COACH'S INSIGHT", style = MaterialTheme.typography.labelSmall, color = onColor)
            Spacer(Modifier.weight(1f))
            if (state.insightLoading) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = onColor)
            } else if (state.insight != null && state.hasKey) {
                IconButton(onClick = onRefresh, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Refresh, "Refresh insight", Modifier.size(18.dp), tint = onColor)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val insight = state.insight
        when {
            insight != null -> Text(insight.text, style = MaterialTheme.typography.bodyLarge, color = onColor)
            state.insightLoading -> Text("Looking over your day…", style = MaterialTheme.typography.bodyLarge, color = onColor)
            else -> Text(
                "Get a short read on your day so far: what's going well and one thing to do next.",
                style = MaterialTheme.typography.bodyLarge,
                color = onColor,
            )
        }
        state.insightError?.let {
            Spacer(Modifier.height(10.dp))
            ErrorNotice(it)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (insight == null) {
                FilledTonalButton(onClick = onRefresh, enabled = state.hasKey && !state.insightLoading) {
                    Text("Get today's insight")
                }
            }
            TextButton(onClick = onOpenCoach) { Text("Ask your coach", color = onColor) }
        }
    }
}

@Composable
private fun HealthCard(health: HealthSnapshot, imperial: Boolean) {
    SectionCard {
        SectionLabel("From Samsung Health / Health Connect")
        Spacer(Modifier.height(12.dp))
        val tiles = buildList<@Composable (Modifier) -> Unit> {
            health.stepsToday?.let { steps ->
                add { m -> StatTile("%,d".format(steps), "steps", Icons.AutoMirrored.Rounded.DirectionsWalk, m) }
            }
            health.sleepMinutes?.let { min ->
                add { m -> StatTile("${min / 60}h ${min % 60}m", "sleep", Icons.Rounded.Bedtime, m, MaterialTheme.colorScheme.tertiary) }
            }
            health.activeKcalToday?.let { kcal ->
                add { m -> StatTile("${kcal.roundToInt()}", "active kcal", Icons.Rounded.LocalFireDepartment, m, MaterialTheme.colorScheme.secondary) }
            }
            health.weightKg?.let { kg ->
                val text = if (imperial) "${formatAmount(kg.kgToLb())} lb" else "${formatAmount(kg)} kg"
                add { m -> StatTile(text, "weight", Icons.Rounded.MonitorWeight, m) }
            }
            health.restingHeartRate?.let { bpm ->
                add { m -> StatTile("$bpm", "resting bpm", Icons.Rounded.FavoriteBorder, m, MaterialTheme.colorScheme.error) }
            }
        }
        tiles.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { tile -> tile(Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(10.dp))
        }
        if (health.recentActivities.isNotEmpty()) {
            Text(
                "Recent: " + health.recentActivities.take(3).joinToString(" · ") { "${it.title} ${it.minutes} min" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Start,
            )
        }
    }
}
