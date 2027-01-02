package app.aniki.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

private const val MIN = 60_000L
private const val HOUR = 60 * MIN

/** Walks, workouts, calls, meetings and times at the phone. Most of them are written down somewhere and only have to be put in order. */
object Doings {
    /** At least four minutes at sixty steps a minute or more. A red light doesn't end a walk. */
    fun walks(book: Book, from: Long, to: Long, steps: Steps = Steps.of(book, from, to)): List<Episode> {
        val minutes = ArrayList<Span>()
        var t = from - Math.floorMod(from, MIN)
        while (t < to) {
            if ((steps.pace(t, t + MIN) ?: 0.0) >= WALKING) minutes += Span(t, t + MIN)
            t += MIN
        }
        // What the watch counted while the phone lay at home.
        for (page in book.read("health.steps", from, to)) {
            val long = page.t1 - page.t0
            if (long in 1..15 * MIN && (page.long("count") ?: 0) * MIN / long.toDouble() >= WALKING) minutes += Span(page.t0, page.t1)
        }
        return minutes.merged(2 * MIN + 1_000).filter { it.length >= 4 * MIN }.map { w ->
            val counted = steps.count(w.from, w.to)
            // Below that the phone wasn't there for all of it.
            val pace = counted?.let { it * MIN / w.length }?.takeIf { it >= WALKING }
            Episode(Kind.WALK, w.from, w.to, 0.95, detail = mapOf("steps" to counted?.let { Math.round(it) }) + if (pace == null) emptyMap() else mapOf("pace" to Math.round(pace), "brisk" to (pace >= BRISK)), entries = book.read("phone.steps", w.from, w.to).map { it.id })
        }
    }

    /** What a health app calls a workout. Several apps often tell of the same one. */
    fun workouts(book: Book, from: Long, to: Long): List<Episode> {
        val out = ArrayList<Episode>()
        for (page in book.read("health.exercise", from, to).filter { it.t1 - it.t0 >= MIN }.sortedByDescending { it.t1 - it.t0 }) {
            val span = Span(page.t0, page.t1)
            val same = out.indexOfFirst { Span(it.from, it.to).shared(span) > span.length / 2 }
            if (same < 0) {
                out += Episode(Kind.WORKOUT, page.t0, page.t1, 0.97, page.long("type")?.toString(), mapOf("title" to page.text("title")).filterValues { it != null }, listOf(page.id))
            } else {
                out[same] = out[same].run { Episode(kind, this.from, this.to, 0.98, what, detail, entries + page.id) }
            }
        }
        return out.sortedBy { it.from }
    }

    /**
     * Calls in the phone's list, and those that other apps made: then the phone is in the mode for conversations. With
     * whom such a call was, only its notification tells, and only a name that is known otherwise is taken for one.
     */
    fun calls(book: Book, from: Long, to: Long, looks: Looks = Looks.of(book, from, to), heard: Heard = Heard(book, from, to)): List<Episode> {
        val rung = heard.notices.filter { it.text("kind") == "call" && it.text("from") != null }
        val named = heard.calls.mapNotNull { it.text("name") }.toSet()
        val listed = heard.calls.filter { (it.long("seconds") ?: 0) > 0 }.map { page ->
            Episode(
                Kind.CALL, page.t0, page.t1, 0.99, page.text("name") ?: page.text("number"),
                mapOf("way" to if (page.long("type") == OUTGOING) "out" else "in", "number" to page.text("number")).filterValues { it != null }, listOf(page.id),
            )
        }
        val spoken = ArrayList<Episode>()
        var since: Page? = null
        fun close(t: Long, id: Long?) {
            val began = since ?: return
            since = null
            val span = Span(began.t0, t)
            if (span.length < 20_000 || span.length > 12 * HOUR || listed.any { it.from - MIN < span.to && it.to + 2 * MIN > span.from }) return
            val ring = rung.firstOrNull { it.t0 in span.from - 90_000..span.to && it.text("from")!!.let { name -> name in named || heard.writes(it.text("app"), name) } }
            val app = ring?.text("app") ?: looks.all.filter { it.from < span.to && it.to > span.from }.flatMap { it.apps }.groupBy({ it.first }, { it.second }).maxByOrNull { it.value.sum() }?.key
            spoken += Episode(Kind.CALL, span.from, span.to, 0.85, ring?.text("from"), mapOf("app" to app).filterValues { it != null }, listOfNotNull(began.id, id, ring?.id))
        }
        val blank = book.blank("audio", from, to)
        for (page in book.read("phone.audio", from, to)) {
            // Nobody knows how long it went on into a time that was erased.
            since?.let { began -> blank.firstOrNull { it.from > began.t0 && it.from <= page.t0 } }?.let { close(it.from, null) }
            val talking = page.long("mode") == IN_CONVERSATION
            if (talking && since == null) since = page else if (!talking) close(page.t0, page.id)
        }
        return (listed + spoken).sortedBy { it.from }
    }

    /**
     * Meetings are plans, and a plan isn't what happened. How sure it is that somebody was there starts at six in ten and
     * moves with what else is known: asleep or on the way they weren't, and in a meeting the phone mostly lies still.
     */
    fun meetings(book: Book, from: Long, to: Long, looks: Looks, sleeps: List<Episode>, trips: List<Episode>): List<Episode> {
        // The calendar is read again and again. Of each event the last version counts.
        val last = LinkedHashMap<String, Page>()
        for (page in book.read("phone.calendar", from, to).sortedBy { it.id }) last[page.entry.key?.substringBefore('#') ?: "${page.t0}"] = page
        val used = looks.all.filter { it.used }.map { it.span }.merged()
        return last.values.filter { it.t0 in from until to && it.yes("all_day") != true && it.yes("gone") != true && it.t1 - it.t0 in 5 * MIN..12 * HOUR }.sortedBy { it.t0 }.map { page ->
            val span = Span(page.t0, page.t1)
            fun share(of: List<Span>) = of.sumOf { it.shared(span) } / span.length.toDouble()
            var odds = ln(0.6 / 0.4)
            if (page.long("status") == CANCELLED) odds -= 3.0
            when (page.long("answer")) {
                ACCEPTED -> odds += 0.5
                DECLINED -> odds -= 2.5
            }
            if (share(sleeps.map { Span(it.from, it.to) }) > 0.5) odds -= 4.0
            if (share(trips.map { Span(it.from, it.to) }) > 0.5) odds -= 1.5
            if (share(looks.known) > 0.8) {
                val busy = share(used)
                odds += if (busy < 0.05) 0.7 else if (busy < 0.2) 0.2 else if (busy < 0.5) -0.6 else -1.5
            }
            val sure = 1 / (1 + exp(-odds))
            Episode(Kind.MEETING, page.t0, page.t1, sure, page.text("title"), mapOf("place" to page.text("place"), "calendar" to page.text("calendar"), "guests" to page.long("guests")).filterValues { it != null }, listOf(page.id))
        }
    }

    /** Times at the phone. Two looks with less than half a minute between them are one. */
    fun sessions(looks: Looks): List<Episode> {
        val out = ArrayList<Episode>()
        var some = ArrayList<Look>()
        fun close() {
            if (some.isEmpty()) return
            val apps = some.flatMap { it.apps }.groupBy({ it.first }, { it.second }).map { it.key to it.value.sum() / 1000 }.filter { it.second > 0 }.sortedByDescending { it.second }
            out += Episode(Kind.SESSION, some.first().from, some.last().to, 0.99, apps.firstOrNull()?.first, mapOf("seconds" to apps.take(8).map { listOf(it.first, it.second) }), some.flatMap { it.entries }.distinct())
            some = ArrayList()
        }
        for (look in looks.all) {
            if (!look.used) continue
            if (some.isNotEmpty() && look.from - some.last().to > MIN / 2) close()
            some += look
        }
        close()
        return out
    }

    private const val WALKING = 60.0

    /** So many steps a minute are moderate effort at least: Tudor-Locke and others 2018, British Journal of Sports Medicine 52, 776. */
    private const val BRISK = 100.0
    private const val OUTGOING = 2L
    private const val IN_CONVERSATION = 3L
    private const val CANCELLED = 2L
    private const val ACCEPTED = 1L
    private const val DECLINED = 2L
}

/** A day somebody had, from waking to waking. [number] is the local date it is named after, counted from 1970. [woke] is false when no waking was found, and the day begins at four. */
class Day(val number: Long, val from: Long, val to: Long, val woke: Boolean) {
    val span get() = Span(from, to)
}

object Days {
    /**
     * Cuts the time into days (E2). A day begins with the end of the long sleep that ended on its date, and is named after
     * that date. Where there was none, or none that is known, it begins at four in the morning.
     */
    fun of(sleeps: List<Episode>, zones: Zones, from: Long, to: Long): List<Day> {
        val nights = sleeps.filter { it.length >= 3 * HOUR && it.certainty >= 0.5 }
        val first = zones.day(from)
        val last = zones.day(to - 1)
        val begins = ArrayList<Day>()
        for (day in first - 1..last + 1) {
            val a = zones.time(day, 0.0)
            val b = zones.time(day + 1, 0.0)
            val night = nights.filter { it.to in a until b }.maxByOrNull { it.length }
            var t = night?.to ?: zones.time(day, 4.0)
            // Four o'clock can lie in a sleep that ends on the day before or after, or shortly after the last waking.
            if (night == null) nights.firstOrNull { t >= it.from && t < it.to }?.let { t = it.to }
            val before = begins.lastOrNull()?.from
            if (before != null && t - before < 6 * HOUR) t = before + 6 * HOUR
            begins += Day(day, t, t, night != null)
        }
        return begins.zipWithNext { x, y -> Day(x.number, x.from, y.from, x.woke) }.filter { it.to > from && it.from < to }.map { Day(it.number, max(it.from, from), min(it.to, to), it.woke) }
    }
}
