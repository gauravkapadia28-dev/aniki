package app.aniki.engine.register

import app.aniki.engine.Book
import app.aniki.engine.Invented
import app.aniki.engine.Invented.Said
import app.aniki.engine.Kept
import app.aniki.engine.Less
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Span
import app.aniki.engine.Standing
import app.aniki.engine.merged
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** So many days that all methods have enough, also those that look at some days of the week only. */
private const val LONG = 84

/** The chapter `attention.json` on people whose lives are known. The seeds are not those that anything was tuned on. */
class AttentionTest {
    private val methods = Register.own.methods.filter { it.chapter == "attention" }
    private val work = setOf("work_against_others", "long_workdays")

    /** The ledger of [one] with the companion and the calendar listening, and a word on how some notifications went away. */
    private fun heard(one: Invented): Book {
        val on = one.lives().flatMap { life -> listOf("notices", "calendar").map { Said("recorder.source", life.started + 100, life.started + 100, "source" to it, "state" to "working") } }
        // Each day one is opened after two, four and nine minutes, and one is swept away after an hour.
        val gone = (0 until (one.end - one.start) / DAY).flatMap { d ->
            listOf("opened" to 120, "opened" to 240, "opened" to 540, "dismissed" to 3_600).mapIndexed { i, (how, after) ->
                (one.start + d * DAY + (13 + i) * HOUR).let { t -> Said("phone.notices_gone", t, t, "id" to "$d-$i", "app" to Invented.CHAT, "how" to how, "after_s" to after) }
            }
        }
        return one.with(*(on + gone).toTypedArray())
    }

    private fun Kept.number(method: String, name: String = "yours") = (result(method).says[name] as Number).toDouble()

    @Test
    fun allRunAndAgreeWithTheLife() {
        Invented.Habit.entries.toList().parallelStream().forEach { habit ->
            val one = Invented(881, LONG, habit)
            val kept = Kept.of(one, heard(one))
            // Whoever works at home has no other place for it, and then nothing is said of it.
            for (m in methods) if (habit != Invented.Habit.HOME || m.id !in work) kept.result(m.id).let { r ->
                assertEquals("$habit, ${m.id}: ${r.trouble}", Standing.RUNS, r.standing)
                assertFalse("$habit, ${m.id}: ${r.says["in_words"]}", "{" in "${r.says["in_words"]}")
            } else assertTrue("$habit, ${m.id}", kept.result(m.id).says.isEmpty())

            val looks = one.sessions.merged(MIN / 2)
            assertEquals("$habit", looks.size / LONG.toDouble(), kept.number("pickups_against_others"), looks.size / LONG.toDouble() * 0.05)
            assertEquals("$habit", looks.sumOf { it.length } / HOUR.toDouble() / LONG, kept.number("screen_against_others"), 0.15)
            val notices = one.read("phone.notices", one.start, one.end).count { it.yes("own") != true }
            assertEquals("$habit", notices / LONG.toDouble(), kept.number("notifications_against_others"), notices / LONG.toDouble() * 0.12)
            if (habit != Invented.Habit.HOME) {
                val worked = one.stays.filter { it.spot.name == "work" }.sumOf { minOf(it.to, one.end) - it.from } / HOUR.toDouble() / LONG
                assertEquals("$habit", worked, kept.number("work_against_others"), 0.7)
            }
            val days = one.known(kept)
            fun agrees(id: String, share: Double) {
                // Close to a half it may say either.
                if (share !in 0.4..0.6) assertEquals("$habit $id $share", Register.own.method(id)!!.with[if (share > 0.5) "yes" else "no"], kept.result(id).says["says"])
            }
            agrees("long_looks", days.count { day -> looks.any { it.from in day && it.length > 20 * MIN } } / days.size.toDouble())
            if (habit != Invented.Habit.HOME) {
                val week = days.filter { Math.floorMod(Math.floorDiv(it.first + one.zone(it.first) * MIN, DAY) + 3, 7L) < 5 }
                val jobs = one.stays.filter { it.spot.name == "work" }.map { Span(it.from, it.to) }
                agrees("long_workdays", week.count { day -> jobs.sumOf { it.shared(Span(day.first, day.last)) } > 8 * HOUR } / week.size.toDouble())
            }
        }
    }

    private fun Invented.known(kept: Kept): List<LongRange> = kept.known(Side.WITH).days.map { it.from until it.to }.filter { it.first >= start && it.last < end }

    @Test
    fun theNumbersOfADayAreThoseOfTheLife() {
        val one = Invented(882, 30)
        val kept = Kept.of(one, heard(one))
        val known = kept.known(Side.WITH)
        val looks = one.sessions.merged(MIN / 2)
        fun figures(name: String) = known.figures(name).filter { it.valid }.associate { it.day to it.value!! }
        val opened = figures("opened_after")
        assertTrue("${opened.size}", opened.size >= 25 && opened.values.count { it == 4.0 } >= opened.size - 2)
        val met = figures("meeting_hours")
        val apps = figures("apps_used")
        val openings = figures("app_openings")
        val top = figures("top_app_hours")
        val screen = figures("screen_hours")
        val pickups = figures("pickups")
        val longest = figures("longest_look")
        var told = 0
        var hours = 0.0
        var held = 0.0
        var planned = 0.0
        for (day in known.days.filter { it.number in pickups && it.number in met }) {
            told++
            val own = looks.filter { it.from in day.from until day.to }
            assertEquals("$told", own.size.toDouble(), pickups.getValue(day.number), 2.0)
            assertEquals("$told", (own.maxOfOrNull { it.length } ?: 0) / MIN.toDouble(), longest.getValue(day.number), 1.0)
            val meetings = one.meetings.filter { it.first.from in day.from until day.to }
            hours += met.getValue(day.number)
            held += meetings.filter { it.second }.sumOf { it.first.length } / HOUR.toDouble()
            planned += meetings.sumOf { it.first.length } / HOUR.toDouble()
            assertTrue("$told", apps.getValue(day.number) in 1.0..5.0 && openings.getValue(day.number) >= apps.getValue(day.number))
            assertTrue("$told", top.getValue(day.number) <= screen.getValue(day.number) + 0.01 && top.getValue(day.number) >= screen.getValue(day.number) / 5 - 0.05)
        }
        assertTrue("$told", told >= 20)
        assertTrue("what was called off is left out, but not all that came to nothing: $hours, held $held, planned $planned", hours < planned && hours > held * 0.95)
    }

    /** With a source taken out a method lacks what it reads. It doesn't take silence for a quiet life. */
    @Test
    fun aSourceIsTakenOut() {
        val one = Invented(883, 40)
        val quiet = Kept.of(one)
        for (id in listOf("notifications_against_others", "meeting_week")) assertEquals("nobody listened: $id", Standing.LACKS, quiet.result(id).standing)
        val book = heard(one)
        for ((source, gone) in mapOf("notices" to listOf("notifications_against_others"), "calendar" to listOf("meeting_week"), "places" to work.toList())) {
            val less = Kept.of(one, Less(book, source))
            for (id in gone) assertTrue("$source, $id", less.result(id).says.isEmpty())
            assertEquals("the rest goes on without $source", Standing.RUNS, less.result("pickups_against_others").standing)
        }
        val none = Kept.of(one, one.without("health.*", "phone.*"))
        for (m in methods) for (side in Side.entries) assertTrue(m.id, none.result(m.id, side).let { it.standing == Standing.LACKS && it.says.isEmpty() })
    }

    @Test
    fun atTheBeginningItSaysHowLongItWaits() {
        val kept = Kept.of(Invented(884, 8))
        for (id in listOf("pickups_against_others", "screen_against_others", "phone_day", "long_looks")) assertEquals(id, Standing.WAITS, kept.result(id).standing)
        assertTrue("${kept.result("long_looks").more}", kept.result("long_looks").more in 20..22)
    }
}
