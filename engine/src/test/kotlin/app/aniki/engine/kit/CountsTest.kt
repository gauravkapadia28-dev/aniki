package app.aniki.engine.kit

import org.junit.Assert.assertEquals
import org.junit.Test

class CountsTest {
    @Test
    fun chiBelow() {
        assertEquals(0.8999999999999999, chiBelow(7.779440339734858, 4), 1e-9)
    }

    @Test
    fun yearlyRate() {
        val many = yearlyRate(3, 400)
        assertEquals(2.7375, many.rate, 1e-9)
        assertEquals(1.0056346120275046, many.low, 1e-9)
        assertEquals(6.0962145497834745, many.high, 1e-9)
        val none = yearlyRate(0, 400)
        assertEquals(0.0, none.rate, 1e-9)
        assertEquals(0.0, none.low, 1e-9)
        assertEquals(2.101108897357067, none.high, 1e-9)
    }

    @Test
    fun shareRange() {
        val range = shareRange(8, 20)
        assertEquals(0.4, range.p, 1e-9)
        assertEquals(0.27241621451158216, range.low, 1e-9)
        assertEquals(0.5427622414827336, range.high, 1e-9)
    }

    @Test
    fun exact() {
        assertEquals(0.02447552447540674, exact(8, 2, 1, 5), 1e-9)
    }

    @Test
    fun evenness() {
        assertEquals(2.82842712474619, evenness(listOf(1.0, 1.0, 2.0)), 1e-9)
    }

    @Test
    fun tau() {
        assertEquals(0.6666666666666666, tau(listOf(1.0, 3.0, 2.0, 4.0)), 1e-9)
    }

    @Test
    fun agreement() {
        val result = agreement(listOf(doubleArrayOf(20.0, 5.0), doubleArrayOf(10.0, 15.0)))
        assertEquals(0.7, result.seen, 1e-9)
        assertEquals(0.3999999999999999, result.beyond!!, 1e-9)
    }
}
