package app.aniki.engine.kit

import kotlin.math.PI
import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Test

class WavesTest {
    @Test
    fun dayWave() {
        val v = noise(1, 168)
        val points = v.indices.map { h ->
            Point(h.toDouble(), 10 + 3 * cos(2 * PI * (h - 15) / 24) + 0.1 * v[h])
        }
        val got = dayWave(points)!!
        assertEquals(10.000356037066352, got.mean, 1e-9)
        assertEquals(2.992935234421408, got.swing, 1e-9)
        assertEquals(15.0, got.top, 1e-9)
        assertEquals(1, got.count)
    }

    @Test
    fun power() {
        val v = noise(1, 60)
        val points = v.indices.map { t -> Point(t.toDouble(), v[t]) }
        assertEquals(0.08279797928921874, power(points, 7.0), 1e-9)
    }
}
