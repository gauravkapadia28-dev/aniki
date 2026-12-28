package app.aniki.engine.find

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestOfDayTest {
    @Test
    fun untilFollowsTheDayBetweenMarks() {
        val parts = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0)
        assertEquals(1.5, until(parts, 8.0, 4.5), 1e-9)
        assertEquals(0.3333333333333333, until(parts, 8.0, 1.0), 1e-9)
        assertEquals(7.0, until(parts, 8.0, 21.0), 1e-9)
        assertEquals(8.0, until(parts, 8.0, 30.0), 1e-9)
    }

    @Test
    fun restOfDayUsesTheAlikeDays() {
        val past = twentyPastDays()
        val whole = restOfDay(past, 1200.0, 7.5, false)!!
        assertEquals(2160.0, whole.low, 1e-9)
        assertEquals(7200.0, whole.middle, 1e-9)
        assertEquals(12240.0, whole.high, 1e-9)
    }

    @Test
    fun restOfDayFallsBackToAllDaysForAFreeDay() {
        val past = twentyPastDays()
        val whole = restOfDay(past, 1200.0, 7.5, true)!!
        assertEquals(2460.0, whole.low, 1e-9)
        assertEquals(7500.0, whole.middle, 1e-9)
        assertEquals(12540.0, whole.high, 1e-9)
    }

    @Test
    fun restOfDayNeedsFourteenDays() {
        val past = twentyPastDays().take(13)
        assertNull(restOfDay(past, 1200.0, 7.5, false))
    }

    private fun twentyPastDays(): List<Past> = (0 until 20).map { i ->
        val scale = (i + 1).toDouble()
        Past(
            i % 7 >= 5,
            doubleArrayOf(100.0 * scale, 300.0 * scale, 500.0 * scale, 700.0 * scale, 900.0 * scale, 1000.0 * scale),
            1000.0 * scale,
        )
    }
}
