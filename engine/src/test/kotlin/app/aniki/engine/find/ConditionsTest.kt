package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConditionsTest {
    private val first = 20003L

    private fun drawn(): Map<String, DoubleArray> {
        val d = Draws(11)
        val m0 = DoubleArray(700) { d.bell() }
        val m1 = DoubleArray(700) { d.bell() }
        val m2 = DoubleArray(700) { d.bell() }
        val m3 = DoubleArray(700) { d.bell() }
        for (t in 1 until 700) {
            if (m2[t - 1] > 0) m1[t] = 0.6 * m0[t - 1] + 0.8 * m1[t]
        }
        return linkedMapOf("m0" to m0, "m1" to m1, "m2" to m2, "m3" to m3)
    }

    private fun cleaned(): Map<String, DoubleArray> =
        Small.invented(5).mapValues { (_, values) ->
            val days = values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], "phone") }
            clean(days, first, 500).values
        }

    @Test
    fun aLinkThatHoldsOnlyOnSomeDaysHasTheSameKnownNumbers() {
        val series = drawn()
        val m0 = series.getValue("m0")
        val m1 = series.getValue("m1")

        val course = follow(m0, m1, 1, 1, 0)
        assertEquals(113, course.moves.first().at)
        assertEquals(Stand.STANDS, course.moves.first().to)
        assertEquals(0.89242100897213, course.belief.sure(), 1e-9)

        val out = conditions(series, first, "m0", "m1", 1, 113)
        assertEquals(1, out.size)
        val c = out.getValue("m2")
        assertEquals(113, c.named)
        assertEquals(1, c.direction)
        assertEquals(Stand.STANDS, c.course.state)
        assertEquals(586, c.course.days)
        assertEquals(0.9962404458464195, c.course.belief.sure(), 1e-9)
    }

    @Test
    fun inventedSeriesHaveNoCondition() {
        assertTrue(conditions(cleaned(), first, "m0", "m1", 1, 200).isEmpty())
    }
}
