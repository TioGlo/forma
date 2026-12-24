package app.forma.coach.ui.train

import app.forma.coach.data.exerciseKey
import app.forma.coach.data.liftHistory
import app.forma.coach.data.session
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The list of weights the user is asked to check before saving a session. */
class FinishLiftsTest {
    private val day = LocalDate.of(2026, 12, 8)
    private val before = session(1, day.minusDays(7), mapOf("Goblet squat" to listOf(8.0 to 12, 8.0 to 12)))

    @Test
    fun `every weighted exercise is listed with what was logged`() {
        val now = session(2, day, mapOf("Goblet squat" to listOf(8.0 to 10, 9.0 to 10), "Dumbbell row" to listOf(0.0 to 12), "Curl" to listOf(5.0 to 12, 5.0 to 0)))
        val lifts = finishLifts(now, liftHistory(listOf(before)), imperial = false)
        assertEquals(listOf("Goblet squat", "Dumbbell row", "Curl"), lifts.map { it.name })

        val squat = lifts[0]
        assertEquals(exerciseKey("Goblet squat"), squat.key)
        assertEquals("9", squat.text)
        assertEquals(squat.text, squat.logged)
        assertEquals("8 kg and 9 kg", squat.varied)
        assertEquals("8 kg × 12, 12", squat.lastTime)

        // Done with a weight that was never logged: listed with an empty field to fill in.
        assertEquals("", lifts[1].text)
        assertNull(lifts[1].varied)
        assertNull(lifts[1].lastTime)

        // A skipped set does not make the weight look varied.
        assertEquals("5", lifts[2].text)
        assertNull(lifts[2].varied)
    }

    @Test
    fun `weights show in the user's unit and warm-ups are left out`() {
        val now = session(2, day, mapOf("Goblet squat" to listOf(9.07184 to 10)))
        val lifts = finishLifts(now, emptyMap(), imperial = true)
        assertEquals(listOf("Goblet squat"), lifts.map { it.name })
        assertEquals("20", lifts.single().text)
    }
}
