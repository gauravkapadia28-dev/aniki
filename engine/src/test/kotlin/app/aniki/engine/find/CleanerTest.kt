package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanerTest {
    private val first = 20003L
    private val m0 = Small.invented(5).getValue("m0")

    private fun days(values: DoubleArray = m0, recorded: (Int) -> String = { "phone" }): List<Triple<Long, Double, String>> =
        values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], recorded(it)) }

    @Test
    fun cleanedValuesHaveTheirKnownNumbers() {
        val c = clean(days(), first, 500)
        val v = c.values
        assertEquals(-0.4898953834206509, v[25], 1e-9)
        assertEquals(0.48793162634337717, v[26], 1e-9)
        assertEquals(-0.884723436604045, v[27], 1e-9)
        assertEquals(0.07706212676345446, v[28], 1e-9)
        assertEquals(-0.7024081291597164, v[498], 1e-9)
        assertEquals(0.09598897544736128, v[499], 1e-9)
        val cleaner = c.cleaner!!
        assertEquals(435, cleaner.count)
        assertEquals(-0.09418742297304239, cleaner.middle(), 1e-9)
        assertEquals(0.8522323360792837, cleaner.spread(), 1e-9)
        assertEquals(0.3537936823728707, cleaner.memory(), 1e-9)
        assertEquals(-0.32193005502466415, cleaner.weekly(0), 1e-9)
        assertEquals(0.14201364422916665, cleaner.weekly(5), 1e-9)
    }

    @Test
    fun laterDaysChangeNoEarlierCleanedValue() {
        val all = days()
        val some = clean(all, first, 500)
        val fewer = clean(all.filter { it.first < first + 400 }, first, 500)
        for (i in 0 until 400) {
            if (some.values[i].isNaN()) assertTrue(fewer.values[i].isNaN())
            else assertEquals(some.values[i], fewer.values[i], 1e-9)
        }
    }

    @Test
    fun aMeasureThatNeverChangesGivesZeroFromThe22ndDay() {
        val flat = DoubleArray(100) { 5.0 }
        val c = clean(days(flat), first, 100).values
        for (i in 0 until 21) assertTrue(c[i].isNaN())
        for (i in 21 until 100) assertEquals(0.0, c[i], 1e-9)
    }

    @Test
    fun anotherWayOfRecordingStartsOnItsOwnAndLeavesTheRest() {
        val all = days()
        val split = all.size - 100
        val mixed = all.mapIndexed { i, day -> if (i >= split) Triple(day.first, day.second, "watch") else day }
        val c = clean(mixed, first, 500)
        val alone = clean(all, first, 500)
        val theirs = all.drop(split)
        for (day in theirs.take(21)) assertTrue(c.values[(day.first - first).toInt()].isNaN())
        assertFalse(c.values[(theirs[21].first - first).toInt()].isNaN())
        for (day in all.take(split)) {
            val i = (day.first - first).toInt()
            if (alone.values[i].isNaN()) assertTrue(c.values[i].isNaN())
            else assertEquals(alone.values[i], c.values[i], 1e-9)
        }
        assertEquals(79, c.cleaner!!.count)
    }

    @Test
    fun cleanWithoutDaysHasNoCleaner() {
        val c = clean(emptyList(), first, 10)
        assertEquals(10, c.values.size)
        for (v in c.values) assertTrue(v.isNaN())
        assertNull(c.cleaner)
    }
}
