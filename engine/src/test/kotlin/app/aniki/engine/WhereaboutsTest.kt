package app.aniki.engine

import app.aniki.core.Fix
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private const val MIN = 60_000L
private const val HOUR = 60 * MIN

/** E3 for places, on people who don't exist. */
class WhereaboutsTest {
    private class Score(val right: Double, val claimed: Double, val stays: Int, val missed: Int, val made: Int, val places: Int, val found: Int, val ends: Double, val trips: Int, val mode: Double, val calls: List<Pair<Double, Boolean>>)

    private fun metres(p: Place, s: Invented.Spot) = p.metresTo(Fix(0, s.latitude, s.longitude, 0.0))

    private fun score(one: Invented, book: Book): Score {
        val found = Whereabouts.find(book, one.start, one.end)
        // Where the phone was. It is all that can be known.
        val lives = one.lives()
        fun phoneAt(t: Long): Invented.Spot? {
            val left = one.trips.lastOrNull { !it.carried && it.from <= t }
            if (left != null && one.trips.none { it.from > left.from && it.b == left.a && it.to <= t }) return left.a
            return one.stays.firstOrNull { t >= it.from && t < it.to }?.spot
        }
        // To say that it was somewhere is right when none of the places it knows is there.
        fun close(p: Place?, s: Invented.Spot) = if (p == null) found.places.none { metres(it, s) < 150 } else metres(p, s) < 150
        var right = 0
        var all = 0
        var claimed = 0
        var t = one.start
        while (t < one.end) {
            if (lives.any { t in it.started..it.alive }) {
                val spot = phoneAt(t)
                val stay = found.stays.firstOrNull { t >= it.from && t < it.to }
                all++
                if (stay != null && spot != null && close(found.place(stay), spot) || stay == null && spot == null) right++
                if (stay != null) claimed++
            }
            t += 3 * MIN
        }
        val real = one.stays.filter { it.to - it.from >= 15 * MIN && it.from > one.start && it.to < one.end && lives.any { l -> l.started < it.from && l.alive > it.to } && phoneAt((it.from + it.to) / 2) == it.spot }
        fun match(s: Invented.Stay) = found.stays.filter { close(found.place(it), s.spot) && Span(it.from, it.to).shared(Span(s.from, s.to)) > (s.to - s.from) / 2 }
        val off = real.mapNotNull { s -> match(s).minByOrNull { abs(it.from - s.from) + abs(it.to - s.to) }?.let { listOf(abs(it.from - s.from), abs(it.to - s.to)) } }.flatten()
        val calls = found.stays.map { e ->
            val m = (e.from + e.to) / 2
            e.certainty to (phoneAt(m)?.let { close(found.place(e), it) } == true)
        }
        val trips = one.trips.filter { it.carried && lives.any { l -> l.started < it.from && l.alive > it.to } }
        val modes = trips.mapNotNull { real1 ->
            found.trips.filter { Span(it.from, it.to).shared(Span(real1.from, real1.to)) > (real1.to - real1.from) / 2 }.maxByOrNull { Span(it.from, it.to).shared(Span(real1.from, real1.to)) }?.let {
                val far = Fix(0, real1.a.latitude, real1.a.longitude, 0.0).metresTo(Fix(0, real1.b.latitude, real1.b.longitude, 0.0)) > 300_000
                it.what == (if (far) "air" else if (real1.byFoot) "foot" else "wheels")
            }
        }
        return Score(
            right.toDouble() / all, claimed.toDouble() / all, real.size, real.count { match(it).isEmpty() }, calls.count { !it.second }, one.stays.map { it.spot }.distinct().size, found.places.size,
            off.map { it / MIN.toDouble() }.average(), trips.size, modes.count { it }.toDouble() / trips.size, calls,
        )
    }

    @Test
    fun howWellItDoes() {
        for (habit in Invented.Habit.entries) {
            val scores = (1..4).map { val one = Invented(it.toLong(), 42, habit); score(one, one) }
            println(
                "%-9s right %.3f (worst %.3f), missed %d of %d stays, made up %d, places %s for %s, ends off by %.1f min, %d trips, %.2f of them the right way".format(
                    habit, scores.map { it.right }.average(), scores.minOf { it.right }, scores.sumOf { it.missed }, scores.sumOf { it.stays }, scores.sumOf { it.made }, scores.map { it.found }, scores.map { it.places },
                    scores.map { it.ends }.average(), scores.sumOf { it.trips }, scores.map { it.mode }.average(),
                ),
            )
            for ((a, b) in listOf(0.0 to 0.7, 0.7 to 0.85, 0.85 to 0.95, 0.95 to 1.01)) {
                val some = scores.flatMap { it.calls }.filter { it.first >= a && it.first < b }
                print("   $a-$b: ${some.size}, said %.2f right %.2f".format(some.map { it.first }.average(), some.count { it.second } / some.size.toDouble()))
            }
            println()
        }
    }
}
