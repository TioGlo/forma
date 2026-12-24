package app.forma.coach.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

/**
 * Daily targets from the profile: Mifflin-St Jeor resting energy x activity factor, nudged for the
 * goal, then protein by body weight, fat as a share of energy and carbs as the remainder.
 */
fun Profile.autoTargets(): Targets {
    val base = 10 * weightKg + 6.25 * heightCm - 5 * age
    val bmr = when (sex) {
        Sex.MALE -> base + 5
        Sex.FEMALE -> base - 161
        Sex.OTHER -> base - 78
    }
    val maintenance = bmr * activity.factor
    val calories = when (goal) {
        Goal.LOSE_FAT -> maxOf(maintenance * 0.82, if (sex == Sex.FEMALE) 1300.0 else 1500.0)
        Goal.BUILD_MUSCLE -> maintenance * 1.08
        else -> maintenance
    }
    val proteinPerKg = when (goal) {
        Goal.LOSE_FAT -> 1.9
        Goal.BUILD_MUSCLE -> 1.8
        Goal.ENDURANCE -> 1.5
        else -> 1.4
    }
    val protein = weightKg * proteinPerKg
    val fat = calories * 0.28 / 9
    val carbs = ((calories - protein * 4 - fat * 9) / 4).coerceAtLeast(50.0)
    return Targets(
        calories = (calories / 10).roundToInt() * 10,
        proteinG = protein.roundToInt(),
        carbsG = carbs.roundToInt(),
        fatG = fat.roundToInt(),
    )
}

/** Target for a nutrient: personal targets for energy and macros, reference Daily Values otherwise. */
fun Targets.targetFor(n: Nutrient): Double = when (n) {
    Nutrient.CALORIES -> calories.toDouble()
    Nutrient.PROTEIN -> proteinG.toDouble()
    Nutrient.CARBS -> carbsG.toDouble()
    Nutrient.FAT -> fatG.toDouble()
    else -> n.dailyValue
}

fun formatAmount(value: Double): String = when {
    value >= 100 -> value.roundToInt().toString()
    value >= 10 -> ((value * 10).roundToInt() / 10.0).toString().removeSuffix(".0")
    value == 0.0 -> "0"
    else -> ((value * 100).roundToInt() / 100.0).toString().removeSuffix(".0")
}

fun Double.kgToLb(): Double = this * 2.2046226
fun Double.lbToKg(): Double = this / 2.2046226
fun Double.cmToIn(): Double = this / 2.54
fun Double.inToCm(): Double = this * 2.54

// --- Dates -------------------------------------------------------------------------------------

object Days {
    fun today(): LocalDate = LocalDate.now()
    fun key(date: LocalDate): String = date.toString()
    fun todayKey(): String = key(today())
    fun keyOf(epochMillis: Long): String = key(dateOf(epochMillis))
    fun dateOf(epochMillis: Long): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()

    fun startOfWeek(date: LocalDate = today()): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun startMillis(date: LocalDate): Long = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /**
     * The current date, emitted again when it changes. Screens stay alive for days in the
     * background, so anything that shows "today" has to follow this rather than read the date once.
     */
    fun flow(): Flow<LocalDate> = flow {
        while (true) {
            emit(today())
            delay(20_000)
        }
    }.distinctUntilChanged()
}

data class TrainingStats(
    val totalSessions: Int,
    val sessionsThisWeek: Int,
    /** Consecutive weeks (ending this week or last) with at least one finished session. */
    val weekStreak: Int,
    /** Monday-first flags for the current week. */
    val weekDays: List<Boolean>,
    val totalMinutes: Int,
)

fun trainingStats(done: List<Workout>, today: LocalDate = Days.today()): TrainingStats {
    val weekStart = Days.startOfWeek(today)
    val dates = done.mapNotNull { w -> w.completedAt?.let(Days::dateOf) }
    val thisWeek = dates.filter { !it.isBefore(weekStart) }
    val weekDays = (0..6).map { offset -> thisWeek.any { it == weekStart.plusDays(offset.toLong()) } }
    val activeWeeks = dates.map { Days.startOfWeek(it) }.toSet()
    var streak = 0
    var cursor = if (weekStart in activeWeeks) weekStart else weekStart.minusWeeks(1)
    while (cursor in activeWeeks) {
        streak++
        cursor = cursor.minusWeeks(1)
    }
    return TrainingStats(
        totalSessions = done.size,
        sessionsThisWeek = thisWeek.size,
        weekStreak = streak,
        weekDays = weekDays,
        totalMinutes = done.sumOf { it.durationSeconds } / 60,
    )
}
