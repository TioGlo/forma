package app.forma.coach.ai

import app.forma.coach.data.AppJson
import app.forma.coach.data.Exercise
import app.forma.coach.data.MealAnalysis
import app.forma.coach.data.WorkoutBlock
import app.forma.coach.data.WorkoutPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plans from a model that isn't held to the schema still have to work in the guided player. */
class PlayablePlanTest {
    @Test
    fun `an exercise with neither reps nor time becomes a short hold`() {
        val fixed = Exercise(name = "Plank", sets = 0, reps = 0, durationSeconds = 0, restSeconds = -5).playable()
        assertEquals(1, fixed.sets)
        assertEquals(30, fixed.durationSeconds)
        assertEquals(0, fixed.restSeconds)
        assertTrue(fixed.isTimed)
    }

    @Test
    fun `weights are made usable whatever the model wrote`() {
        val pounds = Exercise(name = "Row", reps = 10, weight = 20.0, weightUnit = "LBS").playable()
        assertEquals("lb", pounds.weightUnit)
        assertEquals(20.0, pounds.weight, 0.0)
        val negative = Exercise(name = "Row", reps = 10, weight = -4.0, weightUnit = "stone").playable()
        assertEquals(0.0, negative.weight, 0.0)
        assertEquals("kg", negative.weightUnit)
        assertEquals(0.0, Exercise(name = "Row", reps = 10, weight = Double.NaN).playable().weight, 0.0)
    }

    @Test
    fun `sensible exercises are left as they are`() {
        val counted = Exercise(name = "Squat", sets = 3, reps = 10, restSeconds = 60)
        assertEquals(counted, counted.playable())
        val timed = Exercise(name = "Plank", sets = 2, durationSeconds = 40)
        assertEquals(timed, timed.playable())
    }

    @Test
    fun `nameless exercises and the blocks they empty are dropped`() {
        val plan = WorkoutPlan(
            title = "Test",
            blocks = listOf(
                WorkoutBlock(name = "Warm-up", rounds = 0, exercises = listOf(Exercise(name = "Jacks", durationSeconds = 30), Exercise(name = " "))),
                WorkoutBlock(name = "Empty", exercises = listOf(Exercise())),
            ),
        ).playable()
        assertEquals(listOf("Warm-up"), plan.blocks.map { it.name })
        assertEquals(1, plan.blocks.single().rounds)
        assertEquals(listOf("Jacks"), plan.blocks.single().exercises.map { it.name })
    }

    @Test
    fun `a partial reply from a small model still decodes`() {
        // Missing keys, a number written as text and an unknown key: all things a loose model does.
        val reply = """Here you go: {"is_food": true, "meal_name": "Toast", "extra": 1,
            "items": [{"name": "Toast", "grams": "60", "nutrients": {"calories": 160, "protein_g": 5}}]}"""
        val meal = AppJson.decodeFromString<MealAnalysis>(extractJsonObject(reply)!!)
        assertTrue(meal.isFood)
        assertEquals("Toast", meal.items.single().name)
        assertEquals(60.0, meal.items.single().grams, 0.0)
    }
}
