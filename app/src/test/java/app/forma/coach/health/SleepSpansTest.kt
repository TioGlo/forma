package app.forma.coach.health

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class SleepSpansTest {
    private fun at(hour: Int, minute: Int = 0): Instant = Instant.parse("2026-03-10T00:00:00Z").plusSeconds(hour * 3600L + minute * 60L)

    @Test
    fun `no sessions is zero`() {
        assertEquals(0, minutesCovered(emptyList()))
    }

    @Test
    fun `the same night from two apps counts once`() {
        val watch = at(23) to at(30, 30)
        val phone = at(23, 10) to at(30, 20)
        assertEquals(450, minutesCovered(listOf(watch, phone)))
    }

    @Test
    fun `a nap and a night add up`() {
        val night = at(0) to at(7)
        val nap = at(14) to at(14, 30)
        assertEquals(450, minutesCovered(listOf(nap, night)))
    }

    @Test
    fun `partly overlapping sessions count the shared stretch once`() {
        assertEquals(240, minutesCovered(listOf(at(0) to at(3), at(2) to at(4))))
    }

    @Test
    fun `back to back and inverted spans`() {
        assertEquals(120, minutesCovered(listOf(at(0) to at(1), at(1) to at(2), at(5) to at(4))))
    }
}
