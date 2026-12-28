package app.aniki.engine.kit

import app.aniki.engine.find.Draws
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrustTest {
    @Test
    fun sureWithFew() {
        val d = noise(1, 30).map { it + 0.4 }
        assertEquals(0.9559835112697486, sureWithFew(d), 1e-9)
    }

    @Test
    fun daysNeeded() {
        val d = noise(1, 30).map { it + 0.4 }
        assertEquals(27.967447336496136, daysNeeded(d), 1e-9)
    }

    @Test
    fun bestOfMany() {
        val all = listOf(0.1, 0.3, -0.2, 0.05, 0.2)
        assertEquals(0.22471864599046415, bestOfMany(all), 1e-9)
    }

    @Test
    fun winnerDisappoints() {
        val a = noise(1, 112)
        val b = noise(2, 112)
        val c = noise(3, 112)
        val d = noise(4, 112)
        val table = a.indices.map { i -> doubleArrayOf(a[i], b[i], c[i], d[i] + 0.3) }
        assertEquals(0.0, winnerDisappoints(table), 1e-9)
    }

    @Test
    fun wholeSearch() {
        val gains = listOf(noise(1, 90).map { it + 0.3 }.toDoubleArray(), noise(2, 90))
        assertEquals(0.004975124378109453, wholeSearch(gains, Draws(1), 200), 1e-9)
    }

    @Test
    fun hiddenCause() {
        assertEquals(0.269143540506509, hiddenCause(3.83, 150), 1e-9)
    }

    @Test
    fun howOftenAbove() {
        assertEquals(0.8333333333333334, howOftenAbove(listOf(1.0, 2.0, 3.0), listOf(2.0, 3.0, 4.0, 5.0)), 1e-9)
    }

    @Test
    fun howLarge() {
        assertEquals(0.8450145482634365, howLarge(listOf(1.0, 2.0, 3.0, 4.0), listOf(3.0, 4.0, 5.0)), 1e-9)
    }

    @Test
    fun isItStillSo() {
        val result = isItStillSo(listOf(0.3, 0.5, 0.1), listOf(0.1, 0.1, 0.2))
        assertEquals(0.36666666666666664, result.joint, 1e-9)
        assertEquals(3.999999999999999, result.q, 1e-9)
        assertEquals(0.13533528323661326, result.chance, 1e-9)
    }

    @Test
    fun mixed() {
        val result = mixed(0.3, 0.1, 0.1, 0.2)
        assertEquals(0.25999999999999995, result.middle, 1e-9)
        assertEquals(0.08944271909999159, result.spread, 1e-9)
        assertEquals(0.19999999999999998, result.share, 1e-9)
    }

    @Test
    fun rowOnOneSide() {
        val values = List(10) { 1.0 } + List(5) { listOf(0.0, 1.0) }.flatten()
        val result = rowOnOneSide(values, 0.5)
        assertEquals(10, result.longest)
        assertEquals(7, result.usual)
        assertEquals(10, result.crossings)
        assertEquals(6, result.fewest)
    }

    @Test
    fun lineAboveBelow() {
        val result = lineAboveBelow(doubleArrayOf(1.0, 2.0, Double.NaN, 2.0, 4.0, 3.0))
        assertEquals(-1.146666666666667, result.low, 1e-9)
        assertEquals(2.4, result.middle, 1e-9)
        assertEquals(5.946666666666667, result.high, 1e-9)
    }

    @Test
    fun worseSince() {
        val result = worseSince(listOf(1.0, 1.0, 1.0, 3.0, 3.0, 3.0, 3.0, 3.0), 1.0, 1.0)!!
        assertEquals(6, result.day)
        assertEquals(3, result.since)
    }

    @Test
    fun worseSinceNever() {
        assertNull(worseSince(listOf(1.0, 1.0), 1.0, 1.0))
    }

    @Test
    fun oneReading() {
        val result = oneReading(120.0, 6.0, 140.0, 8.0)
        assertEquals(127.2, result.value, 1e-9)
        assertEquals(4.8, result.error, 1e-9)
    }
}
