package app.forma.coach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutStepsTest {
    private fun ex(name: String, sets: Int = 1, reps: Int = 10, seconds: Int = 0) =
        Exercise(name = name, sets = sets, reps = reps, durationSeconds = seconds)

    @Test
    fun `straight sets finish one exercise before the next`() {
        val plan = WorkoutPlan(blocks = listOf(WorkoutBlock("Strength", "main", 1, listOf(ex("Squat", sets = 3), ex("Row", sets = 2)))))
        val steps = plan.steps()
        assertEquals(listOf("Squat", "Squat", "Squat", "Row", "Row"), steps.map { it.exercise.name })
        assertEquals(listOf(1, 2, 3, 1, 2), steps.map { it.setNumber })
        assertEquals(listOf(3, 3, 3, 2, 2), steps.map { it.totalSets })
        assertTrue(steps.none { it.isCircuit })
    }

    @Test
    fun `rounds above one make a circuit that cycles through the exercises`() {
        val plan = WorkoutPlan(blocks = listOf(WorkoutBlock("Circuit", "main", 3, listOf(ex("A", sets = 4), ex("B")))))
        val steps = plan.steps()
        assertEquals(listOf("A", "B", "A", "B", "A", "B"), steps.map { it.exercise.name })
        assertEquals(listOf(1, 1, 2, 2, 3, 3), steps.map { it.setNumber })
        assertTrue(steps.all { it.isCircuit && it.totalSets == 3 })
    }

    @Test
    fun `blocks keep their order and indexes`() {
        val plan = WorkoutPlan(
            blocks = listOf(
                WorkoutBlock("Warm-up", "warmup", 1, listOf(ex("Jacks", seconds = 30, reps = 0))),
                WorkoutBlock("Main", "main", 1, listOf(ex("Push-up", sets = 2))),
            ),
        )
        val steps = plan.steps()
        assertEquals(listOf(0, 1, 1), steps.map { it.blockIndex })
        assertEquals(listOf("Warm-up", "Main", "Main"), steps.map { it.blockName })
    }

    @Test
    fun `nonsense set and round counts from the model are clamped`() {
        val plan = WorkoutPlan(
            blocks = listOf(
                WorkoutBlock("Zero sets", "main", 0, listOf(ex("A", sets = 0))),
                WorkoutBlock("Huge", "main", 1, listOf(ex("B", sets = 500))),
                WorkoutBlock("Empty", "main", 4, emptyList()),
            ),
        )
        val steps = plan.steps()
        assertEquals(1, steps.count { it.exercise.name == "A" })
        assertEquals(20, steps.count { it.exercise.name == "B" })
        assertEquals(21, steps.size)
    }

    @Test
    fun `an exercise is timed only when it has a duration and no reps`() {
        assertTrue(ex("Plank", reps = 0, seconds = 45).isTimed)
        assertFalse(ex("Squat", reps = 10, seconds = 0).isTimed)
        assertFalse(ex("Both", reps = 10, seconds = 30).isTimed)
        assertFalse(ex("Neither", reps = 0, seconds = 0).isTimed)
    }

    @Test
    fun `target labels read naturally`() {
        assertEquals("12 reps", ex("Squat", reps = 12).targetLabel())
        assertEquals("45s", ex("Plank", reps = 0, seconds = 45).targetLabel())
        assertEquals("1:30 / side", Exercise(name = "Pigeon", reps = 0, durationSeconds = 90, perSide = true).targetLabel())
        assertEquals("8 reps / side", Exercise(name = "Lunge", reps = 8, perSide = true).targetLabel())
    }

    @Test
    fun `bodyweight is not shown as a load`() {
        assertFalse(Exercise(load = "bodyweight").hasLoad)
        assertFalse(Exercise(load = "Bodyweight").hasLoad)
        assertFalse(Exercise(load = "").hasLoad)
        assertTrue(Exercise(load = "10 kg dumbbells").hasLoad)
    }

    @Test
    fun `seconds format`() {
        assertEquals("0s", formatSeconds(-5))
        assertEquals("45s", formatSeconds(45))
        assertEquals("2 min", formatSeconds(120))
        assertEquals("1:05", formatSeconds(65))
    }
}
