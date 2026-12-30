package app.forma.coach.health

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DayBoundsTest {
    private val newYork = ZoneId.of("America/New_York")

    @Test
    fun `a day runs from one local midnight to the next`() {
        val (start, end) = dayBounds(LocalDate.of(2026, 12, 30), newYork)
        assertEquals(Instant.parse("2026-12-30T05:00:00Z"), start)
        assertEquals(Instant.parse("2026-12-31T05:00:00Z"), end)
    }

    @Test
    fun `a record that spans the whole day lies inside it at any time of day`() {
        // Samsung Health writes the day's steps as one record from 00:00 to 23:59.
        val day = LocalDate.of(2026, 12, 30)
        val (start, end) = dayBounds(day, newYork)
        val recordStart = day.atStartOfDay(newYork).toInstant()
        val recordEnd = day.atTime(23, 59).atZone(newYork).toInstant()
        assertTrue(recordStart >= start && recordEnd <= end)
    }

    @Test
    fun `the day the clocks change is an hour shorter or longer`() {
        val spring = dayBounds(LocalDate.of(2026, 3, 8), newYork)
        val autumn = dayBounds(LocalDate.of(2026, 11, 1), newYork)
        assertEquals(Duration.ofHours(23), Duration.between(spring.first, spring.second))
        assertEquals(Duration.ofHours(25), Duration.between(autumn.first, autumn.second))
    }

    @Test
    fun `a zone east of Greenwich starts its day earlier`() {
        val (start, end) = dayBounds(LocalDate.of(2026, 6, 1), ZoneId.of("Asia/Seoul"))
        assertEquals(Instant.parse("2026-05-31T15:00:00Z"), start)
        assertEquals(Instant.parse("2026-06-01T15:00:00Z"), end)
    }
}
