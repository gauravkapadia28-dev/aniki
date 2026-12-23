package app.aniki.engine

import app.aniki.core.Fix
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private const val MIN = 60_000L
private const val HOUR = 60 * MIN

/** A place somebody has stayed at. [routers] are the Wi-Fis that belong to it. The first one ever is number 1. */
class Place(val id: Int, val latitude: Double, val longitude: Double, val routers: Set<String>, val visits: Int) {
    fun metresTo(f: Fix) = Fix(0, latitude, longitude, 0.0).metresTo(f)
    fun metresTo(other: Place) = metresTo(Fix(0, other.latitude, other.longitude, 0.0))
    override fun toString() = "place $id"
}

/** How somebody got from one place to the next. */
enum class By { FOOT, WHEELS, AIR, UNKNOWN }

/**
 * Finds out where somebody was: the places, the stays there and the trips between them, and how sure each of them is.
 *
 * The recorder asks for a position only once the phone has moved, until it rests again, so most of the time there is
 * none, and that silence is a sign too: a phone that sets off gives itself away within minutes. First the spots where
 * it came to rest are gathered into places. Then time is cut into steps of two minutes, and in each somebody is at one
 * of the places, at rest somewhere else, or on the way. Positions, the Wi-Fi, steps, signs of a move and silence each fit some of these better
 * than others, and all of it together tells how likely each was (a hidden Markov model again, see [Sleeps]).
 *
 * While the recorder was down nothing is heard, and how sure it is of somebody's place fades by itself.
 */
class Whereabouts private constructor(private val book: Book, private val from: Long, private val to: Long) {
    private val n = ((to - from + STEP - 1) / STEP).toInt()
    private fun step(t: Long) = ((t - from) / STEP).toInt()
    private fun inside(t: Long) = t in from until to
    private fun start(i: Int) = from + i * STEP

    private class Seen(val fix: Fix, val entry: Long)

    /** A Wi-Fi the phone was on. */
    private class Joined(val router: String, val from: Long, val to: Long, val entry: Long) {
        val span get() = Span(from, to)
    }

    private val fixes = ArrayList<Seen>()
    private val wifi = ArrayList<Joined>()
    private val known = book.listening("places", from, to)

    /** Every time the phone was seen to set off or to come to rest. */
    private val turns = java.util.TreeMap<Long, Boolean>()
    private val steps = Steps.of(book, from, to)

    private fun listen() {
        for (page in book.read("phone.location", from, to)) page.series.run {
            for (k in 0 until size) {
                val f = Fix(times[k], channels[0][k], channels[1][k], channels[2][k].takeIf { it > 0 } ?: 100.0)
                if (inside(f.t) && f.accuracy <= 3_000 && !f.latitude.isNaN() && !f.longitude.isNaN()) fixes += Seen(f, page.id)
            }
        }
        fixes.sortBy { it.fix.t }
        for (page in book.read("phone.moves", from, to)) if (inside(page.t0)) page.yes("moving")?.let { turns[page.t0] = it }
        val heard = book.listening("network", from, to)
        val said = book.read("phone.network", from, to)
        for ((k, page) in said.withIndex()) {
            val router = (page.text("router") ?: page.text("wifi")) ?: continue
            // A phone that lends out its connection moves about.
            if (page.text("over") != "wifi" || page.yes("metered") == true) continue
            val life = heard.firstOrNull { page.t0 >= it.from - 1_000 && page.t0 <= it.to } ?: continue
            val until = min(said.getOrNull(k + 1)?.t0 ?: to, life.to)
            if (until > page.t0) wifi += Joined(router, max(page.t0, from), min(until, to), page.id)
        }
    }

    // The places

    private class Spot {
        var weight = 0.0
        var latitude = 0.0
        var longitude = 0.0
        val fixes = ArrayList<Seen>()
        val routers = HashSet<String>()
        var rests = 0

        fun add(f: Fix) = add(f.latitude, f.longitude, 1 / max(f.accuracy, 15.0).let { it * it })

        fun add(lat: Double, lon: Double, w: Double) {
            weight += w
            latitude += (lat - latitude) * w / weight
            longitude += (lon - longitude) * w / weight
        }

        /** The middle, and how far off it may be. */
        val middle get() = Fix(0, latitude, longitude, sqrt(1 / weight))
    }

    /** Where the phone came to rest, in the order of time. */
    private fun rests(): List<Spot> {
        val out = ArrayList<Spot>()
        var spot = Spot()
        fun close(next: Long) {
            val some = spot.fixes
            if (some.isEmpty()) return
            val first = some.first().fix.t
            val last = some.last().fix.t
            // The Wi-Fi it was on here, and neither the one it had left on the way nor the one it joined further on.
            val on = wifi.filter { it.from <= last + MIN / 2 && min(it.to, next) - max(it.from, first) >= 5 * MIN && it.to > last }
            // Nothing came for a long time although somebody was listening: it rested here.
            val silent = next - last >= 20 * MIN && known.any { it.from <= last && it.to >= last + 20 * MIN } && wifi.none { it.from in last + MIN / 2..last + 20 * MIN }
            if (some.size >= 3 && last - first >= 8 * MIN || silent || on.isNotEmpty()) {
                spot.routers += on.map { it.router }
                out += spot
            }
            spot = Spot()
        }
        var stray: Seen? = null
        for (seen in fixes) {
            val f = seen.fix
            if (f.accuracy > 250) continue
            val last = spot.fixes.lastOrNull()?.fix
            val same = last == null || f.metresTo(spot.middle) <= 110 + 0.8 * f.accuracy
            if (same) {
                spot.fixes += seen
                spot.add(f)
                stray = null
                continue
            }
            // One position far off can be a slip. Two are a move.
            val before = stray
            if (before == null && f.t - last!!.t < 30 * MIN) {
                stray = seen
                continue
            }
            close(before?.fix?.t ?: f.t)
            if (before != null) {
                if (f.metresTo(before.fix) <= 110 + 0.8 * (f.accuracy + before.fix.accuracy)) {
                    spot.fixes += before
                    spot.add(before.fix)
                }
            }
            spot.fixes += seen
            spot.add(f)
            stray = null
        }
        close(to)
        return out
    }

    private fun places(): List<Place> {
        val spots = ArrayList<Spot>()
        for (rest in rests()) {
            val middle = rest.middle
            val near = spots.map { it to it.middle.metresTo(middle) }
            val same = near.filter { (s, d) -> d < 500 && s.routers.any { it in rest.routers } }.minByOrNull { it.second }?.first
                ?: near.filter { (s, d) -> d <= 100 + 1.5 * (middle.accuracy + s.middle.accuracy) }.minByOrNull { it.second }?.first
            val into = same ?: Spot().also { spots += it }
            // A long rest with many positions counts for no more than a few short ones.
            into.add(rest.latitude, rest.longitude, min(rest.weight, 1 / 225.0))
            into.routers += rest.routers
            into.rests++
        }
        return spots.mapIndexed { i, s -> Place(i + 1, s.latitude, s.longitude, s.routers, s.rests) }
    }

    // Where somebody was

    /** The logarithm of how well each place, somewhere else and being on the way fit a step, in this order. */
    private fun fit(places: List<Place>): Array<DoubleArray> {
        val other = places.size
        val way = other + 1
        val fit = Array(n) { DoubleArray(way + 1) }
        val heard = BooleanArray(n)
        for (k in known) for (i in step(k.from)..step(min(k.to, to - 1))) heard[i] = true
        val any = BooleanArray(n)
        for (seen in fixes) {
            val i = step(seen.fix.t)
            any[i] = true
            val s2 = seen.fix.accuracy * seen.fix.accuracy / 2 + 45.0 * 45.0
            for (p in places) fit[i][p.id - 1] += -min(p.metresTo(seen.fix).let { it * it } / (2 * s2), 7.0)
            // Where it rested with a good position, there is a place.
            fit[i][other] += if (seen.fix.vague) -1.2 else -3.0
            fit[i][way] += -2.0
        }
        val usual = places.map { p -> if (p.routers.isEmpty()) 0.0 else 0.93 }
        val on = arrayOfNulls<Joined>(n)
        for (j in wifi) for (i in step(j.from)..step(j.to - 1)) if (min(j.to, start(i + 1)) - max(j.from, start(i)) > STEP / 2) on[i] = j
        val listening = BooleanArray(n)
        for (k in book.listening("network", from, to)) for (i in step(k.from)..step(min(k.to, to - 1))) listening[i] = true
        val signs = java.util.TreeSet(turns.filter { it.value }.keys)
        for (i in 0 until n) {
            val joined = on[i]
            if (joined != null) {
                val owner = places.any { joined.router in it.routers }
                if (owner) {
                    for (p in places) if (joined.router !in p.routers) fit[i][p.id - 1] += -5.0
                    fit[i][other] += -5.0
                    fit[i][way] += -3.0
                } else {
                    fit[i][way] += -1.5
                }
            } else if (listening[i] && wifi.isNotEmpty()) {
                for (p in places) fit[i][p.id - 1] += ln(1 - usual[p.id - 1])
            }
            if (!heard[i]) continue
            val asking = turns.floorEntry(start(i))?.value ?: true
            val sign = signs.subSet(start(i), start(i + 1)).isNotEmpty()
            when {
                sign -> for (k in 0..other) fit[i][k] += -2.0
                any[i] -> Unit
                asking -> fit[i][way] += -0.3
                // A phone on its way says so within some minutes.
                else -> fit[i][way] += -1.6
            }
            val pace = steps.pace(start(i), start(i + 1))
            if (pace != null) when {
                pace >= 60 -> for (k in 0..other) fit[i][k] += -2.2
                pace >= 25 -> for (k in 0..other) fit[i][k] += -0.6
            }
        }
        return fit
    }

    private val zones = Zones.of(book, from, to)
    private val hour = IntArray(n) { zones.hour(start(it)).toInt().coerceIn(0, 23) }

    /** How likely somebody leaves within a step, by the hour. Few do at night. */
    private fun usual() = DoubleArray(24) { h -> STEP / ((if (h < 6) 20.0 else 3.5) * HOUR) }

    private fun learned(p: Array<DoubleArray>): DoubleArray {
        val left = DoubleArray(24)
        val there = DoubleArray(24)
        for (i in 1 until n) {
            val way = p[i].size - 1
            val a = 1 - p[i - 1][way]
            there[hour[i]] += a
            left[hour[i]] += max(0.0, a - (1 - p[i][way]))
        }
        val base = usual()
        return DoubleArray(24) { h -> ((left[h] + base[h] * DOUBT) / (there[h] + DOUBT)).coerceIn(0.0005, 0.05) }
    }

    /** How likely each state was in each step. */
    private fun posterior(fit: Array<DoubleArray>, places: List<Place>, leaves: DoubleArray): Array<DoubleArray> {
        val m = places.size + 1
        val total = places.sumOf { it.visits } + m + 1.0
        val share = DoubleArray(m) { ((places.getOrNull(it)?.visits ?: 1) + 1.0) / total }
        val arrive = STEP / (28.0 * MIN)
        val seen = Array(n) { i ->
            val top = fit[i].max()
            DoubleArray(m + 1) { exp(fit[i][it] - top) }
        }
        fun scale(v: DoubleArray) {
            val sum = v.sum()
            if (sum > 0) for (k in v.indices) v[k] /= sum
        }
        val forth = Array(n) { DoubleArray(m + 1) }
        for (k in 0..m) forth[0][k] = seen[0][k] * (if (k < m) share[k] else 0.1)
        scale(forth[0])
        for (i in 1 until n) {
            val a = forth[i - 1]
            val leave = leaves[hour[i]]
            val out = a.sum() - a[m]
            for (k in 0 until m) forth[i][k] = seen[i][k] * (a[k] * (1 - leave) + a[m] * arrive * share[k])
            forth[i][m] = seen[i][m] * (a[m] * (1 - arrive) + out * leave)
            scale(forth[i])
        }
        var back = DoubleArray(m + 1) { 1.0 }
        for (i in n - 2 downTo 0) {
            val leave = leaves[hour[i + 1]]
            val next = DoubleArray(m + 1) { seen[i + 1][it] * back[it] }
            val some = (0 until m).sumOf { share[it] * next[it] }
            back = DoubleArray(m + 1) { k -> if (k < m) next[k] * (1 - leave) + next[m] * leave else next[m] * (1 - arrive) + some * arrive }
            scale(back)
            for (k in 0..m) forth[i][k] *= back[k]
            scale(forth[i])
        }
        return forth
    }

    private class Part(val state: Int, val first: Int, var last: Int)

    private fun find(): Found {
        if (n < 5) return Found(emptyList(), emptyList(), emptyList())
        listen()
        val places = places()
        if (places.isEmpty()) return Found(emptyList(), emptyList(), emptyList())
        val way = places.size + 1
        val fit = fit(places)
        var leaves = usual()
        repeat(2) { leaves = learned(posterior(fit, places, leaves)) }
        val p = posterior(fit, places, leaves)
        val parts = ArrayList<Part>()
        for (i in 0 until n) {
            val best = p[i].indices.maxBy { p[i][it] }
            if (parts.lastOrNull()?.state == best) parts.last().last = i else parts += Part(best, i, i)
        }
        settle(parts, places)

        val stays = ArrayList<Episode>()
        val trips = ArrayList<Episode>()
        val ends = parts.zipWithNext { a, b -> border(a, b, places) }
        for ((k, part) in parts.withIndex()) {
            val a = if (k == 0) from else ends[k - 1]
            val b = if (k == parts.size - 1) to else ends[k]
            if (b <= a) continue
            fun share(state: Int) = (part.first..part.last).sumOf { p[it][state] } / (part.last - part.first + 1)
            val sure = share(part.state).coerceAtMost(0.99)
            val seen = fixes.filter { it.fix.t in a..b }
            val on = wifi.filter { it.from < b && it.to > a }
            val entries = (seen.map { it.entry } + on.map { it.entry }).distinct()
            val unheard = (b - a - known.sumOf { it.shared(Span(a, b)) }) / MIN
            if (part.state < way) {
                val place = places.getOrNull(part.state)?.takeIf { sure >= CLAIM }
                // It may be sure that somebody was at rest and not sure where.
                val rested = if (place != null) sure else (1 - share(way)).coerceAtMost(0.99)
                val maybe = if (place != null) null else places.map { listOf(it.id, share(it.id - 1)) }.filter { it[1].toDouble() > 0.1 }.sortedByDescending { it[1].toDouble() }.take(3)
                if (rested >= CLAIM) stays += Episode(Kind.STAY, a, b, rested, place?.let { "${it.id}" }, mapOf("unheard_min" to unheard, "maybe" to maybe).filterValues { it != null }, entries)
            } else if (sure >= CLAIM) {
                trips += trip(a, b, sure, places.getOrNull(parts.getOrNull(k - 1)?.state ?: -1), places.getOrNull(parts.getOrNull(k + 1)?.state ?: -1), seen.map { it.fix }, entries, unheard)
            }
        }
        return Found(places, stays, trips)
    }

    /** Takes out what is too short to be anything: a stay of some minutes on the way, a move that went nowhere. */
    private fun settle(parts: MutableList<Part>, places: List<Place>) {
        val way = places.size + 1
        fun join() {
            var k = 1
            while (k < parts.size) if (parts[k].state == parts[k - 1].state) {
                parts[k - 1].last = parts[k].last
                parts.removeAt(k)
            } else {
                k++
            }
        }
        var k = 0
        while (k < parts.size) {
            val part = parts[k]
            val before = parts.getOrNull(k - 1)
            val after = parts.getOrNull(k + 1)
            if (part.state == way && before != null && after != null && before.state == after.state && (part.last - part.first + 1) * STEP <= 20 * MIN) {
                val here = places.getOrNull(before.state)
                val far = fixes.count { it.fix.t >= start(part.first) - MIN && it.fix.t < start(part.last + 1) + MIN && here != null && here.metresTo(it.fix) > 200 + 1.5 * it.fix.accuracy }
                val walked = steps.count(start(part.first), start(part.last + 1)) ?: 0.0
                if (far == 0 && walked < 500) parts[k] = Part(before.state, part.first, part.last)
            }
            k++
        }
        join()
        k = 0
        while (k < parts.size) {
            val part = parts[k]
            if (part.state < way && (parts.getOrNull(k - 1)?.state == way || parts.getOrNull(k + 1)?.state == way)) {
                val short = (part.last - part.first + 1) * STEP < SHORTEST
                // A phone rests on a plane as well. What lies between two ends of the earth is the way.
                val flown = part.state == places.size && far(start(part.first), start(part.last + 1)) > 150_000
                if (short || flown) parts[k] = Part(way, part.first, part.last)
            }
            k++
        }
        join()
    }

    /** Metres between the last position before [a] and the first after [b]. */
    private fun far(a: Long, b: Long): Double {
        val before = fixes.lastOrNull { it.fix.t <= a }?.fix ?: return 0.0
        return fixes.firstOrNull { it.fix.t >= b }?.fix?.metresTo(before) ?: 0.0
    }

    /** When somebody left or came, better than to the step. */
    private fun border(a: Part, b: Part, places: List<Place>): Long {
        val way = places.size + 1
        val at = start(b.first)
        if (b.state == way && a.state < way) {
            // Leaving. The first position elsewhere tells how long ago it was, and the signs come somewhat late.
            val here = places.getOrNull(a.state)
            val gone = wifi.filter { here != null && it.router in here.routers && it.to in at - 12 * MIN..at + 8 * MIN }.maxOfOrNull { it.to }?.let { it - MIN }
            val sign = turns.subMap(at - 8 * MIN, at + 8 * MIN).entries.firstOrNull { it.value }?.key?.let { it - 2 * MIN }
            val away = if (here == null) emptyList() else fixes.asSequence().map { it.fix }.filter { it.t >= at - 6 * MIN && it.t < start(b.last + 1) && here.metresTo(it) > 120 + it.accuracy }.take(2).toList()
            val back = away.firstOrNull()?.let { f -> f.t - (here!!.metresTo(f) / speed(away, f, here)).toLong() * 1000 }
            val guesses = listOfNotNull(gone, sign, back)
            return (guesses.minOrNull() ?: at).coerceIn(max(start(a.first) + 1, at - 50 * MIN), start(b.last + 1) - 1)
        }
        if (a.state == way && b.state < way) {
            val there = places.getOrNull(b.state) ?: return at
            val joined = wifi.filter { it.router in there.routers && it.from in at - 10 * MIN..at + 12 * MIN }.minOfOrNull { it.from }?.let { it - MIN }
            val away = fixes.map { it.fix }.filter { it.t < at + 4 * MIN && it.t >= start(a.first) && there.metresTo(it) > 120 + it.accuracy }.takeLast(2)
            val on = away.lastOrNull()?.let { f -> f.t + (there.metresTo(f) / speed(away, f, there)).toLong() * 1000 }
            val near = fixes.firstOrNull { it.fix.t >= (away.lastOrNull()?.t ?: (at - 10 * MIN)) && there.metresTo(it.fix) <= 120 + it.fix.accuracy }?.fix?.t
            val guess = joined ?: on?.let { min(it, near ?: it) } ?: near ?: at
            return guess.coerceIn(start(a.first) + 1, start(b.last + 1) - 1)
        }
        return at
    }

    /** Metres a second between two positions on the way, or what is usual for how far it is. */
    private fun speed(two: List<Fix>, f: Fix, place: Place): Double {
        val between = if (two.size == 2) two[0].metresTo(two[1]) / ((two[1].t - two[0].t) / 1000.0).coerceAtLeast(20.0) else null
        val usual = if (place.metresTo(f) < 900) 1.4 else 7.0
        return (between ?: usual).coerceIn(1.0, 250.0)
    }

    private fun trip(a: Long, b: Long, sure: Double, before: Place?, after: Place?, seen: List<Fix>, entries: List<Long>, unheard: Long): Episode {
        val path = seen.filter { it.accuracy <= 200 }
        val ends = listOfNotNull(before?.let { Fix(a, it.latitude, it.longitude, 0.0) }) + path + listOfNotNull(after?.let { Fix(b, it.latitude, it.longitude, 0.0) })
        var metres = 0.0
        var last = ends.firstOrNull()
        for (f in ends.drop(1)) {
            val d = f.metresTo(last!!)
            // Between two positions close together the difference is mostly their error.
            if (d < 60 + (f.accuracy + last.accuracy) / 2 && f !== ends.last()) continue
            metres += d
            last = f
        }
        val seconds = max((b - a) / 1000.0, 60.0)
        val walked = steps.count(a, b)
        val speed = metres / seconds
        val by = when {
            ends.size < 2 -> By.UNKNOWN
            metres > 150_000 && speed > 45 -> By.AIR
            speed > 2.6 -> By.WHEELS
            walked != null && walked > 25 * seconds / 60 && walked > metres * 0.55 -> By.FOOT
            speed <= 1.9 && metres < 5_000 -> By.FOOT
            walked != null && walked < metres * 0.3 -> By.WHEELS
            else -> By.UNKNOWN
        }
        return Episode(Kind.TRIP, a, b, sure, by.name.lowercase(), mapOf("from" to before?.id, "to" to after?.id, "metres" to Math.round(metres), "steps" to walked?.let { Math.round(it) }, "unheard_min" to unheard), entries)
    }

    /** What came of it. A stay names its place by number in [Episode.what], if it is known where it was. */
    class Found(val places: List<Place>, val stays: List<Episode>, val trips: List<Episode>) {
        fun place(stay: Episode): Place? = stay.what?.let { places[it.toInt() - 1] }
    }

    companion object {
        private const val STEP = 2 * MIN

        /** A stay lasts at least this long. */
        private const val SHORTEST = 10 * MIN

        /** Below this nothing is claimed. */
        private const val CLAIM = 0.6

        /** What is usual counts as much as this many steps of one's own. */
        private const val DOUBT = 200.0

        fun find(book: Book, from: Long, to: Long): Found = Whereabouts(book, from, to).find()
    }
}
