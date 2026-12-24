package app.forma.coach.ai

import app.forma.coach.data.Days
import app.forma.coach.data.EquipmentItem
import app.forma.coach.data.Workout
import app.forma.coach.data.compareLifts
import app.forma.coach.data.durationLabel
import app.forma.coach.data.formatSeconds
import app.forma.coach.data.formatWeight
import app.forma.coach.data.liftHistory
import app.forma.coach.data.mergeWeights
import app.forma.coach.data.needsWeights
import app.forma.coach.data.sameWeight
import app.forma.coach.data.steps
import app.forma.coach.data.usedKg
import app.forma.coach.data.usesWeight
import app.forma.coach.data.weightKg
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// How the user's kit and training are put into words for the model. Weights are written in the
// unit the user chose, since that is the unit the trainer answers in.

/** One line per piece of equipment, with the weights the user owns of it. */
internal fun equipmentText(equipment: List<EquipmentItem>, imperial: Boolean): String = buildString {
    if (equipment.isEmpty()) {
        appendLine("None listed. Body weight, floor and wall only.")
        return@buildString
    }
    equipment.forEach { item ->
        append("- ${item.name}")
        when {
            item.weightsKg.isNotEmpty() -> append(": has ${item.weightsKg.joinToString(", ") { formatWeight(it, imperial) }}")
            item.needsWeights -> append(": weights not listed")
        }
        if (item.detail.isNotBlank()) append(" (${item.detail})")
        appendLine()
    }
    if (equipment.any { it.weightsKg.isNotEmpty() }) {
        appendLine("Each weight is one implement (one dumbbell, one kettlebell). For a barbell or a backpack it is the whole load.")
    }
}

/** One finished session as text: what was prescribed, what was actually done, how it felt. */
internal fun sessionText(workout: Workout, today: LocalDate, detailed: Boolean, imperial: Boolean): String = buildString {
    val date = workout.completedAt?.let(Days::dateOf) ?: Days.dateOf(workout.createdAt)
    val ago = when (val days = ChronoUnit.DAYS.between(date, today)) {
        0L -> "today"
        1L -> "yesterday"
        else -> "$days days ago"
    }
    val plan = workout.plan
    append("$date ($ago) \"${plan.title}\": ${plan.type}, ${durationLabel(workout.durationSeconds)}, ${plan.intensity} intensity")
    if (plan.focus.isNotBlank()) append(", focus: ${plan.focus}")
    appendLine(".")
    val feel = workout.feel?.let { ", felt $it" }.orEmpty()
    appendLine("   Effort ${workout.rpe ?: "?"}/10$feel. Completed ${workout.completedSets} of ${workout.totalSteps} sets.")
    if (detailed) {
        val steps = plan.steps()
        val workLogs = workout.logs.filter { log ->
            val kind = steps.getOrNull(log.stepIndex)?.blockKind
            kind != "warmup" && kind != "cooldown"
        }
        workLogs.groupBy { it.exercise }.forEach { (name, logs) ->
            val exercise = steps.getOrNull(logs.first().stepIndex)?.exercise
            val weights = logs.filter { !it.skipped }.map { it.usedKg }
            val weighted = weights.any { it > 0 }
            // Sets done at different weights are each given their own.
            val varied = weighted && weights.any { !sameWeight(it, weights.first()) }
            val performed = logs.joinToString(", ") { log ->
                val amount = when {
                    log.skipped -> "skipped"
                    log.reps > 0 -> "${log.reps}"
                    else -> formatSeconds(log.seconds)
                }
                when {
                    !varied || log.skipped -> amount
                    log.usedKg > 0 -> "$amount @ ${formatWeight(log.usedKg, imperial)}"
                    else -> "$amount with no weight"
                }
            }
            val unit = if (!varied && logs.any { it.reps > 0 }) " reps" else ""
            val target = exercise?.targetLabel()?.let { " (target $it)" }.orEmpty()
            val words = logs.lastOrNull { it.load.isNotBlank() }?.load ?: exercise?.load.orEmpty()
            val load = when {
                varied -> ""
                weighted -> " @ ${formatWeight(weights.first(), imperial)}"
                exercise?.usesWeight == true -> " @ ${words.ifBlank { "a weight" }} (weight not logged)"
                words.isNotBlank() -> " @ $words"
                else -> ""
            }
            val asked = exercise?.weightKg ?: 0.0
            val prescribed = if (weighted && asked > 0 && weights.any { it > 0 && !sameWeight(it, asked) }) {
                " (prescribed ${formatWeight(asked, imperial)})"
            } else {
                ""
            }
            appendLine("   $name: $performed$unit$target$load$prescribed")
        }
    }
    if (workout.notes.isNotBlank()) appendLine("   User's notes: ${workout.notes}")
    if (!workout.nextHint.isNullOrBlank()) appendLine("   Trainer's note for next time: ${workout.nextHint}")
}

/** What the user lifted on each movement, session by session, so the trainer has something to progress. */
internal fun liftProgressText(done: List<Workout>, imperial: Boolean, lifts: Int = 12, sessionsEach: Int = 4): String {
    val history = liftHistory(done)
    if (history.isEmpty()) return "No weights logged yet.\n"
    return buildString {
        appendLine("Per lift: date, weight of one implement × reps (or time) on each set. Oldest session first.")
        history.values.take(lifts).forEach { entries ->
            append("- ${entries.first().name}: ")
            append(
                entries.take(sessionsEach).reversed().joinToString(" | ") { entry ->
                    val felt = listOfNotNull(entry.rpe?.let { "effort $it/10" }, entry.feel).joinToString(", ")
                    "${entry.date} ${entry.text(imperial)}" + if (felt.isEmpty()) "" else " ($felt)"
                },
            )
            append(".")
            if (entries.size > sessionsEach) append(" Logged in ${entries.size} sessions.")
            val best = entries.maxOf { it.topKg }
            if (!sameWeight(best, entries.first().topKg)) append(" Heaviest so far: ${formatWeight(best, imperial)}.")
            appendLine()
        }
        val used = mergeWeights(emptyList(), history.values.flatten().flatMap { entry -> entry.sets.map { it.weightKg } })
        appendLine("Weights they have logged using: ${used.joinToString(", ") { formatWeight(it, imperial) }}.")
    }
}

/** The most recent weights only, for a model with very little room. */
internal fun liftProgressShort(done: List<Workout>, imperial: Boolean, lifts: Int = 4): String =
    liftHistory(done).values.take(lifts).joinToString("; ") { entries -> "${entries.first().name} ${entries.first().text(imperial)}" }

/** How each weighted lift in [workout] compares with the last time it was done. Empty when there are none. */
internal fun liftComparisonText(workout: Workout, done: List<Workout>, imperial: Boolean): String {
    val comparisons = compareLifts(workout, done)
    if (comparisons.isEmpty()) return ""
    return buildString {
        appendLine("How the weighted lifts compare with earlier sessions:")
        comparisons.values.forEach { c ->
            append("- ${c.entry.name}: ${c.entry.text(imperial)}. ${c.label(imperial)}")
            c.previous?.let { append(" (last time ${it.text(imperial)})") }
            appendLine(".")
        }
    }
}
