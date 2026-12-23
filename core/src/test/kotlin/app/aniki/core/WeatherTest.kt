package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Y4: the app reads what tools/weather.py has written. tools/test_weather.py made the sample, and knows what is in it. */
class WeatherTest {
    private val bytes = javaClass.getResourceAsStream("/weather.aniki")!!.readBytes()
    private val weather = Weather.of { bytes.inputStream() }

    @Test
    fun itSaysWhatTheMakerWrote() {
        assertEquals(listOf("Exampleville", "Sampleton"), weather.cities.map { it.name })
        assertEquals(40, weather.days)
        // The byte of column k on day i of city c is 1 + (i * (k + 1) + c * 40) % 200, and nothing where i + c is a multiple of 17.
        val one = weather.of(weather.cities[1])
        fun byte(i: Int, k: Int) = 1 + (i * (k + 1) + 40) % 200
        for (i in 0 until 40) {
            val said = one.on(weather.first + i)
            if ((i + 1) % 17 == 0) {
                assertEquals("nothing is known", emptyMap<String, Double>(), said)
                continue
            }
            assertEquals(16, said.size)
            assertEquals(-65 + 0.5 * (byte(i, 0) - 1), said.getValue("low"), 1e-9)
            assertEquals(0.01 * (byte(i, 4) - 1) * (byte(i, 4) - 1), said.getValue("rain"), 1e-9)
            assertEquals(0.1 * (byte(i, 15) - 1), said.getValue("uv"), 1e-9)
        }
        assertEquals("before and after there is nothing", listOf(0, 0), listOf(weather.first - 1, weather.last + 1).map { one.on(it).size })
    }

    @Test
    fun onlyACityNearbyHasTheSameWeather() {
        assertEquals("Exampleville", weather.nearest(Fix(0, 10.5, 20.0, 0.0))?.name)
        assertEquals(null, weather.nearest(Fix(0, 12.0, 20.0, 0.0))?.name)
    }

    @Test
    fun anythingElseIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { Weather.of { "ANIKI WEATHER 2\n0000".byteInputStream() } }
        assertThrows(java.io.EOFException::class.java) { Weather.of { bytes.copyOf(30).inputStream() } }
        assertThrows(java.io.EOFException::class.java) { weather.cities.let { Weather.of { bytes.copyOf(bytes.size - 5).inputStream() }.of(it[1]) } }
    }
}
