package app.aniki.ui

import android.text.format.DateFormat
import android.text.format.DateUtils
import app.aniki.Aniki
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Plain
import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.NightForecasts
import app.aniki.engine.Register
import app.aniki.engine.Standing
import app.aniki.engine.Usual
import app.aniki.engine.Zones
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Stand
import app.aniki.made.Came
import app.aniki.made.LedgerBook
import app.aniki.made.Looked
import app.aniki.made.Made
import app.aniki.made.Verdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Date
import java.util.SimpleTimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** One row of a view: a plan, a usual range, or how often something was so. */
class AheadRow(val title: String, val value: String, val page: String)

/**
 * What the rest of today, tomorrow or the next week holds: the plans, the usual ranges and what came often. A measure whose forecasts
 * have been better than its usual range stands in [expected] and not in [usual] (E17). [moved] are the findings that such a forecast
 * rests on, [came] how many ranges held the day that came, first of those nobody had seen and then of the others, and [seen] tells which
 * forecasts are on the screen: the view, and the dates they begin with.
 */
class AheadStory(
    val title: String, val dates: LongRange, val plans: List<AheadRow>, val usual: List<AheadRow>, val often: List<AheadRow>, val line: String,
    val expected: List<AheadRow> = emptyList(), val moved: List<FoundLink> = emptyList(), val came: Pair<Came, Came>? = null, val seen: Pair<String, Set<Long>>? = null,
    /** Whether [line] itself names a forecast. */
    val told: Boolean = false,
) {
    /** How often such ranges came true, in one sentence. Null while nothing was judged. */
    val record: String? get() {
        val (unseen, others) = came ?: return null
        val first = if (unseen.of > 0) "Of ${unseen.of} such forecasts that you had not seen before their day, ${unseen.right} came true." else null
        val second = if (others.of == 0) null else if (first == null) "Of ${others.of} such forecasts that you had seen, ${others.right} came true." else "Of ${others.of} that you had seen, ${others.right} did."
        return listOfNotNull(first, second).joinToString(" ").takeIf { it.isNotEmpty() }
    }
}

/** Tells what the calendar has and what the days to come are usually like (S13). */
class Aheads(private val app: Aniki, private val story: Story, private val worked: Worked) {
    private enum class Mode { TODAY, TOMORROW, WEEK }

    /** A forecast that has earned its place, and the date it begins with. */
    private class Better(val first: Long, val row: Forecast)

    /** What was found the last time, and what it was found from. Going through all stored forecasts takes a while, and new ones come once a night. */
    private val kept = ConcurrentHashMap<String, Pair<List<Any?>, Any?>>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> once(name: String, vararg from: Any?, work: () -> T): T {
        val stamp = listOf(app.ledger.newest(Forecasts.STREAM)?.id, app.ledger.newest(Looked.STREAM)?.id, app.made.of(worked.side).chapters().map { it.through }, from.toList())
        kept[name]?.takeIf { it.first == stamp }?.let { return it.second as T }
        return work().also { kept[name] = stamp to it }
    }

    private class Slot(val date: Long, val t0: Long, val allDay: Boolean, val row: AheadRow)

    suspend fun today(now: Long = System.currentTimeMillis()): AheadStory = withContext(Dispatchers.IO) {
        val zones = story.names().zones
        val date = zones.day(now)
        build(now, date..date, "The rest of today", Mode.TODAY, zones)
    }

    suspend fun tomorrow(now: Long = System.currentTimeMillis()): AheadStory = withContext(Dispatchers.IO) {
        val zones = story.names().zones
        val date = zones.day(now) + 1
        build(now, date..date, "Tomorrow", Mode.TOMORROW, zones)
    }

    suspend fun week(now: Long = System.currentTimeMillis()): AheadStory = withContext(Dispatchers.IO) {
        val zones = story.names().zones
        val date = zones.day(now)
        build(now, date + 1..date + 7, "Next week", Mode.WEEK, zones)
    }

    private fun build(now: Long, dates: LongRange, title: String, mode: Mode, zones: Zones): AheadStory {
        val made = app.made.of(worked.side)
        val calendarRead = app.ledger.reads("calendar", limit = 1).isNotEmpty()
        val slots = plans(now, dates, mode, zones)
        val (all, ranges) = usual(mode, now, made)
        val view = when (mode) {
            Mode.TODAY -> null
            Mode.TOMORROW -> Forecasts.DAY
            Mode.WEEK -> Forecasts.WEEK
        }
        val better = if (view == null) emptyMap() else once(view, dates.first, ranges.keys.toSet()) { better(view, dates.first, ranges.keys, now, zones) }
        val expected = ArrayList<AheadRow>()
        for ((id, title) in USUAL) {
            val one = better[id] ?: continue
            val range = worked.range(one.row.low!!, one.row.high!!, Register.own.measure(id)!!.unit)
            if (mode == Mode.TOMORROW) ranges[id] = range
            val from = if (mode == Mode.WEEK && one.first != dates.first) ", for the week from ${weekday(one.first)}" else ""
            expected += AheadRow(if (mode == Mode.WEEK) "$title, on average" else title, range + from, Page.measure(id))
        }
        val usual = all.filter { row -> better.keys.none { Page.measure(it) == row.page } }
        val often = when (mode) {
            Mode.TODAY -> emptyList()
            Mode.TOMORROW -> often(made, dates.last, week = false)
            Mode.WEEK -> often(made, null, week = true)
        }
        val line = when (mode) {
            Mode.TODAY -> when {
                slots.isNotEmpty() || usual.isNotEmpty() -> ""
                calendarRead -> "Nothing is planned in your calendar."
                else -> "Nothing is known of it yet."
            }
            Mode.TOMORROW -> tomorrowLine(slots, ranges, calendarRead, zones)
            Mode.WEEK -> weekLine(dates, slots, ranges, calendarRead, zones)
        }
        return AheadStory(
            title, dates, slots.map { it.row }, usual, often, line, expected, moved(better.values), if (view == null || better.isEmpty()) null else once("came $view") { app.leads.came(worked.side, view) },
            if (view == null || better.isEmpty()) null else view to better.values.map { it.first }.toSet(), mode == Mode.TOMORROW && "sleep_hours" in better,
        )
    }

    /** Notes which forecasts are on the screen before their time, so that they are scored apart (E17). The [card] shows no more than its line. */
    suspend fun note(story: AheadStory, card: Boolean) = withContext(Dispatchers.IO) {
        val (view, dates) = story.seen ?: return@withContext
        if (!card || story.told) for (date in dates) app.looked.note(worked.side, view, date)
    }

    // What is expected

    /** For each of the [measures] the newest forecast that leads. One for a week is only written every seven days, so it may have begun already. */
    private fun better(view: String, first: Long, measures: Set<String>, now: Long, zones: Zones): Map<String, Better> {
        val dates = if (view == Forecasts.WEEK) first downTo first - 6 else first downTo first
        val written = app.ledger.read(Forecasts.STREAM, zones.time(dates.last - 2, 0.0), now, Int.MAX_VALUE).mapNotNull { NightForecasts.read(Entry.text(it.entry.enc, it.entry.body)) }
            .filter { it.side == worked.side.name.lowercase() && it.view == view }.map { it.from }.toSet()
        val out = LinkedHashMap<String, Better>()
        for (measure in measures) for (date in dates) {
            if (date !in written) continue
            val row = app.leads.lead(worked.side, measure, view, date) ?: continue
            if (row.low == null || row.high == null) continue
            out[measure] = Better(date, row)
            break
        }
        return out
    }

    /** The findings that the forecasts in [some] rest on, each once, but for those that may not be shown. */
    private fun moved(some: Collection<Better>): List<FoundLink> {
        val ids = some.flatMap { (it.row.fields["moved"] as? List<*>).orEmpty().map(Any?::toString) }.distinct()
        if (ids.isEmpty()) return emptyList()
        val left = Verdict.left(app.ledger)
        val links = app.made.with.found()?.links.orEmpty().filter { it.state == Stand.STANDS && !it.held && FindingsStory.nameOf(it.id) !in left }.associateBy { it.id }
        return ids.mapNotNull(links::get)
    }

    // What the calendar says

    private fun plans(now: Long, dates: LongRange, mode: Mode, zones: Zones): List<Slot> {
        val to = zones.time(dates.last + 1, 0.0)
        // The ledger finds an entry by its beginning, and a plan for whole days can have begun long before.
        val some = Noticed.plans(app.ledger.read("phone.calendar", zones.time(dates.first - YEAR, 0.0), to, Int.MAX_VALUE))
        val out = ArrayList<Slot>()
        for (s in some) {
            val o = runCatching { Json.fields(Entry.text(s.entry.enc, s.entry.body)) }.getOrDefault(emptyMap())
            val allDay = o["all_day"] == true
            val title = (o["title"] as? String)?.takeIf { it.isNotBlank() } ?: "A plan without a name"
            fun add(date: Long) {
                if (mode == Mode.TODAY && !allDay && s.entry.t1 <= now) return
                val base = when {
                    allDay -> "all day"
                    mode == Mode.TODAY && s.entry.t0 <= now && now < s.entry.t1 -> "until ${time(s.entry.t1, zones)}"
                    else -> time(s.entry.t0, zones)
                }
                val value = if (mode == Mode.WEEK) "${weekday(date)}, $base" else base
                out += Slot(date, s.entry.t0, allDay, AheadRow(title, value, Page.entry(s.id)))
            }
            if (allDay) {
                val first = Math.floorDiv(s.entry.t0, DAY)
                val last = Math.floorDiv(maxOf(s.entry.t0, s.entry.t1 - 1), DAY)
                for (date in dates) if (date in first..last) add(date)
            } else {
                val date = zones.day(s.entry.t0)
                when {
                    date in dates -> add(date)
                    mode == Mode.TODAY && s.entry.t0 <= now && now < s.entry.t1 -> add(dates.first)
                }
            }
        }
        return out.sortedWith(compareBy<Slot> { it.date }.thenBy { if (it.allDay) 0 else 1 }.thenBy { it.t0 })
    }

    private fun planPhrase(slots: List<Slot>, week: Boolean, zones: Zones): String {
        if (slots.isEmpty()) return "No plans"
        val first = slots.first()
        // One that lasts several days is one plan, though it stands under each of its days.
        val n = slots.distinctBy { it.row.page }.size
        if (n == 1) {
            if (week) return "One plan, on ${weekday(first.date)}"
            return if (first.allDay) "One plan, all day" else "One plan, at ${time(first.t0, zones)}"
        }
        return if (week) {
            if (first.allDay) "$n plans, the first on ${weekday(first.date)}"
            else "$n plans, the first on ${weekday(first.date)} at ${time(first.t0, zones)}"
        } else {
            if (first.allDay) "$n plans" else "$n plans, the first at ${time(first.t0, zones)}"
        }
    }

    // What is usual

    private fun usual(mode: Mode, now: Long, made: Made): Pair<List<AheadRow>, HashMap<String, String>> {
        val last = made.dates()?.last ?: return emptyList<AheadRow>() to HashMap()
        val ranges = HashMap<String, String>()
        fun range(id: String): String? {
            val unit = Register.own.measure(id)?.unit ?: return null
            val some = made.figures(id).filter { it.valid && it.day <= last }
            val newest = some.lastOrNull() ?: return null
            val usual = Usual.of(some, newest) ?: return null
            return worked.range(usual.low, usual.high, unit)
        }
        val rows = ArrayList<AheadRow>()
        when (mode) {
            Mode.TODAY -> {
                // Until the new day is worked out, the rest of the old one is no longer the rest of today.
                val tonight = if (last == made.zones().day(now)) app.tonight.of(worked.side, now) else emptyMap()
                fun tonight(id: String): String? = tonight[id]?.takeIf { once("tonight $id") { app.leads.tonightLeads(worked.side, id) } }?.let { worked.range(it.low, it.high, Register.own.measure(id)!!.unit) }
                val steps = range("steps")
                steps?.let { ranges["steps"] = it }
                val screen = tonight("screen_hours")
                rows += growing(
                    Noticed(app, story).stepsCount(LedgerBook(app.ledger, now), Noticed.midnight(now), now), steps, tonight("steps"),
                    if (screen == null) null else made.figures("screen_hours").lastOrNull { it.day == last }?.value?.let { worked.value(it, Register.own.measure("screen_hours")!!.unit) }, screen,
                )
                range("fell_asleep")?.let { r ->
                    ranges["fell_asleep"] = r
                    rows += AheadRow("Falling asleep", "usually $r", Page.measure("fell_asleep"))
                }
            }
            else -> {
                for ((id, title) in USUAL) range(id)?.let { r ->
                    ranges[id] = r
                    rows += AheadRow(title, r, Page.measure(id))
                }
            }
        }
        return rows to ranges
    }

    // How often something was so

    private fun often(made: Made, date: Long?, week: Boolean): List<AheadRow> {
        val results = made.results()
        val out = ArrayList<AheadRow>()
        for ((id, title) in OFTEN) {
            val result = results[id] ?: continue
            if (result.standing != Standing.RUNS) continue
            val share = (result.says["share"] as? Number)?.toDouble() ?: continue
            val weekdays = Register.own.method(id)?.with?.get("on") == "weekdays"
            if (weekdays && date != null && isWeekend(date)) continue
            val n = (share * 10).roundToInt()
            val value = when {
                n == 0 -> "almost never"
                n == 10 -> "almost every day"
                week && weekdays -> "on $n of 10 weekdays"
                else -> "on $n of 10 days"
            }
            out += AheadRow(title, value, Page.method(id))
        }
        return out
    }

    private fun isWeekend(date: Long) = LocalDate.ofEpochDay(date).dayOfWeek.let { it == DayOfWeek.SATURDAY || it == DayOfWeek.SUNDAY }

    // What the card on Now says

    private fun tomorrowLine(slots: List<Slot>, ranges: Map<String, String>, calendarRead: Boolean, zones: Zones): String {
        if (ranges.isEmpty() && !calendarRead) return "Nothing is known of it yet."
        val plans = if (calendarRead) planPhrase(slots, week = false, zones) else null
        val sleep = ranges["sleep_hours"]
        return when {
            sleep != null -> if (plans == null) "Asleep $sleep." else "Asleep $sleep. $plans"
            ranges.isNotEmpty() -> if (plans == null) "How long you usually sleep isn't known yet" else "$plans. How long you usually sleep isn't known yet"
            else -> if (plans == null) "Your usual range comes after 14 days" else "$plans. Your usual range comes after 14 days"
        }
    }

    private fun weekLine(dates: LongRange, slots: List<Slot>, ranges: Map<String, String>, calendarRead: Boolean, zones: Zones): String {
        if (ranges.isEmpty() && !calendarRead) return "Nothing is known of it yet."
        val span = story.dates(dates.first, dates.last)
        return if (calendarRead) "$span. ${planPhrase(slots, week = true, zones)}" else "$span."
    }

    private fun time(t: Long, zones: Zones): String =
        DateFormat.getTimeFormat(app).apply { timeZone = SimpleTimeZone((zones.at(t) * MIN).toInt(), "there") }.format(Date(t))

    private fun weekday(day: Long): String =
        DateUtils.formatDateRange(app, java.util.Formatter(), day * DAY, day * DAY, DateUtils.FORMAT_SHOW_WEEKDAY, "UTC").toString()

    companion object {
        /** What only grows until the night: the steps with their [usual] range or the forecast for [tonight], and the time at the screen only with its forecast. */
        fun growing(steps: Double?, usual: String?, tonight: String?, screen: String?, screenTonight: String?): List<AheadRow> = listOfNotNull(
            (tonight?.let { "probably $it by tonight" } ?: usual?.let { "usually $it" })?.let { AheadRow(if (steps == null) "Steps" else "Steps, ${Plain.count(Math.round(steps))} so far", it, Page.measure("steps")) },
            if (screen == null || screenTonight == null) null else AheadRow("At the screen, $screen so far", "probably $screenTonight by tonight", Page.measure("screen_hours")),
        )

        private const val MIN = 60_000L
        private const val DAY = 24 * 60 * MIN
        private const val YEAR = 366

        /** The usual ranges of the days to come, in the order in which they stand. */
        private val USUAL = listOf(
            "sleep_hours" to "Asleep at night", "woke" to "Waking", "steps" to "Steps", "screen_hours" to "At the screen", "fell_asleep" to "Falling asleep",
        )

        /** What came often, in the order in which it stands. */
        private val OFTEN = listOf(
            "going_out" to "You go out", "walk_days" to "You walk for ten minutes or more", "calls_somebody" to "You call somebody",
            "long_workdays" to "You are at work for more than eight hours", "short_nights" to "You sleep less than seven hours", "after_midnight" to "You fall asleep after midnight",
        )
    }
}
