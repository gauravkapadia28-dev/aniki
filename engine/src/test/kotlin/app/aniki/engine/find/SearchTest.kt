package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    private val first = 20003L

    private fun cleaned(): Map<String, DoubleArray> =
        Small.invented(5).mapValues { (_, values) ->
            val days = values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], "phone") }
            clean(days, first, 500).values
        }

    private fun family(): Map<String, String> =
        cleaned().keys.sorted().associateWith { it }

    @Test
    fun theOpenSearchNamesTwoCandidates() {
        val found = search(cleaned(), first, family(), emptySet())

        assertEquals(2, found.size)
        assertEquals("m0", found[0].x)
        assertEquals("m1", found[0].y)
        assertEquals(1, found[0].lag)
        assertEquals(1, found[0].sign)
        assertEquals(73, found[0].at)

        assertEquals("m2", found[1].x)
        assertEquals("m0", found[1].y)
        assertEquals(2, found[1].lag)
        assertEquals(-1, found[1].sign)
        assertEquals(73, found[1].at)
    }

    @Test
    fun theFirstCandidateStandsOnItsKnownNumbers() {
        val values = cleaned()
        val one = follow(values.getValue("m0"), values.getValue("m1"), 1, 1, 74)
        assertEquals(listOf(141 to Stand.STANDS), one.moves.map { it.at to it.to })
        assertEquals(344, one.days)
        assertEquals(0.9957623404195857, one.belief.sure(), 1e-9)
    }

    @Test
    fun theSecondCandidateNeverStandsOnItsKnownNumbers() {
        val values = cleaned()
        val two = follow(values.getValue("m2"), values.getValue("m0"), 2, -1, 74)
        assertTrue(two.moves.isEmpty())
        assertEquals(357, two.days)
        assertEquals(0.006495065926177633, two.belief.sure(), 1e-9)
    }

    @Test
    fun aNamedPairIsLeftOutOfTheSearch() {
        val found = search(cleaned(), first, family(), setOf("m0" to "m1"))
        assertEquals(1, found.size)
        assertEquals("m2", found[0].x)
        assertEquals("m0", found[0].y)
        assertEquals(2, found[0].lag)
        assertEquals(-1, found[0].sign)
        assertEquals(73, found[0].at)
    }

    @Test
    fun twoEqualSeriesOfTheSameFamilyAreNotNamedAtLagZero() {
        val draws = Draws(1)
        val values = DoubleArray(60) { draws.bell() }
        val series = mapOf("a" to values, "b" to values)
        val family = mapOf("a" to "f", "b" to "f")
        val found = search(series, first, family, emptySet())
        assertTrue(found.none { it.lag == 0 })
    }

    @Test
    fun fewerThanTwentyEightPositionsGiveNothing() {
        val draws = Draws(2)
        val x = DoubleArray(27) { draws.bell() }
        val y = DoubleArray(27) { draws.bell() }
        val found = search(mapOf("x" to x, "y" to y), first, mapOf("x" to "x", "y" to "y"), emptySet())
        assertTrue(found.isEmpty())
    }

    @Test
    fun theSearchCallsGoOnEachReviewDate() {
        val draws = Draws(3)
        val x = DoubleArray(100) { draws.bell() }
        val y = DoubleArray(100) { draws.bell() }
        var calls = 0
        search(mapOf("x" to x, "y" to y), first, mapOf("x" to "x", "y" to "y"), emptySet()) { calls += 1 }
        assertEquals(3, calls)
    }
}
