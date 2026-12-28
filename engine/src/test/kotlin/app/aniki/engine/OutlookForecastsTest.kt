package app.aniki.engine

import app.aniki.engine.find.Belief
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Played
import app.aniki.engine.find.Stand
import app.aniki.engine.find.Table
import app.aniki.engine.find.follow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** E17 and E27: the forecasts from the days played, as rows and as they are scored. */
class OutlookForecastsTest {
    private val first = 20_003L
    private val ids = listOf("steps", "sleep_hours", "screen_hours", "messages")

    /** The first [size] days of the invented measures [raw], which stand for those of [ids]. */
    private fun table(raw: List<DoubleArray>, size: Int): Table {
        val figures = raw.indices.associate { i ->
            ids[i] to (0 until size).filter { !raw[i][it].isNaN() }.map { Figure(ids[i], first + it, raw[i][it], "watch", 1.0, emptyMap()) }
        }
        val known = object : Known {
            override val days = listOf(Day(first + size - 1, 0, 1, true))
            override val zones get() = error("not asked")
            override fun figures(measure: String) = figures.getValue(measure)
            override fun episodes(kind: Kind) = emptyList<Episode>()
            override fun stays(role: Role) = emptyList<Episode>()
        }
        return Table.of(known, figures.keys.map { Register.own.measure(it)!! })!!
    }

    private fun link(x: String, y: String, state: Stand = Stand.STANDS, held: Boolean = false, lag: Int = 1) =
        FoundLink(x, y, lag, 1, Origin.SEARCH, false, held, first, state, 0.1, 0.89, 100, emptyList(), null, null, null, emptyList())

    private fun person(seed: Long, size: Int, measures: Int = ids.size) = Small.person(seed, 0.5, size, measures).values.toList()

    private fun written(rows: List<Forecast>) = NightForecasts.of(Side.WITH, Forecasts.DAY, first, first, rows).json()

    @Test
    fun theSameDaysGiveTheSameRows() {
        val raw = person(1, 200)
        val links = listOf(link("steps", "sleep_hours"))
        for (view in listOf(Forecasts.DAY, Forecasts.WEEK)) {
            val once = Played(table(raw, 200), links, Side.WITH).rows(view)
            assertEquals(ids.sorted(), once.map { it.measure })
            assertEquals(written(once), written(Played(table(raw, 200), links, Side.WITH).rows(view)))
        }
    }

    @Test
    fun aRowNamesTheLinksThatPushIntoItsMeasure() {
        val links = listOf(
            link("steps", "sleep_hours"), link("messages", "screen_hours", state = Stand.TRIAL), link("sleep_hours", "screen_hours", held = true),
            link("screen_hours", "messages", lag = 0), link("no_such_measure", "steps"),
        )
        val rows = Played(table(person(1, 200), 200), links, Side.WITH).rows(Forecasts.DAY).associateBy { it.measure }
        assertEquals(listOf("steps>sleep_hours>1"), rows.getValue("sleep_hours").fields["moved"])
        for (other in ids - "sleep_hours") assertNull(other, rows.getValue(other).fields["moved"])
    }

    @Test
    fun aWeekNeedsTwelveWeeksOfDaysAndWhatIsThereIsLeftOut() {
        val raw = person(1, 200)
        val short = Played(table(raw, 80), emptyList(), Side.WITH)
        assertEquals(4, short.rows(Forecasts.DAY).size)
        assertTrue(short.rows(Forecasts.WEEK).isEmpty())
        val long = Played(table(raw, 200), emptyList(), Side.WITH)
        val there = long.rows(Forecasts.WEEK).filter { it.measure == "steps" }.mapTo(HashSet(), Forecasts::key)
        assertEquals(ids.sorted() - "steps", long.rows(Forecasts.WEEK, there).map { it.measure })
    }

    @Test
    fun aDayFallsIntoItsRangeAboutEightTimesInTen() {
        var held = 0
        var all = 0
        for (seed in 1L..20) {
            // Two measures, the second after the first, so that every day can be played and the test stays short.
            val raw = person(seed, 201, 2)
            val belief = Belief()
            for (size in 40..200) {
                // What has come to stand by that day, at most four weeks old.
                if (size % 28 == 12) table(raw, size).clean.let { c -> follow(c.getValue("steps"), c.getValue("sleep_hours"), 1, 1, 0).belief.let { belief.small = it.small; belief.large = it.large } }
                val links = if (belief.sure() < 0.95) emptyList() else listOf(
                    FoundLink("steps", "sleep_hours", 1, 1, Origin.SEARCH, false, false, first, Stand.STANDS, belief.small, belief.large, size, emptyList(), null, null, null, emptyList()),
                )
                for (row in Played(table(raw, size), links, Side.WITH).rows(Forecasts.DAY)) {
                    val came = raw[ids.indexOf(row.measure)][size]
                    if (came.isNaN()) continue
                    all++
                    if (came in row.low!!..row.high!!) held++
                }
            }
        }
        val share = held.toDouble() / all
        println("tomorrow held $held of $all, $share")
        assertTrue("$share", share in 0.75..0.85)
    }

    private fun row(method: String, measure: String, low: Double, high: Double, vararg more: Pair<String, Any?>) =
        Forecast(mapOf("method" to method, "version" to 1, "choice" to "all", "measure" to measure, "low" to low, "high" to high, "base" to listOf(0.0, 10.0)) + mapOf(*more))

    private fun entry(day: Long, vararg rows: Forecast) = NightForecasts.of(Side.WITH, Forecasts.DAY, day, day, rows.toList())

    private fun score(entries: List<NightForecasts>, came: (String, Long) -> Double) = Forecasts.score(
        entries, Register.own, { _, m -> (0L until 60).map { Figure(m, first + it, came(m, first + it), "watch", 1.0, emptyMap()) } }, { _, _ -> true },
    )

    @Test
    fun outlookAndTonightAreScoredForEachMeasureWithoutAnEntryInTheRegister() {
        val rows = entry(first, row("outlook", "steps", 4.0, 6.0, "moved" to listOf("a>steps>1")), row("outlook", "sleep_hours", 4.0, 5.0), row("tonight", "steps", 4.0, 7.0))
        // A later entry of the date, with a row that is there already and one that isn't.
        val later = entry(first, row("outlook", "steps", 0.0, 9.0), row("outlook", "work_hours", 4.0, 9.0), row("unheard_of", "steps", 4.0, 6.0))
        // A Saturday counts as much as any other day.
        val scored = score(listOf(rows, later)) { _, _ -> 5.0 }
        assertEquals(listOf("outlook steps 2.0", "outlook sleep_hours 1.0", "tonight steps 3.0", "outlook work_hours 5.0"), scored.map { "${it.method} ${it.measure} ${it.score}" })
        assertTrue(scored.all { it.base == 10.0 })
    }

    @Test
    fun allOtherMethodsAreScoredAsBefore() {
        val usual = row("sleep_usual", "sleep_hours", 6.0, 8.0)
        // For them the measure doesn't tell rows apart, so the first one counts.
        val scored = score(listOf(entry(first, usual, row("sleep_usual", "steps", 1.0, 2.0)), entry(first, usual))) { _, _ -> 7.0 }
        assertEquals("sleep_usual sleep_hours 2.0", scored.single().let { "${it.method} ${it.measure} ${it.score}" })
        assertEquals("sleep_usual all", Forecasts.key(usual))
        assertEquals("outlook all steps", Forecasts.key(row("outlook", "steps", 1.0, 2.0)))
    }

    private fun scored(better: List<Double>) = better.mapIndexed { i, d -> Scored(Side.WITH, "day", first + i, "outlook", 1, "all", 0.0, d) }

    @Test
    fun leadingNeedsEnoughDatesAndMoreThanTwoErrors() {
        assertTrue(Forecasts.leads(scored(List(28) { 1.0 }), 28))
        assertFalse(Forecasts.leads(scored(List(27) { 1.0 }), 28))
        assertFalse(Forecasts.leads(scored(List(28) { 0.0 }), 28))
        assertFalse(Forecasts.leads(scored(List(28) { -1.0 }), 28))
        assertFalse("better by little", Forecasts.leads(scored(List(28) { if (it % 2 == 0) 5.0 else -4.0 }), 28))
        assertFalse(Forecasts.leads(emptyList(), 0))
    }

    @Test
    fun whatIsNoBetterThanItsBaseSeldomLeads() {
        val r = Random(7)
        val led = (1..200).count {
            val values = List(60) { r.nextGaussian() }
            // Both ranges are as wide and as far off, to either side.
            val entries = List(60) { i ->
                val off = if (r.nextBoolean()) 0.5 else -0.5
                val row = Forecast(mapOf("method" to "outlook", "version" to 1, "choice" to "all", "measure" to "steps", "low" to off - 1.28, "high" to off + 1.28, "base" to listOf(-off - 1.28, -off + 1.28)))
                entry(first + i, row)
            }
            Forecasts.leads(score(entries) { _, day -> values[(day - first).toInt()] }, 28)
        }
        println("no better, and led $led of 200 times")
        assertTrue("$led", led <= 10)
    }
}
