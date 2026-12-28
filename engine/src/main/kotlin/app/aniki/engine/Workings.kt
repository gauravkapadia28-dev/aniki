package app.aniki.engine

import app.aniki.core.Streams

private const val DAY = 24 * 3_600_000L

/** A number for a day, how much of it was seen, and how likely it is that what it comes from happened at all. */
class Amount(val value: Double, val share: Double = 1.0, val sure: Double = 1.0)

/** Works a number for a day out of readings. Null is a gap. */
fun interface Working {
    fun of(day: WorkingDay): Amount?
}

/** A [Working] and what it reads: the [streams], and how many days [before] and [after] the day it may look. */
class Reading(val streams: Set<String>, val before: Int = 0, val after: Int = 0, val of: Working) {
    init {
        require(before in 0..MOST && after in 0..MOST) { "a working looks $MOST days either way at most" }
    }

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
}

/** What the [WorkingDay]s of one chapter share, so that nothing is read twice. [current] gives the entries of a stream in their last versions. */
class Around(
    private val book: Book, private val read: Span, private val zones: Zones, private val screen: Looks, private val sleeps: List<Episode>, private val others: List<Episode>,
    private val roles: Map<Int, Pair<Role, Double>>, private val current: (String) -> List<Page>, private val counted: () -> Steps,
) {
    private val pages = HashMap<String, List<Page>>()
    private val series = HashMap<Pair<String, String>, List<Pair<Long, Double>>>()
    private val heard = HashMap<String, List<Span>>()

    fun day(day: Day, night: Episode?, reading: Reading): WorkingDay = One(day, night, reading)

    private fun all(stream: String) = pages.getOrPut(stream) { current(stream) }

    private fun column(stream: String, field: String) = series.getOrPut(stream to field) {
        val i = Streams[stream].columns.indexOfFirst { it.name == field }
        require(i >= 0) { "$stream has no column \"$field\"" }
        all(stream).flatMap { page -> page.series.run { (0 until size).mapNotNull { k -> channels[i][k].takeIf { it.isFinite() }?.let { times[k] to it } } } }.sortedBy { it.first }
    }

    private inner class One(override val day: Day, private val slept: Episode?, private val reading: Reading) : WorkingDay {
        private val reach = Span(day.from - reading.before * DAY, day.to + reading.after * DAY)
        override val zones get() = this@Around.zones

        private fun named(vararg streams: String) = named(streams.asList())
        private fun named(streams: Collection<String>) = require(reading.streams.containsAll(streams)) { "it didn't name ${streams.first { it !in reading.streams }}" }

        private fun begun(t: Long) = t >= reach.from && t < reach.to
        private fun Episode.cut() = if (to <= reach.to) this else Episode(kind, from, reach.to, certainty, what, detail, entries)

        override val night: Episode? get() {
            named(Chronicle.USES.getValue(Kind.SLEEP))
            return slept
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
            return if (a < b) counted().count(a, b) else null
        }

        override fun listening(source: String): List<Span> = heard.getOrPut(source) { book.listening(source, read.from, read.to) }
            .filter { it.touches(reach) }.map { Span(maxOf(it.from, reach.from), minOf(it.to, reach.to)) }
    }
}
