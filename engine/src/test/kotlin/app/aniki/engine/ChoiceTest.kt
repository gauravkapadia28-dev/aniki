package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos

private const val DAY = 24 * 3_600_000L

/** E31 to E33: the choices of days, and which of them leads. */
class ChoiceTest {
    private val first = 20_000L
    private val method = Register.own.method(Choices.METHOD)!!
    private val followed = listOf("sleep_usual", "short_nights", "sleep_trend").filter { Register.own.method(it) != null }
    private val without = Register.own.methods.map { it.id }.toSet() - followed.toSet() - Choices.METHOD

    private fun phases(says: String = "There are phases that last", sure: Double = 0.9, to: Long = 20_099, now: Int = 1, began: List<List<Long>> = listOf(listOf(20_000, 1), listOf(20_030, 2), listOf(20_070, 1))) =
        Result(method.id, method.version, Side.WITH, Standing.RUNS, mapOf("says" to says, "sure" to sure, "now" to now, "began" to began), 20_000, to)

    @Test
    fun theDaysOfEachChoice() {
        val choices = Choices.of(phases(), method, 20_099)!!
        fun days(choice: String) = (20_000L..20_099L).filter { choices.has(choice, it) }
        assertEquals((20_000L..20_099L).toList(), days("all"))
        assertEquals((20_070L..20_099L).toList(), days("phase"))
        assertEquals((20_000L..20_029L) + (20_070L..20_099L), days("like"))
        // Two years on, the same weeks of those years, round the turn of the year as well.
        val later = Choices.of(phases(to = 20_800, began = listOf(listOf(20_000, 2), listOf(20_780, 1))), method, 20_800)!!
        assertTrue(later.has("like", 20_800 - 365) && later.has("like", 20_800 - 365 + 44) && later.has("like", 20_800 - 730 - 44))
        assertTrue(!later.has("like", 20_800 - 365 + 47) && !later.has("like", 20_800 - 180) && !later.has("phase", 20_800 - 365))
        val newYear = java.time.LocalDate.of(2027, 1, 10).toEpochDay()
        val turn = Choices.of(phases(to = newYear, began = listOf(listOf(newYear - 5, 1))), method, newYear)!!
        assertTrue(turn.has("like", java.time.LocalDate.of(2025, 12, 1).toEpochDay()))
        assertEquals("since 5 January", turn.words("phase", listOf(newYear)))
        assertEquals("since 5 January, and the same weeks of earlier years", turn.words("like", listOf(newYear - 400, newYear)))
    }

    @Test
    fun onlyAllWhereThePhasesDontSayEnough() {
        assertNull(Choices.of(phases(says = "Every day is like any other"), method, 20_099))
        assertNull(Choices.of(phases(sure = 0.69), method, 20_099))
        assertNull("it is from too long ago", Choices.of(phases(to = 20_080), method, 20_099))
        assertNull(Choices.of(null, method, 20_099))
    }

    /** Invented days of sleep, steps, screen and home, of which [quiet] says which were lived in the other way. */
    private fun life(days: Int, seed: Long, quiet: (Int) -> Boolean, season: Double = 0.0): Map<String, List<Figure>> {
        val r = Random(seed)
        fun some(name: String, usual: Double, other: Double, spread: Double, swing: Double = 0.0) = name to figures(List(days) {
            (if (quiet(it)) other else usual) + swing * cos(2 * PI * it / 365.2425) + spread * r.nextGaussian()
        }).map { Figure(name, it.day, it.value, it.way, 1.0, emptyMap()) }
        return mapOf(
            some("sleep_hours", 6.2, 8.4, 0.5, season), some("steps", 9_000.0, 3_000.0, 900.0, 1_500 * season),
            some("screen_hours", 3.0, 6.0, 0.5), some("home_hours", 12.0, 20.0, 1.0),
        )
    }

    private class Run(val scored: List<Scored>, val leads: Map<Pair<Side, String>, String>, val written: List<NightForecasts>)

    /** Each night from [from] on, with what is known by then, as the phone would do it. */
    private fun nights(all: Map<String, List<Figure>>, from: Int, until: Int): Run {
        val written = (from until until).map { n ->
            val date = first + n
            val days = (first..date).map { Day(it, it * DAY, (it + 1) * DAY, true) }
            val kept = Kept(listOf(Chapter(1, 0, 1, true, days = days, figures = all.values.flatMap { some -> some.filter { it.day <= date } })))
            val night = Night(Register.own, kept, without = without)
            assertEquals(0, night.work())
            val rows = night.forecasts(Side.WITH, "day", { choice ->
                if (choice == "all") followed.mapNotNull { id -> kept.results[id to Side.WITH]?.let { id to it } }.toMap()
                else followed.mapNotNull { id -> kept.others[id to Side.WITH]?.get(choice)?.let { id to it } }.toMap()
            }, { m -> all.getValue(m).filter { it.day <= date } })
            NightForecasts.of(Side.WITH, "day", date + 1, date + 1, rows)
        }
        val scored = Forecasts.score(written, Register.own, { _, m -> all.getValue(m) }, { _, _ -> true })
        return Run(scored, Forecasts.contests(scored, Register.own).choices, written)
    }

    private fun better(run: Run, method: String, choice: String): Double {
        val by = run.scored.filter { it.method == method }.groupBy { it.from }.values.mapNotNull { some ->
            val all = some.firstOrNull { it.choice == "all" }
            val other = some.firstOrNull { it.choice == choice }
            if (all == null || other == null) null else all.score - other.score
        }
        return by.average()
    }

    @Test
    fun whoReturnsToAnEarlierWayIsForecastFromIt() {
        // Two ways of living, each for a while, and then the first one again.
        val run = nights(life(270, 1, { it % 180 >= 90 }), 185, 270)
        for (method in listOf("sleep_usual", "short_nights")) {
            val choice = run.leads[Side.WITH to method]
            assertTrue("$method ${run.leads}", choice == "like" || choice == "phase")
            assertTrue("$method", better(run, method, choice!!) > 0)
        }
    }

    @Test
    fun fiveYearsWithSeasons() {
        // A year before the fifth begins, and a phase that began some weeks ago: the same weeks of earlier years count.
        val days = 5 * 365
        val all = life(days, 2, { it % 365 in 100..220 }, 0.8)
        val run = nights(all, days - 45, days)
        assertTrue("${run.written.last().all.map { it.method to it.choice }}", run.written.any { e -> e.all.any { it.choice == "like" } })
        assertTrue("${run.leads}", run.leads[Side.WITH to "sleep_usual"] in setOf("like", "phase"))
        assertTrue(better(run, "sleep_usual", run.leads.getValue(Side.WITH to "sleep_usual")) > 0)
    }

    @Test
    fun withoutPhasesAllKeepsTheLead() {
        val run = nights(life(180, 3, { false }), 140, 180)
        assertEquals(emptyMap<Pair<Side, String>, String>(), run.leads)
        // The last days need no phases (E33). They are tried, and here they are no better.
        val tried = run.written.flatMap { e -> e.all.map { it.choice } }.toSet()
        assertTrue("$tried", "all" in tried && "phase" !in tried && "like" !in tried)
    }

    /** What leads after three years for somebody whose level moves by 0.8 spreads, up or down, every 60 to 180 days, or never. */
    private fun afterThreeYears(seed: Long, moves: Boolean): Contest.Outcome {
        val r = Random(seed)
        var level = 0.0
        var until = 0
        val measure = Register.own.method("sleep_usual")!!.reads.first().first()
        val all = figures(List(3 * 365) { i ->
            if (moves && i >= until) {
                if (i > 0) level += if (r.nextBoolean()) 0.8 else -0.8
                until = i + 60 + r.nextInt(121)
            }
            7 + level + r.nextGaussian()
        }).map { Figure(measure, it.day, it.value, it.way, 1.0, emptyMap()) }
        val others = Register.own.methods.map { it.id }.toSet() - "sleep_usual"
        val written = (13 until all.size - 1).map { n ->
            val known = all.subList(0, n + 1)
            val kept = Kept(mapOf(Side.WITH to listOf(Chapter(1, 0, 1, true, days = known.map { Day(it.day, it.day * DAY, (it.day + 1) * DAY, true) }, figures = known)), Side.ALONE to emptyList()))
            val night = Night(Register.own, kept, without = others)
            night.work()
            NightForecasts.of(Side.WITH, "day", first + n + 1, first + n + 1, night.forecasts(Side.WITH, "day", { kept.named(Side.WITH, it) }, { known }))
        }
        return Forecasts.contests(written, Register.own, { _, _ -> all }, { _, _ -> true }).outcomes.getValue(Question(Side.WITH, "day", measure))
    }

    @Test
    fun stretchesAreUsedWhereTheyForetellBetter() {
        fun leaders(moves: Boolean) = (1L..20L).toList().parallelStream().map { afterThreeYears(it + if (moves) 0 else 100, moves) }.toList()
        val with = leaders(true)
        val without = leaders(false)
        val (moved, calm) = with.count { it.leader.choice in setOf("stretch", "last28") } to without.count { it.leader.choice == "all" }
        println("the last days lead for $moved of 20 whose level moves, and all days for $calm of 20 others")
        assertTrue("$moved", moved >= 14)
        assertTrue("$calm", calm >= 17)
    }

    @Test
    fun aStretchIsAsLongAsDidBestOfLate() {
        fun days(values: List<Double?>) = figures(values).map { Figure("m", it.day, it.value, it.way, 1.0, emptyMap()) }
        val r = Random(4)
        // The level moved 100 days ago, so longer stretches than that reach into the time before.
        val all = days(List(400) { i -> (if (i < 300) 0.0 else 5.0) + r.nextGaussian() })
        val today = all.last().day
        val n = Stretches.length(all, today)!!
        assertTrue("$n", n <= 90)
        // It is chosen on Sundays, from what there was before them.
        val sunday = today - Math.floorMod(today - 3, 7L)
        assertEquals(6, Rhythms.weekday(sunday))
        for (day in sunday..sunday + 6) assertEquals(Stretches.length(all.filter { it.day < sunday }, sunday), Stretches.length(all.filter { it.day <= day }, day))
        // Where all did alike, the longest.
        assertEquals(180, Stretches.length(days(List(400) { 3.0 }), today))
        assertNull("too few days to judge", Stretches.length(all.take(27), all[26].day))

        val gaps = days(List(60) { if (it % 2 == 0) 1.0 else null }).filter { it.valid }
        assertEquals("the 28th last day that has a number", gaps[gaps.size - 28].day, Stretches.last(listOf(gaps)))
        assertEquals("that both have", gaps[gaps.size - 28].day, Stretches.last(listOf(days(List(60) { 1.0 }), gaps)))
        assertNull("all days are no other choice", Stretches.last(listOf(gaps.take(28))))
        assertEquals(listOf("the last 2 months", "the last 3 months", "the last 4 months", "the last 5 months", "the last 6 months"), Stretches.LENGTHS.map(Stretches::words))
    }

    private fun scored(choice: String, dates: IntRange, score: Double, below: Double? = null, id: String = "sleep_usual") =
        dates.map { Scored(Side.WITH, "day", first + it, id, Register.own.method(id)!!.version, choice, score + 0.01 * (it % 3), 0.0, below = below) }

    @Test
    fun theLeadNeedsTwentyEightDaysOnWhichBothWereWritten() {
        fun leads(vararg some: List<Scored>) = Forecasts.contests(some.flatMap { it }, Register.own).choices[Side.WITH to "sleep_usual"]
        assertNull(leads(scored("all", 0..99, 2.0), scored("phase", 0..26, 1.0)))
        assertEquals("phase", leads(scored("all", 0..40, 2.0), scored("phase", 0..27, 1.0)))
        assertNull("one that fell silent gives way", leads(scored("all", 0..99, 2.0), scored("phase", 0..27, 1.0)))
        assertNull("they asked different things", leads(scored("all", 0..99, 2.0, 7.0), scored("phase", 0..99, 1.0, 8.0)))
        assertNull("no better", leads(scored("all", 0..99, 1.0), scored("phase", 0..99, 1.0)))
        // Later changes go by the same rule: the other one has to be better than the one that leads.
        assertEquals("phase", leads(scored("all", 0..140, 3.0), scored("phase", 0..140, 1.0), scored("like", 100..126, 0.5)))
        assertEquals("like", leads(scored("all", 0..140, 3.0), scored("phase", 0..140, 1.0), scored("like", 100..127, 0.5)))
    }
}
