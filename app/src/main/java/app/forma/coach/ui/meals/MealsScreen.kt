package app.forma.coach.ui.meals

import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import app.forma.coach.ui.components.ProgressBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import app.forma.coach.ui.components.NutrientRow
import app.forma.coach.ui.components.SectionCard
import app.forma.coach.ui.components.SectionLabel
import app.forma.coach.ui.nav.appViewModel
import app.forma.coach.ui.theme.LocalDataColors
import app.forma.coach.ui.theme.NumberStyle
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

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
    val isToday = state.date == Days.today()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Meals", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            if (isToday) "Today" else state.date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable(enabled = !isToday) { vm.goToToday() },
                        )
                    }
                    IconButton(onClick = { vm.shiftDay(-1) }) { Icon(Icons.Rounded.ChevronLeft, "Previous day") }
                    IconButton(onClick = { vm.shiftDay(1) }, enabled = !isToday) { Icon(Icons.Rounded.ChevronRight, "Next day") }
                }
            }
            item { DaySummary(state.totals, state.profile.targets) }
            if (state.meals.isNotEmpty()) {
                item { NutrientBreakdown(state.totals, state.profile.targets, title = "Vitamins, minerals and more") }
            }
            if (state.meals.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Rounded.Restaurant,
                        if (isToday) "Nothing logged today" else "Nothing logged this day",
                        "Take a photo of what you're eating, or just describe it, and get the full nutrient breakdown.",
                    )
                }
            } else {
                items(state.meals, key = { it.id }) { meal -> MealRow(meal) { onOpenMeal(meal.id) } }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { onAddMeal(Days.key(state.date)) },
            icon = { Icon(Icons.Rounded.PhotoCamera, null) },
            text = { Text("Log a meal") },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
        )
    }
}

@Composable
private fun DaySummary(totals: NutrientValues, targets: Targets) {
    val colors = LocalDataColors.current
    SectionCard {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${totals.of(Nutrient.CALORIES).roundToInt()}", style = NumberStyle.copy(fontSize = 40.sp))
            Spacer(Modifier.width(6.dp))
            Text(
                "of ${targets.calories} kcal",
                Modifier.padding(bottom = 7.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CompactMacro("Protein", totals.of(Nutrient.PROTEIN), targets.proteinG, colors.protein, Modifier.weight(1f))
            CompactMacro("Carbs", totals.of(Nutrient.CARBS), targets.carbsG, colors.carbs, Modifier.weight(1f))
            CompactMacro("Fat", totals.of(Nutrient.FAT), targets.fatG, colors.fat, Modifier.weight(1f))
        }
    }
}

/** A macro in a third of the card's width: label above the numbers so three-digit values fit. */
@Composable
private fun CompactMacro(label: String, value: Double, target: Int, color: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${value.roundToInt()}", style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(
                " / $target g",
                Modifier.padding(bottom = 2.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(Modifier.height(6.dp))
        ProgressBar(if (target > 0) (value / target).toFloat() else 0f, color)
    }
}

/** Expandable list of every tracked nutrient beyond the headline macros, against daily values. */
@Composable
fun NutrientBreakdown(totals: NutrientValues, targets: Targets, title: String, initiallyExpanded: Boolean = false) {
    val colors = LocalDataColors.current
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    SectionCard(onClick = { expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionLabel(title)
                if (!expanded) {
                    Spacer(Modifier.height(4.dp))
                    val covered = Nutrient.micros.count { !it.isLimit && totals.of(it) >= it.dailyValue * 0.5 }
                    val total = Nutrient.micros.count { !it.isLimit }
                    Text(
                        "$covered of $total micronutrients at 50% of daily value or more",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
        }
        AnimatedVisibility(expanded) {
            Column {
                listOf(NutrientGroup.DETAIL, NutrientGroup.MINERAL, NutrientGroup.VITAMIN).forEach { group ->
                    Spacer(Modifier.height(14.dp))
                    Text(group.label, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Nutrient.entries.filter { it.group == group }.forEach { n ->
                        NutrientRow(n, totals.of(n), targets.targetFor(n), colors.good, colors.caution)
                    }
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
    SectionCard(onClick = onClick, padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MealThumb(meal.photoPath, Modifier.size(64.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${meal.mealType.label} · ${mealTime(meal.timestamp)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(meal.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "P ${t.of(Nutrient.PROTEIN).roundToInt()} g · C ${t.of(Nutrient.CARBS).roundToInt()} g · F ${t.of(Nutrient.FAT).roundToInt()} g",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text("${t.of(Nutrient.CALORIES).roundToInt()}", style = NumberStyle.copy(fontSize = 22.sp))
                Text("kcal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun MealThumb(photoPath: String?, modifier: Modifier = Modifier) {
    val shape = MaterialTheme.shapes.medium
    if (photoPath != null) {
        AsyncImage(
            model = File(photoPath),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    } else {
        Box(
            modifier
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Restaurant, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

fun mealTime(timestamp: Long): String =
    Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
