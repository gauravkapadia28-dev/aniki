package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Chronicle
import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.Invented
import app.aniki.engine.NightForecasts
import app.aniki.engine.Result
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Stand
import app.aniki.made.Came
import app.aniki.made.Scribe
import app.aniki.made.Verdict
import app.aniki.ui.AheadStory
import app.aniki.ui.Aheads
import app.aniki.ui.Log
import app.aniki.ui.Page
import app.aniki.ui.Story
import app.aniki.ui.Worked
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** S13: what the rest of today, tomorrow and the next week hold. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AheadTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki
    private val story by lazy { Story(app, Log(app)) }
    private val march = LocalDate.of(2026, 3, 2).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    private val day = LocalDate.of(2026, 3, 2).toEpochDay()

    private fun ahead() = Aheads(app, story, Worked(app, story))

    private fun entry(t0: Long, t1: Long, title: String, allDay: Boolean = false, key: String? = null) =
        Entry.packed("phone.calendar", t0, t1, 0, 1, Json.obj("title" to title, "all_day" to allDay), key ?: "$title@$t0")

    private fun readCalendar(at: Long) { app.ledger.opened("calendar", "calendar", null, null, at) }

    @Test
    fun aPlanOfTodayStaysOnlyUntilItEnds() = runBlocking {
        val start = march + 16 * HOUR
        app.ledger.append(listOf(entry(start, start + HOUR, "Plan at four")))
        readCalendar(march)
        val a = ahead()
        val early = a.today(march + 14 * HOUR + 30 * MIN)
        assertEquals("Plan at four", early.plans.single().title)
        assertFalse(early.plans.single().value.startsWith("until"))
        val going = a.today(march + 16 * HOUR + 30 * MIN)
        assertTrue(going.plans.single().value.startsWith("until "))
        assertTrue(a.today(march + 17 * HOUR + 30 * MIN).plans.isEmpty())
    }

    @Test
    fun whatGrowsIsToldByTonightOnceTheForecastLeads() {
        fun told(steps: Double?, usual: String?, tonight: String?, screen: String?, screenTonight: String?) = Aheads.growing(steps, usual, tonight, screen, screenTonight).map { it.title to it.value }
        assertEquals(
            listOf("Steps, 3,120 so far" to "probably 7,000 to 9,000 by tonight", "At the screen, 2 h 5 min so far" to "probably 4 h to 5 h by tonight"),
            told(3_120.0, "6,000 to 11,000", "7,000 to 9,000", "2 h 5 min", "4 h to 5 h"),
        )
        assertEquals("before it leads, the steps keep what is usual and the screen has no row", listOf("Steps, 3,120 so far" to "usually 6,000 to 11,000"), told(3_120.0, "6,000 to 11,000", null, "2 h 5 min", null))
        assertEquals("without a sensor there is no count", listOf("Steps" to "usually 6,000 to 11,000"), told(null, "6,000 to 11,000", null, null, null))
        assertTrue(told(3_120.0, null, null, null, "4 h to 5 h").isEmpty())
    }

    @Test
    fun tomorrowChangesAtMidnight() = runBlocking {
        val a = ahead()
        val late = a.tomorrow(march + 23 * HOUR + 50 * MIN)
        assertEquals(day + 1..day + 1, late.dates)
        val early = a.tomorrow(march + DAY + 10 * MIN)
        assertEquals(day + 2..day + 2, early.dates)
        assertEquals("Tomorrow", late.title)
    }

    @Test
    fun anAllDayPlanOfTomorrowIsInTomorrowAndInNextWeek() = runBlocking {
        val start = (day + 1) * DAY
        app.ledger.append(listOf(entry(start, start + DAY, "All tomorrow", allDay = true)))
        readCalendar(march)
        val a = ahead()
        val now = march + 14 * HOUR
        val tomorrow = a.tomorrow(now)
        assertEquals("All tomorrow", tomorrow.plans.single().title)
        assertEquals("all day", tomorrow.plans.single().value)
        val week = a.week(now)
        assertTrue(week.plans.any { it.title == "All tomorrow" && it.value.contains("all day") })
    }

    @Test
    fun nextWeekNeverHoldsToday() = runBlocking {
        val start = march + 16 * HOUR
        app.ledger.append(listOf(entry(start, start + HOUR, "Today's plan"), entry(day * DAY, (day + 1) * DAY, "Today all day", allDay = true)))
        readCalendar(march)
        val week = ahead().week(march + 10 * HOUR)
        assertTrue(week.plans.none { it.title == "Today's plan" || it.title == "Today all day" })
        assertEquals(day + 1..day + 7, week.dates)
    }

    @Test
    fun nextWeekHasSevenDatesWhenTheClocksChange() = runBlocking {
        val one = Invented(722, 40, clocks = mapOf(20 to 60))
        val (a, now) = aheadAfter(one, 22)
        val week = a.week(now)
        assertEquals(7, week.dates.count())
        assertEquals(6, week.dates.last - week.dates.first)
    }

    @Test
    fun afterEightDaysThereIsNoRangeYet() = runBlocking {
        val (a, now) = aheadAfter(Invented(720, 40), 8)
        val before = a.tomorrow(now)
        assertTrue(before.usual.isEmpty())
        assertTrue(before.line, "comes after 14 days" in before.line)
    }

    @Test
    fun afterThirtyFiveDaysThereIsARange() = runBlocking {
        val (a, now) = aheadAfter(Invented(721, 40, gaps = 0.0), 35)
        val after = a.tomorrow(now)
        assertTrue(after.usual.isNotEmpty())
        assertTrue(after.line, after.line.startsWith("Asleep "))
    }

    @Test
    fun anEmptyLedgerKnowsNothingThreeTimes() = runBlocking {
        val a = ahead()
        val now = march + 12 * HOUR
        assertEquals("Nothing is known of it yet.", a.today(now).line)
        assertEquals("Nothing is known of it yet.", a.tomorrow(now).line)
        assertEquals("Nothing is known of it yet.", a.week(now).line)
        assertEquals("The rest of today", a.today(now).title)
        assertEquals(7, a.week(now).dates.count())
    }

    @Test
    fun oftenSaysHowManyOfTenAndLeavesOutWeekdaysAtTheWeekend() = runBlocking {
        val made = app.made.with
        fun ran(id: String, share: Double) = made.put(Result(id, 1, Side.WITH, Standing.RUNS, mapOf("share" to share, "says" to "yes")), "test")
        ran("going_out", 0.8)
        ran("long_workdays", 0.6)
        ran("short_nights", 0.0)
        ran("after_midnight", 1.0)
        val a = ahead()
        val tuesday = a.tomorrow(march + 12 * HOUR)
        assertEquals(listOf("You go out", "You are at work for more than eight hours", "You sleep less than seven hours", "You fall asleep after midnight"), tuesday.often.map { it.title })
        assertEquals(listOf("on 8 of 10 days", "on 6 of 10 days", "almost never", "almost every day"), tuesday.often.map { it.value })
        // The day before Saturday is Friday, so tomorrow is a Saturday.
        val saturday = a.tomorrow(march + 4 * DAY + 12 * HOUR)
        assertTrue(saturday.often.none { it.title == "You are at work for more than eight hours" })
        val week = a.week(march + 12 * HOUR)
        assertEquals("on 6 of 10 weekdays", week.often.single { it.title == "You are at work for more than eight hours" }.value)
        assertTrue(week.often.all { it.page.startsWith("method:") })
    }

    @Test
    fun aRangeIsWrittenInWords() {
        val worked = Worked(app, story)
        assertEquals("1,200 to 5,700 steps", worked.range(1234.2, 5678.9, "steps"))
        assertEquals("7 to 8 h", worked.range(7.0, 8.0, "hours"))
        assertEquals("5 to 7 h", worked.range(5.0, 7.0, "hours"))
        assertEquals("6 h 40 min to 8 h 5 min", worked.range(6.0 + 40.0 / 60, 8.0 + 5.0 / 60, "hours"))
        assertEquals("101 steps", worked.range(100.2, 100.8, "steps"))
    }

    @Test
    fun severalPlansOfTomorrowWhoseFirstIsAllDaySayOnlyHowMany() = runBlocking {
        val start = (day + 1) * DAY
        app.ledger.append(listOf(entry(start, start + DAY, "All day first", allDay = true), entry(start + 15 * HOUR, start + 16 * HOUR, "Later")))
        readCalendar(march)
        val line = ahead().tomorrow(march + 10 * HOUR).line
        assertTrue(line, line.startsWith("2 plans. "))
        assertFalse(line, "the first" in line)
    }

    @Test
    fun severalPlansOfNextWeekPutDayBeforeTimeForTheFirst() = runBlocking {
        val friday = day + 4
        val start = friday * DAY + 9 * HOUR + 30 * MIN
        app.ledger.append(listOf(entry(start, start + HOUR, "One"), entry(start + 2 * HOUR, start + 3 * HOUR, "Two"), entry(start + 4 * HOUR, start + 5 * HOUR, "Three")))
        readCalendar(march)
        val time = android.text.format.DateFormat.getTimeFormat(app).apply { timeZone = java.util.SimpleTimeZone(0, "there") }.format(java.util.Date(start))
        val line = ahead().week(march + 10 * HOUR).line
        assertTrue(line, "3 plans, the first on Friday at $time" in line)
    }

    @Test
    fun aPlanFromBeforeTodayThatIsStillGoingOnIsInToday() = runBlocking {
        val timed = (day - 1) * DAY + 23 * HOUR
        app.ledger.append(
            listOf(
                entry(timed, day * DAY + 18 * HOUR, "Started yesterday"),
                entry(day * DAY, day * DAY + HOUR, "All day ended early", allDay = true),
            ),
        )
        readCalendar(march)
        val today = ahead().today(march + 10 * HOUR)
        val going = today.plans.single { it.title == "Started yesterday" }
        assertTrue(going.value.startsWith("until "))
        assertEquals("all day", today.plans.single { it.title == "All day ended early" }.value)
    }

    @Test
    fun aLongPlanThatBeganLastWeekIsFoundInNextWeek() = runBlocking {
        val start = (day - 10) * DAY
        app.ledger.append(listOf(entry(start, (day + 3) * DAY, "Long plan", allDay = true)))
        readCalendar(march)
        val week = ahead().week(march + 10 * HOUR)
        assertEquals(2, week.plans.count { it.title == "Long plan" })
        assertTrue(week.plans.filter { it.title == "Long plan" }.all { "all day" in it.value })
    }

    @Test
    fun anAllDayPlanThatBeganLongAgoIsStillFound() = runBlocking {
        val start = (day - 40) * DAY
        app.ledger.append(listOf(entry(start, (day + 3) * DAY, "Very long plan", allDay = true)))
        readCalendar(march)
        val week = ahead().week(march + 10 * HOUR)
        assertEquals(2, week.plans.count { it.title == "Very long plan" })
        assertTrue(week.line, "One plan, on " in week.line)
    }

    /** Writes one forecast for [measure] as a night does, [at] a moment before its first date. */
    private fun forecast(measure: String, view: String, first: Long, low: Double, high: Double, at: Long, moved: List<String> = emptyList()) {
        val row = Forecast(mapOf("method" to "outlook", "version" to 1, "choice" to "all", "measure" to measure, "low" to low, "high" to high, "base" to listOf(0.0, 1_000_000.0), "moved" to moved))
        val entry = NightForecasts.of(Side.WITH, view, first, if (view == Forecasts.WEEK) first + 6 else first, listOf(row))
        app.ledger.append(listOf(Entry.packed(Forecasts.STREAM, at, at, 0, 1, entry.json(), "with/$view/$first/$measure")))
    }

    /** Lets the forecasts for steps have been right on every finished day, so that they lead. */
    private fun stepsLead(now: Long) {
        val made = app.made.with
        val until = made.zones().day(made.chapters().filter { it.settled }.maxOf { it.to })
        val came = made.figures("steps").filter { it.valid && it.day < until }.takeLast(Forecasts.DAYS_TO_LEAD)
        assertEquals(Forecasts.DAYS_TO_LEAD, came.size)
        for (f in came) forecast("steps", Forecasts.DAY, f.day, f.value!! - 1, f.value!! + 1, now - 60 * DAY)
    }

    private fun link(y: String, state: Stand = Stand.STANDS, held: Boolean = false) = FoundLink("steps", y, 1, 1, Origin.SEARCH, false, held, 0, state, 0.96, 0.0, 90, emptyList(), null, null, null, emptyList())

    @Test
    fun withoutALeadNothingChangesAndNothingIsNoted() = runBlocking {
        val (a, now) = aheadAfter(Invented(701, 100), 100)
        val before = a.tomorrow(now)
        val tomorrow = app.made.with.zones().day(now) + 1
        forecast("steps", Forecasts.DAY, tomorrow, 4_000.0, 5_000.0, now)
        for (story in listOf(a.tomorrow(now), a.week(now))) {
            assertTrue(story.expected.isEmpty() && story.moved.isEmpty() && story.came == null && story.record == null)
            a.note(story, card = false)
        }
        assertEquals(before.usual.map { it.title to it.value }, a.tomorrow(now).usual.map { it.title to it.value })
        assertTrue(app.looked.dates(Side.WITH, Forecasts.DAY).isEmpty())
        assertEquals(listOf("Steps", "Falling asleep"), a.today(now).usual.map { it.title.substringBefore(',') })
    }

    @Test
    fun aBetterForecastTakesThePlaceOfTheUsualRange() = runBlocking {
        val (a, now) = aheadAfter(Invented(701, 100), 100)
        val tomorrow = app.made.with.zones().day(now) + 1
        stepsLead(now)
        app.made.with.put(Found(0, tomorrow, listOf(link("sleep_hours"), link("woke", held = true), link("pickups"), link("screen_hours", Stand.TRIAL)), emptyList(), null, 20), "test")
        story.verdict("link:steps>pickups>1", "", Verdict.LEAVE)
        forecast("steps", Forecasts.DAY, tomorrow, 4_000.0, 5_000.0, now, listOf("sleep_hours", "woke", "pickups", "screen_hours", "gone").map { "steps>$it>1" })
        val told = a.tomorrow(now)
        assertEquals(listOf("Steps" to "4,000 to 5,000 steps"), told.expected.map { it.title to it.value })
        assertEquals(Page.measure("steps"), told.expected.single().page)
        assertTrue(told.usual.isNotEmpty() && told.usual.none { it.title == "Steps" })
        assertEquals("one that is held, set aside, on trial or gone isn't named", listOf("steps>sleep_hours>1"), told.moved.map { it.id })
        assertEquals("Of ${Forecasts.DAYS_TO_LEAD} such forecasts that you had not seen before their day, ${Forecasts.DAYS_TO_LEAD} came true.", told.record)

        a.note(told, card = true)
        assertTrue("the card says nothing of steps", app.looked.dates(Side.WITH, Forecasts.DAY).isEmpty())
        a.note(told, card = false)
        assertEquals(setOf(tomorrow), app.looked.dates(Side.WITH, Forecasts.DAY))
        // Ten minutes after midnight tomorrow is another day, for which nothing was written.
        val midnight = app.made.with.zones().time(tomorrow, 0.0)
        assertTrue(a.tomorrow(midnight + 10 * MIN).let { it.dates.first == tomorrow + 1 && it.expected.isEmpty() })
    }

    @Test
    fun whatCameTrueIsSaidOfBothKinds() {
        fun said(unseen: Came, seen: Came) = AheadStory("", 1L..1L, emptyList(), emptyList(), emptyList(), "", came = unseen to seen).record
        assertEquals("Of 40 such forecasts that you had not seen before their day, 33 came true. Of 12 that you had seen, 10 did.", said(Came(33, 40), Came(10, 12)))
        assertEquals("Of 12 such forecasts that you had seen, 10 came true.", said(Came(0, 0), Came(10, 12)))
        assertEquals(null, said(Came(0, 0), Came(0, 0)))
    }

    @Test
    fun aForecastForAWeekThatHasBegunSaysFromWhen() = runBlocking {
        val (a, now) = aheadAfter(Invented(701, 200), 200)
        val made = app.made.with
        val zones = made.zones()
        val tomorrow = zones.day(now) + 1
        val until = zones.day(made.chapters().filter { it.settled }.maxOf { it.to })
        val figures = made.figures("steps").filter { it.valid }.associateBy { it.day }
        var first = until - 7
        var weeks = 0
        // One is written every night, and who leads is decided once a week.
        while (weeks < Forecasts.DAYS_TO_LEAD + 7) {
            val some = (first..first + 6).mapNotNull { figures[it]?.value }
            assertTrue("too few days are known", first > made.dates()!!.first)
            if (some.size >= 4) {
                forecast("steps", Forecasts.WEEK, first, some.average() - 1, some.average() + 1, now - 60 * DAY)
                weeks++
            }
            first--
        }
        forecast("steps", Forecasts.WEEK, tomorrow - 3, 4_000.0, 5_000.0, now - 3 * DAY)
        val weekday = LocalDate.ofEpochDay(tomorrow - 3).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
        val told = a.week(now)
        assertEquals(listOf("Steps, on average" to "4,000 to 5,000 steps, for the week from $weekday"), told.expected.map { it.title to it.value })
        a.note(told, card = false)
        assertEquals(setOf(tomorrow - 3), app.looked.dates(Side.WITH, Forecasts.WEEK))
        forecast("steps", Forecasts.WEEK, tomorrow, 6_000.0, 7_000.0, now)
        assertEquals("6,000 to 7,000 steps", a.week(now).expected.single().value)
    }

    private fun aheadAfter(one: Invented, after: Int): Pair<Aheads, Long> {
        val now = one.start + after * DAY - HOUR
        for (life in one.lives().filter { it.started < now }) app.ledger.alive(app.ledger.begin(life.started, "test"), minOf(life.alive, now))
        val entries = Chronicle.READS.flatMap { one.read(it, one.start, now) }.filter { it.t1 <= now }.sortedBy { it.id }.map { it.entry }
        app.ledger.append(entries)
        val scribe = Scribe(app, app.ledger, app.made) { now }
        assertTrue("${scribe.trouble}", scribe.write())
        readCalendar(now)
        return Aheads(app, story, Worked(app, story)) to now
    }
}
