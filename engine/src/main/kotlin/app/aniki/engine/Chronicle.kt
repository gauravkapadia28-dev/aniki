package app.aniki.engine

import kotlin.math.max
import kotlin.math.min

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/**
 * What the engine makes of four weeks. [places] are the ones it found by itself in this time; [Atlas] tells which of them
 * are the same as in other chapters, and [roles] what some of them are to their owner. [settled] is false as long as the
 * days around its end aren't over. [zones] are the time offsets that held, each from its moment on.
 */
class Chapter(
    val number: Long,
    val from: Long,
    val to: Long,
    val settled: Boolean,
    val days: List<Day> = emptyList(),
    val episodes: List<Episode> = emptyList(),
    val places: List<Place> = emptyList(),
    val roles: Map<Int, Pair<Role, Double>> = emptyMap(),
    val zones: Map<Long, Int> = emptyMap(),
    val bonds: List<Bond> = emptyList(),
    /** What the numbers in it are called, so that other chapters can know them too. */
    val names: Map<String, String> = emptyMap(),
    val figures: List<Figure> = emptyList(),
    /** What the owner has called wrong. It stays among the episodes, but nothing further rests on it. */
    val wrong: Wrong = Wrong.NOTHING,
    /** How far the finished days had come by some hours, for the measures that add up. */
    val parts: List<Part> = emptyList(),
    /** What couldn't be worked out in it. */
    val trouble: List<String> = emptyList(),
    /** The course of its dates, half hour by half hour. */
    val hours: List<Hours> = emptyList(),
    /** Single readings of its days, of those kinds that something asks for. */
    val rows: List<Packed> = emptyList(),
) {
    /** The same without the figures of some [measures] and without some [gatherings]. */
    fun without(measures: Set<String>, gatherings: Set<String> = emptySet()) = if (measures.isEmpty() && gatherings.isEmpty()) this else Chapter(
        number, from, to, settled, days, episodes, places, roles, zones, bonds, names, figures.filter { it.measure !in measures }, wrong, parts.filter { it.measure !in measures }, trouble, hours,
        rows.filter { it.name !in gatherings },
    )
}

/**
 * The life in the ledger, written in chapters of four weeks.
 *
 * A chapter follows from the entries of its own time and of some days before and after it, and from nothing else. So a
 * chapter can be thrown away and written again, and comes out the same (E1). When an import brings something about last
 * spring, only the chapters of last spring are written anew.
 *
 * A chapter begins with a waking, so that no night is cut in two. Both neighbours work out where that is from the same
 * days, and agree. Nothing is written about the time before the ledger [began].
 */
class Chronicle(private val book: Book, private val began: Long, private val measures: List<Measure> = Register.own.measures, private val gathers: Gathers = Register.gathersOf(measures)) {
    private val ahead = ahead(measures, gathers)

    /** Writes chapter [number], as far as [now] allows, without its [rows] where only its numbers are wanted. */
    fun write(number: Long, now: Long, rows: Boolean = true): Chapter {
        val from = max(border(number, now), began)
        val whole = now >= nominal(number + 1) + ahead
        // As soon as the next one has begun, this one ends there, or both would tell of the same days.
        val to = if (now >= nominal(number + 1)) border(number + 1, now) else now
        if (to <= from) return Chapter(number, from, from, false)
        val a = max(nominal(number) - BEFORE, began)
        val b = min(nominal(number + 1) + ahead, now)
        val zones = Zones.of(book, a, b)
        val looks = Looks.of(book, a, b)
        val sleeps = Sleeps.find(book, a, b, zones, looks)
        val where = Whereabouts.find(book, a, b)
        val own = Span(from, to)
        val heard = Heard(book, a, b)
        val calls = Doings.calls(book, a, b, looks, heard)
        // What has a middle belongs to the chapter it lies in. A stay can last for weeks, so it is cut, and put together
        // again by whoever reads across the border.
        fun belongs(e: Episode) = (e.from + e.to) / 2 in from until to
        val short = Doings.walks(book, a, b) + Doings.workouts(book, a, b) + calls + Doings.meetings(book, a, b, looks, sleeps, where.trips) + Doings.sessions(looks)
        val episodes = (sleeps + short).filter(::belongs) + (where.stays + where.trips).mapNotNull { it.within(own) }
        val inOrder = episodes.sortedWith(compareBy({ it.from }, { it.kind }, { it.to }))
        val days = Days.of(sleeps, zones, from, to)
        val bonds = Ties.of(heard, looks, calls, Ties.devices(book, a, b), where.stays + where.trips, days, zones, own)
        val wrong = Wrong.of(book)
        val roles = Roles.of(inOrder.filterNot(wrong::holds), own, zones)
        val figures = Figures(book, zones, looks, sleeps, where.stays + where.trips + short, roles, bonds, Span(a, b), wrong, days, now, gathers, heard) { earlier(it, a, now) }
        val all = figures.of(measures, days, now)
        val told = if (rows) figures.rows() else emptyList()
        val parts = figures.parts(measures, days, now)
        // A date is told by the chapter in which its day begins, which is the next one for the date on which this one ends.
        // Only the borders decide that, so that no two chapters tell of the same date.
        val hours = figures.hours(zones.day(from)..if (to >= now) zones.day(to - 1) else zones.day(to) - 1)
        return Chapter(number, from, to, whole, days, inOrder, where.places, roles, zones.within(from, to), bonds, heard.names, all, wrong, parts, figures.trouble, hours, told)
    }

    private fun Episode.within(span: Span): Episode? = when {
        from >= span.from && to <= span.to -> this
        !Span(from, to).touches(span) -> null
        else -> Episode(kind, max(from, span.from), min(to, span.to), certainty, what, detail, entries)
    }

    private val single = HashMap<Pair<String, Long>, List<Row>>()

    /**
     * The last row of [name] that began before [t], for what holds until something else is said. Its chapter is written once more for that, and
     * only the first time somebody asks. Where nothing came in there is no need to look.
     */
    private fun earlier(name: String, t: Long, now: Long): Row? {
        val streams = gathers.reach(name).streams
        var before = t
        while (before > 0) {
            val last = streams.mapNotNull { book.back(it, before).firstOrNull()?.t0 }.maxOrNull() ?: return null
            val number = number(last)
            // The one before has the days that end in it. What began before the recorder did isn't told in any.
            if (number < number(began)) return null
            val rows = { some: Long -> Chronicle(book, began, emptyList(), gathers.asking(setOf(name))).write(some, now).rows.flatMap { it.rows } }
            if (nominal(number + 1) > t) rows(number).lastOrNull { it.at < t }?.let { return it }
            else single.getOrPut(name to number) { rows(number).takeLast(1) }.lastOrNull()?.let { return it }
            before = nominal(number)
        }
        return null
    }

    /** Where chapter [number] begins: with the first waking after four weeks have gone round. */
    private fun border(number: Long, now: Long): Long {
        val at = nominal(number)
        val a = max(at - BEFORE, began)
        val b = min(at + AFTER, now)
        if (b - a < DAY) return at
        val zones = Zones.of(book, a, b)
        val waking = Days.of(Sleeps.find(book, a, b, zones), zones, a, b).firstOrNull { it.from >= at }?.from?.takeIf { it < at + DAY + DAY / 2 }
        // Before that waking has come, the old chapter goes on.
        return waking ?: if (now < at + DAY + DAY / 2) max(at, now) else at
    }

    companion object {
        /** Goes up whenever the engine would make something else of the same ledger. Then everything is written anew. */
        const val VERSION = 7

        /** The streams that tell of a life. Where none of them says anything there is no chapter. */
        val TELLS = listOf(
            "recorder.source", "phone.screen", "phone.apps", "phone.power", "phone.steps", "phone.moves", "phone.location", "phone.network", "phone.light", "phone.near",
            "phone.audio", "phone.calls", "phone.texts", "phone.notices", "file.chat", "phone.bluetooth", "phone.calendar", "health.sleep", "health.heart_rate", "health.steps", "health.exercise",
        )

        /** All streams it reads for [measures] and for what [gathers] is asked for. What comes in through any other changes nothing here. */
        fun reads(measures: List<Measure>, gathers: Gathers = Register.gathersOf(measures)): List<String> =
            (TELLS + "recorder.pace" + BLANK + Wrong.STREAM + measures.flatMap { m -> m.ways.flatMap { it.reads } } + gathers.reads).distinct()
        val READS by lazy { reads(Register.own.measures) }

        /** What rests on which streams (T8), apart from the recorder's own word on when it was listening. */
        val USES: Map<Kind, Set<String>> = mapOf(
            Kind.SLEEP to setOf("phone.screen", "phone.apps", "phone.steps", "phone.moves", "phone.light", "phone.near", "phone.power", "health.sleep", "health.heart_rate", "health.steps"),
            Kind.STAY to setOf("phone.location", "phone.moves", "phone.network", "phone.steps"),
            Kind.TRIP to setOf("phone.location", "phone.moves", "phone.network", "phone.steps"),
            Kind.WALK to setOf("phone.steps", "health.steps"),
            Kind.WORKOUT to setOf("health.exercise"),
            Kind.CALL to setOf("phone.calls", "phone.audio", "phone.texts", "phone.notices", "file.chat", "phone.apps", "phone.screen"),
            Kind.MEETING to setOf("phone.calendar"),
            Kind.SESSION to setOf("phone.apps", "phone.screen"),
        )

        /** The same for people, groups, apps and devices. */
        val TIES: Map<Tie, Set<String>> = mapOf(
            Tie.PERSON to setOf("phone.calls", "phone.texts", "phone.notices", "file.chat"), Tie.GROUP to setOf("phone.notices", "file.chat"),
            Tie.APP to setOf("phone.apps", "phone.notices"), Tie.DEVICE to setOf("phone.bluetooth"),
        )

        const val LENGTH = 28 * DAY

        /** So long before its beginning a chapter reads, to know the habits, and so long after its end. */
        private const val BEFORE = 14 * DAY
        private const val AFTER = 2 * DAY

        /** A chapter can end a day and a half after its four weeks, and its last day may still need those that follow, two as a rule. */
        private fun ahead(measures: List<Measure>, gathers: Gathers): Long {
            val after = maxOf(gathers.after, measures.maxOfOrNull { m -> m.ways.maxOfOrNull { it.working?.ahead ?: 0 } ?: 0 } ?: 0)
            return if (after == 0) AFTER else AFTER + maxOf(after, Reading.MOST) * DAY
        }

        /** The time whose entries chapter [number] rests on, for [measures] and what [gathers] is asked for. */
        fun reach(number: Long, measures: List<Measure> = Register.own.measures, gathers: Gathers = Register.gathersOf(measures)) = Span(nominal(number) - BEFORE, nominal(number + 1) + ahead(measures, gathers))

        private fun nominal(number: Long) = number * LENGTH
        fun number(t: Long) = Math.floorDiv(t, LENGTH)
    }
}

/** A place across all chapters. */
class Site(val id: Int, var latitude: Double, var longitude: Double, val routers: MutableSet<String>, var weight: Double) {
    val place get() = Place(id, latitude, longitude, routers, 0)
}

/** The places of one chapter, and how often somebody stayed at each. */
class Sighted(val chapter: Long, val places: List<Place>, val stays: Map<Int, Int>) {
    constructor(c: Chapter) : this(c.number, c.places, c.episodes.filter { it.kind == Kind.STAY && it.what != null }.groupingBy { it.what!!.toInt() }.eachCount())
}

/**
 * Tells which places of different chapters are the same, and numbers them in the order in which they first appeared. It
 * is made anew from the first chapter on whenever one of them changes, which takes no time.
 */
class Atlas(chapters: List<Sighted>) {
    val sites = ArrayList<Site>()
    private val numbers = HashMap<Pair<Long, Int>, Int>()

    init {
        for (chapter in chapters.sortedBy { it.chapter }) {
            for (place in chapter.places) {
                val times = chapter.stays[place.id] ?: continue
                val near = sites.map { it to place.metresTo(it.place) }
                val site = near.filter { (s, d) -> d < 500 && s.routers.any { it in place.routers } }.minByOrNull { it.second }?.first
                    ?: near.filter { it.second < 110 }.minByOrNull { it.second }?.first
                    ?: Site(sites.size + 1, place.latitude, place.longitude, HashSet(), 0.0).also { sites += it }
                site.weight += times
                site.latitude += (place.latitude - site.latitude) * times / site.weight
                site.longitude += (place.longitude - site.longitude) * times / site.weight
                site.routers += place.routers
                numbers[chapter.chapter to place.id] = site.id
            }
        }
    }

    /** The places by their numbers across all chapters. */
    val places: Map<Int, Place> get() = sites.associate { it.id to it.place }

    /** The same episode of [chapter], with the numbers that its places have across all chapters. */
    fun across(chapter: Long, e: Episode): Episode = when (e.kind) {
        Kind.STAY -> Episode(e.kind, e.from, e.to, e.certainty, e.what?.toIntOrNull()?.let { site(chapter, it) }?.toString(), e.detail, e.entries)
        Kind.TRIP -> Episode(e.kind, e.from, e.to, e.certainty, e.what, e.detail.mapValues { (name, value) -> if (name == "from" || name == "to") (value as? Number)?.let { site(chapter, it.toInt()) } else value }, e.entries)
        else -> e
    }

    /** The number across all chapters of what [chapter] calls [place]. */
    fun site(chapter: Long, place: Int): Int? = numbers[chapter to place]
}

/** What a place is to somebody. */
enum class Role { HOME, WORK }

object Roles {
    /**
     * Home is where somebody spends most of their nights, whatever their hours are. Work is where they spend the most time
     * otherwise, if they go there on at least two days a week and stay for hours. The number says how sure it is.
     */
    fun of(episodes: List<Episode>, time: Span, zones: Zones): Map<Int, Pair<Role, Double>> {
        val stays = episodes.filter { it.kind == Kind.STAY && it.what != null }
        val nights = episodes.filter { it.kind == Kind.SLEEP && it.length > 3 * HOUR }.mapNotNull { night ->
            stays.maxByOrNull { Span(it.from, it.to).shared(Span(night.from, night.to)) }?.takeIf { Span(it.from, it.to).shared(Span(night.from, night.to)) > night.length / 2 }?.what?.toInt()
        }
        val out = LinkedHashMap<Int, Pair<Role, Double>>()
        val home = nights.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value >= 3 && it.value * 2 > nights.size }
        if (home != null) out[home.key] = Role.HOME to (home.value + 1.0) / (nights.size + 2.0)
        val weeks = max(time.length / (7.0 * DAY), 1.0)
        val others = stays.filter { it.what!!.toInt() != home?.key }.groupBy { it.what!!.toInt() }
        val hours = others.mapValues { (_, s) -> s.sumOf { it.length } / HOUR.toDouble() }
        val work = hours.maxByOrNull { it.value }
        if (work != null) {
            val days = others.getValue(work.key).map { zones.day(it.from) }.distinct().size
            val usual = others.getValue(work.key).map { it.length }.sorted().let { it[it.size / 2] }
            if (days >= 2 * weeks && days >= 4 && usual >= 2 * HOUR) out[work.key] = Role.WORK to min(0.95, work.value / hours.values.sum())
        }
        return out
    }
}
