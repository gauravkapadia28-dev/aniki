package app.aniki.engine.kit

import org.junit.Assert.assertEquals
import org.junit.Test

class CircleTest {
    @Test
    fun aroundClock() {
        val got = aroundClock(listOf(23.0, 1.0, 0.5))
        assertEquals(0.17043854245980652, got.mean, 1e-9)
        assertEquals(0.9754030275474778, got.r, 1e-9)
        assertEquals(0.8524826758055883, got.spread!!, 1e-9)
    }

    @Test
    fun apart() {
        assertEquals(-2.0, apart(23.0, 1.0), 1e-9)
    }
}
