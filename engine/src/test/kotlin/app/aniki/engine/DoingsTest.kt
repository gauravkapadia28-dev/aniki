package app.aniki.engine

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Life
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** E3 for the rest, and E2. */
class DoingsTest {
    private fun people(seeds: IntRange) = Invented.Habit.entries.flatMap { habit -> seeds.map { Invented(it.toLong(), 35, habit) } }
    private fun Invented.recording(s: Span) = lives().any { it.started < s.from && it.alive > s.to }
    private fun Episode.span() = Span(from, to)

    @Test
    fun walksAndTimesAtThePhone() {
        var walks = 0
        var found = 0
        var made = 0
        var right = 0L
        var wrong = 0L
        for (one in people(301..302)) {
            val real = one.trips.filter { it.byFoot && it.carried && it.to - it.from > 6 * MIN && it.to < one.end }.map { Span(it.from, it.to) }.filter { one.recording(it) }
            val said = Doings.walks(one, one.start, one.end)
            walks += real.size
            found += real.count { r -> said.any { it.span().shared(r) > r.length * 0.7 && it.length < r.length * 1.5 } }
            made += said.count { s -> one.trips.none { it.byFoot && Span(it.from, it.to).shared(s.span()) > 0 } }
            val looks = Looks.of(one, one.start, one.end)
            val held = Doings.sessions(looks).map { it.span() }.merged()
            val truth = one.sessions.merged()
            val both = truth.sumOf { t -> held.sumOf { it.shared(t) } }
            right += both
            wrong += truth.sumOf { it.length } + held.sumOf { it.length } - 2 * both
        }
        println("walks: $found of $walks, $made made up; phone: ${right / HOUR} hours right, ${wrong / HOUR} wrong")
        assertTrue("$found of $walks", found > walks * 0.95)
        assertTrue("$made made up", made < walks * 0.03)
        assertTrue("$right right, $wrong wrong", wrong < right * 0.03)
    }

    @Test
    fun callsAndWorkouts() {
        for (one in people(303..303)) {
            val said = Doings.calls(one, one.start, one.end)
            val listed = said.filter { it.what != null }
            assertEquals("the phone's own list", one.calls.count { it.to < one.end }, listed.count { it.to < one.end })
            val real = one.spoken.filter { one.recording(it) }
            val other = said.filter { it.what == null }
            assertTrue("calls through apps", real.count { r -> other.any { it.span().shared(r) > r.length * 0.9 } } >= real.size - 1)
            assertTrue("${other.size} for ${one.spoken.size}", other.size <= one.spoken.size)
            assertEquals("told twice, it is one", one.workouts.size, Doings.workouts(one, one.start, one.end).size)
        }
    }

    @Test
    fun aMeetingIsAsSureAsWhatElseIsKnownOfIt() {
        val all = ArrayList<Pair<Double, Boolean>>()
        for (one in people(304..307)) {
            val looks = Looks.of(one, one.start, one.end)
            val said = Doings.meetings(one, one.start, one.end, looks, Sleeps.find(one, one.start, one.end), Whereabouts.find(one, one.start, one.end).trips)
            assertTrue("one for each plan", said.size == one.meetings.count { it.first.from < one.end })
            for (e in said) all += e.certainty to one.meetings.first { it.first.from == e.from }.second
        }
        for ((from, to) in listOf(0.0 to 0.35, 0.35 to 0.6, 0.6 to 0.75, 0.75 to 1.0)) {
            val some = all.filter { it.first >= from && it.first < to }
            println("meetings, certainty $from to $to: ${some.size}, said %.2f, took place %.2f".format(some.map { it.first }.average(), some.count { it.second } / some.size.toDouble()))
        }
        val sure = all.filter { it.first > 0.7 }
        val doubted = all.filter { it.first < 0.5 }
        assertTrue(all.size > 200 && sure.size > 50 && doubted.size > 10)
        assertTrue("what it is sure of mostly took place", sure.count { it.second } > sure.size * 0.75)
        assertTrue("what it doubts often didn't", doubted.count { it.second } < doubted.size * 0.6)
    }

    @Test
    fun whatTheCalendarSaysLastCounts() {
        fun page(id: Long, begin: Long, key: String, vararg fields: Pair<String, Any?>) = Page(id, Entry.packed("phone.calendar", begin, begin + HOUR, 0, 1, Json.obj(*fields), key))
        val t = 100 * DAY
        val book = book("phone.calendar" to listOf(
            page(1, t, "1@$t#a", "title" to "Rehearsal", "status" to 1), page(2, t + 3 * HOUR, "2@${t + 3 * HOUR}#a", "title" to "Dinner", "status" to 1),
            page(3, t, "1@$t#b", "title" to "Rehearsal", "status" to 1, "gone" to true), page(4, t + 5 * HOUR, "3@${t + 5 * HOUR}#a", "title" to "A birthday", "all_day" to true),
        ))
        val said = Doings.meetings(book, t - DAY, t + DAY, Looks.of(book, t - DAY, t + DAY), emptyList(), emptyList())
        assertEquals(listOf("Dinner"), said.map { it.what })
        assertEquals("nothing else is known of it", 0.6, said.single().certainty, 0.001)
    }

    private fun book(vararg streams: Pair<String, List<Page>>) = object : Book {
        override fun read(stream: String, from: Long, to: Long) = streams.toMap()[stream].orEmpty().filter { it.t1 >= from && it.t0 <= to }
        override fun lives() = emptyList<Life>()
    }

    @Test
    fun aDayRunsFromWakingToWaking() {
        var days = 0
        var near = 0
        for (one in people(308..309)) {
            val zones = Zones.of(one, one.start, one.end)
            val truth = Days.of(one.sleeps.map { Episode(Kind.SLEEP, it.from, it.to, 1.0) }, zones, one.start, one.end)
            val said = Days.of(Sleeps.find(one, one.start, one.end), zones, one.start, one.end)
            assertEquals(one.start, said.first().from)
            assertEquals(one.end, said.last().to)
            assertTrue("one after the other", said.zipWithNext().all { (a, b) -> a.to == b.from && a.number < b.number } && said.drop(1).dropLast(1).all { it.length() >= 6 * HOUR })
            for (day in truth.drop(1)) {
                days++
                if (said.any { it.number == day.number && abs(it.from - day.from) < 30 * MIN }) near++
            }
        }
        println("days: $near of $days begin within half an hour")
        assertTrue("$near of $days", near > days * 0.93)
    }

    private fun Day.length() = to - from

    @Test
    fun withoutASleepADayBeginsAtFour() {
        val zones = Zones.of(book("phone.screen" to listOf(Page(1, Entry.packed("phone.screen", 0, 0, 120, 1, Json.obj("is" to "on"))))), 0, DAY)
        val from = 50 * DAY
        val days = Days.of(emptyList(), zones, from, from + 3 * DAY)
        assertTrue(days.drop(1).all { !it.woke && zones.hour(it.from) == 4.0 })
        val night = Episode(Kind.SLEEP, from + DAY - 3 * HOUR, from + DAY + 7 * HOUR, 0.9)
        val with = Days.of(listOf(night), zones, from, from + 3 * DAY)
        assertTrue("the next begins with the waking", with.any { it.woke && it.from == night.to })
        assertTrue("and none within the sleep", with.none { it.from > night.from && it.from < night.to })
    }
}
