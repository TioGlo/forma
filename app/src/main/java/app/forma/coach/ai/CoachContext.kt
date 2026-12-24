package app.forma.coach.ai

import app.forma.coach.data.Days
import app.forma.coach.data.Meal
import app.forma.coach.data.MealRepository
import app.forma.coach.data.Nutrient
import app.forma.coach.data.NutrientValues
import app.forma.coach.data.SettingsStore
import app.forma.coach.data.Workout
import app.forma.coach.data.WorkoutRepository
import app.forma.coach.data.formatAmount
import app.forma.coach.data.of
import app.forma.coach.data.total
import app.forma.coach.data.trainingStats
import app.forma.coach.data.weightNumberText
import app.forma.coach.data.weightUnit
import app.forma.coach.health.HealthConnectManager
import app.forma.coach.health.HealthSnapshot
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/**
 * Renders everything the coach should know about the user into one text block that is attached to
 * every request: profile, equipment, today's food, the nutrition trend, training history and
 * Health Connect data. This is what lets the model act like a trainer who remembers the client.
 */
class CoachContextBuilder(
    private val settings: SettingsStore,
    private val meals: MealRepository,
    private val workouts: WorkoutRepository,
    private val health: HealthConnectManager,
) {
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * [compact] gives the few lines that matter most, for a model with very little room: who the
     * user is, how they eat, what they own, today's food so far and how the last two sessions went.
     */
    suspend fun build(compact: Boolean = false): String = if (compact) buildCompact() else buildFull()

    private suspend fun buildCompact(): String {
        val profile = settings.profile.first()
        val equipment = settings.equipment.first()
        val today = Days.today()
        val todayMeals = meals.since(today).filter { it.dayKey == Days.key(today) }
        val done = workouts.allDone()
        val snapshot = runCatching { health.snapshot() }.getOrNull()
        val targets = profile.targets
        return buildString {
            append("Age ${profile.age}, ${profile.sex.label.lowercase()}, ${formatAmount(profile.weightKg)} kg. ")
            appendLine("Goal: ${profile.goal.label}. Training experience: ${profile.experience.label}.")
            if (profile.limitations.isNotBlank()) appendLine("Limitations: ${profile.limitations.take(160)}")
            append(dietText(profile, compact = true))
            val kit = equipment.joinToString { item ->
                if (item.weightsKg.isEmpty()) item.name
                else "${item.name} (${item.weightsKg.joinToString("/") { weightNumberText(it, profile.useImperial) }} ${weightUnit(profile.useImperial)})"
            }
            appendLine("Equipment: ${kit.ifBlank { "none, body weight only" }}.")
            appendLine("Daily targets: ${targets.calories} kcal, ${targets.proteinG} g protein, ${targets.carbsG} g carbs, ${targets.fatG} g fat.")
            appendLine(
                if (todayMeals.isEmpty()) "Eaten today: nothing logged yet."
                else "Eaten today (${todayMeals.size} meals): ${macroLine(todayMeals.map { it.totals }.total())}.",
            )
            if (done.isEmpty()) appendLine("Training: no sessions completed yet.")
            done.take(2).forEach { workout ->
                append("Recent session: ").append(sessionText(workout, today, detailed = false, imperial = profile.useImperial))
            }
            liftProgressShort(done, profile.useImperial).takeIf { it.isNotEmpty() }?.let { appendLine("Last weights lifted: $it.") }
            snapshot?.sleepMinutes?.let { appendLine("Sleep last night: ${it / 60} h ${it % 60} min.") }
            snapshot?.stepsToday?.let { appendLine("Steps today: $it.") }
        }.trimEnd()
    }

    private suspend fun buildFull(): String {
        val profile = settings.profile.first()
        val equipment = settings.equipment.first()
        val today = Days.today()
        val recentMeals = meals.since(today.minusDays(7))
        val done = workouts.allDone()
        val snapshot = runCatching { health.snapshot() }.getOrNull()
        val targets = profile.targets

        return buildString {
            appendLine("<user_profile>")
            if (profile.name.isNotBlank()) appendLine("Name: ${profile.name}")
            appendLine(
                "Age ${profile.age}, ${profile.sex.label.lowercase()}, " +
                    "${profile.heightCm.roundToInt()} cm, ${formatAmount(profile.weightKg)} kg",
            )
            appendLine("Goal: ${profile.goal.label}. Training experience: ${profile.experience.label}. Daily activity: ${profile.activity.label}.")
            appendLine("Aims to train ${profile.sessionsPerWeek} times a week, about ${profile.sessionMinutes} minutes a session.")
            appendLine("Prefers ${if (profile.useImperial) "imperial units (lb, in)" else "metric units (kg, cm)"}.")
            appendLine("Limitations or injuries: ${profile.limitations.ifBlank { "none reported" }}")
            appendLine(
                "Daily targets: ${targets.calories} kcal, ${targets.proteinG} g protein, " +
                    "${targets.carbsG} g carbs, ${targets.fatG} g fat",
            )
            appendLine("</user_profile>")
            appendLine()

            appendLine("<how_they_eat>")
            append(dietText(profile))
            appendLine("</how_they_eat>")
            appendLine()

            appendLine("<equipment>")
            append(equipmentText(equipment, profile.useImperial))
            appendLine("</equipment>")
            appendLine()

            val weekday = today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
            appendLine("<today date=\"$today\" weekday=\"$weekday\" local_time=\"${LocalTime.now().format(timeFormat)}\">")
            val todayMeals = recentMeals.filter { it.dayKey == Days.key(today) }
            if (todayMeals.isEmpty()) {
                appendLine("No meals logged yet today.")
            } else {
                appendLine("Eaten so far: ${macroLine(todayMeals.map { it.totals }.total())}")
                todayMeals.forEach { appendLine("- ${mealLine(it)}") }
            }
            appendLine("</today>")
            appendLine()

            appendLine("<nutrition_previous_7_days>")
            append(nutritionTrend(recentMeals.filter { it.dayKey != Days.key(today) }))
            appendLine("</nutrition_previous_7_days>")
            appendLine()

            appendLine("<training_history>")
            append(trainingHistory(done, today, profile.useImperial))
            appendLine("</training_history>")
            appendLine()

            appendLine("<lift_progress>")
            append(liftProgressText(done, profile.useImperial))
            appendLine("</lift_progress>")
            appendLine()

            appendLine("<health_data source=\"Health Connect (includes Samsung Health when synced)\">")
            append(healthText(snapshot, today))
            appendLine("</health_data>")
        }.trimEnd()
    }

    private fun macroLine(t: NutrientValues): String =
        "${t.of(Nutrient.CALORIES).roundToInt()} kcal, protein ${t.of(Nutrient.PROTEIN).roundToInt()} g, " +
            "carbs ${t.of(Nutrient.CARBS).roundToInt()} g, fat ${t.of(Nutrient.FAT).roundToInt()} g, " +
            "fiber ${t.of(Nutrient.FIBER).roundToInt()} g, sodium ${t.of(Nutrient.SODIUM).roundToInt()} mg"

    private fun mealLine(meal: Meal): String {
        val time = java.time.Instant.ofEpochMilli(meal.timestamp).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
        val t = meal.totals
        return "${time.format(timeFormat)} ${meal.mealType.label}: ${meal.name} " +
            "(${t.of(Nutrient.CALORIES).roundToInt()} kcal, P ${t.of(Nutrient.PROTEIN).roundToInt()} g, " +
            "C ${t.of(Nutrient.CARBS).roundToInt()} g, F ${t.of(Nutrient.FAT).roundToInt()} g)"
    }

    private fun nutritionTrend(previous: List<Meal>): String {
        if (previous.isEmpty()) return "No meals logged in the previous 7 days.\n"
        val byDay = previous.groupBy { it.dayKey }
        val dayTotals = byDay.values.map { day -> day.map { it.totals }.total() }
        val days = dayTotals.size
        val avg = dayTotals.total().mapValues { it.value / days }
        return buildString {
            appendLine("Days with meals logged: $days of 7. Averages for those days (logging may be incomplete):")
            appendLine(macroLine(avg))
            val coverage = Nutrient.micros.filter { !it.isLimit }
                .map { it to (avg.of(it) / it.dailyValue * 100).roundToInt() }
                .sortedBy { it.second }
            appendLine("Lowest micronutrients vs daily value: " + coverage.take(5).joinToString { "${it.first.label} ${it.second}%" })
            val over = Nutrient.entries.filter { it.isLimit }
                .map { it to (avg.of(it) / it.dailyValue * 100).roundToInt() }
                .filter { it.second > 100 }
            if (over.isNotEmpty()) appendLine("Over the daily limit: " + over.joinToString { "${it.first.label} ${it.second}%" })
        }
    }

    private fun trainingHistory(done: List<Workout>, today: LocalDate, imperial: Boolean): String {
        if (done.isEmpty()) return "No sessions completed in the app yet. This would be their first.\n"
        val stats = trainingStats(done, today)
        return buildString {
            appendLine(
                "Sessions completed in the app: ${stats.totalSessions}. This week: ${stats.sessionsThisWeek}. " +
                    "Consecutive weeks with training: ${stats.weekStreak}.",
            )
            appendLine("Most recent sessions, newest first:")
            done.take(8).forEachIndexed { index, workout ->
                append("${index + 1}. ")
                append(sessionText(workout, today, detailed = index < 5, imperial = imperial))
            }
        }
    }

    /** Everything the trainer needs to debrief [workout]: what was done and how the lifts moved. */
    suspend fun debriefInput(workout: Workout): String {
        val imperial = settings.profile.first().useImperial
        return buildString {
            appendLine("The session they just finished:")
            append(sessionText(workout, Days.today(), detailed = true, imperial = imperial))
            val lifts = liftComparisonText(workout, workouts.allDone(), imperial)
            if (lifts.isNotEmpty()) append("\n").append(lifts)
            append("\nThe plan's own progression note was: ${workout.plan.progressionNote}")
        }
    }

    private fun healthText(snapshot: HealthSnapshot?, today: LocalDate): String {
        if (snapshot == null || snapshot.isEmpty) return "Not connected or no data available.\n"
        return buildString {
            snapshot.stepsToday?.let { appendLine("Steps today: $it") }
            snapshot.activeKcalToday?.let { appendLine("Active calories today: ${it.roundToInt()} kcal") }
            snapshot.sleepMinutes?.let { appendLine("Sleep last night: ${it / 60} h ${it % 60} min") }
            snapshot.weightKg?.let { kg ->
                val days = snapshot.weightAtMillis?.let { ChronoUnit.DAYS.between(Days.dateOf(it), today) }
                appendLine("Latest weight: ${formatAmount(kg)} kg${days?.let { d -> " ($d days ago)" }.orEmpty()}")
            }
            snapshot.restingHeartRate?.let { appendLine("Resting heart rate: $it bpm") }
            if (snapshot.recentActivities.isNotEmpty()) {
                appendLine("Other activity in the last 7 days (recorded outside this app):")
                snapshot.recentActivities.take(10).forEach { a ->
                    appendLine("- ${Days.dateOf(a.startMillis)} ${a.title}, ${a.minutes} min")
                }
            }
        }
    }
}
