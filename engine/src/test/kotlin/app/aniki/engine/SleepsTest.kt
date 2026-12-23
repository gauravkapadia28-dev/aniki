package app.aniki.engine

import app.aniki.core.Life
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private const val MIN = 60_000L
private const val HOUR = 60 * MIN

/** E3 for sleep, on people who don't exist. The seeds are others than those the numbers in [Sleeps] were found with. */
class SleepsTest {
    /** How much of the time was called right, how far off the ends of the nights are, and what was missed or made up. */
    private class Score(val right: Double, val ends: Double, val missed: Int, val invented: Int, val nights: Int, val naps: Int, val napsFound: Int, val calls: List<Pair<Double, Boolean>>)

    private fun score(one: Invented, book: Book): Score {
        val found = Sleeps.find(book, one.start, one.end)
        val up = found.flatMap { e -> (e.detail["up"] as List<*>).map { (it as List<*>).let { u -> Span(u[0] as Long, u[1] as Long) } } }
        var right = 0
        var all = 0
        var t = one.start
        while (t < one.end) {
            val says = found.any { t >= it.from && t < it.to } && up.none { t >= it.from && t < it.to }
            if (says == one.asleep(t)) right++
            all++
            t += 2 * MIN
        }
        val nights = one.sleeps.filter { it.length > 3 * HOUR && it.from > one.start && it.to < one.end }
        fun match(s: Span) = found.filter { Span(it.from, it.to).shared(s) > s.length / 2 && it.length < s.length * 2 }
        val off = nights.mapNotNull { s -> match(s).minByOrNull { abs(it.from - s.from) }?.let { listOf(abs(it.from - s.from), abs(it.to - s.to)) } }.flatten()
        val naps = one.sleeps.filter { it.length <= 3 * HOUR && it.to < one.end }
        val made = found.filter { e -> one.sleeps.none { it.shared(Span(e.from, e.to)) > e.length / 2 } }
        return Score(
            right.toDouble() / all, off.map { it / MIN.toDouble() }.average(), nights.count { match(it).isEmpty() }, made.size, nights.size, naps.size, naps.count { match(it).isNotEmpty() },
            found.map { e -> e.certainty to one.sleeps.any { it.shared(Span(e.from, e.to)) > e.length * 0.7 } },
        )
    }

    private fun tried(title: String, watch: Double, seeds: IntRange, worst: Double, usual: Double, ends: Double, book: (Invented) -> Book = { it }): List<Score> {
        val all = ArrayList<Score>()
        for (habit in Invented.Habit.entries) {
            val scores = seeds.map { val one = Invented(it.toLong(), 42, habit, watch); score(one, book(one)) }
            val line = "%-22s %-9s right %.3f (worst %.3f), ends off by %4.1f min, missed %d of %d, made up %d, naps %d of %d".format(
                title, habit, scores.map { it.right }.average(), scores.minOf { it.right }, scores.map { it.ends }.average(), scores.sumOf { it.missed }, scores.sumOf { it.nights },
                scores.sumOf { it.invented }, scores.sumOf { it.napsFound }, scores.sumOf { it.naps },
            )
            println(line)
            assertTrue(line, scores.minOf { it.right } > worst)
            assertTrue(line, scores.map { it.ends }.average() < ends)
            all += scores
        }
        assertTrue("$title ${all.map { it.right }.average()}", all.map { it.right }.average() > usual)
        return all
    }

    private fun honest(title: String, scores: List<Score>) {
        for ((from, to) in listOf(0.5 to 0.85, 0.85 to 0.95, 0.95 to 1.0)) {
            val some = scores.flatMap { it.calls }.filter { it.first >= from && it.first < to }
            val said = some.map { it.first }.average()
            val right = some.count { it.second } / some.size.toDouble()
            println("%s, certainty %.2f to %.2f: %d sleeps, said %.2f, right %.2f".format(title, from, to, some.size, said, right))
            if (some.size >= 30) assertTrue("$title said $said, right $right", right > said - 0.12)
        }
    }

    @Test
    fun withTheWatch() {
        val all = tried("with the watch", 0.92, 101..104, worst = 0.955, usual = 0.97, ends = 12.0)
        assertTrue(all.sumOf { it.missed } < all.sumOf { it.nights } * 0.02)
        assertTrue(all.sumOf { it.invented } < all.sumOf { it.nights } * 0.02)
        honest("with the watch", all)
    }

    @Test
    fun withThePhoneAlone() {
        val all = tried("the phone alone", 0.0, 101..104, worst = 0.94, usual = 0.96, ends = 20.0)
        assertTrue(all.sumOf { it.missed } < all.sumOf { it.nights } * 0.05)
        assertTrue(all.sumOf { it.invented } < all.sumOf { it.nights } * 0.05)
        honest("the phone alone", all)
    }

    @Test
    fun withOnlyTheScreen() {
        tried("only the screen", 0.0, 101..102, worst = 0.90, usual = 0.94, ends = 35.0) { it.without("phone.apps", "phone.light", "phone.near", "phone.steps", "phone.power", "phone.moves") }
    }

    /** Nights without the watch stay unknown, and aren't made up. */
    @Test
    fun withOnlyTheWatch() {
        val all = tried("only the watch", 0.92, 101..102, worst = 0.88, usual = 0.94, ends = 15.0) { it.without("phone.*") }
        assertTrue(all.sumOf { it.invented } < all.sumOf { it.nights } * 0.02)
    }

    @Test
    fun withNothing() {
        val nobody = object : Book {
            override fun read(stream: String, from: Long, to: Long) = emptyList<Page>()
            override fun lives() = emptyList<Life>()
        }
        assertEquals(0, Sleeps.find(nobody, 0, 30 * 24 * HOUR).size)
        assertEquals(0, Sleeps.find(nobody, 0, MIN).size)
        val one = Invented(105, 14)
        assertEquals("everything is off", 0, Sleeps.find(one.without("phone.*", "health.*"), one.start, one.end).size)
    }

    /** A phone that lies at home for days isn't somebody asleep for days. */
    @Test
    fun aPhoneLeftBehind() {
        val one = Invented(106, 28, watch = 0.0)
        val away = Span(one.start + 10 * 24 * HOUR + 9 * HOUR, one.start + 15 * 24 * HOUR + 9 * HOUR)
        val book = object : Book {
            override fun read(stream: String, from: Long, to: Long) = one.read(stream, from, to).filter { stream == "recorder.source" || !Span(it.t0, it.t1 + 1).touches(away) }
            override fun lives() = one.lives()
        }
        val found = Sleeps.find(book, one.start, one.end).filter { it.to > away.from + 12 * HOUR && it.from < away.to - 12 * HOUR }
        assertTrue("$found", found.all { it.length < 14 * HOUR })
    }

    @Test
    fun theSameTwice() {
        val one = Invented(107, 21)
        val a = Sleeps.find(one, one.start, one.end)
        val b = Sleeps.find(one, one.start, one.end)
        assertEquals(a.map { Triple(it.from, it.to, it.certainty) }, b.map { Triple(it.from, it.to, it.certainty) })
        assertTrue("each says what it rests on", a.count { it.entries.isNotEmpty() } > a.size / 2)
    }
}
