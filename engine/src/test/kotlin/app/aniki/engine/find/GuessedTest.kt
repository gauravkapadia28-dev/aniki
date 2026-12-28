package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Test

class GuessedTest {
    private val first = 20003L

    private fun days(values: DoubleArray): List<Triple<Long, Double, String>> =
        values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], "phone") }

    private fun cleaned(values: DoubleArray): DoubleArray = clean(days(values), first, values.size).values

    @Test
    fun guessedHasItsKnownNumbers() {
        val raw = Small.invented(5)
        val series = raw.mapValues { cleaned(it.value) }

        val wide = guessed(series, "m1", listOf("m0", "m2", "m3"), first)!!
        assertEquals(222, wide.right)
        assertEquals(344, wide.judged)
        assertEquals("m0", wide.by)
        assertEquals(1, wide.lag)

        val narrow = guessed(series, "m1", listOf("m2", "m3"), first)!!
        assertEquals(181, narrow.right)
        assertEquals(356, narrow.judged)
        assertEquals("m2", narrow.by)
        assertEquals(0, narrow.lag)
    }
}
