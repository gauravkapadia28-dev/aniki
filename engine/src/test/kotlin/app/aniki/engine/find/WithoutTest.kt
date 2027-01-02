package app.aniki.engine.find

import app.aniki.engine.Day
import app.aniki.engine.Episode
import app.aniki.engine.Figure
import app.aniki.engine.Kind
import app.aniki.engine.Known
import app.aniki.engine.Measure
import app.aniki.engine.Role
import app.aniki.engine.Small
import app.aniki.engine.Zones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.floor

/** E9: what a link is worth without one source, on invented days. */
class WithoutTest {
    private val first = 20_003L

    /** A count may differ by one, because the last digit of a number can differ between two computers. */
    private fun near(known: Int, count: Int) = assertTrue("$count, known is $known", abs(count - known) <= 1)

    /** [values] cleaned. From position [from] on they were recorded in another [way]. */
    private fun cleaned(values: DoubleArray, from: Int = Int.MAX_VALUE, way: String = "other"): DoubleArray =
        clean(values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], if (it < from) "phone" else way) }, first, values.size).values

    @Test
    fun theKnownNumbers() {
        val raw = Small.invented(5)
        val (m0, m1) = raw.getValue("m0") to raw.getValue("m1")
        val (x, y) = cleaned(m0) to cleaned(m1)
        fun less(way: String, value: (Double) -> Double) = without(x, y, cleaned(DoubleArray(m0.size) { if (it < 136) m0[it] else value(m0[it]) }, 136, way), y, 1, 1, 136)
        for ((known, both) in listOf(0.9957623289664302 to less("phone") { it }, 0.9962547294876429 to less("other") { 10 * floor(it / 10) }, 0.2 to less("phone") { Double.NaN })) {
            assertEquals(0.9957623289664302, both.whole, 1e-9)
            assertEquals(known, both.less, 1e-9)
        }
    }

    @Test
    fun aRougherSourceStandsIn() {
        fun sure(k: Double): List<Without> = (1L..20L).map { seed ->
            val raw = Small.person(seed, 0.5)
            val (m0, m1) = raw.getValue("m00") to raw.getValue("m01")
            val draws = Draws(1_000 + seed)
            val rough = DoubleArray(730) { draws.bell() }
            val y = cleaned(m1)
            without(cleaned(m0), y, cleaned(DoubleArray(730) { if (it < 366) m0[it] else m0[it] + k * rough[it] }, 366), y, 1, 1, 366)
        }
        val (little, much) = sure(0.5) to sure(2.0)
        assertTrue((little + much).all { it.whole >= STANDS })
        near(20, little.count { it.less >= STANDS })
        assertTrue(little.count { it.less >= STANDS } >= 18)
        near(10, much.count { it.less >= STANDS })
        near(8, much.count { it.less >= 0.5 && it.less < STANDS })
        near(2, much.count { it.less < 0.5 })
    }

    @Test
    fun aMonthWithoutASourceCostsNoFinding() {
        var right = 0
        var wrong = 0
        for (seed in 1L..10L) {
            val raw = Small.person(seed, 0.3).mapValues { (name, values) -> if (name > "m11") values else DoubleArray(values.size) { if (it in 400..427) Double.NaN else values[it] } }
            val series = raw.mapValues { (_, values) -> cleaned(values) }
            for (one in search(series, first, series.keys.associateWith { it }, emptySet())) {
                if (follow(series.getValue(one.x), series.getValue(one.y), one.lag, one.sign, one.at + 1).moves.none { it.to == Stand.STANDS }) continue
                val n = one.x.drop(1).toInt()
                if (n % 4 == 0 && one.y == "m%02d".format(n + 1) && one.lag == 1 && one.sign == 1) right += 1 else wrong += 1
            }
        }
        near(98, right)
        near(1, wrong)
        assertTrue("$right", right >= 90)
        assertTrue("$wrong", wrong <= 2)
    }

    private val year = 365
    private val raw = Small.person(3, 0.5)

    private fun figures(measure: String, values: DoubleArray, way: String) = values.mapIndexed { i, v -> Figure(measure, first + i, v.takeUnless { it.isNaN() }, way.takeUnless { v.isNaN() }, 1.0, emptyMap()) }

    /** What is known of [series], and what is different in the last year without each source. */
    private fun known(series: Map<String, DoubleArray>, less: Map<String, Map<String, DoubleArray>>) = object : Known {
        override val days = List(730) { Day(first + it, 0, 0, true) }
        override val zones = Zones(TreeMap())
        override val sources = less.keys.toList()
        override fun figures(measure: String) = series[measure]?.let { figures(measure, it, "phone") }.orEmpty()
        override fun without(source: String, measure: String) = (less.getValue(source)[measure]?.let { figures(measure, it, "other") } ?: figures(measure)).drop(year)
        override fun episodes(kind: Kind) = emptyList<Episode>()
        override fun stays(role: Role) = emptyList<Episode>()
    }

    private fun link(x: String, y: String, named: Long? = first + 100) =
        FoundLink(x, y, 1, 1, if (named == null) Origin.ADVANCE else Origin.SEARCH, false, false, named, Stand.STANDS, 0.1, 0.89, 600, listOf(first + 200 to Stand.STANDS), null, null, null, emptyList())

    private fun table(known: Known) = Table.of(known, raw.keys.map { Measure(it, it, "u", emptyList()) })!!

    @Test
    fun onlySourcesThatMatterAreNamed() {
        val gone = DoubleArray(730) { Double.NaN }
        val known = known(raw, mapOf("watch" to mapOf("m00" to gone), "calls" to mapOf("m08" to gone), "weather" to emptyMap()))
        val told = leanings(known, table(known), listOf(link("m00", "m01"), link("m04", "m05", null)), first + 728)
        assertEquals(listOf("m00>m01>1" to "watch"), told.map { it.id to it.source })
        assertTrue(told.single().whole >= STANDS)
        assertTrue("nothing is left of it", told.single().less < FADES)
        assertEquals("nothing before the review date, nothing to say", emptyList<Leaning>(), leanings(known, table(known), listOf(link("m00", "m01")), first + 10))
    }

    @Test
    fun aLinkThatHeldOnlyBeforeTheYearIsntThere() {
        val other = Small.person(4, 0.0).getValue("m01")
        val broken = raw + ("m01" to DoubleArray(730) { if (it < year) raw.getValue("m01")[it] else other[it] })
        val known = known(broken, mapOf("watch" to mapOf("m00" to DoubleArray(730) { Double.NaN })))
        assertEquals(emptyList<Leaning>(), leanings(known, table(known), listOf(link("m00", "m01")), first + 728))
    }

    @Test
    fun aDayThatWasNotWorkedOutIsAGapOnBothSides() {
        val rough = mapOf("watch" to mapOf("m00" to DoubleArray(730) { 10 * floor(raw.getValue("m00")[it]) }))
        val whole = known(raw, rough)
        val parts = object : Known by whole {
            override fun without(source: String, measure: String) = whole.without(source, measure).filter { it.day !in first + 500..first + 599 }
        }
        fun holed(values: DoubleArray) = DoubleArray(730) { if (it in 500..599) Double.NaN else values[it] }
        val gone = known(raw.mapValues { holed(it.value) }, rough.mapValues { (_, some) -> some.mapValues { holed(it.value) } })
        val (one, other) = listOf(parts, gone).map { leanings(it, table(it), listOf(link("m00", "m01")), first + 728).single() }
        assertEquals(other.whole, one.whole, 1e-12)
        assertEquals(other.less, one.less, 1e-12)
    }

    @Test
    fun itStopsWhenTheTimeIsUp() {
        val known = known(raw, mapOf("watch" to mapOf("m00" to DoubleArray(730) { Double.NaN }), "calls" to emptyMap()))
        var asked = 0
        try {
            leanings(known, table(known), listOf(link("m00", "m01")), first + 728) { if (++asked == 2) throw IllegalStateException("time is up") }
            fail("it went on")
        } catch (e: IllegalStateException) {
            assertEquals(2, asked)
        }
    }
}
