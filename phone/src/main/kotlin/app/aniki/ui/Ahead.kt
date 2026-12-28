package app.aniki.ui

import android.text.format.DateFormat
import android.text.format.DateUtils
import app.aniki.Aniki
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Plain
import app.aniki.engine.Register
import app.aniki.engine.Standing
import app.aniki.engine.Usual
import app.aniki.engine.Zones
import app.aniki.made.LedgerBook
import app.aniki.made.Made
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Date
import java.util.SimpleTimeZone
import kotlin.math.roundToInt

/** One row of a view: a plan, a usual range, or how often something was so. */
class AheadRow(val title: String, val value: String, val page: String)

/** What the rest of today, tomorrow or the next week holds: the plans, the usual ranges and what came often. */
class AheadStory(val title: String, val dates: LongRange, val plans: List<AheadRow>, val usual: List<AheadRow>, val often: List<AheadRow>, val line: String)

/** Tells what the calendar has and what the days to come are usually like (S13). */
class Aheads(private val app: Aniki, private val story: Story, private val worked: Worked) {
    private enum class Mode { TODAY, TOMORROW, WEEK }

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
        val (usual, ranges) = usual(mode, now, made)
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
        return AheadStory(title, dates, slots.map { it.row }, usual, often, line)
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

    private fun usual(mode: Mode, now: Long, made: Made): Pair<List<AheadRow>, Map<String, String>> {
        val last = made.dates()?.last ?: return emptyList<AheadRow>() to emptyMap()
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
                range("steps")?.let { r ->
                    ranges["steps"] = r
                    val count = Noticed(app, story).stepsCount(LedgerBook(app.ledger, now), Noticed.midnight(now), now)
                    val title = if (count == null) "Steps" else "Steps, ${Plain.count(Math.round(count))} so far"
                    rows += AheadRow(title, "usually $r", Page.measure("steps"))
                }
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

    private companion object {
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
