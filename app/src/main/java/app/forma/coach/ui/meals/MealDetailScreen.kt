package app.forma.coach.ui.meals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.forma.coach.AppContainer
import app.forma.coach.data.Days
import app.forma.coach.data.Meal
import app.forma.coach.data.Profile
import app.forma.coach.data.formatAmount
import app.forma.coach.ui.components.CoachNote
import app.forma.coach.ui.components.FormaTopBar
import app.forma.coach.ui.components.Section
import app.forma.coach.ui.nav.appViewModel
import coil3.compose.AsyncImage
import java.io.File
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MealDetailViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val id: Long = handle.get<Long>("id") ?: 0L
    val meal = c.meals.observe(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val profile = c.settings.profile.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Profile())

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            c.deleteMeal(id)
            onDone()
        }
    }
}

@Composable
fun MealDetailScreen(onBack: () -> Unit) {
    val vm = appViewModel { c, handle -> MealDetailViewModel(c, handle) }
    val meal by vm.meal.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        FormaTopBar(
            title = "",
            onBack = onBack,
            actions = {
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, "Delete meal") }
            },
        )
        meal?.let { MealBody(it, profile) }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this meal?") },
            text = { Text("It will be removed from your log and from Health Connect.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.delete(onBack) }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun MealBody(meal: Meal, profile: Profile) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        meal.photoPath?.let { path ->
            AsyncImage(
                model = File(path),
                contentDescription = "Meal photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(MaterialTheme.shapes.large),
            )
        }
        Column {
            Text(meal.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "${meal.mealType.label} on ${Days.dateOf(meal.timestamp).format(DateTimeFormatter.ofPattern("EEE d MMMM"))} at ${mealTime(meal.timestamp)}" +
                    if (meal.portion != 1.0) ". You ate ${formatAmount(meal.portion)}× the portion shown." else ".",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MealTotals(meal.totals, meal.confidence)
        if (meal.summary.isNotBlank()) Text(meal.summary, style = MaterialTheme.typography.bodyLarge)
        MealItems(meal.items, meal.portion, onRemove = null)
        NutrientBreakdown(meal.totals, profile.targets, "All nutrients", initiallyExpanded = true)
        if (meal.userNote.isNotBlank()) {
            Section("What you told your coach") { Text(meal.userNote, style = MaterialTheme.typography.bodyLarge) }
        }
        if (meal.assumptions.isNotBlank()) {
            Section("What your coach assumed") { Text(meal.assumptions, style = MaterialTheme.typography.bodyLarge) }
        }
        if (meal.coachNote.isNotBlank()) CoachNote(meal.coachNote)
        Text(
            if (meal.healthConnectId != null) "Synced to Health Connect." else "Estimates from a photo are approximate.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
