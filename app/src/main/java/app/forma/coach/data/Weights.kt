package app.forma.coach.data

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

// Weights are stored in kilograms everywhere and shown in the unit the user chose. A quarter of a
// unit is the finest step shown, which keeps a weight entered in pounds reading back as entered.

private const val LB_PER_KG = 2.2046226
private const val SAME_KG = 0.06

fun weightUnit(imperial: Boolean): String = if (imperial) "lb" else "kg"

/** The number shown for [kg] in the user's unit, to the nearest quarter. */
fun weightNumber(kg: Double, imperial: Boolean): Double {
    val value = if (imperial) kg * LB_PER_KG else kg
    return (value * 4).roundToInt() / 4.0
}

fun weightNumberText(kg: Double, imperial: Boolean): String {
    val value = weightNumber(kg, imperial)
    return if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString().trimEnd('0')
}

/** "10 kg", "22.5 lb". */
fun formatWeight(kg: Double, imperial: Boolean): String = "${weightNumberText(kg, imperial)} ${weightUnit(imperial)}"

fun weightToKg(value: Double, imperial: Boolean): Double = if (imperial) value / LB_PER_KG else value

private const val MAX_WEIGHT_KG = 500.0

/** One weight as typed by the user in their own unit, in kilograms. Null when it is not a usable weight. */
fun parseWeightKg(text: String, imperial: Boolean): Double? {
    val value = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
    val kg = weightToKg(value, imperial)
    return kg.takeIf { value > 0 && it <= MAX_WEIGHT_KG }
}

/**
 * Several weights typed at once, e.g. "5, 8, 10" or "5 8 10". Commas separate weights here, so a
 * half is written with a point. Anything that is not a weight is ignored.
 */
fun parseWeightListKg(text: String, imperial: Boolean): List<Double> =
    text.split(Regex("[,;\\s]+")).filter { it.isNotEmpty() }.mapNotNull { token ->
        val value = token.toDoubleOrNull() ?: return@mapNotNull null
        weightToKg(value, imperial).takeIf { value > 0 && it <= MAX_WEIGHT_KG }
    }

/** Adds [more] to [weights], sorted and without weights that are the same to the eye. */
fun mergeWeights(weights: List<Double>, more: List<Double>): List<Double> {
    val out = ArrayList<Double>()
    for (w in (weights + more).sorted()) if (out.none { abs(it - w) < SAME_KG }) out += w
    return out
}

fun sameWeight(a: Double, b: Double): Boolean = abs(a - b) < SAME_KG

private val loadPattern = Regex("(\\d+(?:[.,]\\d+)?)\\s*(kg|kgs|kilos?|kilograms?|lb|lbs|pounds?)\\b", RegexOption.IGNORE_CASE)

/** The weight named in a load written in words, such as "10 kg dumbbell", in kilograms. 0 when there is none. */
fun parseLoadKg(load: String): Double {
    val match = loadPattern.find(load) ?: return 0.0
    val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0.0
    val pounds = match.groupValues[2].lowercase().let { it.startsWith("lb") || it.startsWith("pound") }
    return weightToKg(value, pounds).takeIf { value > 0 && it <= MAX_WEIGHT_KG } ?: 0.0
}

/** The weight the trainer prescribed, in kilograms: the number if the plan has one, else whatever the words say. */
val Exercise.weightKg: Double
    get() = when {
        weight > 0 -> weightToKg(weight, weightUnit.equals("lb", ignoreCase = true)).coerceAtMost(MAX_WEIGHT_KG)
        else -> parseLoadKg(load)
    }

private val weightWords = listOf(
    "dumbbell", "kettlebell", "barbell", "plate", "weight", "medicine ball", "med ball", "slam ball",
    "backpack", "rucksack", "sandbag", "vest", "ez bar",
)

/** True when the exercise is done with an external weight, whether or not the plan says how heavy. */
val Exercise.usesWeight: Boolean
    get() {
        if (weightKg > 0) return true
        val kit = equipment.lowercase().replace("body weight", "").replace("bodyweight", "")
        return weightWords.any { it in kit }
    }

private val weightRange = Regex("\\d\\s*(-|–|/|to|or)\\s*\\d")

/**
 * The trainer's words for the load, with a weight named in the other unit converted: a plan keeps
 * the wording it was made with when the user switches units. Ranges are left as written.
 */
fun Exercise.loadWords(imperial: Boolean): String {
    if (weightRange.containsMatchIn(load)) return load
    return loadPattern.replace(load) { match ->
        val pounds = match.groupValues[2].first().lowercaseChar() in "lp"
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull()
        if (pounds == imperial || value == null) match.value else formatWeight(weightToKg(value, pounds), imperial)
    }
}

/** What to show as the load: the trainer's words, with the number in front when the words leave it out. */
fun Exercise.loadLabel(imperial: Boolean): String {
    val kg = weightKg
    return when {
        kg > 0 && hasLoad && load.none { it.isDigit() } -> "${formatWeight(kg, imperial)}, $load"
        hasLoad -> loadWords(imperial)
        kg > 0 -> formatWeight(kg, imperial)
        else -> ""
    }
}

/** The weight a set was done with, in kilograms. 0 when none was used or none is known. */
val SetLog.usedKg: Double get() = weightKg ?: parseLoadKg(load)

/** Words of an equipment name that identify it in a trainer's free text, e.g. "Dumbbells" gives "dumbbell". */
private fun EquipmentItem.keywords(): List<String> =
    name.lowercase().split(Regex("[^a-z]+")).filter { it.length >= 5 }.map { it.removeSuffix("s") }

/**
 * The weights the user owns that fit [exercise]: those of the equipment it names, or every weight
 * they own when the trainer's wording matches nothing.
 */
fun ownedWeightsKg(exercise: Exercise, equipment: List<EquipmentItem>): List<Double> {
    val weighted = equipment.filter { it.weightsKg.isNotEmpty() }
    val text = "${exercise.equipment} ${exercise.load}".lowercase()
    val named = weighted.filter { item -> item.keywords().any { it in text } }
    return mergeWeights(emptyList(), named.ifEmpty { weighted }.flatMap { it.weightsKg })
}

/**
 * The next weight up or down from [currentKg]. With [owned] weights it moves along what the user
 * has; otherwise it steps by a size that suits their unit.
 */
fun stepWeightKg(currentKg: Double, up: Boolean, owned: List<Double>, imperial: Boolean): Double {
    val current = weightNumber(currentKg, imperial)
    if (owned.isNotEmpty()) {
        // Compared as shown: 25 lb and 11.25 kg read the same in kilograms, and a step has to change the number.
        val next = if (up) owned.firstOrNull { weightNumber(it, imperial) > current } else owned.lastOrNull { weightNumber(it, imperial) < current }
        return next ?: currentKg
    }
    val step = when {
        !imperial -> 1.0
        if (up) current < 20 else current <= 20 -> 1.0
        else -> 2.5
    }
    return weightToKg((current + if (up) step else -step).coerceAtLeast(0.0), imperial)
}

// ---------------------------------------------------------------------------------------------
// Progress on each lift
// ---------------------------------------------------------------------------------------------

/** Names the same movement the same way, so "Goblet Squats" and "goblet squat" share a history. */
fun exerciseKey(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }.removeSuffix("s")

data class LiftSet(val weightKg: Double, val reps: Int, val seconds: Int)

/** One weighted exercise as it was done in one finished session. */
data class LiftEntry(
    val workoutId: Long,
    val date: LocalDate,
    val name: String,
    val sets: List<LiftSet>,
    val rpe: Int?,
    val feel: String?,
) {
    val topKg: Double get() = sets.maxOf { it.weightKg }
    val totalReps: Int get() = sets.sumOf { it.reps }
    val totalSeconds: Int get() = sets.sumOf { it.seconds }

    /** "10 kg × 12, 12, 10", or each set with its own weight when they differ. */
    fun text(imperial: Boolean): String {
        fun amount(set: LiftSet) = if (set.reps > 0) "${set.reps}" else formatSeconds(set.seconds)
        return if (sets.all { sameWeight(it.weightKg, topKg) }) {
            "${formatWeight(topKg, imperial)} × ${sets.joinToString(", ") { amount(it) }}"
        } else {
            sets.joinToString(", ") { "${formatWeight(it.weightKg, imperial)} × ${amount(it)}" }
        }
    }
}

private fun Workout.date(): LocalDate = Days.dateOf(completedAt ?: createdAt)

/** The weighted work in one session, by [exerciseKey], leaving out warm-up and cool-down. */
fun Workout.lifts(): Map<String, LiftEntry> {
    val steps = plan.steps()
    val out = LinkedHashMap<String, LiftEntry>()
    logs.filter { log ->
        val kind = steps.getOrNull(log.stepIndex)?.blockKind
        !log.skipped && log.usedKg > 0 && kind != "warmup" && kind != "cooldown"
    }.groupBy { exerciseKey(it.exercise) }.forEach { (key, sets) ->
        if (key.isNotEmpty()) {
            out[key] = LiftEntry(id, date(), sets.first().exercise, sets.map { LiftSet(it.usedKg, it.reps, it.seconds) }, rpe, feel)
        }
    }
    return out
}

/** Every weighted exercise the user has logged, each with its sessions newest first. */
fun liftHistory(done: List<Workout>): Map<String, List<LiftEntry>> {
    val out = LinkedHashMap<String, MutableList<LiftEntry>>()
    done.sortedByDescending { it.completedAt ?: it.createdAt }.forEach { workout ->
        workout.lifts().forEach { (key, entry) -> out.getOrPut(key) { ArrayList() } += entry }
    }
    return out
}

enum class LiftChange { FIRST, HEAVIER, MORE, SAME, LESS, LIGHTER }

/** How one lift in a session compares with the last time it was done, and with the best before it. */
data class LiftComparison(
    val entry: LiftEntry,
    val previous: LiftEntry?,
    val change: LiftChange,
    /** Heavier than anything logged for this lift before. */
    val best: Boolean,
) {
    fun label(imperial: Boolean): String = when (change) {
        LiftChange.FIRST -> "First time logged"
        LiftChange.HEAVIER -> {
            val up = formatWeight(entry.topKg - (previous?.topKg ?: 0.0), imperial)
            if (best) "Up $up, your heaviest yet" else "Up $up on last time"
        }
        LiftChange.MORE -> if (entry.totalReps > 0) {
            "${entry.totalReps - (previous?.totalReps ?: 0)} more reps than last time at this weight"
        } else {
            "Longer than last time at this weight"
        }
        LiftChange.SAME -> "Matched last time"
        LiftChange.LESS -> "Same weight as last time, a little less work"
        LiftChange.LIGHTER -> "Lighter than last time (${formatWeight(previous?.topKg ?: 0.0, imperial)})"
    }

    val isProgress: Boolean get() = change == LiftChange.HEAVIER || change == LiftChange.MORE
}

fun compareLift(entry: LiftEntry, earlier: List<LiftEntry>): LiftComparison {
    val previous = earlier.firstOrNull() ?: return LiftComparison(entry, null, LiftChange.FIRST, best = false)
    val change = when {
        entry.topKg > previous.topKg + SAME_KG -> LiftChange.HEAVIER
        entry.topKg < previous.topKg - SAME_KG -> LiftChange.LIGHTER
        entry.totalReps > previous.totalReps -> LiftChange.MORE
        entry.totalReps < previous.totalReps -> LiftChange.LESS
        entry.totalSeconds > previous.totalSeconds -> LiftChange.MORE
        entry.totalSeconds < previous.totalSeconds -> LiftChange.LESS
        else -> LiftChange.SAME
    }
    return LiftComparison(entry, previous, change, best = entry.topKg > earlier.maxOf { it.topKg } + SAME_KG)
}

/** Each lift in [workout] against the sessions in [done] that were finished before it. */
fun compareLifts(workout: Workout, done: List<Workout>): Map<String, LiftComparison> {
    val at = workout.completedAt ?: Long.MAX_VALUE
    val earlier = liftHistory(done.filter { it.id != workout.id && (it.completedAt ?: it.createdAt) < at })
    return workout.lifts().mapValues { (key, entry) -> compareLift(entry, earlier[key].orEmpty()) }
}

/** Where a lift started and where it is now. */
data class LiftSummary(val name: String, val sessions: Int, val first: LiftEntry, val latest: LiftEntry, val bestKg: Double)

/** One line per lift, the most recently trained first. */
fun liftSummaries(done: List<Workout>): List<LiftSummary> = liftHistory(done).values.map { entries ->
    LiftSummary(entries.first().name, entries.size, entries.last(), entries.first(), entries.maxOf { it.topKg })
}
