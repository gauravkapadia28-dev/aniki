package app.aniki.engine

import app.aniki.engine.kit.noise
import app.aniki.engine.kit.sticky
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** The invented days that everything of build 6 is tried on (E13). */
class PlantedTest {
    @Test
    fun aDayKeepsAShareOfTheDayBefore() {
        val y = Planted(1, 5000).sticky()
        val mean = y.average()
        val link = (1 until y.size).sumOf { (y[it] - mean) * (y[it - 1] - mean) } / y.sumOf { (it - mean) * (it - mean) }
        assertEquals(0.3, link, 0.05)
    }

    @Test
    fun aSeedGivesTheSameTwice() {
        fun all(seed: Long) = Planted(seed).run { listOf(noise(), sticky(), gaps(noise(), 0.1), DoubleArray(days).let { onDays(habit(), it, 1, 1.0) }) }
        for ((a, b) in all(3) zip all(3)) assertArrayEquals(a, b, 0.0)
        assertFalse(all(3)[0].contentEquals(all(4)[0]))
        // The formulas were tried on these very numbers.
        assertArrayEquals(noise(3, 400), Planted(3).noise(), 0.0)
        assertArrayEquals(sticky(3, 400, 0.3), Planted(3).sticky(), 0.0)
    }

    @Test
    fun aHabitComesAsOftenAsItSays() {
        assertEquals(1000.0, Planted(1, 6000).habit().count { it == true }.toDouble(), 100.0)
        assertEquals(listOf(6, 13, 20, 27), Planted(1, 30).habit(7).withIndex().filter { it.value == true }.map { it.index })
    }

    @Test
    fun whatIsHiddenLiesWhereItShould() {
        val one = Planted(1, 5)
        val y = doubleArrayOf(1.0, 1.0, 1.0, 1.0, 1.0)
        assertArrayEquals(doubleArrayOf(1.0, 1.0, 3.0, 5.0, 7.0), one.after(doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0), y, 2, 2.0), 0.0)
        assertArrayEquals(doubleArrayOf(1.0, 1.5, 1.0, 1.0, 1.5), one.onDays(arrayOf(true, null, false, true, true), y, 1, 0.5), 0.0)
        assertEquals(500.0, Planted(1, 5000).let { it.gaps(it.noise(), 0.1) }.count { it.isNaN() }.toDouble(), 75.0)
    }

    @Test
    fun aNumberThatIsMissingIsAGap() {
        val one = Planted(1, 4)
        val known = one.known(mapOf("steps" to doubleArrayOf(5.0, Double.NaN, 7.0, 8.0)))
        val figures = known.figures("steps")
        assertEquals(listOf(19_000L, 19_001L, 19_002L, 19_003L), figures.map { it.day })
        assertEquals(listOf(5.0, null, 7.0, 8.0), figures.map { it.value })
        assertNull(figures[1].way)
        assertEquals("the last day isn't over", listOf(true, false, true, false), figures.map { it.valid })
        assertEquals(setOf("invented"), figures.mapNotNull { it.way }.toSet())
        assertEquals(figures.map { it.day }, known.days.map { it.number })
        assertTrue(known.days.all { it.from == it.number * DAY + 7 * HOUR && it.to == it.from + DAY })
        assertTrue(known.figures("sleep").isEmpty() && known.episodes(Kind.STAY).isEmpty() && known.stays(Role.HOME).isEmpty() && known.places.isEmpty())
    }

    @Test
    fun whatWasDoneAndWhereIsHandedOn() {
        val stay = Episode(Kind.STAY, 0, HOUR, 1.0, "1")
        val home = Place(1, 0.0, 0.0, emptySet(), 1)
        val known = Planted(1, 2).known(emptyMap(), episodes = listOf(stay), stays = mapOf(Role.HOME to listOf(stay)), places = mapOf(1 to home))
        assertEquals(listOf(stay), known.episodes(Kind.STAY))
        assertEquals(listOf(stay), known.stays(Role.HOME))
        assertEquals(home, known.places[1])
        assertTrue(known.episodes(Kind.SLEEP).isEmpty() && known.stays(Role.WORK).isEmpty())
    }
}
