package app.aniki.engine

import app.aniki.core.Doors
import app.aniki.core.Streams

private const val MIN = 60_000L
private const val DAY = 24 * 60 * MIN

/** A number for a day, how much of it was seen, and how likely it is that what it comes from happened at all. */
class Amount(val value: Double, val share: Double = 1.0, val sure: Double = 1.0)

/** Works a number for a day out of readings. Null is a gap. */
fun interface Working {
    fun of(day: WorkingDay): Amount?
}

/**
 * A [Working] and what it reads: the [streams], and how many days [before] and [after] the day it may look. `rows:uses` among the
 * streams are the rows of that gathering. [ahead] is how many days after its own it needs with all that those look at.
 */
class Reading private constructor(val streams: Set<String>, val before: Int, val after: Int, val ahead: Int, val of: Working) {
    constructor(streams: Set<String>, before: Int = 0, after: Int = 0, of: Working) : this(streams, before, after, after, of)

    init {
        require(before in 0..MOST && after in 0..MOST) { "a working looks $MOST days either way at most" }
    }

    /** The same with the streams of the gatherings that it names. */
    fun with(gathers: Gathers): Reading = if (streams.none { it.startsWith(Gathers.ROWS) }) this else gathers.reach(streams, before, after).let { Reading(streams + it.streams, before, after, it.after, of) }

    companion object {
        const val MOST = 2
    }
}

/**
 * What a [Working] can look at: a day, and what was recorded around it. Asking for something that rests on a stream the
 * working didn't name is an error, or erasing and late imports would miss it. Nothing reaches further than the days it asked for.
 * A page that straddles the edge comes whole, so numbers of a series are taken from [samples].
 */
interface WorkingDay {
    val day: Day
    val span: Span get() = day.span
    val zones: Zones

    /** The night that the day began with. */
    val night: Episode?

    /** The times at the screen that began in reach. */
    val looks: List<Look>

    fun pages(stream: String, from: Long, to: Long): List<Page>

    /** Moments and values of a column of a series, without its gaps. */
    fun samples(stream: String, field: String, from: Long, to: Long): List<Pair<Long, Double>>

    /** Those that began in reach. */
    fun episodes(kind: Kind): List<Episode>

    /** The stays at a place of this [role] that touch the reach. A stay can have begun long before. */
    fun stays(role: Role): List<Episode>

    fun steps(from: Long, to: Long): Double?
    fun listening(source: String): List<Span>

    /** When something that came through [stream] would have been noticed. */
    fun heard(stream: String): List<Span>

    /** The steps that the watch counted, or null where nobody was wearing it for most of that time. */
    fun watched(from: Long, to: Long): Double?

    /** The rows of a gathering or a stream on the days in reach, by their dates. One of which too little was heard isn't there. */
    fun rows(name: String): Map<Long, List<Row>>

    /** The last row at [at] or before it, however long ago that was. */
    fun stateAt(name: String, at: Long): Row?

    /** The apps that there were by the end of the reach, by the names of their packages. */
    val apps: Map<String, App>

    /** Whether an entry tells of this day: by its date where it is about a whole date, and else by its beginning. */
    fun tells(page: Page): Boolean

    /** The number of whoever an entry is about, as [Bond.number] has it. */
    fun person(page: Page): Double?
}

/** What a [WorkingDay] can ask that only the chapter around it knows. */
class Chaptered(
    /** The days of the chapter itself. */ val days: List<Day>, /** Those before and after them as well. */ val wide: () -> List<Day>, val now: Long, val gathers: Gathers, val people: Heard?,
    /** The night that a day began with. */ val night: (Day) -> Episode?, /** The date that an entry is told of, or null where its hour decides. */ val dated: (Page) -> Long?, val counted: () -> Steps,
    /** The last row of a gathering before all that is read here. */ val earlier: (String) -> Row? = { null },
)

/** What the [WorkingDay]s of one chapter share, so that nothing is read twice. [current] gives the entries of a stream in their last versions. */
class Around(
    private val book: Book, private val read: Span, private val zones: Zones, private val screen: Looks, private val sleeps: List<Episode>, private val others: List<Episode>,
    private val roles: Map<Int, Pair<Role, Double>>, private val current: (String) -> List<Page>, private val chapter: Chaptered,
) {
    private val pages = HashMap<String, List<Page>>()
    private val series = HashMap<Pair<String, String>, List<Pair<Long, Double>>>()
    private val heard = HashMap<String, List<Span>>()

    fun day(day: Day, reading: Reading): WorkingDay = One(day, reading.streams, reading.before, reading.after)

    private fun all(stream: String) = pages.getOrPut(stream) { current(stream) }

    private fun column(stream: String, field: String) = series.getOrPut(stream to field) {
        val i = Streams[stream].columns.indexOfFirst { it.name == field }
        require(i >= 0) { "$stream has no column \"$field\"" }
        all(stream).flatMap { page -> page.series.run { (0 until size).mapNotNull { k -> channels[i][k].takeIf { it.isFinite() }?.let { times[k] to it } } } }.sortedBy { it.first }
    }

    // What several days ask for

    private class Gathered(val rows: List<Row>, val heard: Boolean)

    private val gathered = HashMap<Pair<String, Long>, Gathered?>()
    private val broke = LinkedHashSet<String>()

    /** The gatherings that failed on some day. */
    val trouble: Set<String> get() = broke
    private val byDate by lazy { chapter.wide().associateBy { it.number } + chapter.days.associateBy { it.number } }

    private fun gathering(name: String) = requireNotNull(chapter.gathers.find(name)) { "nothing gathers \"$name\"" }

    private fun gather(name: String, date: Long): Gathered? = gathered.getOrPut(name to date) {
        val day = byDate[date] ?: return@getOrPut null
        if (day.to <= day.from) return@getOrPut null
        val one = gathering(name)
        val rows = try {
            one.of(One(day, one.streams + chapter.gathers.reach(one.streams).streams, one.before, one.after)).sortedBy { it.at }
        } catch (e: Exception) {
            broke += name
            return@getOrPut null
        } catch (e: StackOverflowError) {
            broke += name
            return@getOrPut null
        }
        val own = one.seen.flatMap { s -> if (s.startsWith(Gathers.ROWS)) chapter.gathers.reach(setOf(s)).streams else listOf(s) }
        val spans = own.flatMap(::hears).merged()
        // What is kept elsewhere is there in full, also when it was read days later. Only that nothing is there may be the recorder's fault.
        val late = rows.isNotEmpty() && own.all { s -> KEPT.any(s::startsWith) && s !in WORN }
        Gathered(rows, late || spans.sumOf { it.shared(day.span) } * 2 >= day.span.length)
    }

    /** The rows of [name] on the days of the chapter, as they are kept. A day of which nothing is known has none. */
    fun packed(name: String): List<Packed> = chapter.days.mapNotNull { day ->
        gather(name, day.number)?.takeIf { it.rows.isNotEmpty() || it.heard && day.to < chapter.now }?.let { Packed(name, day.number, it.heard && day.to < chapter.now, RowCodec.write(it.rows)) }
    }

    /** The watch is worn where it counts beats. */
    private val worn by lazy {
        val beats = HashSet<Long>()
        for (page in all("health.heart_rate")) for (row in page.rows("samples")) if (row[1] is Number) beats += page.t0 + (row[0] as Number).toLong()
        beats.map { Span(it - 10 * MIN, it + 10 * MIN) }.merged()
    }

    /** What the watch counted, by the app that has the most to say on each date. What was counted over a long time can't be placed. */
    private val strides by lazy {
        all("health.steps").filter { it.t1 - it.t0 <= 20 * MIN && it.long("count") != null }.groupBy { zones.day(it.t0) }.mapValues { (_, some) ->
            some.groupBy { it.text("app").orEmpty() }.toSortedMap().values.maxBy { it.size }.sortedBy { it.t0 }
        }
    }

    private fun hears(stream: String): List<Span> = hearing.getOrPut(stream) {
        when {
            stream == "phone.screen" || stream == "phone.apps" -> screen.known
            stream == "phone.steps" -> chapter.counted().known
            stream == "health.heart_rate" || stream == "health.steps" -> worn
            stream.startsWith("recorder.") -> book.lives().map { Span(it.started, it.alive) }.merged()
            else -> Doors.all.filter { d -> d.brings.any { if (it.endsWith("*")) stream.startsWith(it.dropLast(1)) else it == stream } }.map { it.source }.distinct().let { sources ->
                // What was added from a file, or said in the app, came through no door. Nobody has to listen for it.
                if (sources.isEmpty()) listOf(read) else sources.flatMap { book.listening(it, read.from, read.to) }.merged()
            }
        }
    }
    private val hearing = HashMap<String, List<Span>>()

    /** The last entry of each stream before the time that is read. It is looked up once. */
    private val earlier = HashMap<String, Page?>()

    private val apps by lazy { book.read("phone.installed", 0, Long.MAX_VALUE / 2) }

    private inner class One(override val day: Day, private val streams: Set<String>, private val before: Int, private val after: Int) : WorkingDay {
        private val reach = Span(day.from - before * DAY, day.to + after * DAY)
        override val zones get() = this@Around.zones

        private fun named(vararg streams: String) = named(streams.asList())
        private fun named(some: Collection<String>) = require(streams.containsAll(some)) { "it didn't name ${some.first { it !in streams }}" }

        private fun begun(t: Long) = t >= reach.from && t < reach.to
        private fun Episode.cut() = if (to <= reach.to) this else Episode(kind, from, reach.to, certainty, what, detail, entries)

        override val night: Episode? get() {
            named(Chronicle.USES.getValue(Kind.SLEEP))
            return chapter.night(day)
        }

        override val looks: List<Look> get() {
            named("phone.apps", "phone.screen")
            return screen.all.filter { begun(it.from) }
        }

        override fun pages(stream: String, from: Long, to: Long): List<Page> {
            named(stream)
            val a = maxOf(from, reach.from)
            val b = minOf(to, reach.to)
            return all(stream).filter { it.t0 < b && (it.t1 > a || it.t0 >= a) }
        }

        override fun samples(stream: String, field: String, from: Long, to: Long): List<Pair<Long, Double>> {
            named(stream)
            val some = column(stream, field)
            fun first(t: Long) = some.binarySearch { if (it.first < t) -1 else 1 }.let { -it - 1 }
            val a = first(maxOf(from, reach.from))
            return some.subList(a, maxOf(a, first(minOf(to, reach.to))))
        }

        override fun episodes(kind: Kind): List<Episode> {
            named(Chronicle.USES.getValue(kind))
            return (if (kind == Kind.SLEEP) sleeps else others).filter { it.kind == kind && it.certainty >= 0.5 && begun(it.from) }.map { it.cut() }
        }

        override fun stays(role: Role): List<Episode> {
            named(Chronicle.USES.getValue(Kind.STAY))
            return others.filter { it.kind == Kind.STAY && roles[it.what?.toIntOrNull()]?.first == role && Span(it.from, it.to).touches(reach) }.map { it.cut() }
        }

        override fun steps(from: Long, to: Long): Double? {
            named("phone.steps")
            val a = maxOf(from, reach.from)
            val b = minOf(to, reach.to)
            return if (a < b) chapter.counted().count(a, b) else null
        }

        override fun listening(source: String): List<Span> = heard.getOrPut(source) { book.listening(source, read.from, read.to) }
            .cut()

        private fun List<Span>.cut() = filter { it.touches(reach) }.map { Span(maxOf(it.from, reach.from), minOf(it.to, reach.to)) }

        override fun heard(stream: String): List<Span> {
            named(stream)
            return hears(stream).cut()
        }

        override fun watched(from: Long, to: Long): Double? {
            named("health.steps", "health.heart_rate")
            val span = Span(maxOf(from, reach.from), minOf(to, reach.to))
            if (span.length <= 0) return null
            var all = 0.0
            for (date in zones.day(span.from)..zones.day(span.to)) for (page in strides[date].orEmpty()) {
                if (page.t0 >= span.to) break
                val count = page.long("count")!!.toDouble()
                if (page.t1 == page.t0) { if (page.t0 >= span.from) all += count } else all += count * Span(page.t0, page.t1).shared(span) / (page.t1 - page.t0)
            }
            // A watch that counts beats and no steps doesn't say that there were none.
            return if (all > 0 || zones.day(span.from) in strides && worn.around(span).sumOf { it.shared(span) } * 2 >= span.length) all else null
        }

        /** Those of many spans that don't overlap which can touch [span]. */
        private fun List<Span>.around(span: Span) = subList(binarySearch { if (it.to < span.from) -1 else 1 }.let { -it - 1 }, size).asSequence().takeWhile { it.from < span.to }

        override fun rows(name: String): Map<Long, List<Row>> {
            named(Gathers.ROWS + name)
            val out = LinkedHashMap<Long, List<Row>>()
            for (date in day.number - before..day.number + after) gather(name, date)?.takeIf { it.heard }?.let { out[date] = it.rows }
            return out
        }

        override fun stateAt(name: String, at: Long): Row? {
            named(Gathers.ROWS + name)
            val until = minOf(at, reach.to)
            val one = gathering(name)
            val each = one.each ?: return (day.number + after downTo (byDate.keys.minOrNull() ?: day.number)).firstNotNullOfOrNull { date -> gather(name, date)?.rows?.lastOrNull { it.at <= until } } ?: chapter.earlier(name)
            val stream = one.streams.single()
            val page = all(stream).filter { it.t0 <= until }.maxWithOrNull(compareBy({ it.t0 }, { it.id })) ?: earlier.getOrPut(stream) { book.standing(stream, read.from).firstOrNull() }
            return page?.let { each(this, it).lastOrNull { row -> row.at <= until } }
        }

        override val apps: Map<String, App> get() {
            named("phone.installed")
            return Rows.apps(this@Around.apps, reach.to)
        }

        override fun tells(page: Page): Boolean = chapter.dated(page)?.let { it == day.number } ?: (page.t0 >= day.from && page.t0 < day.to)

        override fun person(page: Page): Double? {
            val people = chapter.people ?: return null
            fun named(who: String?) = who?.let { people.who(it.takeIf { !Numbers.isOne(it) }, it) ?: it }
            return when (page.entry.stream) {
                "phone.calls" -> people.who(page.text("name"), page.text("number"))
                "phone.texts" -> people.who(null, page.text("number"))
                // The owner's own lines to a group are to nobody in particular.
                "phone.notices" -> named(if (page.yes("own") == true) people.partner(page).takeIf { page.text("chat") == null } else page.text("from"))
                "file.chat" -> named(if (page.text("chat") != null) page.text("from") else page.text("with"))
                else -> null
            }?.let(::numberOf)
        }
    }

    private companion object {
        /** What a watch says for as long as somebody wears it. */
        val WORN = setOf("health.heart_rate", "health.steps")

        /** What other apps keep, and what is read from them later. */
        val KEPT = listOf(Streams.HEALTH, "samsung.", Streams.GUNA, Streams.FILE, Streams.SAID, "phone.calls", "phone.texts", "phone.calendar", "phone.photos", "phone.installed", "world.")
    }
}
