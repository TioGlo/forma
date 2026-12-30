@file:OptIn(ExperimentalLayoutApi::class)

package app.forma.coach.ui.today

import android.text.format.DateFormat
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import app.forma.coach.AppContainer
import app.forma.coach.data.DailyInsight
import app.forma.coach.data.Days
import app.forma.coach.data.MealType
import app.forma.coach.data.Nutrient
import app.forma.coach.data.NutrientValues
import app.forma.coach.data.Profile
import app.forma.coach.data.dietStated
import app.forma.coach.data.TrainingStats
import app.forma.coach.data.Workout
import app.forma.coach.data.WorkoutStatus
import app.forma.coach.data.durationLabel
import app.forma.coach.data.formatAmount
import app.forma.coach.data.kgToLb
import app.forma.coach.data.of
import app.forma.coach.data.steps
import app.forma.coach.data.targetFor
import app.forma.coach.data.total
import app.forma.coach.data.trainingStats
import app.forma.coach.data.weightKg
import app.forma.coach.health.HealthSnapshot
import app.forma.coach.ui.components.ApiKeyNotice
import app.forma.coach.ui.components.DietDialog
import app.forma.coach.ui.components.DietNotice
import app.forma.coach.ui.components.CoachNote
import app.forma.coach.ui.components.ErrorNotice
import app.forma.coach.ui.components.MacroAmount
import app.forma.coach.ui.components.PrimaryButton
import app.forma.coach.ui.components.SecondaryButton
import app.forma.coach.ui.components.Section
import app.forma.coach.ui.components.SessionBar
import app.forma.coach.ui.components.Stat
import app.forma.coach.ui.components.sideInsets
import app.forma.coach.ui.nav.appViewModel
import app.forma.coach.ui.theme.LocalFormaColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** How often Health Connect is read again while Today is on screen. */
private const val HEALTH_REFRESH_MILLIS = 60_000L

data class TodayState(
    val loaded: Boolean = false,
    val today: LocalDate = Days.today(),
    val profile: Profile = Profile(),
    val totals: NutrientValues = emptyMap(),
    val mealCount: Int = 0,
    /** Calories of each kind of meal logged today, in the order they are eaten. */
    val byMeal: List<Pair<MealType, Double>> = emptyList(),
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
                byMeal = MealType.entries
                    .map { type -> type to meals.filter { it.mealType == type }.sumOf { it.totals.of(Nutrient.CALORIES) } }
                    .filter { it.second > 0 },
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

    private var healthRead: Job? = null

    /** Reads Health Connect again, unless a read is already on its way. */
    fun refreshHealth() {
        if (healthRead?.isActive == true) return
        healthRead = viewModelScope.launch {
            val snapshot = runCatching { c.health.snapshot() }.getOrNull()
            transient.update { it.copy(health = snapshot) }
        }
    }

    fun setDiet(from: Profile) {
        viewModelScope.launch { c.settings.updateProfile { it.copy(diet = from.diet, avoid = from.avoid, dietNotes = from.dietNotes) } }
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
    // Health data comes from other apps, so nothing announces a change: read it each time this
    // screen comes to the front, and again every minute for as long as it stays there.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.refreshHealth()
                delay(HEALTH_REFRESH_MILLIS)
            }
        }
    }

    val scroll = rememberScrollState()
    var askDiet by rememberSaveable { mutableStateOf(false) }
    var fieldHeight by remember { mutableIntStateOf(0) }
    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current)
    val fieldAtTop by remember(statusBar) { derivedStateOf { scroll.value < fieldHeight - statusBar } }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll),
        ) {
            DayField(
                state,
                onOpenSettings = onOpenSettings,
                onOpenMeals = onOpenMeals,
                onAddMeal = { onAddMeal(Days.key(state.today)) },
                modifier = Modifier.onSizeChanged { fieldHeight = it.height },
            )
            Column(
                Modifier.sideInsets().padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(34.dp),
            ) {
                if (state.loaded && !state.hasKey) ApiKeyNotice(onOpenSettings)
                if (state.loaded && !state.profile.dietStated) DietNotice(onSet = { askDiet = true })
                Training(state, onOpenTrain, onOpenWorkout)
                Insight(state, vm::refreshInsight, onOpenCoach)
                state.health?.takeIf { !it.isEmpty }?.let { Health(it, state.profile.useImperial) }
            }
        }
        // Scrolled content passes under the clock, so the strip behind it keeps the colour of the page there.
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(if (fieldAtTop) LocalFormaColors.current.field else MaterialTheme.colorScheme.background),
        )
    }

    if (askDiet) {
        DietDialog(state.profile, onDismiss = { askDiet = false }) {
            vm.setDiet(it)
            askDiet = false
        }
    }
}

/** The day's food, on the day's colour: how much is left, what it was spent on, and the way to add more. */
@Composable
private fun DayField(
    state: TodayState,
    onOpenSettings: () -> Unit,
    onOpenMeals: () -> Unit,
    onAddMeal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFormaColors.current
    val targets = state.profile.targets
    val left = (targets.calories - state.totals.of(Nutrient.CALORIES)).roundToInt()
    Surface(modifier.fillMaxWidth(), color = colors.field, contentColor = colors.onField) {
        Column(
            Modifier
                .statusBarsPadding()
                .sideInsets()
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.today.format(DateTimeFormatter.ofPattern("EEEE d MMMM")),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton(onClick = onOpenSettings, modifier = Modifier.padding(start = 8.dp)) {
                    Icon(Icons.Rounded.Settings, "Settings")
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "%,d kcal\n%s".format(abs(left), if (left >= 0) "to go today" else "over today"),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.displayLarge,
                // Until the day is read from disk the numbers would be somebody else's.
                color = if (state.loaded) colors.onField else colors.field,
            )
            Column(Modifier.clickable(onClickLabel = "Open meals", onClick = onOpenMeals)) {
                Spacer(Modifier.height(18.dp))
                DayBar(state.byMeal, targets.calories)
                Spacer(Modifier.height(10.dp))
                if (state.byMeal.isEmpty()) {
                    Text("Nothing logged yet.", style = MaterialTheme.typography.bodyMedium, color = colors.onFieldMuted)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.byMeal.forEach { (type, kcal) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(10.dp)
                                        .background(colors.meal(type), RoundedCornerShape(2.dp)),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("${type.label} ${kcal.roundToInt()}", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    listOf(
                        Triple("Protein", Nutrient.PROTEIN, targets.proteinG),
                        Triple("Carbs", Nutrient.CARBS, targets.carbsG),
                        Triple("Fat", Nutrient.FAT, targets.fatG),
                    ).forEach { (label, nutrient, target) ->
                        MacroAmount(
                            label, state.totals.of(nutrient), target, Modifier.weight(1f),
                            muted = colors.onFieldMuted, track = colors.fieldTrack,
                        )
                    }
                }
                if (state.mealCount > 0) {
                    Spacer(Modifier.height(18.dp))
                    Text(lowestSoFar(state), style = MaterialTheme.typography.bodyMedium, color = colors.onFieldMuted)
                }
            }
            Spacer(Modifier.height(22.dp))
            PrimaryButton(onClick = onAddMeal, modifier = Modifier.fillMaxWidth()) { Text("Log a meal") }
        }
    }
}

/** The day's calories as one bar: a block for each meal, and the space that is left. */
@Composable
private fun DayBar(meals: List<Pair<MealType, Double>>, target: Int) {
    val colors = LocalFormaColors.current
    val eaten = meals.sumOf { it.second }
    // Over target, the bar is the whole of what was eaten.
    val whole = maxOf(eaten, target.toDouble()).coerceAtLeast(1.0)
    Row(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .clip(MaterialTheme.shapes.small)
            .background(colors.fieldTrack)
            .clearAndSetSemantics { contentDescription = "${eaten.roundToInt()} of $target kcal eaten" },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        meals.forEach { (type, kcal) ->
            Box(
                Modifier
                    .weight((kcal / whole).toFloat().coerceAtLeast(0.005f))
                    .fillMaxHeight()
                    .background(colors.meal(type)),
            )
        }
        val rest = ((whole - eaten) / whole).toFloat()
        if (rest > 0.001f) Spacer(Modifier.weight(rest))
    }
}

/** The three micronutrients furthest from their daily value, said in a sentence. */
private fun lowestSoFar(state: TodayState): String {
    val targets = state.profile.targets
    val lowest = Nutrient.micros.filter { !it.isLimit }
        .map { it to state.totals.of(it) / targets.targetFor(it) }
        .sortedBy { it.second }
        .take(3)
        .map { (nutrient, fraction) -> "${nutrient.label.sentenceCase()} (${(fraction * 100).roundToInt()}%)" }
    return "Lowest so far: ${lowest.dropLast(1).joinToString(", ")} and ${lowest.last()}."
}

/** "Vitamin D" becomes "vitamin D": only the first word is lowered, and only when it is a word. */
private fun String.sentenceCase(): String = if (length > 1 && this[1].isLowerCase()) replaceFirstChar { it.lowercase() } else this

@Composable
private fun Training(state: TodayState, onOpenTrain: () -> Unit, onOpenWorkout: (Long) -> Unit) {
    val done = state.doneToday
    val next = state.upNext
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        when {
            next != null -> {
                val active = next.status == WorkoutStatus.ACTIVE
                Text(next.plan.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (active) "${next.completedSets} of ${next.totalSteps} sets done." else "${next.plan.estimatedMinutes} minutes. ${next.plan.focus}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = muted,
                )
                Spacer(Modifier.height(16.dp))
                SessionBar(next)
                Spacer(Modifier.height(16.dp))
                PrimaryButton(onClick = { onOpenWorkout(next.id) }) {
                    Text(if (active) "Pick up where you left off" else "Open today's session")
                }
            }
            done != null -> {
                Text("${done.plan.title}, done", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "${durationLabel(done.durationSeconds)} today" + (done.rpe?.let { ", effort $it out of 10." } ?: "."),
                    style = MaterialTheme.typography.bodyLarge,
                    color = muted,
                )
                Spacer(Modifier.height(16.dp))
                SessionBar(done)
                Spacer(Modifier.height(16.dp))
                SecondaryButton(onClick = { onOpenWorkout(done.id) }) { Text("Review the session") }
            }
            else -> {
                Text("No session yet today", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Say how long you have and your trainer builds one around your equipment.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = muted,
                )
                Spacer(Modifier.height(16.dp))
                PrimaryButton(onClick = onOpenTrain) { Text("Build a session") }
            }
        }
        state.stats?.let {
            Spacer(Modifier.height(26.dp))
            Week(it, state.profile.sessionsPerWeek)
        }
    }
}

@Composable
private fun Week(stats: TrainingStats, weeklyGoal: Int) {
    val todayIndex = Days.today().dayOfWeek.value - 1
    val names = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        names.forEachIndexed { i, name ->
            val trained = stats.weekDays.getOrElse(i) { false }
            Box(
                Modifier
                    .size(38.dp)
                    .then(
                        when {
                            trained -> Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
                            i == todayIndex -> Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                            else -> Modifier
                        },
                    )
                    .clearAndSetSemantics { contentDescription = if (trained) "$name, trained" else name },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    name.take(1),
                    style = MaterialTheme.typography.titleMedium,
                    color = when {
                        trained -> MaterialTheme.colorScheme.onPrimary
                        i == todayIndex -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        weekInWords(stats, weeklyGoal),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun weekInWords(stats: TrainingStats, weeklyGoal: Int): String {
    val done = stats.sessionsThisWeek
    val week = when {
        done > weeklyGoal -> "$done sessions this week, ${done - weeklyGoal} more than planned"
        done == weeklyGoal -> "All $weeklyGoal sessions done this week"
        else -> "$done of $weeklyGoal sessions this week"
    }
    return if (stats.weekStreak > 1) "$week. ${stats.weekStreak} weeks in a row." else "$week."
}

@Composable
private fun Insight(state: TodayState, onRefresh: () -> Unit, onOpenCoach: () -> Unit) {
    val insight = state.insight
    CoachNote(
        text = when {
            insight != null -> insight.text
            state.insightLoading -> "Looking over your day…"
            else -> "Want a quick read on your day? I'll say what's going well and one thing to do next."
        },
    ) {
        state.insightError?.let {
            Spacer(Modifier.height(10.dp))
            ErrorNotice(it)
        }
        Spacer(Modifier.height(if (insight == null) 14.dp else 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (insight == null) {
                PrimaryButton(onClick = onRefresh, enabled = state.hasKey, busy = state.insightLoading) { Text("Read my day") }
                Spacer(Modifier.width(4.dp))
            }
            TextButton(onClick = onOpenCoach) { Text("Ask your coach", color = LocalContentColor.current) }
            if (insight != null && state.hasKey) {
                Spacer(Modifier.weight(1f))
                if (state.insightLoading) {
                    CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                } else {
                    IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, "Read my day again") }
                }
            }
        }
    }
}

@Composable
private fun Health(health: HealthSnapshot, imperial: Boolean) {
    Section("From Health Connect") {
        val figures = buildList {
            health.stepsToday?.let { add("%,d".format(it) to "steps") }
            health.sleepMinutes?.let { add("${it / 60}h ${it % 60}m" to "sleep") }
            health.activeKcalToday?.let { add("${it.roundToInt()}" to "active kcal") }
            health.weightKg?.let { kg ->
                add((if (imperial) "${formatAmount(kg.kgToLb())} lb" else "${formatAmount(kg)} kg") to "weight")
            }
            health.restingHeartRate?.let { add("$it" to "resting bpm") }
        }
        figures.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (value, label) -> Stat(value, label, Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (health.recentActivities.isNotEmpty()) {
            Text(
                "Recently: " + health.recentActivities.take(3).joinToString(", ") { "${it.title} for ${it.minutes} min" } + ".",
                Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val checkedAt = DateFormat.getTimeFormat(LocalContext.current).format(Date(health.readAtMillis))
        Text(
            "Checked at $checkedAt.",
            Modifier.padding(top = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
