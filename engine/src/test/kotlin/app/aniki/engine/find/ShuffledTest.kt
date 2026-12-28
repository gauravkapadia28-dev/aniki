package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ShuffledTest {
    private val first = 20003L

    private fun cleaned(): Map<String, DoubleArray> =
        Small.invented(5).mapValues { (_, values) ->
            val days = values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], "phone") }
            clean(days, first, 500).values
        }

    @Test
    fun shuffledHasItsKnownNumbers() {
        val series = cleaned().mapValues { it.value.take(200).toDoubleArray() }
        val mixed = shuffled(series, Draws(7))
        assertEquals(-0.2570178830421634, mixed.getValue("m0")[30], 1e-9)
        assertEquals(0.28363545231662896, mixed.getValue("m0")[199], 1e-9)
    }

    @Test
    fun checkGivesNoWrongOnTheInventedDays() {
        val series = cleaned()
        val family = series.keys.sorted().associateWith { it }
        assertEquals(0, check(series, first, family, 2000))
    }

    @Test
    fun everyCopyHoldsTheSameValuesInAnotherOrder() {
        val series = cleaned()
        val mixed = shuffled(series, Draws(7))
        assertEquals(series.keys.sorted(), mixed.keys.sorted())
        for (m in series.keys) {
            val before = series.getValue(m)
            val after = mixed.getValue(m)
            assertEquals(before.size, after.size)
            assertEquals(before.count { it.isNaN() }, after.count { it.isNaN() })
            assertEquals(before.filter { !it.isNaN() }.sorted(), after.filter { !it.isNaN() }.sorted())
        }
        assertFalse(series.getValue("m0").contentEquals(mixed.getValue("m0")))
    }

    @Test
    fun theUnfinishedWeekStaysAtTheEnd() {
        val series = cleaned()
        val mixed = shuffled(series, Draws(7))
        for (m in series.keys) {
            val before = series.getValue(m)
            val after = mixed.getValue(m)
            val tail = 7 * (before.size / 7)
            for (i in tail until before.size) {
                assertEquals(before[i].isNaN(), after[i].isNaN())
                if (!before[i].isNaN()) assertEquals(before[i], after[i], 0.0)
            }
        }
    }
}
