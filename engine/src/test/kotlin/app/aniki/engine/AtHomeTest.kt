package app.aniki.engine

import app.aniki.core.Json
import app.aniki.core.Entry
import app.aniki.core.Life
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** E23: whether the phone is at home, on invented people whose whereabouts are known. */
class AtHomeTest {
    private class Scored(val said: Double, val right: Boolean)

    private class Outcome(val scored: List<Scored>, val answered: Int, val people: Int) {
        val says get() = scored.sumOf { it.said } / scored.size
        val right get() = scored.count { it.right } / scored.size.toDouble()

        fun print(name: String) = println("%s: says %.3f, is %.3f, %d times; %d of %d have a percentage".format(name, says, right, scored.size, answered, people))
    }

    private fun sleeps(one: Invented, until: Long) = one.sleeps.filter { it.to <= until }.map { Episode(Kind.SLEEP, it.from, it.to, 0.9) }

    private fun zones(one: Invented) = Zones(java.util.TreeMap(mapOf(0L to one.zone(one.start))))

    private fun at(one: Invented, book: Book, now: Long) = AtHome.of(book, zones(one), sleeps(one, now), now)

    /** Each person is asked at moments of the ten days after [days] of recording. */
    private fun asked(
        days: Int, people: Int, seed: Long, habits: List<Invented.Habit> = listOf(Invented.Habit.OFFICE, Invented.Habit.HOME, Invented.Habit.STUDENT),
        near: Boolean = false, quiet: IntRange = IntRange.EMPTY, moved: Int = Int.MAX_VALUE,
    ): Outcome {
        val r = Random(seed)
        var answered = 0
        val scored = (0 until people).flatMap { i ->
            val one = Invented(seed * 1_000 + i, days + 10, habits[i % habits.size], watch = 0.0, phone = false)
            val now = one.start + days * DAY
            val home = at(one, one.radio(near, quiet, moved), now)
            if (home.guess()?.sure != null) answered++
            List(20) { now + (r.nextDouble() * 10 * DAY).toLong() }.mapNotNull { t ->
                val p = home.guess(t)?.sure ?: return@mapNotNull null
                Scored(maxOf(p, 1 - p), (p >= 0.5) == one.phoneHome(t))
            }
        }
        return Outcome(scored, answered, people)
    }

    private fun calibrated(name: String, out: Outcome) {
        out.print(name)
        assertTrue("$name was never told", out.scored.size > 200)
        assertEquals(name, out.says, out.right, 0.03)
        for ((from, to) in listOf(0.5 to 0.65, 0.65 to 0.75, 0.75 to 0.85, 0.85 to 0.95, 0.95 to 1.01)) out.scored.filter { it.said >= from && it.said < to }.let { some ->
            if (some.size < 100) return@let
            val says = some.sumOf { it.said } / some.size
            val right = some.count { it.right } / some.size.toDouble()
            println("  %.2f to %.2f: says %.3f, is %.3f, %d times".format(from, to, says, right, some.size))
            assertTrue("$name, $from to $to is surer than right", says - right < 0.05)
            if (from == 0.75) assertEquals("$name, 80%", says, right, 0.05)
        }
    }

    /** What is surer than right is what may not be; saying nothing is fine. */
    private fun noSurerThanRight(name: String, out: Outcome) {
        if (out.scored.isEmpty()) return println("$name: never told")
        out.print(name)
        assertTrue("$name: says ${out.says}, is ${out.right}", out.says - out.right < 0.03)
    }

    /** One day a source may be silent, and then it has not yet answered on 14. So it is asked a few days later, when few have. */
    @Test
    fun calibratedAfterTwoWeeks() {
        for (days in listOf(14, 15)) asked(days, 300, 11L + days).let { println("$days days of recording: ${it.answered} of ${it.people} have a percentage") }
        calibrated("16 days of recording", asked(16, 1_200, 1))
    }

    @Test
    fun calibratedAfterFourWeeks() = calibrated("28 days", asked(28, 300, 2))

    @Test
    fun calibratedAfterTwoMonths() = calibrated("60 days", asked(60, 200, 3))

    @Test
    fun calibratedAfterManyMonths() = calibrated("200 days", asked(200, 80, 4))

    @Test
    fun aCellThatAlsoCoversAPlaceOftenBeenToMakesItNoSurer() = noSurerThanRight("a cell for home and work", asked(60, 100, 5, near = true))

    @Test
    fun nightWork() = noSurerThanRight("night work", asked(60, 100, 6, listOf(Invented.Habit.SHIFTS)))

    @Test
    fun aMoveToANewHome() {
        // Asked soon after the move, and weeks after it.
        noSurerThanRight("moved a month ago", asked(90, 100, 7, moved = 60))
        noSurerThanRight("moved a week ago", asked(90, 100, 8, moved = 83))
        assertTrue(asked(90, 100, 8, moved = 83).scored.size < asked(90, 100, 8).scored.size / 4)
    }

    /** A night elsewhere is a night away. From the second one on at the same place it can't be told from a move. */
    @Test
    fun afterTwoNightsAtTheSameOtherPlaceItCantTellWhereHomeIs() {
        fun after(nights: Int) = Told(6 + nights).apply {
            wifi(start + MIN, "wifi", "a")
            cell(start + MIN, "c")
            charger(start + MIN, true)
            wifi(start + 6 * DAY + 12 * HOUR, "wifi", "b")
            cell(start + 6 * DAY + 12 * HOUR, "d")
        }.guess()!!
        assertEquals("The Wi-Fi and the mobile cells say away, the charger says home.", after(1).line)
        assertEquals("The Wi-Fi and the mobile cells can't tell, the charger says home.", after(2).line)
        assertNull(after(2).sure)
        assertEquals("weeks on it is home", "The Wi-Fi, the mobile cells and the charger say home.", after(12).line)
    }

    @Test
    fun aRouterThatIsOffForAWeek() {
        noSurerThanRight("the router was off", asked(60, 100, 9, quiet = 40..46))
        noSurerThanRight("the router is off", asked(60, 100, 10, quiet = 57..69))
    }

    @Test
    fun withEverythingRefusedNothingIsSaid() {
        val one = Invented(11, 60, phone = false)
        val book = one.radio()
        val nothing = object : Book {
            override fun read(stream: String, from: Long, to: Long) = emptyList<Page>()
            override fun lives() = book.lives()
        }
        assertNull(at(one, nothing, one.end).guess())
        assertNotNull(at(one, book, one.end).guess()?.sure)
    }

    @Test
    fun withTwoSourcesThereIsNoPercentage() {
        val one = Invented(11, 60, phone = false)
        val book = one.radio()
        for (gone in listOf("phone.network", "phone.cells", "phone.power")) {
            val two = object : Book {
                override fun read(stream: String, from: Long, to: Long) = if (stream == gone) emptyList() else book.read(stream, from, to)
                override fun lives() = book.lives()
            }
            val guess = at(one, two, one.end).guess()!!
            assertNull(gone, guess.sure)
            assertTrue(guess.about, "can't say yet how sure" in guess.about || guess.says.values.all { it == null })
        }
    }

    /** A home of one's own, told page by page: home at night, then out. */
    private class Told(private val nights: Int, private val network: (Long) -> Pair<String, String?> = { "wifi" to "a" }) : Book {
        val start = 20_000 * DAY
        val sleeps = List(nights) { Episode(Kind.SLEEP, start + it * DAY + 22 * HOUR, start + (it + 1) * DAY + 6 * HOUR, 0.9) }
        private val pages = ArrayList<Pair<String, Page>>()
        var alive = start + nights * DAY + 12 * HOUR

        init {
            for (source in listOf("network", "cells", "battery")) say("recorder.source", start, "source" to source, "state" to "working")
        }

        fun say(stream: String, t: Long, vararg fields: Pair<String, Any?>) {
            pages += stream to Page(pages.size + 1L, Entry.packed(stream, t, t, 0, 1, Json.obj(*fields)))
        }

        fun wifi(t: Long, over: String, router: String?) = say("phone.network", t, "over" to over, "router" to router)
        fun cell(t: Long, id: String) = say("phone.cells", t, "cells" to listOf(mapOf("kind" to "4G", "area" to 1, "cell" to id, "registered" to true), mapOf("kind" to "4G", "area" to 1, "cell" to "other", "registered" to false)))
        fun charger(t: Long, on: Boolean) = say("phone.power", t, "charger" to on)

        override fun read(stream: String, from: Long, to: Long) = pages.filter { it.first == stream && it.second.t0 in from..to }.map { it.second }.sortedBy { it.t0 }
        override fun lives() = listOf(Life(start, alive, "test"))

        fun guess(now: Long = alive) = AtHome.of(this, Zones(java.util.TreeMap()), sleeps, now).guess()
    }

    private fun told(nights: Int, over: String = "wifi", router: String? = "a") = Told(nights).apply {
        wifi(start + MIN, "wifi", "a")
        cell(start + MIN, "c")
        charger(start + MIN, true)
        val t = start + nights * DAY + 9 * HOUR
        charger(t, false)
        wifi(t + MIN, over, router)
    }

    @Test
    fun fromThreeNightsOnItSaysWhoAgrees() {
        assertNull(told(2).guess())
        val three = told(3).guess()!!
        assertEquals("The Wi-Fi and the mobile cells say home, the charger says away.", three.line)
        assertEquals("Aniki can't say yet how sure it is. This is about the phone, not about you.", three.about)
        assertEquals("The Wi-Fi and the charger say away, the mobile cells say home.", told(3, "mobile", null).guess()!!.line)
        // With no router to be had, neither the Wi-Fi nor the cells can tell: a place may be left out there.
        assertEquals("The Wi-Fi and the mobile cells can't tell, the charger says away.", told(3, "wifi", null).guess()!!.line)
    }

    @Test
    fun aChargerThatIsNotUsedAtNightCantTell() {
        val book = Told(5).apply {
            wifi(start + MIN, "wifi", "a")
            cell(start + MIN, "c")
            charger(start + MIN, false)
        }
        assertEquals("The Wi-Fi and the mobile cells say home, the charger can't tell.", book.guess()!!.line)
    }

    @Test
    fun aSourceThatWasNotListeningSaysNothing() {
        val book = told(5)
        book.say("recorder.source", book.alive - HOUR, "source" to "network", "state" to "off")
        assertEquals("The Wi-Fi can't tell, the mobile cells say home, the charger says away.", book.guess()!!.line)
        book.say("recorder.source", book.alive - HOUR, "source" to "cells", "state" to "off")
        book.say("recorder.source", book.alive - HOUR, "source" to "battery", "state" to "off")
        assertEquals("The Wi-Fi, the mobile cells and the charger can't tell.", book.guess()!!.line)
        assertEquals("This is about the phone, not about you.", book.guess()!!.about)
    }

    @Test
    fun aPercentageComesWithHowFarEachCanBeReliedOn() {
        val one = Invented(12, 90, phone = false)
        val guess = at(one, one.radio(), one.end).guess()!!
        assertTrue(guess.about, Regex("Aniki is \\d\\d% sure that the phone is (not )?at home\\. By how they agree, so many times in 100 each is right: the Wi-Fi \\d+, the mobile cells \\d+ and the charger \\d+\\..*").matches(guess.about))
    }
}
