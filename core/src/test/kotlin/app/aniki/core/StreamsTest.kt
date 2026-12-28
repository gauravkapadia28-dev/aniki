package app.aniki.core

import org.junit.Assert.assertFalse
import org.junit.Test

/** E17: a forecast is no reading, and nothing entered. */
class StreamsTest {
    @Test
    fun aForecastIsNotEntered() {
        assertFalse(Streams.entered("made.forecast"))
    }
}
