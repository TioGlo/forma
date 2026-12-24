package app.forma.coach.data

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A finished session for tests: [lifts] maps an exercise to the (weight in kg, reps) of each set. */
fun session(id: Long, day: LocalDate, lifts: Map<String, List<Pair<Double?, Int>>>, rpe: Int? = 6, feel: String? = "just right"): Workout {
    val plan = WorkoutPlan(
        title = "Session $id",
        blocks = listOf(
            WorkoutBlock(name = "Warm-up", kind = "warmup", exercises = listOf(Exercise(name = "Light swings", equipment = "Kettlebell", reps = 10))),
            WorkoutBlock(
                name = "Strength", kind = "main",
                exercises = lifts.map { (name, sets) -> Exercise(name = name, equipment = "Dumbbells", sets = sets.size, reps = 12) },
            ),
        ),
    )
    val logs = ArrayList<SetLog>()
    logs += SetLog(stepIndex = 0, exercise = "Light swings", reps = 10, weightKg = 8.0)
    lifts.forEach { (name, sets) ->
        sets.forEachIndexed { index, (kg, reps) ->
            logs += SetLog(stepIndex = logs.size, exercise = name, set = index + 1, targetReps = 12, reps = reps, weightKg = kg, skipped = reps == 0)
        }
    }
    val at = day.atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    return Workout(
        id = id, createdAt = at - 3_600_000, dayKey = day.toString(), startedAt = at - 1_800_000, completedAt = at,
        status = WorkoutStatus.DONE, plan = plan, request = WorkoutRequest(), logs = logs, durationSeconds = 1800,
        rpe = rpe, feel = feel, notes = "", debrief = null, nextHint = null, healthConnectId = null,
    )
}

class LiftProgressTest {
    private val day1 = LocalDate.of(2026, 12, 1)
    private val first = session(1, day1, mapOf("Goblet squat" to listOf(8.0 to 12, 8.0 to 12, 8.0 to 10), "Dumbbell row" to listOf(8.0 to 12)))
    private val second = session(2, day1.plusDays(3), mapOf("Goblet Squats" to listOf(8.0 to 12, 8.0 to 12, 8.0 to 12), "Dumbbell row" to listOf(8.0 to 10)))
    private val third = session(3, day1.plusDays(7), mapOf("goblet squat" to listOf(10.0 to 10, 10.0 to 10, 10.0 to 9), "Push-up" to listOf(0.0 to 15)))
    private val all = listOf(first, second, third)

    @Test
    fun `the same movement shares one history however it is written`() {
        assertEquals(exerciseKey("Goblet squat"), exerciseKey("Goblet Squats"))
        assertEquals(exerciseKey("Goblet squat"), exerciseKey("goblet-squat"))
        val history = liftHistory(all.shuffled())
        assertEquals(listOf(3L, 2L, 1L), history.getValue(exerciseKey("Goblet squat")).map { it.workoutId })
        assertEquals(listOf(2L, 1L), history.getValue(exerciseKey("Dumbbell row")).map { it.workoutId })
    }

    @Test
    fun `warm-ups, unweighted work and skipped sets are not lifts`() {
        val history = liftHistory(all)
        assertNull(history[exerciseKey("Light swings")])
        assertNull(history[exerciseKey("Push-up")])
        val skipped = session(4, day1.plusDays(9), mapOf("Goblet squat" to listOf(10.0 to 10, 10.0 to 0)))
        assertEquals(1, skipped.lifts().getValue(exerciseKey("Goblet squat")).sets.size)
    }

    @Test
    fun `a lift is described with its weight and reps`() {
        val entry = first.lifts().getValue(exerciseKey("Goblet squat"))
        assertEquals("8 kg × 12, 12, 10", entry.text(imperial = false))
        assertEquals(8.0, entry.topKg, 0.0)
        assertEquals(34, entry.totalReps)
        val mixed = session(5, day1, mapOf("Curl" to listOf(5.0 to 12, 8.0 to 8))).lifts().getValue(exerciseKey("Curl"))
        assertEquals("5 kg × 12, 8 kg × 8", mixed.text(imperial = false))
        assertEquals("17.75 lb × 12, 12, 10", entry.text(imperial = true))
    }

    @Test
    fun `each session is compared with the one before it`() {
        val key = exerciseKey("Goblet squat")
        assertEquals(LiftChange.FIRST, compareLifts(first, all).getValue(key).change)

        val more = compareLifts(second, all).getValue(key)
        assertEquals(LiftChange.MORE, more.change)
        assertEquals("2 more reps than last time at this weight", more.label(false))
        assertFalse(more.best)

        val heavier = compareLifts(third, all).getValue(key)
        assertEquals(LiftChange.HEAVIER, heavier.change)
        assertTrue(heavier.best)
        assertTrue(heavier.isProgress)
        assertEquals("Up 2 kg, your heaviest yet", heavier.label(false))
        assertEquals(2L, heavier.previous?.workoutId)

        assertEquals(LiftChange.LESS, compareLifts(second, all).getValue(exerciseKey("Dumbbell row")).change)
    }

    @Test
    fun `going back down is said plainly and is not a best`() {
        val lighter = session(4, day1.plusDays(10), mapOf("Goblet squat" to listOf(8.0 to 12)))
        val comparison = compareLifts(lighter, all + lighter).getValue(exerciseKey("Goblet squat"))
        assertEquals(LiftChange.LIGHTER, comparison.change)
        assertFalse(comparison.best)
        assertEquals("Lighter than last time (10 kg)", comparison.label(false))
        // Back up to a weight already lifted is heavier than last time, but not a new best.
        val back = session(5, day1.plusDays(12), mapOf("Goblet squat" to listOf(10.0 to 10)))
        val again = compareLifts(back, all + lighter + back).getValue(exerciseKey("Goblet squat"))
        assertEquals(LiftChange.HEAVIER, again.change)
        assertFalse(again.best)
        assertEquals("Up 2 kg on last time", again.label(false))
    }

    @Test
    fun `a session in progress is compared with everything finished`() {
        val running = session(9, day1.plusDays(8), mapOf("Goblet squat" to listOf(12.0 to 8))).copy(completedAt = null, status = WorkoutStatus.ACTIVE)
        val comparison = compareLifts(running, all).getValue(exerciseKey("Goblet squat"))
        assertEquals(LiftChange.HEAVIER, comparison.change)
        assertEquals(3L, comparison.previous?.workoutId)
    }

    @Test
    fun `summaries show where each lift started and where it is now`() {
        val summaries = liftSummaries(all)
        assertEquals(listOf("goblet squat", "Dumbbell row"), summaries.map { it.name })
        val squat = summaries.first()
        assertEquals(3, squat.sessions)
        assertEquals(8.0, squat.first.topKg, 0.0)
        assertEquals(10.0, squat.latest.topKg, 0.0)
        assertEquals(10.0, squat.bestKg, 0.0)
    }

    @Test
    fun `sets logged before weights were recorded count with the plan's weight`() {
        val old = session(1, day1, mapOf("Goblet squat" to listOf<Pair<Double?, Int>>(null to 12, null to 12)))
        val withWords = old.copy(logs = old.logs.map { if (it.exercise == "Goblet squat") it.copy(load = "10 kg dumbbell") else it })
        assertEquals("10 kg × 12, 12", withWords.lifts().getValue(exerciseKey("Goblet squat")).text(false))
        assertNull(old.lifts()[exerciseKey("Goblet squat")])
    }
}
