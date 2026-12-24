package app.forma.coach.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Weights are kept in kilograms and must read back in the user's unit exactly as they typed them. */
class WeightsTest {
    @Test
    fun `weights read back as they were entered in either unit`() {
        assertEquals("10 kg", formatWeight(10.0, imperial = false))
        assertEquals("7.5 kg", formatWeight(7.5, imperial = false))
        assertEquals("1.25 kg", formatWeight(1.25, imperial = false))
        for (pounds in listOf(3.0, 5.0, 8.0, 12.5, 15.0, 17.5, 25.0, 52.5, 135.0)) {
            val kg = parseWeightKg(pounds.toString(), imperial = true)!!
            assertEquals(pounds, weightNumber(kg, imperial = true), 0.0)
        }
        assertEquals("15 lb", formatWeight(parseWeightKg("15", imperial = true)!!, imperial = true))
        assertEquals("12.5 lb", formatWeight(parseWeightKg("12,5", imperial = true)!!, imperial = true))
    }

    @Test
    fun `what is not a weight is refused`() {
        assertNull(parseWeightKg("", false))
        assertNull(parseWeightKg("heavy", false))
        assertNull(parseWeightKg("0", false))
        assertNull(parseWeightKg("-5", false))
        assertNull(parseWeightKg("900", false))
        assertEquals(12.5, parseWeightKg(" 12.5 ", false)!!, 0.0)
    }

    @Test
    fun `several weights can be typed at once`() {
        assertEquals(listOf(5.0, 8.0, 10.0), parseWeightListKg("5, 8, 10", false))
        assertEquals(listOf(5.0, 8.0, 10.0), parseWeightListKg("5,8,10", false))
        assertEquals(listOf(2.5, 5.0), parseWeightListKg(" 2.5  5 kg and more", false))
        assertTrue(parseWeightListKg("none", false).isEmpty())
    }

    @Test
    fun `owned weights are kept sorted with no doubles`() {
        assertEquals(listOf(5.0, 8.0, 10.0), mergeWeights(listOf(10.0, 5.0), listOf(8.0, 5.0, 10.02)))
    }

    @Test
    fun `a weight written in words is understood`() {
        assertEquals(10.0, parseLoadKg("10 kg dumbbell in each hand"), 0.0)
        assertEquals(7.5, parseLoadKg("2 × 7,5kg dumbbells"), 0.0)
        assertEquals(15.0, weightNumber(parseLoadKg("15 lb dumbbells"), imperial = true), 0.0)
        assertEquals(0.0, parseLoadKg("a weight you could lift about 12 times"), 0.0)
        assertEquals(0.0, parseLoadKg("bodyweight"), 0.0)
    }

    @Test
    fun `the prescribed weight comes from the number, else from the words`() {
        assertEquals(10.0, Exercise(weight = 10.0, weightUnit = "kg", load = "dumbbells").weightKg, 0.0)
        assertEquals(20.0, weightNumber(Exercise(weight = 20.0, weightUnit = "lb").weightKg, imperial = true), 0.0)
        assertEquals(8.0, Exercise(load = "8 kg kettlebell").weightKg, 0.0)
        assertEquals(0.0, Exercise(load = "medium band").weightKg, 0.0)
    }

    @Test
    fun `weighted exercises are recognised with or without a number`() {
        assertTrue(Exercise(name = "Goblet squat", equipment = "Dumbbells").usesWeight)
        assertTrue(Exercise(name = "Swing", equipment = "kettlebell", weight = 12.0).usesWeight)
        assertTrue(Exercise(name = "Squat", equipment = "none", load = "10 kg backpack").usesWeight)
        assertFalse(Exercise(name = "Push-up", equipment = "none", load = "bodyweight").usesWeight)
        assertFalse(Exercise(name = "Plank", equipment = "Bodyweight, yoga mat").usesWeight)
        assertFalse(Exercise(name = "Pull-apart", equipment = "Resistance bands", load = "light band").usesWeight)
    }

    @Test
    fun `the load label adds the number only when the words leave it out`() {
        assertEquals("10 kg dumbbell", Exercise(load = "10 kg dumbbell", weight = 10.0).loadLabel(false))
        assertEquals("10 kg, dumbbell in each hand", Exercise(load = "dumbbell in each hand", weight = 10.0).loadLabel(false))
        assertEquals("22 lb", Exercise(weight = 10.0).loadLabel(true))
        assertEquals("", Exercise(load = "bodyweight").loadLabel(false))
        // A plan made in kilograms, read after switching to pounds, and the other way round.
        assertEquals("26.5 lb dumbbell", Exercise(load = "12 kg dumbbell", weight = 12.0).loadLabel(true))
        assertEquals("11.25 kg dumbbell", Exercise(load = "25 lb dumbbell", weight = weightToKg(25.0, true)).loadLabel(false))
        assertEquals("10-12 kg dumbbell", Exercise(load = "10-12 kg dumbbell", weight = 10.0).loadLabel(true))
    }

    private val kit = listOf(
        EquipmentItem("dumbbells", "Dumbbells", weightsKg = listOf(5.0, 10.0)),
        EquipmentItem("kettlebell", "Kettlebell", weightsKg = listOf(12.0, 16.0)),
        EquipmentItem("yoga_mat", "Yoga mat"),
    )

    @Test
    fun `an exercise is offered the weights of the kit it names`() {
        assertEquals(listOf(5.0, 10.0), ownedWeightsKg(Exercise(equipment = "Dumbbells"), kit))
        assertEquals(listOf(12.0, 16.0), ownedWeightsKg(Exercise(equipment = "none", load = "12 kg kettlebell"), kit))
        // Wording that names nothing the user owns falls back to everything they have.
        assertEquals(listOf(5.0, 10.0, 12.0, 16.0), ownedWeightsKg(Exercise(equipment = "weights"), kit))
        assertTrue(ownedWeightsKg(Exercise(equipment = "Dumbbells"), listOf(EquipmentItem("dumbbells", "Dumbbells"))).isEmpty())
    }

    @Test
    fun `stepping moves along owned weights, or by a sensible amount`() {
        val owned = listOf(5.0, 8.0, 10.0)
        assertEquals(8.0, stepWeightKg(5.0, up = true, owned, false), 0.0)
        assertEquals(5.0, stepWeightKg(8.0, up = false, owned, false), 0.0)
        assertEquals(10.0, stepWeightKg(10.0, up = true, owned, false), 0.0)
        assertEquals(5.0, stepWeightKg(0.0, up = true, owned, false), 0.0)
        assertEquals(0.0, stepWeightKg(0.0, up = false, owned, false), 0.0)
        // A weight between two owned ones moves to its neighbours.
        assertEquals(8.0, stepWeightKg(6.0, up = true, owned, false), 0.0)
        // A 25 lb dumbbell shows as 11.25 kg, so stepping from 11.25 kg goes past it to the next number.
        val mixed = listOf(10.0, weightToKg(25.0, imperial = true), 12.0)
        assertEquals(12.0, stepWeightKg(11.25, up = true, mixed, false), 0.0)
        assertEquals(10.0, stepWeightKg(11.25, up = false, mixed, false), 0.0)

        assertEquals(11.0, stepWeightKg(10.0, up = true, emptyList(), false), 0.0)
        assertEquals(0.0, stepWeightKg(0.5, up = false, emptyList(), false), 0.0)
        fun lb(value: Double) = weightToKg(value, imperial = true)
        assertEquals(16.0, weightNumber(stepWeightKg(lb(15.0), up = true, emptyList(), true), true), 0.0)
        assertEquals(22.5, weightNumber(stepWeightKg(lb(20.0), up = true, emptyList(), true), true), 0.0)
        assertEquals(19.0, weightNumber(stepWeightKg(lb(20.0), up = false, emptyList(), true), true), 0.0)
    }

    @Test
    fun `a set knows the weight it was done with`() {
        assertEquals(12.0, SetLog(weightKg = 12.0, load = "10 kg dumbbell").usedKg, 0.0)
        // Logged with no weight on purpose, whatever the plan said.
        assertEquals(0.0, SetLog(weightKg = 0.0, load = "10 kg dumbbell").usedKg, 0.0)
        // Logged before weights were recorded: the plan's wording is all there is.
        assertEquals(10.0, SetLog(load = "10 kg dumbbell").usedKg, 0.0)
        val old = AppJson.decodeFromString<SetLog>("""{"stepIndex":1,"exercise":"Row","reps":12,"load":"8 kg dumbbell"}""")
        assertNull(old.weightKg)
        assertEquals(8.0, old.usedKg, 0.0)
    }

    @Test
    fun `equipment saved before weights existed still loads`() {
        val old = AppJson.decodeFromString<List<EquipmentItem>>("""[{"id":"dumbbells","name":"Dumbbells","detail":""}]""")
        assertTrue(old.single().weightsKg.isEmpty())
        assertTrue(old.single().needsWeights)
        assertFalse(EquipmentItem("yoga_mat", "Yoga mat").needsWeights)
        assertFalse(EquipmentItem("dumbbells", "Dumbbells", weightsKg = listOf(5.0)).needsWeights)
        assertNull(EquipmentItem("yoga_mat", "Yoga mat").weightsLabel())
    }
}
