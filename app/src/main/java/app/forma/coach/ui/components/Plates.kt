package app.forma.coach.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import app.forma.coach.data.Exercise
import app.forma.coach.data.SetLog
import app.forma.coach.data.Workout
import app.forma.coach.data.WorkoutStep
import app.forma.coach.data.formatWeight
import app.forma.coach.data.steps
import app.forma.coach.data.usedKg
import app.forma.coach.data.usesWeight
import app.forma.coach.data.weightKg
import app.forma.coach.data.weightNumberText
import app.forma.coach.data.weightUnit
import app.forma.coach.ui.theme.LocalFormaColors
import app.forma.coach.ui.theme.NumberStyle
import app.forma.coach.ui.theme.PlateColor
import app.forma.coach.ui.theme.weightClass

/** A plate seen face on: a disc with a raised rim, and whatever is cast into the middle of it. */
@Composable
fun Plate(color: PlateColor, size: Dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    Box(
        modifier
            .size(size)
            .drawBehind {
                val radius = this.size.minDimension / 2
                drawCircle(color.fill, radius)
                drawCircle(color.ink.copy(alpha = 0.18f), radius * 0.86f, style = Stroke((radius * 0.04f).coerceAtLeast(1f)))
            },
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides color.ink) { content() }
    }
}

/** A weight, as the plate it would be: its number on its colour. */
@Composable
fun WeightPlate(kg: Double, imperial: Boolean, size: Dp, modifier: Modifier = Modifier, showUnit: Boolean = false) {
    val number = weightNumberText(kg, imperial)
    // Sized to the plate, not to the reader's font scale, which would push it over the rim. The
    // weight is also written out in ordinary text wherever a plate appears.
    val scale = when (number.length) {
        1, 2 -> 0.40f
        3 -> 0.31f
        4 -> 0.25f
        else -> 0.2f
    }
    Plate(
        LocalFormaColors.current.weight(kg),
        size,
        modifier.clearAndSetSemantics { contentDescription = formatWeight(kg, imperial) },
    ) {
        with(LocalDensity.current) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val fontSize = (size * scale).toSp()
                Text(number, style = NumberStyle.copy(fontSize = fontSize, lineHeight = fontSize), maxLines = 1, softWrap = false)
                if (showUnit) {
                    val unitSize = (size * 0.12f).toSp()
                    Text(
                        weightUnit(imperial),
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = unitSize, lineHeight = unitSize),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** The plate for work done with the body alone. */
@Composable
fun BodyweightPlate(size: Dp, yoga: Boolean, modifier: Modifier = Modifier) {
    Plate(LocalFormaColors.current.bodyweight, size, modifier) {
        Icon(if (yoga) Icons.Rounded.SelfImprovement else Icons.Rounded.AccessibilityNew, null, Modifier.size(size * 0.5f))
    }
}

/** The plate for an exercise: its weight, a blank one when the weight is still to be chosen, or the body alone. */
@Composable
fun ExercisePlate(exercise: Exercise, imperial: Boolean, size: Dp, modifier: Modifier = Modifier, kg: Double = exercise.weightKg, yoga: Boolean = false) {
    when {
        kg > 0 -> WeightPlate(kg, imperial, size, modifier)
        exercise.usesWeight -> Plate(
            PlateColor(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant), size, modifier,
        ) { Icon(Icons.Rounded.FitnessCenter, null, Modifier.size(size * 0.46f)) }
        else -> BodyweightPlate(size, yoga, modifier)
    }
}

/** A plate on a bar, seen from the side. [height] is a fraction of the bar's full height. */
@Immutable
data class BarPlate(val color: Color, val height: Float)

/** How a set looks on the bar: the heavier it is, the taller. Zero is a set without a weight. */
@Composable
fun barPlate(kg: Double): BarPlate {
    val colors = LocalFormaColors.current
    return if (kg > 0) {
        BarPlate(colors.weight(kg).fill, 0.52f + 0.48f * weightClass(kg) / (colors.weights.size - 1))
    } else {
        BarPlate(colors.bodyweight.fill, 0.40f)
    }
}

/**
 * A bar with one plate for every set, side on. The first [loaded] are on; the rest wait as outlines
 * in the track colour, so the bar shows both how far you are and how heavy it gets.
 */
@Composable
fun LoadedBar(
    plates: List<BarPlate>,
    loaded: Int,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    maxPlateWidth: Dp = 22.dp,
    /** Loads the bar plate by plate when it first appears. */
    arrive: Boolean = false,
    /** Tints the plate that goes on next. */
    showNext: Boolean = false,
) {
    var target by remember { mutableIntStateOf(if (arrive) 0 else loaded) }
    LaunchedEffect(loaded) { target = loaded }
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val bar = MaterialTheme.colorScheme.outline
    val shown by animateFloatAsState(
        target.toFloat(),
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "loaded",
    )
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height),
    ) {
        if (plates.isEmpty()) return@Canvas
        val barHeight = 4.dp.toPx()
        drawRoundRect(bar, Offset(0f, (size.height - barHeight) / 2), Size(size.width, barHeight), CornerRadius(barHeight / 2))
        val sleeve = 10.dp.toPx()
        val slot = ((size.width - sleeve * 2) / plates.size).coerceAtMost(maxPlateWidth.toPx())
        val gap = (slot * 0.16f).coerceAtMost(3.dp.toPx())
        plates.forEachIndexed { i, plate ->
            val on = (shown - i).coerceIn(0f, 1f)
            val h = size.height * plate.height
            // A plate slides on from the end of the bar as its set is finished.
            val x = sleeve + i * slot + gap / 2
            val topLeft = Offset(x, (size.height - h) / 2)
            val corner = CornerRadius(((slot - gap) / 2).coerceAtMost(4.dp.toPx()))
            drawRoundRect(track, topLeft, Size(slot - gap, h), corner)
            if (showNext && i == loaded) drawRoundRect(plate.color, topLeft, Size(slot - gap, h), corner, alpha = 0.45f)
            if (on > 0f) {
                val slide = lerp(18.dp, 0.dp, on).toPx()
                drawRoundRect(plate.color, topLeft.copy(x = x + slide), Size(slot - gap, h), corner, alpha = on)
            }
        }
    }
}

/**
 * One plate for each of [steps]. A finished set is drawn at the weight it was done with, a skipped
 * one as an empty place, and one still to come at the weight [planned] for it.
 */
@Composable
fun barPlates(steps: List<WorkoutStep>, logs: List<SetLog>, planned: (WorkoutStep) -> Double = { it.exercise.weightKg }): List<BarPlate> {
    val byStep = remember(logs) { logs.associateBy { it.stepIndex } }
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    return steps.mapIndexed { i, step ->
        val log = byStep[i]
        val plate = barPlate(log?.takeIf { !it.skipped }?.usedKg ?: planned(step))
        if (log?.skipped == true) plate.copy(color = empty) else plate
    }
}

/**
 * A session on the bar. Before it starts, the whole plan is shown in colour; once it has, only what
 * was done is, at the weight it was done with.
 */
@Composable
fun SessionBar(workout: Workout, modifier: Modifier = Modifier, height: Dp = 44.dp, arrive: Boolean = false) {
    val steps = remember(workout.plan) { workout.plan.steps() }
    LoadedBar(
        plates = barPlates(steps, workout.logs),
        loaded = if (workout.logs.isEmpty()) steps.size else workout.logs.size,
        modifier = modifier,
        height = height,
        arrive = arrive,
    )
}
