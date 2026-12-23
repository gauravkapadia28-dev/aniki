package app.aniki.engine

import app.aniki.core.Fix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private const val MIN = 60_000L
private const val HOUR = 60 * MIN

/** E3 for places, on people who don't exist. */
class WhereaboutsTest {
    /** [named] is the share of the time at which it said the right place, or rightly that somebody was on the way. [right] also counts where it only said that they were at rest. */
    private class Score(val right: Double, val named: Double, val stays: Int, val missed: Int, val made: Int, val places: Int, val found: Int, val ends: Double, val trips: Int, val mode: Double, val calls: List<Pair<Double, Boolean>>)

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
        // To say that it was at rest somewhere is right wherever it rested.
        fun close(p: Place?, s: Invented.Spot) = p == null || metres(p, s) < 150
        var right = 0
        var all = 0
        var named = 0
        var t = one.start
        while (t < one.end) {
            if (lives.any { t in it.started..it.alive }) {
                val spot = phoneAt(t)
                val stay = found.stays.firstOrNull { t >= it.from && t < it.to }
                all++
                if (stay != null && spot != null && close(found.place(stay), spot) || stay == null && spot == null) {
                    right++
                    if (stay == null || stay.what != null || found.places.none { metres(it, spot!!) < 150 }) named++
                }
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
            right.toDouble() / all, named.toDouble() / all, real.size, real.count { match(it).isEmpty() }, calls.count { !it.second }, one.stays.map { it.spot }.distinct().size, found.places.size,
            off.map { it / MIN.toDouble() }.average(), trips.size, modes.count { it }.toDouble() / trips.size, calls,
        )
    }

    private fun tried(title: String, seeds: IntRange, worst: Double, usual: Double, ends: Double = 6.0, book: (Invented) -> Book = { it }): List<Score> {
        val all = ArrayList<Score>()
        for (habit in Invented.Habit.entries) {
            val scores = seeds.map { val one = Invented(it.toLong(), 42, habit); score(one, book(one)) }
            val line = "%-18s %-9s right %.3f (worst %.3f), and at rest or not %.3f, missed %d of %d stays, made up %d, places %s for %s, ends off by %.1f min, %d trips, %.2f of them the right way".format(
                title, habit, scores.map { it.named }.average(), scores.minOf { it.named }, scores.map { it.right }.average(), scores.sumOf { it.missed }, scores.sumOf { it.stays }, scores.sumOf { it.made }, scores.map { it.found }, scores.map { it.places },
                scores.map { it.ends }.average(), scores.sumOf { it.trips }, scores.map { it.mode }.average(),
            )
            println(line)
            assertTrue(line, scores.minOf { it.named } > worst)
            assertTrue(line, scores.minOf { it.right } > 0.95)
            assertTrue(line, scores.map { it.ends }.average() < ends)
            all += scores
        }
        assertTrue("$title ${all.map { it.named }.average()}", all.map { it.named }.average() > usual)
        for ((from, to) in listOf(0.5 to 0.85, 0.85 to 0.95, 0.95 to 1.0)) {
            val some = all.flatMap { it.calls }.filter { it.first >= from && it.first < to }
            val said = some.map { it.first }.average()
            val right = some.count { it.second } / some.size.toDouble()
            println("%s, certainty %.2f to %.2f: %d stays, said %.2f, right %.2f".format(title, from, to, some.size, said, right))
            if (some.size >= 40) assertTrue("$title said $said, right $right", right > said - 0.12)
        }
        return all
    }

    @Test
    fun withEverything() {
        val all = tried("with everything", 201..204, worst = 0.94, usual = 0.975)
        assertTrue(all.sumOf { it.missed } < all.sumOf { it.stays } * 0.02)
        assertTrue(all.sumOf { it.made } < all.sumOf { it.stays } * 0.03)
        assertTrue("the way they went", all.map { it.mode }.average() > 0.92)
    }

    @Test
    fun withoutTheNamesOfNetworksOrSteps() {
        // The recorder needs only one position where it joins a Wi-Fi. If that is a vague one, the place stays open.
        tried("no Wi-Fi", 201..202, worst = 0.85, usual = 0.92, ends = 1e9) { it.without("phone.network") }
        tried("no steps", 201..202, worst = 0.94, usual = 0.97) { it.without("phone.steps") }
    }

    @Test
    fun withNothing() {
        val one = Invented(205, 14)
        for (book in listOf(one.without("phone.*", "health.*"), one.without("phone.location", "phone.moves"))) {
            val found = Whereabouts.find(book, one.start, one.end)
            assertEquals("no place without a position", 0, found.places.size + found.stays.size + found.trips.size)
        }
        assertEquals(0, Whereabouts.find(one, one.start, one.start).stays.size)
    }

    @Test
    fun theSameTwiceAndWithoutHoles() {
        val one = Invented(206, 28, gaps = 0.0)
        val a = Whereabouts.find(one, one.start, one.end)
        val b = Whereabouts.find(one, one.start, one.end)
        assertEquals((a.stays + a.trips).map { "$it" }, (b.stays + b.trips).map { "$it" })
        assertEquals(a.places.map { it.latitude to it.longitude }, b.places.map { it.latitude to it.longitude })
        val all = (a.stays + a.trips).sortedBy { it.from }
        assertTrue("nothing overlaps", all.zipWithNext().all { (x, y) -> x.to <= y.from })
        assertTrue("little is unknown while it recorded", all.sumOf { it.length } > (one.end - one.start) * 0.98)
        assertTrue("each says what it rests on", a.trips.count { it.entries.isNotEmpty() } > a.trips.size * 0.9)
    }
}
