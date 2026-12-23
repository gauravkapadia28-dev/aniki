package app.aniki.engine

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val HOUR = 3_600_000L
private const val EARTH = 6_371.0

/**
 * What the places of some weeks say together: how regular they are, how many are familiar, how far apart they lie and how
 * evenly time is spread over them. The first measure that an entry reads tells on which days it was known where somebody
 * was. Hours of which that isn't known count for nothing, and neither do stays at a place that couldn't be told.
 */
object Haunts {
    val computes = mapOf(
        "regular_places" to Computation(::regular), "familiar_places" to Computation(::familiar), "reach" to Computation(::reach), "evenness" to Computation(::evenness),
    )

    private class At(val place: Int, val from: Long, val to: Long)

    /** The stays at known places in the order of time. One that goes on beyond the end of a chapter is a single one again. */
    private fun stays(work: Work): List<At> {
        val out = ArrayList<At>()
        for (e in work.known.episodes(Kind.STAY).sortedBy { it.from }) {
            val place = e.what?.toIntOrNull() ?: continue
            val last = out.lastOrNull()
            if (last != null && last.place == place && e.from <= last.to) out[out.size - 1] = At(place, last.from, maxOf(last.to, e.to)) else out += At(place, e.from, e.to)
        }
        return out
    }

    /** The valid days of the last [over], and when they were. */
    private fun last(work: Work, over: Int): List<Span> {
        val end = work.first.last().day
        val some = work.only(work.first.filter { it.day > end - over })
        if (some.size < work.method.days) throw NotYet(work.method.days - some.size)
        val valid = some.map { it.day }.toSet()
        return work.known.days.filter { it.number in valid }.map { it.span }.merged().ifEmpty { throw NotYet(1) }
    }

    private fun List<At>.hours(within: List<Span>): Map<Int, Double> =
        flatMap { s -> within.map { s.place to it.shared(Span(s.from, s.to)) / HOUR.toDouble() } }.filter { it.second > 0 }.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }.toSortedMap()

    private fun number(work: Work, name: String) = requireNotNull(work.method.yardstick?.numbers?.get(name)) { "its yardstick has no \"$name\"" }

    /**
     * In how many hours of 100 somebody is at the place where they are most often in that hour of that weekday, after Song
     * and others, 2010. An hour belongs to the place that took most of it, and one on the way to none.
     */
    private fun regular(work: Work): Map<String, Any?> {
        val within = last(work, work.method.number("over", 91.0).toInt())
        val stays = stays(work)
        val ways = work.known.episodes(Kind.TRIP).sortedBy { it.from }
        val zones = work.known.zones
        val seen = HashMap<Int, ArrayList<Int>>()
        var s = 0
        var w = 0
        for (date in zones.day(within.first().from)..zones.day(within.last().to)) {
            work.go()
            for (h in 0 until 24) {
                val hour = zones.time(date, h.toDouble()).let { Span(it, it + HOUR) }
                if (within.none { it.from <= hour.from && it.to >= hour.to }) continue
                while (s < stays.size && stays[s].to <= hour.from) s++
                while (w < ways.size && ways[w].to <= hour.from) w++
                val at = HashMap<Int, Long>()
                for (k in s until stays.size) if (stays[k].from < hour.to) at.merge(stays[k].place, hour.shared(Span(stays[k].from, stays[k].to)), Long::plus) else break
                for (k in w until ways.size) if (ways[k].from < hour.to) at.merge(ON_THE_WAY, hour.shared(Span(ways[k].from, ways[k].to)), Long::plus) else break
                val most = at.entries.sortedBy { it.key }.maxByOrNull { it.value } ?: continue
                if (at.values.sum() * 2 >= HOUR) seen.getOrPut(Rhythms.weekday(date) * 24 + h) { ArrayList() } += most.key
            }
        }
        // An hour that was seen once is always at its most frequent place.
        val told = seen.filterValues { it.size >= FEW }
        if (told.size < 24 * 7 * 3 / 4) throw NotYet(7)
        fun kept(some: Collection<List<Int>>) = some.sumOf { at -> at.filter { it != ON_THE_WAY }.groupingBy { it }.eachCount().values.maxOrNull() ?: 0 } * 100.0 / some.sumOf { it.size }
        val own = kept(told.values)
        val others = number(work, "regular_in_100")
        val byHour = (0 until 24).mapNotNull { h -> told.filterKeys { it % 24 == h }.values.takeIf { it.isNotEmpty() }?.let { h to kept(it) } }
        return mapOf(
            "in_words" to "In ${own.roundToInt()} of 100 hours you are where you usually are at that hour of that weekday. Among the people of the study it was ${others.roundToInt()}",
            "regular_in_100" to own, "others_in_100" to others, "most_regular_from" to byHour.maxBy { it.second }.first, "least_regular_from" to byHour.minBy { it.second }.first, "days" to work.first.size,
        )
    }

    /** How many places somebody keeps going back to, after Alessandretti and others, 2018: visited twice or more in twenty weeks, and for more than ten minutes a week. */
    private fun familiar(work: Work): Map<String, Any?> {
        val end = work.first.last().day
        val lacking = WEEKS * 7 - (end - work.first.first().day + 1)
        if (lacking > 0) throw NotYet(lacking.toInt())
        val within = last(work, WEEKS * 7)
        val span = Span(within.first().from, within.last().to)
        val all = stays(work)
        val some = all.filter { span.touches(Span(it.from, it.to)) }.groupBy { it.place }
        val familiar = some.count { (_, visits) -> visits.size >= 2 && visits.sumOf { span.shared(Span(it.from, it.to)) } > WEEKS * HOUR / 6 }
        val month = work.known.days.first { it.number > end - 28 }.from
        val new = all.groupBy { it.place }.count { (_, visits) -> visits.first().from >= month }
        val others = number(work, "familiar")
        return mapOf(
            "in_words" to "There are $familiar places that you keep going back to. Among the people of the study it was about ${others.roundToInt()}, and that number hardly changed while the places did",
            "familiar" to familiar, "others" to others, "places" to some.size, "new_in_four_weeks" to new, "days" to work.rests.values.first().size,
        )
    }

    /**
     * The typical distance from the middle of all places, each weighed by the time spent there: the radius of gyration of
     * González and others, 2008. How many people had a smaller one follows from the curve that they laid through theirs.
     */
    private fun reach(work: Work): Map<String, Any?> {
        val within = last(work, work.method.number("over", 182.0).toInt())
        val places = work.known.places
        val hours = stays(work).hours(within).filterKeys { it in places }
        if (hours.isEmpty()) throw NotYet(1)
        val total = hours.values.sum()
        // On the ball itself, so that it holds across any meridian.
        val points = hours.map { (place, h) -> places.getValue(place).let { p -> Math.toRadians(p.latitude) to Math.toRadians(p.longitude) }.let { (a, b) -> doubleArrayOf(cos(a) * cos(b), cos(a) * sin(b), sin(a)) } to h / total }
        val middle = DoubleArray(3) { i -> points.sumOf { (p, share) -> p[i] * share } }
        val own = EARTH * sqrt(points.sumOf { (p, share) -> share * (0 until 3).sumOf { (p[it] - middle[it]).pow(2) } })
        val smaller = (100 * smaller(own, number(work, "begins_km"), number(work, "falls"), number(work, "ends_km"))).roundToInt().coerceIn(1, 99)
        return mapOf(
            "in_words" to "Your places lie about ${say(own)} km around their middle, counted by the time you spend there. Of 100 people in the study, about $smaller had theirs closer together",
            "radius_km" to own, "closer_in_100" to smaller, "places" to hours.size, "days" to work.rests.values.first().size,
        )
    }

    /** The share of people with a radius below [r]: the area under (r + begins)^-falls · exp(-r / ends). */
    internal fun smaller(r: Double, begins: Double, falls: Double, ends: Double): Double {
        // In steps that grow with the distance, because most of it lies near.
        fun area(to: Double): Double = ln(1 + to / begins).let { u -> (0 until 2_000).sumOf { i -> (begins * exp((i + 0.5) * u / 2_000)).let { x -> x.pow(1 - falls) * exp(-(x - begins) / ends) } } * u / 2_000 }
        return area(r) / area(40 * ends)
    }

    /**
     * How evenly time is spread over the places of two weeks, from 0 for a single one to 1 for all alike: the normalised
     * entropy of Saeb and others, 2015. It stands beside the same number for the two-week stretches before.
     */
    private fun evenness(work: Work): Map<String, Any?> {
        val end = work.first.last().day
        val stays = stays(work)
        val spans = work.known.days.associate { it.number to it.span }
        val valid = work.first.map { it.day }.filter { it > end - 14 * STRETCHES }.groupBy { (end - it) / 14 }
        if (valid.getValue(0).size < work.method.days) throw NotYet(work.method.days - valid.getValue(0).size)
        val told = valid.toSortedMap().filterValues { it.size >= work.method.days }.mapValues { (_, days) -> even(stays.hours(days.mapNotNull(spans::get).merged()).values) }.filterValues { it != null }
        work.only(work.first.filter { (end - it.day) / 14 in told })
        val now = told[0L] ?: throw NotYet(1)
        val before = told.filterKeys { it > 0 }.values.map { it!! }
        val out = linkedMapOf<String, Any?>("now" to now, "days" to work.rests.values.first().size)
        if (before.size < 3) return out + ("in_words" to "Spread over your places, your time comes to ${say(now, 2)} for the last two weeks, where 0 is a single place and 1 is all of them alike. After some more weeks it says whether that is usual for you")
        val low = before.min()
        val high = before.max()
        val how = if (now < low) "less evenly than in any of the ${before.size} stretches before" else if (now > high) "more evenly than in any of the ${before.size} stretches before" else "about as usual for you"
        return out + mapOf("in_words" to "In the last two weeks your time was spread over your places $how: ${say(now, 2)}, where 0 is a single place and 1 is all of them alike", "usual" to before.median(), "lowest" to low, "highest" to high, "stretches" to before.size)
    }

    internal fun even(hours: Collection<Double>): Double? = when (hours.size) {
        0 -> null
        1 -> 0.0
        else -> hours.sum().let { all -> -hours.sumOf { it / all * ln(it / all) } } / ln(hours.size.toDouble())
    }

    private fun say(x: Double, digits: Int = 1) = String.format(java.util.Locale.ROOT, "%.${digits}f", x)

    private const val ON_THE_WAY = -1

    /** So often an hour of the week has to have been seen. */
    private const val FEW = 4
    private const val WEEKS = 20
    private const val STRETCHES = 7
}
