package app.aniki.engine.kit

import app.aniki.engine.find.Draws
import org.junit.Assert.assertEquals
import org.junit.Test

class StatesTest {
    @Test
    fun states() {
        val base = noise(1, 120)
        val x = DoubleArray(120) { t -> base[t] + (if (t / 20 % 2 != 0) 3.0 else 0.0) }
        val out = states(x, 2, Draws(1L), 3)
        assertEquals(0.014363988297595663, out.means[0], 1e-9)
        assertEquals(3.0011261060162955, out.means[1], 1e-9)
        assertEquals(1.136167758694117, out.spreads[0], 1e-9)
        assertEquals(0.9424833041564, out.spreads[1], 1e-9)
    }

    @Test
    fun hills() {
        val a = noise(1, 80)
        val b = noise(2, 80)
        val points = (0 until 80).map { t -> Point(a[t] + (if (t % 2 != 0) 4.0 else 0.0), b[t]) }
        assertEquals(0.3215943380242177, hills(points, 15).valley!!, 1e-9)
    }

    @Test
    fun oneBringsNext() {
        val days = listOf(
            listOf(480.0, 482.0, 500.0, 600.0, 601.0, 602.0),
            listOf(490.0, 700.0, 701.0, 900.0),
        )
        val usual = List(8) { 0.0 } + List(15) { 0.01 } + List(1) { 0.0 }
        val called = listOf(
            List(6) { false },
            listOf(false, false, true, false),
        )
        val out = oneBringsNext(days, usual, called)
        assertEquals(0.3, out.more, 1e-9)
        assertEquals(0.5, out.fade, 1e-9)
    }
}
