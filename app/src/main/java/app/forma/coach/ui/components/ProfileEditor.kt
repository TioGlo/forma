@file:OptIn(ExperimentalLayoutApi::class)

package app.forma.coach.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.forma.coach.data.ActivityLevel
import app.forma.coach.data.AppJson
import app.forma.coach.data.Diet
import app.forma.coach.data.Experience
import app.forma.coach.data.Goal
import app.forma.coach.data.Profile
import app.forma.coach.data.Sex
import app.forma.coach.data.avoidChoices
import app.forma.coach.data.cmToIn
import app.forma.coach.data.inToCm
import app.forma.coach.data.kgToLb
import app.forma.coach.data.lbToKg
import kotlin.math.roundToInt

@Composable
fun <T> ChipGroup(
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            Choice(option == selected, { onSelect(option) }, label(option))
        }
    }
}

@Composable
fun FieldLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(8.dp))
}

/**
 * Edits a [Profile]. The basics are always shown; [full] adds the fields that matter once someone
 * is using the app (activity level, schedule, limitations). How they eat has its own [DietEditor].
 */
@Composable
fun ProfileEditor(profile: Profile, onChange: (Profile) -> Unit, full: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        OutlinedTextField(
            value = profile.name,
            onValueChange = { onChange(profile.copy(name = it.take(40))) },
            label = { Text("First name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth(),
        )

        Column {
            FieldLabel("Units")
            ChipGroup(
                options = listOf(false, true),
                selected = profile.useImperial,
                label = { if (it) "Imperial (lb, ft)" else "Metric (kg, cm)" },
                onSelect = { onChange(profile.copy(useImperial = it)) },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(
                value = profile.age.toDouble(),
                onValue = { onChange(profile.copy(age = it.roundToInt().coerceIn(13, 100))) },
                label = "Age",
                modifier = Modifier.weight(1f),
            )
            if (profile.useImperial) {
                NumberField(
                    value = profile.weightKg.kgToLb().roundToInt().toDouble(),
                    onValue = { onChange(profile.copy(weightKg = it.lbToKg().coerceIn(30.0, 300.0))) },
                    label = "Weight (lb)",
                    modifier = Modifier.weight(1f),
                    resetKey = true,
                )
            } else {
                NumberField(
                    value = profile.weightKg,
                    onValue = { onChange(profile.copy(weightKg = it.coerceIn(30.0, 300.0))) },
                    label = "Weight (kg)",
                    modifier = Modifier.weight(1f),
                    decimal = true,
                    resetKey = false,
                )
            }
        }

        if (profile.useImperial) {
            val totalInches = profile.heightCm.cmToIn().roundToInt()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField(
                    value = (totalInches / 12).toDouble(),
                    onValue = { feet ->
                        val inches = feet.roundToInt().coerceIn(3, 8) * 12 + totalInches % 12
                        onChange(profile.copy(heightCm = inches.toDouble().inToCm()))
                    },
                    label = "Height (ft)",
                    modifier = Modifier.weight(1f),
                    resetKey = true,
                )
                NumberField(
                    value = (totalInches % 12).toDouble(),
                    onValue = { inch ->
                        val inches = (totalInches / 12) * 12 + inch.roundToInt().coerceIn(0, 11)
                        onChange(profile.copy(heightCm = inches.toDouble().inToCm()))
                    },
                    label = "(in)",
                    modifier = Modifier.weight(1f),
                    resetKey = true,
                )
            }
        } else {
            NumberField(
                value = profile.heightCm,
                onValue = { onChange(profile.copy(heightCm = it.coerceIn(100.0, 230.0))) },
                label = "Height (cm)",
                modifier = Modifier.fillMaxWidth(),
                resetKey = false,
            )
        }

        Column {
            FieldLabel("Sex (used for energy estimates)")
            ChipGroup(Sex.entries, profile.sex, { it.label }, { onChange(profile.copy(sex = it)) })
        }

        Column {
            FieldLabel("Main goal")
            ChipGroup(Goal.entries, profile.goal, { it.label }, { onChange(profile.copy(goal = it, customTargets = profile.customTargets)) })
        }

        Column {
            FieldLabel("Training experience")
            ChipGroup(Experience.entries, profile.experience, { it.label }, { onChange(profile.copy(experience = it)) })
        }

        if (full) {
            Column {
                FieldLabel("Day-to-day activity")
                ChipGroup(ActivityLevel.entries, profile.activity, { it.label }, { onChange(profile.copy(activity = it)) })
            }
            Column {
                FieldLabel("Sessions per week")
                NumberChoice(1..7, profile.sessionsPerWeek, { onChange(profile.copy(sessionsPerWeek = it)) })
            }
            Column {
                FieldLabel("Usual session length")
                ChipGroup(listOf(10, 20, 30, 45, 60), profile.sessionMinutes, { "$it min" }, { onChange(profile.copy(sessionMinutes = it)) })
            }
            OutlinedTextField(
                value = profile.limitations,
                onValueChange = { onChange(profile.copy(limitations = it.take(400))) },
                label = { Text("Injuries or limitations") },
                placeholder = { Text("e.g. sore left knee, no jumping (downstairs neighbours)") },
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Keeps a profile being edited through rotation and a trip out of the app. */
val ProfileSaver = Saver<Profile, String>(
    save = { AppJson.encodeToString(it) },
    restore = { runCatching { AppJson.decodeFromString<Profile>(it) }.getOrNull() },
)

/** Shown until the user has said how they eat, since the coach can only guess until then. */
@Composable
fun DietNotice(onSet: () -> Unit, modifier: Modifier = Modifier) {
    Panel(modifier) {
        Text("How do you eat?", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "Vegan, halal, an allergy, nothing at all: tell your coach once and every food idea will fit.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        SecondaryButton(onClick = onSet) { Text("Set how I eat") }
    }
}

@Composable
fun DietDialog(initial: Profile, onDismiss: () -> Unit, onSave: (Profile) -> Unit) {
    var draft by rememberSaveable(stateSaver = ProfileSaver) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How you eat") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DietEditor(draft, { draft = it })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(draft) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * How the user eats: a way of eating, the single foods they leave out on top of it, and room for
 * whatever the choices do not cover. The coach treats all three as rules for any food it suggests.
 */
@Composable
fun DietEditor(profile: Profile, onChange: (Profile) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column {
            FieldLabel("Way of eating")
            ChipGroup(Diet.entries, profile.diet, { it.label }, { onChange(profile.copy(diet = it)) })
        }

        Column {
            FieldLabel("Allergies and foods you leave out")
            // Whatever the way of eating already rules out is not asked about again.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                avoidChoices(profile.diet).forEach { food ->
                    val on = food in profile.avoid
                    Choice(on, { onChange(profile.copy(avoid = if (on) profile.avoid - food else profile.avoid + food)) }, food.label)
                }
            }
        }

        OutlinedTextField(
            value = profile.dietNotes,
            onValueChange = { onChange(profile.copy(dietNotes = it.take(400))) },
            label = { Text("Anything else") },
            placeholder = { Text("e.g. low FODMAP, no mushrooms, usually skip breakfast") },
            minLines = 2,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
