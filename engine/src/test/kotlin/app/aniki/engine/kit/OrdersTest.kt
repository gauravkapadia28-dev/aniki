package app.aniki.engine.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrdersTest {
    @Test
    fun scale() {
        assertEquals(1.4826, scale(listOf(1.0, 2.0, 3.0, 4.0, 100.0)), 1e-9)
    }

    @Test
    fun slope() {
        val points = listOf(Point(0.0, 1.0), Point(1.0, 3.0), Point(2.0, 4.0), Point(4.0, 9.0))
        assertEquals(2.0, slope(points)!!, 1e-9)
    }

    @Test
    fun slopeWithoutPairs() {
        assertNull(slope(listOf(Point(0.0, 1.0))))
    }

    @Test
    fun rankLink() {
        assertEquals(0.8, rankLink(listOf(1.0, 2.0, 3.0, 4.0), listOf(1.0, 3.0, 2.0, 4.0))!!, 1e-9)
    }

    @Test
    fun correlationWithoutSpread() {
        assertNull(correlation(listOf(1.0, 1.0), listOf(1.0, 2.0)))
    }

    @Test
    fun rising() {
        val out = rising(listOf(1.0, 3.0, 2.0, 4.0, 3.0), listOf(1.0, 1.0, 1.0, 1.0, 2.0))
        val expected = doubleArrayOf(1.0, 2.5, 2.5, 3.3333333333333335, 3.3333333333333335)
        assertEquals(expected.size, out.size)
        for (i in expected.indices) assertEquals(expected[i], out[i], 1e-9)
    }

    @Test
    fun daysThatCount() {
        assertEquals(37.35175469603233, daysThatCount(sticky(1, 100, 0.5)), 1e-9)
    }

    @Test
    fun pulled() {
        val out = pulled(listOf(1.0, 0.2, -0.4), listOf(0.3, 0.3, 0.6))
        val expected = doubleArrayOf(0.8363636363636364, 0.21487603305785125, -0.043564356435643714)
        assertEquals(expected.size, out.size)
        for (i in expected.indices) assertEquals(expected[i], out[i], 1e-9)
    }

    @Test
    fun place() {
        assertEquals(0.5, place(listOf(1.0, 2.0, 2.0, 5.0), 2.0), 1e-9)
    }

    @Test
    fun slips() {
        val values = doubleArrayOf(60.0, 61.0, 60.0, 62.0, 61.0, 180.0, 60.0, 61.0, 62.0, 60.0, 61.0, 62.0)
        val expected = listOf(false, false, false, false, false, true, false, false, false, false, false, false)
        assertEquals(expected, slips(values))
    }
}
