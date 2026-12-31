package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.sqrt

/** E17 and E9: the form and the score of a forecast. */
class ForecastsTest {
    /** A Monday. */
    private val first = 20_003L

    private fun days(values: List<Double?>, measure: String = "sleep_hours") =
        values.mapIndexed { i, v -> Figure(measure, first + i, v, if (v == null) null else "watch", 1.0, emptyMap()) }

    private fun one(method: Method, result: Result, view: String, figures: (String) -> List<Figure>) =
        Forecasts.rows(method, result, view, figures).also { assertTrue(it.size <= 1) }.firstOrNull()

    private fun method(id: String) = Register.own.method(id)!!

    private fun result(method: Method, figures: List<Figure>, vararg says: Pair<String, Any?>) = Result(
        method.id, method.version, Side.WITH, Standing.RUNS, mapOf(*says), figures.first().day, figures.last().day, mapOf(figures.first().measure to mapOf("watch" to figures.size)),
    )

    private fun yes(p: Double, base: Double, method: String = "short_nights", vararg more: Pair<String, Any?>) =
        Forecast(mapOf("method" to method, "version" to 1, "choice" to "all", "measure" to "sleep_hours", "yes" to p, "below" to 7.0, "base" to base) + mapOf(*more))

    private fun range(low: Double, high: Double, base: List<Double>) =
        Forecast(mapOf("method" to "sleep_usual", "version" to 1, "choice" to "all", "measure" to "sleep_hours", "low" to low, "high" to high, "base" to base))

    private fun entry(view: String, from: Long, vararg rows: Forecast) = NightForecasts.of(Side.WITH, view, from, if (view == Forecasts.DAY) from else from + 6, rows.toList())

    private fun score(values: List<Double?>, vararg entries: NightForecasts, finished: (Long) -> Boolean = { true }) =
        Forecasts.score(entries.toList(), Register.own, { _, _ -> days(values) }, { _, day -> finished(day) })

    @Test
    fun aYesIsScoredByTheSquaredDistance() {
        val one = score(listOf(6.0), entry("day", first, yes(0.8, 0.5))).single()
        assertEquals(0.04, one.score, 1e-9)
        assertEquals(0.25, one.base, 1e-9)
        assertEquals("just seven is not shorter", 0.64, score(listOf(7.0), entry("day", first, yes(0.8, 0.5))).single().score, 1e-9)
    }

    @Test
    fun aRangeIsScoredByTheIntervalScore() {
        fun at(value: Double) = score(listOf(value), entry("day", first, range(6.0, 8.0, listOf(5.0, 9.0)))).single()
        assertEquals(2.0, at(7.0).score, 1e-9)
        assertEquals("one above: the width and ten times one", 12.0, at(9.0).score, 1e-9)
        assertEquals(7.0, at(5.5).score, 1e-9)
        assertEquals(4.0, at(9.0).base, 1e-9)
    }

    @Test
    fun aDayWithoutAFigureOrInAnOpenChapterIsNotScored() {
        val row = entry("day", first, yes(0.8, 0.5))
        assertTrue(score(listOf(null), row).isEmpty())
        assertTrue(score(listOf(6.0), row, finished = { false }).isEmpty())
    }

    @Test
    fun aWeekIsScoredOnceOnTheDaysThatCame() {
        val week = entry("week", first, yes(0.8, 0.5), range(6.0, 8.0, listOf(5.0, 9.0)))
        val most = score(listOf(6.0, null, 6.5, null, 8.0, null, null), week)
        assertEquals("two of three are short", 0.04, most[0].score, 1e-9)
        assertEquals("their mean is inside", 2.0, most[1].score, 1e-9)
        assertEquals("half is neither", 0.09, score(listOf(6.0, 8.0), week)[0].score, 1e-9)
        assertTrue(score(List(7) { null }, week).isEmpty())
        assertTrue("its last date is still open", score(listOf(6.0), week, finished = { it < first + 6 }).isEmpty())
    }

    @Test
    fun ofTwoRowsForOneDateTheFirstCounts() {
        val scored = score(listOf(6.0), entry("day", first, yes(0.8, 0.5)), entry("day", first, yes(0.1, 0.5)))
        assertEquals(0.04, scored.single().score, 1e-9)
    }

    @Test
    fun whatIsNotKnownIsKeptAndNotScored() {
        val rows = listOf(
            yes(0.8, 0.5, more = arrayOf("later" to listOf(1L, "two"))), yes(0.8, 0.5, more = arrayOf("choice" to "moon")),
            yes(0.8, 0.5, method = "no_such_method"), yes(0.8, 0.5, more = arrayOf("measure" to "no_such_measure")), yes(0.7, 0.5, method = "after_midnight"),
        )
        val written = entry("day", first, *rows.toTypedArray()).json().dropLast(1) + ",\"new\":true}"
        val read = NightForecasts.read(written)!!
        assertEquals(written, read.json())
        assertEquals(listOf(1L, "two"), read.all[0].fields["later"])
        assertEquals(listOf("after_midnight"), score(listOf(6.0), read).map { it.method })
        assertEquals("and it is written again as it was", written, NightForecasts.of(Side.WITH, "day", first, first, read.all).json().dropLast(1) + ",\"new\":true}")
        assertNull(NightForecasts.read("{\"side\":\"with\"}"))
    }

    @Test
    fun aStatementGivesHowLikelyAYesIs() {
        val method = method("short_nights")
        val figures = days(List(28) { if (it % 4 == 0) 8.0 else 6.0 })
        val result = result(method, figures, "says" to method.with["no"], "sure" to 0.9, "tomorrow" to 0.7)
        val day = one(method, result, "day", { figures })!!
        assertEquals("it says no, so a yes is the rest", 0.3, day.yes!!, 1e-9)
        assertEquals(7.0, day.below!!, 0.0)
        assertNull(day.above)
        assertEquals("21 of 28 and half a day to either side", 21.5 / 29, day.fields["base"] as Double, 1e-9)
        val week = one(method, result, "week", { figures })!!
        assertEquals(0.1, week.yes!!, 1e-9)
        assertEquals("all four weeks had mostly short nights", 4.5 / 5, week.fields["base"] as Double, 1e-9)
        assertNull("no tomorrow, no row for a day", one(method, result(method, figures, "says" to method.with["no"], "sure" to 0.9), "day", { figures }))
    }

    @Test
    fun aTrendsYesIsADayAboveWhatWasUsualBefore() {
        val method = method("steps_trend")
        val figures = days(List(60) { 100.0 + it % 3 }, "steps")
        val row = one(method, result(method, figures, "says" to method.with["down"], "sure" to 0.8, "tomorrow" to 0.6, "before" to 101.0), "day", { figures })!!
        assertEquals(0.4, row.yes!!, 1e-9)
        assertEquals(101.0, row.above!!, 0.0)
        assertNull(row.below)
        val scored = Forecasts.score(listOf(entry("day", first, row)), Register.own, { _, _ -> days(listOf(101.0), "steps") }, { _, _ -> true })
        assertEquals("just as before counts half", 0.01, scored.single().score, 1e-9)
    }

    @Test
    fun aUsualRangeIsThatOfNowAndForAWeekNarrower() {
        val method = method("sleep_usual")
        val r = Random(3)
        val figures = days(List(56) { 7 + r.nextGaussian() })
        val result = result(method, figures)
        val day = one(method, result, "day", { figures })!!
        val usual = Usual.of(figures)!!
        assertEquals(usual.low, day.low!!, 0.0)
        assertEquals(usual.high, day.high!!, 0.0)
        val week = one(method, result, "week", { figures })!!
        assertTrue("${day.low} ${day.high} ${week.low} ${week.high}", week.high!! - week.low!! < (day.high!! - day.low!!) / 2)
        val base = week.fields["base"] as List<*>
        assertTrue("$base", (base[1] as Double) - (base[0] as Double) < (day.high!! - day.low!!) / 2)
    }

    @Test
    fun theRangeForAWeekHoldsAboutEightInTen() {
        val method = method("sleep_usual")
        for (alike in listOf(0.0, 0.4)) {
            val r = Random(11)
            val held = (1..2000).count {
                var v = r.nextGaussian()
                val values = List(63) { v.also { v = alike * v + sqrt(1 - alike * alike) * r.nextGaussian() } }
                val before = days(values.take(56))
                val row = one(method, result(method, before), "week", { before })!!
                values.drop(56).average() in row.low!!..row.high!!
            } / 2000.0
            println("a week, days alike by $alike: held $held")
            assertTrue("$alike $held", held in 0.7..0.9)
        }
    }

    @Test
    fun weekdaysAloneAreCounted() {
        val method = method("long_workdays")
        val row = Forecast(mapOf("method" to method.id, "version" to 1, "choice" to "all", "measure" to "work_hours", "yes" to 1.0, "above" to 8.0, "base" to 0.5))
        val scored = Forecasts.score(listOf(entry("week", first, row)), Register.own, { _, _ -> days(listOf(9.0, 9.0, 9.0, 1.0, 1.0, 1.0, 1.0), "work_hours") }, { _, _ -> true })
        assertEquals("three of five weekdays", 0.0, scored.single().score, 1e-9)
    }

    @Test
    fun whatFitsNeitherFormWritesNoRow() {
        val figures = days(List(60) { 7.0 })
        for (method in Register.own.methods.filterNot { it.compute in setOf("tendency", "trend", "usual") })
            assertNull(method.id, one(method, result(method, figures, "says" to "so", "sure" to 0.8, "tomorrow" to 0.8), "day", { figures }))
    }

    @Test
    fun theRestOfADayIsScoredByEachMarkOnceTheDayIsFinished() {
        fun at(mark: Int, low: Double, high: Double) =
            Forecast(mapOf("method" to "tonight", "version" to 1, "choice" to "all", "measure" to "steps", "low" to low, "high" to high, "base" to listOf(0.0, 100.0), "mark" to mark))
        fun today(row: Forecast) = NightForecasts.of(Side.WITH, Forecasts.TODAY, first, first, listOf(row))
        val written = arrayOf(today(at(3, 10.0, 90.0)), today(at(6, 40.0, 60.0)), today(at(6, 0.0, 1.0)))
        val read = written.map { NightForecasts.read(it.json())!! }.toTypedArray()
        assertEquals(6, read[1].all.single().mark)
        val scored = Forecasts.score(read.toList(), Register.own, { _, _ -> days(listOf(50.0), "steps") }, { _, _ -> true })
        assertEquals("each mark by itself, and the first of each", listOf(80.0, 20.0), scored.map { it.score })
        assertEquals(listOf(Forecasts.TODAY, Forecasts.TODAY), scored.map { it.view })
        assertTrue(score(listOf(50.0), *read, finished = { false }).isEmpty())
    }

    private fun scored(better: List<Double>) = better.mapIndexed { i, d -> Scored(Side.WITH, "day", first + i, "a", 1, "all", 0.0, d) }

    @Test
    fun theErrorAllowsForDaysThatResembleEachOther() {
        // Mean 0.5, squares 1, neighbours 0.25, so a day counts for 0.6 of one.
        val alike = Forecasts.compare(scored(listOf(1.0, 1.0, 0.0, 0.0)))!!
        assertEquals(0.5, alike.better, 1e-9)
        assertEquals(sqrt(1.0 / 3 / (4 * 0.6)), alike.error!!, 1e-9)
        assertEquals(4, alike.days)
        assertEquals("never below the plain one", sqrt(1.0 / 3 / 4), Forecasts.compare(scored(listOf(1.0, 0.0, 1.0, 0.0)))!!.error!!, 1e-9)
        assertNull(Forecasts.compare(scored(listOf(1.0)))!!.error)
        assertNull(Forecasts.compare(emptyList()))
    }

    @Test
    fun whoIsRightAsOftenAsTheySayDoesBetterThanTheUsualDay() {
        val r = Random(5)
        val chances = List(300) { if (r.nextBoolean()) 0.9 else 0.2 }
        val nights = chances.map { if (r.nextDouble() < it) 6.0 else 8.0 }
        val usual = nights.count { it < 7 } / 300.0
        val said = Forecasts.compare(score(nights, *chances.mapIndexed { i, p -> entry("day", first + i, yes(p, usual)) }.toTypedArray()))!!
        assertTrue("${said.better} ${said.error}", said.days == 300 && said.better > 2 * said.error!!)

        val middles = List(300) { if (r.nextBoolean()) 6.0 else 9.0 }
        val values = middles.map { it + r.nextGaussian() }
        val whole = values.sorted().let { listOf(it[30], it[270]) }
        val ranges = Forecasts.compare(score(values, *middles.mapIndexed { i, m -> entry("day", first + i, range(m - 1.2816, m + 1.2816, whole)) }.toTypedArray()))!!
        assertTrue("${ranges.better} ${ranges.error}", ranges.better > 2 * ranges.error!!)
    }
}
