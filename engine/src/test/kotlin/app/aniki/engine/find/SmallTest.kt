package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmallTest {
    @Test
    fun inventedDaysHaveTheirKnownNumbers() {
        val raw = Small.invented(5)
        val m0 = raw.getValue("m0")
        val m1 = raw.getValue("m1")
        val m2 = raw.getValue("m2")
        val m4 = raw.getValue("m4")
        assertEquals(127.0, m0[0], 1e-9)
        assertEquals(62.0, m0[1], 1e-9)
        assertEquals(85.0, m0[2], 1e-9)
        assertEquals(91.0, m0[3], 1e-9)
        assertEquals(92.0, m0[4], 1e-9)
        assertEquals(76.0, m1[0], 1e-9)
        assertEquals(131.0, m1[1], 1e-9)
        assertEquals(132.0, m1[2], 1e-9)
        assertEquals(116.0, m1[3], 1e-9)
        assertEquals(99.0, m1[4], 1e-9)
        assertEquals(74.0, m2[0], 1e-9)
        assertEquals(91.0, m2[1], 1e-9)
        assertTrue(m2[2].isNaN())
        assertEquals(84.0, m2[3], 1e-9)
        assertEquals(82.0, m2[4], 1e-9)
        assertTrue(m4[0].isNaN())
        assertEquals(107.0, m4[1], 1e-9)
        assertEquals(57.0, m4[2], 1e-9)
        assertEquals(126.0, m4[3], 1e-9)
        assertEquals(187.0, m4[4], 1e-9)
    }

    @Test
    fun personHasFortyMeasuresOf730Days() {
        val raw = Small.person(1, 0.3)
        assertEquals(40, raw.size)
        for (i in 0 until 40) assertEquals(730, raw.getValue("m%02d".format(i)).size)
    }

    @Test
    fun twoDrawsTwoSeries() {
        val (x, y) = Small.two(1, 10) { 0.3 }
        assertEquals(10, x.size)
        assertEquals(10, y.size)
    }

    @Test
    fun weekdayCountsFromMonday() {
        assertEquals(3, Bell.weekday(0))
        assertEquals(0, Bell.weekday(20003))
        assertEquals(1, Bell.weekday(20004))
    }
}
