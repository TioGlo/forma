package app.forma.coach.data

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionMathTest {
    @Test
    fun `targets follow Mifflin-St Jeor times activity`() {
        // 10*70 + 6.25*170 - 5*30 = 1612.5; unspecified sex -78 = 1534.5; x1.375 = 2109.9
        val t = Profile(age = 30, sex = Sex.OTHER, heightCm = 170.0, weightKg = 70.0, goal = Goal.GENERAL_FITNESS, activity = ActivityLevel.LIGHT).autoTargets()
        assertEquals(Targets(calories = 2110, proteinG = 98, carbsG = 282, fatG = 66), t)
    }

    @Test
    fun `male and female differ by the equation's constant`() {
        val base = Profile(age = 40, heightCm = 175.0, weightKg = 80.0, goal = Goal.GENERAL_FITNESS, activity = ActivityLevel.SEDENTARY)
        // 800 + 1093.75 - 200 = 1693.75; male +5, female -161; x1.2
        assertEquals(2040, base.copy(sex = Sex.MALE).autoTargets().calories)
        assertEquals(1840, base.copy(sex = Sex.FEMALE).autoTargets().calories)
    }

    @Test
    fun `fat loss cuts energy but never below a safe floor`() {
        val average = Profile(age = 30, sex = Sex.MALE, heightCm = 180.0, weightKg = 90.0, activity = ActivityLevel.MODERATE)
        val maintain = average.copy(goal = Goal.GENERAL_FITNESS).autoTargets().calories
        val cut = average.copy(goal = Goal.LOSE_FAT).autoTargets().calories
        assertTrue("a cut should sit 15-20% under maintenance", cut in (maintain * 0.80).toInt()..(maintain * 0.85).toInt())

        val small = Profile(age = 60, sex = Sex.FEMALE, heightCm = 150.0, weightKg = 45.0, goal = Goal.LOSE_FAT, activity = ActivityLevel.SEDENTARY)
        assertEquals(1300, small.autoTargets().calories)
        assertEquals(1500, small.copy(sex = Sex.MALE).autoTargets().calories)
    }

    @Test
    fun `muscle gain adds energy and protein`() {
        val p = Profile(age = 25, sex = Sex.MALE, heightCm = 178.0, weightKg = 75.0, activity = ActivityLevel.MODERATE)
        val maintain = p.copy(goal = Goal.GENERAL_FITNESS).autoTargets()
        val gain = p.copy(goal = Goal.BUILD_MUSCLE).autoTargets()
        assertTrue(gain.calories > maintain.calories)
        assertEquals(135, gain.proteinG) // 1.8 g/kg
        assertEquals(105, maintain.proteinG) // 1.4 g/kg
    }

    @Test
    fun `macros add back up to the calorie target`() {
        for (goal in Goal.entries) for (activity in ActivityLevel.entries) {
            val t = Profile(age = 35, sex = Sex.FEMALE, heightCm = 165.0, weightKg = 62.0, goal = goal, activity = activity).autoTargets()
            val fromMacros = t.proteinG * 4 + t.carbsG * 4 + t.fatG * 9
            assertTrue("$goal/$activity: $fromMacros vs ${t.calories}", kotlin.math.abs(fromMacros - t.calories) <= 15)
        }
    }

    @Test
    fun `custom targets override the calculated ones`() {
        val custom = Targets(1800, 140, 160, 60)
        assertEquals(custom, Profile(customTargets = custom).targets)
        assertEquals(Profile().autoTargets(), Profile().targets)
    }

    @Test
    fun `nutrient totals and portion scaling`() {
        val a = mapOf("calories" to 200.0, "protein_g" to 10.0)
        val b = mapOf("calories" to 300.0, "iron_mg" to 2.0)
        val total = listOf(a, b).total()
        assertEquals(500.0, total.of(Nutrient.CALORIES), 1e-9)
        assertEquals(10.0, total.of(Nutrient.PROTEIN), 1e-9)
        assertEquals(2.0, total.of(Nutrient.IRON), 1e-9)
        assertEquals(0.0, total.of(Nutrient.CALCIUM), 1e-9)
        assertEquals(250.0, total.scaled(0.5).of(Nutrient.CALORIES), 1e-9)
    }

    @Test
    fun `amounts are shown with sensible precision`() {
        assertEquals("0", formatAmount(0.0))
        assertEquals("0.25", formatAmount(0.25))
        assertEquals("2.4", formatAmount(2.4))
        assertEquals("12.5", formatAmount(12.46))
        assertEquals("12", formatAmount(12.0))
        assertEquals("128", formatAmount(127.6))
    }

    @Test
    fun `unit conversions round trip`() {
        assertEquals(70.0, 70.0.kgToLb().lbToKg(), 1e-9)
        assertEquals(170.0, 170.0.cmToIn().inToCm(), 1e-9)
        assertEquals(154.3, 70.0.kgToLb(), 0.05)
    }

    @Test
    fun `every tracked nutrient has a distinct key and a positive daily value`() {
        assertEquals(Nutrient.entries.size, Nutrient.entries.map { it.key }.toSet().size)
        assertTrue(Nutrient.entries.all { it.dailyValue > 0 })
        assertEquals(14, Nutrient.micros.size)
    }

    // --- Training stats ---------------------------------------------------------------------------

    private fun done(date: LocalDate, minutes: Int = 30) = Workout(
        id = date.toEpochDay(), createdAt = 0, dayKey = date.toString(), startedAt = null,
        completedAt = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        status = WorkoutStatus.DONE, plan = WorkoutPlan(), request = WorkoutRequest(), logs = emptyList(),
        durationSeconds = minutes * 60, rpe = 6, feel = "just right", notes = "", debrief = null, nextHint = null,
        healthConnectId = null,
    )

    @Test
    fun `week flags and counts use a Monday-first week`() {
        val wednesday = LocalDate.of(2026, 12, 23)
        val stats = trainingStats(listOf(done(LocalDate.of(2026, 12, 21)), done(wednesday), done(LocalDate.of(2026, 12, 20))), wednesday)
        assertEquals(3, stats.totalSessions)
        assertEquals(2, stats.sessionsThisWeek) // the 20th is the Sunday of the week before
        assertEquals(listOf(true, false, true, false, false, false, false), stats.weekDays)
        assertEquals(90, stats.totalMinutes)
    }

    @Test
    fun `streak counts consecutive weeks and survives a week with nothing yet`() {
        val monday = LocalDate.of(2027, 1, 4)
        val sessions = listOf(
            done(LocalDate.of(2026, 12, 30)), // week of 28 Dec, across the year boundary
            done(LocalDate.of(2026, 12, 22)), // week of 21 Dec
            done(LocalDate.of(2026, 12, 8)), // week of 7 Dec: the week of 14 Dec is missing
        )
        // Nothing yet this week: the streak still stands at the two weeks before.
        assertEquals(2, trainingStats(sessions, monday).weekStreak)
        // Training this week extends it.
        assertEquals(3, trainingStats(sessions + done(monday), monday).weekStreak)
        // Two idle weeks end it.
        assertEquals(0, trainingStats(sessions, monday.plusWeeks(1)).weekStreak)
    }

    @Test
    fun `no sessions means empty stats`() {
        val stats = trainingStats(emptyList(), LocalDate.of(2026, 12, 23))
        assertEquals(0, stats.totalSessions)
        assertEquals(0, stats.weekStreak)
        assertTrue(stats.weekDays.none { it })
    }
}
