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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.forma.coach.data.ActivityLevel
import app.forma.coach.data.Experience
import app.forma.coach.data.Goal
import app.forma.coach.data.Profile
import app.forma.coach.data.Sex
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
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
            )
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
 * is using the app (activity level, schedule, limitations, diet notes).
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
                ChipGroup((1..7).toList(), profile.sessionsPerWeek, { "$it" }, { onChange(profile.copy(sessionsPerWeek = it)) })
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
            OutlinedTextField(
                value = profile.dietNotes,
                onValueChange = { onChange(profile.copy(dietNotes = it.take(400))) },
                label = { Text("Diet notes") },
                placeholder = { Text("e.g. vegetarian, lactose intolerant, usually skip breakfast") },
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
