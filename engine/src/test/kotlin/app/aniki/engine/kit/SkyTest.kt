package app.aniki.engine.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SkyTest {
    @Test
    fun sunAtNoon() {
        val sun = sun(172, 40.0, 0.0)
        assertEquals(270.82698839545156, sun.rise!!, 1e-9)
        assertEquals(1171.8294852049935, sun.set!!, 1e-9)
        assertEquals(721.3282368002225, sun.noon, 1e-9)
        assertEquals(73.44967202646826, sun.height, 1e-9)
    }

    @Test
    fun sunThatDoesNotRiseOrSet() {
        val sun = sun(172, 90.0, 0.0)
        assertNull(sun.rise)
        assertNull(sun.set)
    }

    @Test
    fun feelsLike() {
        assertEquals(43.32501232093851, feelsLike(35.0, 25.0), 1e-9)
        assertEquals(19.71398770480479, feelsLike(20.0, 10.0), 1e-9)
    }

    @Test
    fun wetBulb() {
        assertEquals(13.699341968988136, wetBulb(20.0, 50.0), 1e-9)
    }

    @Test
    fun airWord() {
        assertEquals("moderate", airWord(20.0))
    }

    @Test
    fun moonAge() {
        assertEquals(19.054473777776472, moonAge(20815L), 1e-9)
        assertEquals(12.249681777776939, moonAge(10000L), 1e-9)
    }
}
