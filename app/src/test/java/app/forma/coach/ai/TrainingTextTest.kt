package app.forma.coach.ai

import app.forma.coach.data.EquipmentItem
import app.forma.coach.data.Exercise
import app.forma.coach.data.session
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the trainer is told about weights: this is all the model has to progress the user from. */
class TrainingTextTest {
    private val day1 = LocalDate.of(2026, 12, 1)
    private val today = day1.plusDays(8)
    private val first = session(1, day1, mapOf("Goblet squat" to listOf(8.0 to 12, 8.0 to 12, 8.0 to 12)), rpe = 5, feel = "too easy")
    private val second = session(2, day1.plusDays(7), mapOf("Goblet squat" to listOf(10.0 to 10, 10.0 to 10, 10.0 to 8), "Curl" to listOf(5.0 to 12, 8.0 to 8)))

    @Test
    fun `equipment lists the weights owned in the user's unit`() {
        val kit = listOf(
            EquipmentItem("dumbbells", "Dumbbells", detail = "hex", weightsKg = listOf(5.0, 10.0)),
            EquipmentItem("kettlebell", "Kettlebell"),
            EquipmentItem("yoga_mat", "Yoga mat"),
        )
        val text = equipmentText(kit, imperial = false)
        assertTrue(text, "- Dumbbells: has 5 kg, 10 kg (hex)" in text)
        assertTrue(text, "- Kettlebell: weights not listed" in text)
        assertTrue(text, "- Yoga mat\n" in text)
        assertTrue("- Dumbbells: has 11 lb, 22 lb" in equipmentText(kit, imperial = true))
        assertEquals("None listed. Body weight, floor and wall only.\n", equipmentText(emptyList(), false))
    }

    @Test
    fun `a session says what was lifted on each exercise`() {
        val text = sessionText(second, today, detailed = true, imperial = false)
        assertTrue(text, "Goblet squat: 10, 10, 8 reps (target 12 reps) @ 10 kg" in text)
        // Sets at different weights each carry their own.
        assertTrue(text, "Curl: 12 @ 5 kg, 8 @ 8 kg (target 12 reps)" in text)
        assertFalse("warm-up work is left out", "Light swings" in text)
        assertFalse("Goblet squat:" in sessionText(second, today, detailed = false, imperial = false))
    }

    @Test
    fun `a weight that differs from the prescription is pointed out`() {
        val plan = second.plan.copy(
            blocks = second.plan.blocks.map { block ->
                block.copy(exercises = block.exercises.map { if (it.name == "Goblet squat") it.copy(weight = 8.0, load = "8 kg dumbbell") else it })
            },
        )
        val text = sessionText(second.copy(plan = plan), today, detailed = true, imperial = false)
        assertTrue(text, "@ 10 kg (prescribed 8 kg)" in text)
    }

    @Test
    fun `a weighted exercise with nothing logged is marked as unknown`() {
        val unlogged = session(3, day1, mapOf("Goblet squat" to listOf(0.0 to 12, 0.0 to 12)))
        val text = sessionText(unlogged, today, detailed = true, imperial = false)
        assertTrue(text, "Goblet squat: 12, 12 reps (target 12 reps) @ a weight (weight not logged)" in text)
        assertEquals(Exercise(name = "Goblet squat", equipment = "Dumbbells", sets = 2, reps = 12), unlogged.plan.blocks[1].exercises.single())
    }

    @Test
    fun `lift progress runs oldest to newest with how each session felt`() {
        val text = liftProgressText(listOf(first, second), imperial = false)
        assertTrue(text, "- Goblet squat: 2026-12-01 8 kg × 12, 12, 12 (effort 5/10, too easy) | 2026-12-08 10 kg × 10, 10, 8 (effort 6/10, just right)." in text)
        assertTrue(text, "- Curl: 2026-12-08 5 kg × 12, 8 kg × 8" in text)
        assertTrue(text, "Weights they have logged using: 5 kg, 8 kg, 10 kg." in text)
        assertEquals("No weights logged yet.\n", liftProgressText(emptyList(), false))
        assertEquals("Goblet squat 10 kg × 10, 10, 8; Curl 5 kg × 12, 8 kg × 8", liftProgressShort(listOf(first, second), false))
    }

    @Test
    fun `the debrief is told how each lift moved`() {
        val text = liftComparisonText(second, listOf(first, second), imperial = false)
        assertTrue(text, "- Goblet squat: 10 kg × 10, 10, 8. Up 2 kg, your heaviest yet (last time 8 kg × 12, 12, 12)." in text)
        assertTrue(text, "- Curl: 5 kg × 12, 8 kg × 8. First time logged." in text)
        val none = session(4, day1, mapOf("Push-up" to listOf(0.0 to 12)))
        assertEquals("", liftComparisonText(none, listOf(none), false))
    }
}
