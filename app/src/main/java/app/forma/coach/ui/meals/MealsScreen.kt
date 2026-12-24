package app.forma.coach.ui.meals

import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.forma.coach.AppContainer
import app.forma.coach.data.Days
import app.forma.coach.data.Meal
import app.forma.coach.data.Nutrient
import app.forma.coach.data.NutrientGroup
import app.forma.coach.data.NutrientValues
import app.forma.coach.data.Profile
import app.forma.coach.data.Targets
import app.forma.coach.data.of
import app.forma.coach.data.targetFor
import app.forma.coach.data.total
import app.forma.coach.ui.components.EmptyState
import app.forma.coach.ui.components.MacroAmount
import app.forma.coach.ui.components.NutrientRow
import app.forma.coach.ui.components.Plate
import app.forma.coach.ui.components.PrimaryButton
import app.forma.coach.ui.nav.appViewModel
import app.forma.coach.ui.theme.PlateColor
import coil3.compose.AsyncImage
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class MealsState(
    val date: LocalDate = Days.today(),
    val meals: List<Meal> = emptyList(),
    val totals: NutrientValues = emptyMap(),
    val profile: Profile = Profile(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class MealsViewModel(c: AppContainer) : ViewModel() {
    /** The day being viewed, or null to follow today as the calendar moves on. */
    private val selected = MutableStateFlow<LocalDate?>(null)
    private val date = combine(selected, Days.flow()) { chosen, today -> chosen ?: today }.distinctUntilChanged()

    val state = combine(
        date,
        date.flatMapLatest { c.meals.observeDay(it) },
        c.settings.profile,
    ) { day, meals, profile ->
        // flatMapLatest can briefly pair the new date with the previous day's list.
        val forDay = meals.filter { it.dayKey == Days.key(day) }
        MealsState(day, forDay, forDay.map { it.totals }.total(), profile)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MealsState())

    fun shiftDay(days: Long) {
        val today = Days.today()
        val next = (selected.value ?: today).plusDays(days)
        selected.value = next.takeIf { it.isBefore(today) }
    }

    fun goToToday() {
        selected.value = null
    }
}

@Composable
fun MealsScreen(onAddMeal: (String) -> Unit, onOpenMeal: (Long) -> Unit) {
    val vm = appViewModel { c, _ -> MealsViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    val today = Days.today()
    val isToday = state.date == today

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (state.date) {
                    today -> "Today"
                    today.minusDays(1) -> "Yesterday"
                    else -> state.date.format(DateTimeFormatter.ofPattern("EEE d MMMM"))
                },
                Modifier
                    .weight(1f)
                    .clickable(enabled = !isToday, onClickLabel = "Back to today") { vm.goToToday() }
                    .semantics { heading() },
                style = MaterialTheme.typography.headlineLarge,
            )
            IconButton(onClick = { vm.shiftDay(-1) }) { Icon(Icons.Rounded.ChevronLeft, "Previous day") }
            IconButton(onClick = { vm.shiftDay(1) }, enabled = !isToday) { Icon(Icons.Rounded.ChevronRight, "Next day") }
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        ) {
            item { DaySummary(state.totals, state.profile.targets) }
            item { Spacer(Modifier.height(24.dp)) }
            if (state.meals.isEmpty()) {
                item {
                    EmptyState(
                        if (isToday) "Nothing on the plate yet" else "Nothing logged this day",
                        "Photograph what you're eating or describe it in a sentence. You get calories, macros, vitamins and minerals.",
                    )
                }
            } else {
                itemsIndexed(state.meals, key = { _, meal -> meal.id }) { index, meal ->
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 86.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    MealRow(meal) { onOpenMeal(meal.id) }
                }
                item { Spacer(Modifier.height(24.dp)) }
                item { NutrientBreakdown(state.totals, state.profile.targets, title = "Vitamins and minerals") }
            }
        }
        PrimaryButton(
            onClick = { onAddMeal(Days.key(state.date)) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) { Text("Log a meal") }
    }
}

@Composable
private fun DaySummary(totals: NutrientValues, targets: Targets) {
    Column {
        Text(
            "%,d of %,d kcal".format(totals.of(Nutrient.CALORIES).roundToInt(), targets.calories),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            MacroAmount("Protein", totals.of(Nutrient.PROTEIN), targets.proteinG, Modifier.weight(1f))
            MacroAmount("Carbs", totals.of(Nutrient.CARBS), targets.carbsG, Modifier.weight(1f))
            MacroAmount("Fat", totals.of(Nutrient.FAT), targets.fatG, Modifier.weight(1f))
        }
    }
}

/** Expandable list of every tracked nutrient beyond the headline macros, against daily values. */
@Composable
fun NutrientBreakdown(totals: NutrientValues, targets: Targets, title: String, initiallyExpanded: Boolean = false) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = if (expanded) "Hide the list" else "Show the list") { expanded = !expanded }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                val covered = Nutrient.micros.count { !it.isLimit && totals.of(it) >= it.dailyValue * 0.5 }
                val total = Nutrient.micros.count { !it.isLimit }
                Text(
                    "$covered of $total have reached half their daily value.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
        }
        AnimatedVisibility(expanded) {
            Column {
                listOf(NutrientGroup.DETAIL, NutrientGroup.MINERAL, NutrientGroup.VITAMIN).forEach { group ->
                    Spacer(Modifier.height(12.dp))
                    Text(group.label, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    Nutrient.entries.filter { it.group == group }.forEach { n -> NutrientRow(n, totals.of(n), targets.targetFor(n)) }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Percentages use standard adult daily values. Sugar, saturated fat, cholesterol and sodium are upper limits.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MealRow(meal: Meal, onClick: () -> Unit) {
    val t = meal.totals
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MealPlate(meal.photoPath, 70.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(meal.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "${meal.mealType.label} at ${mealTime(meal.timestamp)}, ${t.of(Nutrient.PROTEIN).roundToInt()} g protein",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text("${t.of(Nutrient.CALORIES).roundToInt()}", style = MaterialTheme.typography.titleLarge)
            Text("kcal", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A meal's photo, served on a plate. */
@Composable
fun MealPlate(photoPath: String?, size: Dp, modifier: Modifier = Modifier) {
    val china = PlateColor(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant)
    Plate(china, size, modifier) {
        if (photoPath != null) {
            AsyncImage(
                model = File(photoPath),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(size * 0.82f)
                    .clip(CircleShape),
            )
        } else {
            Icon(Icons.Rounded.Restaurant, null, Modifier.size(size * 0.36f))
        }
    }
}

fun mealTime(timestamp: Long): String =
    Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
