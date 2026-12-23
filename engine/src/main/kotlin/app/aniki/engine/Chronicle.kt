package app.aniki.engine

import kotlin.math.max
import kotlin.math.min

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/**
 * What the engine makes of four weeks. [places] are the ones it found by itself in this time; [Atlas] tells which of them
 * are the same as in other chapters. [settled] is false as long as the days around its end aren't over.
 */
class Chapter(val number: Long, val from: Long, val to: Long, val settled: Boolean, val days: List<Day>, val episodes: List<Episode>, val places: List<Place>)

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
class Chronicle(private val book: Book, private val began: Long) {
    /** The time whose entries chapter [number] rests on. */
    fun reach(number: Long) = Span(nominal(number) - BEFORE, nominal(number + 1) + AFTER)

    /** Writes chapter [number], as far as [now] allows. */
    fun write(number: Long, now: Long): Chapter {
        val from = max(border(number, now), began)
        val whole = now >= nominal(number + 1) + AFTER
        val to = if (whole) border(number + 1, now) else min(now, nominal(number + 1) + AFTER)
        if (to <= from) return Chapter(number, from, from, false, emptyList(), emptyList(), emptyList())
        val a = max(nominal(number) - BEFORE, began)
        val b = min(nominal(number + 1) + AFTER, now)
        val zones = Zones.of(book, a, b)
        val looks = Looks.of(book, a, b)
        val sleeps = Sleeps.find(book, a, b, zones, looks)
        val where = Whereabouts.find(book, a, b)
        val own = Span(from, to)
        // What has a middle belongs to the chapter it lies in. A stay can last for weeks, so it is cut, and put together
        // again by whoever reads across the border.
        fun belongs(e: Episode) = (e.from + e.to) / 2 in from until to
        val episodes = sleeps.filter(::belongs) + (where.stays + where.trips).mapNotNull { it.within(own) } +
            (Doings.walks(book, a, b) + Doings.workouts(book, a, b) + Doings.calls(book, a, b, looks) + Doings.meetings(book, a, b, looks, sleeps, where.trips) + Doings.sessions(looks)).filter(::belongs)
        return Chapter(number, from, to, whole, Days.of(sleeps, zones, from, to), episodes.sortedWith(compareBy({ it.from }, { it.kind }, { it.to })), where.places)
    }

    private fun Episode.within(span: Span): Episode? = when {
        from >= span.from && to <= span.to -> this
        !Span(from, to).touches(span) -> null
        else -> Episode(kind, max(from, span.from), min(to, span.to), certainty, what, detail, entries)
    }

    /** Where chapter [number] begins: with the first waking after four weeks have gone round. */
    private fun border(number: Long, now: Long): Long {
        val at = nominal(number)
        val a = max(at - BEFORE, began)
        val b = min(at + AFTER, now)
        if (b - a < DAY) return at
        val zones = Zones.of(book, a, b)
        return Days.of(Sleeps.find(book, a, b, zones), zones, a, b).firstOrNull { it.from >= at }?.from?.takeIf { it < at + DAY + DAY / 2 } ?: at
    }

    companion object {
        const val LENGTH = 28 * DAY

        /** So long before its beginning a chapter reads, to know the habits, and so long after its end. */
        private const val BEFORE = 14 * DAY
        private const val AFTER = 2 * DAY

        private fun nominal(number: Long) = number * LENGTH
        fun number(t: Long) = Math.floorDiv(t, LENGTH)
    }
}

/** A place across all chapters. */
class Site(val id: Int, var latitude: Double, var longitude: Double, val routers: MutableSet<String>, var weight: Double) {
    val place get() = Place(id, latitude, longitude, routers, 0)
}

/**
 * Tells which places of different chapters are the same, and numbers them in the order in which they first appeared. It
 * is made anew from the first chapter on whenever one of them changes, which takes no time.
 */
class Atlas(chapters: List<Chapter>) {
    val sites = ArrayList<Site>()
    private val numbers = HashMap<Pair<Long, Int>, Int>()

    init {
        for (chapter in chapters.sortedBy { it.number }) {
            val stays = chapter.episodes.filter { it.kind == Kind.STAY && it.what != null }.groupingBy { it.what!!.toInt() }.eachCount()
            for (place in chapter.places) {
                val times = stays[place.id] ?: continue
                val near = sites.map { it to place.metresTo(it.place) }
                val site = near.filter { (s, d) -> d < 500 && s.routers.any { it in place.routers } }.minByOrNull { it.second }?.first
                    ?: near.filter { it.second < 110 }.minByOrNull { it.second }?.first
                    ?: Site(sites.size + 1, place.latitude, place.longitude, HashSet(), 0.0).also { sites += it }
                site.weight += times
                site.latitude += (place.latitude - site.latitude) * times / site.weight
                site.longitude += (place.longitude - site.longitude) * times / site.weight
                site.routers += place.routers
                numbers[chapter.number to place.id] = site.id
            }
        }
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
    fun of(chapter: Chapter, zones: Zones): Map<Int, Pair<Role, Double>> {
        val stays = chapter.episodes.filter { it.kind == Kind.STAY && it.what != null }
        val nights = chapter.episodes.filter { it.kind == Kind.SLEEP && it.length > 3 * HOUR }.mapNotNull { night ->
            stays.maxByOrNull { Span(it.from, it.to).shared(Span(night.from, night.to)) }?.takeIf { Span(it.from, it.to).shared(Span(night.from, night.to)) > night.length / 2 }?.what?.toInt()
        }
        val out = LinkedHashMap<Int, Pair<Role, Double>>()
        val home = nights.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value >= 3 && it.value * 2 > nights.size }
        if (home != null) out[home.key] = Role.HOME to (home.value + 1.0) / (nights.size + 2.0)
        val weeks = max((chapter.to - chapter.from) / (7.0 * DAY), 1.0)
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
