package app.aniki.engine.find

import app.aniki.engine.Day
import app.aniki.engine.Episode
import app.aniki.engine.Figure
import app.aniki.engine.Kind
import app.aniki.engine.Known
import app.aniki.engine.Mark
import app.aniki.engine.Measure
import app.aniki.engine.Role
import app.aniki.engine.Zones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** E10, E20: the figures of one version as arrays by position. */
class TableTest {
    private fun measure(id: String) = Measure(id, id, "u", emptyList())

    private fun known(days: List<Long>, figures: Map<String, List<Figure>>) = object : Known {
        override val days = days.map { Day(it, 0L, 0L, true) }
        override val zones = Zones(java.util.TreeMap())
        override fun figures(measure: String) = figures[measure].orEmpty()
        override fun episodes(kind: Kind) = emptyList<Episode>()
        override fun stays(role: Role) = emptyList<Episode>()
    }

    @Test
    fun aGapIsNaNInRawAndClean() {
        val base = 20_000L
        val dates = (0 until 40L).map { base + it }
        val gaps = setOf(5, 30)
        val figures = dates.mapIndexed { i, day ->
            Figure("steps", day, if (i in gaps) null else 10.0 + i % 5, if (i in gaps) null else "watch", if (i in gaps) 0.0 else 1.0, emptyMap())
        }
        val table = Table.of(known(dates, mapOf("steps" to figures)), listOf(measure("steps")))!!
        for (i in gaps) {
            assertTrue(table.raw.getValue("steps")[i].isNaN())
            assertTrue(table.clean.getValue("steps")[i].isNaN())
            assertNull(table.recorded.getValue("steps")[i])
        }
        assertFalse(table.clean.getValue("steps")[29].isNaN())
    }

    @Test
    fun aFigureWithOpenIsAGap() {
        val base = 20_000L
        val dates = (0 until 40L).map { base + it }
        val figures = dates.mapIndexed { i, day ->
            if (i == 30) Figure("steps", day, 10.0, "watch", 1.0, emptyMap(), setOf(Mark.OPEN))
            else Figure("steps", day, 10.0 + i % 5, "watch", 1.0, emptyMap())
        }
        val table = Table.of(known(dates, mapOf("steps" to figures)), listOf(measure("steps")))!!
        assertTrue(table.raw.getValue("steps")[30].isNaN())
        assertTrue(table.clean.getValue("steps")[30].isNaN())
        assertNull(table.recorded.getValue("steps")[30])
    }

    @Test
    fun twentySevenIsTooFewAndTwentyEightIsEnough() {
        val base = 20_000L
        fun table(n: Int): Table? {
            val dates = (0 until n.toLong()).map { base + it }
            val figures = dates.map { Figure("steps", it, 10.0 + (it - base) % 5, "watch", 1.0, emptyMap()) }
            return Table.of(known(dates, mapOf("steps" to figures)), listOf(measure("steps")))
        }
        assertNull(table(27))
        val table = table(28)!!
        assertTrue(table.raw.containsKey("steps"))
        assertEquals(28, table.raw.getValue("steps").size)
    }

    /** What the search leaves alone is still there for the questions that were asked beforehand. */
    @Test
    fun theOpenSearchLeavesSomeAlone() {
        val dates = (0 until 40L).map { 20_000L + it }
        val figures = listOf("steps", "leaps").associateWith { id -> dates.map { Figure(id, it, 10.0 + it % 5, "watch", 1.0, emptyMap()) } }
        val closed = measure("leaps").let { Measure(it.id, it.title, it.unit, it.ways, search = false) }
        val table = Table.of(known(dates, figures), listOf(measure("steps"), closed))!!
        assertEquals(setOf("steps", "leaps"), table.finished().keys)
        assertEquals(setOf("steps"), table.searched().keys)
    }

    @Test
    fun aSecondWayHasCleanedValuesFromItsTwentySecondDay() {
        val base = 20_000L
        val dates = (0 until 60L).map { base + it }
        val figures = dates.mapIndexed { i, day ->
            Figure("steps", day, 10.0 + i % 7, if (i < 30) "one" else "two", 1.0, emptyMap())
        }
        val table = Table.of(known(dates, mapOf("steps" to figures)), listOf(measure("steps")))!!
        val cleaned = table.clean.getValue("steps")
        for (i in 30..50) assertTrue("$i", cleaned[i].isNaN())
        assertFalse(cleaned[51].isNaN())
    }

    @Test
    fun aMeasureThatStoppedEightDaysAgoHasNoCleanerAndSevenDaysAgoHas() {
        val base = 20_000L
        val dates = (0 until 40L).map { base + it }
        val last = dates.last()
        val gone8 = dates.filter { it <= last - 8 }.map { Figure("gone8", it, 10.0 + (it - base) % 5, "watch", 1.0, emptyMap()) }
        val gone7 = dates.filter { it <= last - 7 }.map { Figure("gone7", it, 10.0 + (it - base) % 5, "watch", 1.0, emptyMap()) }
        val table = Table.of(
            known(dates, mapOf("gone8" to gone8, "gone7" to gone7)),
            listOf(measure("gone8"), measure("gone7")),
        )!!
        assertFalse(table.cleaners.containsKey("gone8"))
        assertTrue(table.cleaners.containsKey("gone7"))
    }
}
