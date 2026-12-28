package app.aniki.engine.register

import app.aniki.engine.Computations
import app.aniki.engine.Day
import app.aniki.engine.Episode
import app.aniki.engine.Figure
import app.aniki.engine.Invented
import app.aniki.engine.Kept
import app.aniki.engine.Kind
import app.aniki.engine.Known
import app.aniki.engine.NotYet
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.engine.Work
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.pow

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** The chapter `people.json` on people whose calls and messages are known. */
class PeopleTest {
    private val methods = Register.own.methods.filter { it.chapter == "people" }

    /** Those that read what was entered in Guna, and so have nothing to say without it. */
    private val fromGuna = methods.filter { m -> m.reads.flatten().any { name -> Register.own.measure(name)?.ways?.all { it.entered } == true } }
    private val device = methods - fromGuna.toSet()

    /** Nothing but this chapter, because a year with all the others takes long. */
    private val alone = Register.of(mapOf("people" to checkNotNull(javaClass.getResource("/register/people.json")).readText())).also { assertTrue("${it.refused}", it.refused.isEmpty()) }
    private val onCalls = setOf("calls_usual", "calls_somebody", "first_callees", "circle_turnover", "who_calls", "call_times")

    /** Over a year everything runs, and says of the calls what the life says. */
    @Test
    fun allRunAfterAYear() {
        val one = Invented(781, 400, Invented.Habit.OFFICE)
        val kept = Kept.of(one, register = alone)
        for (m in fromGuna) assertEquals("${m.id}", Standing.LACKS, kept.result(m.id).standing)
        for (m in device) kept.result(m.id).let { r ->
            assertEquals("${m.id}: ${r.trouble} ${r.more}", Standing.RUNS, r.standing)
            assertFalse("${m.id}: ${r.says["in_words"]}", "{" in "${r.says["in_words"]}")
            println("${m.id}: ${r.says["in_words"] ?: r.says}")
        }
        fun says(id: String, name: String) = (kept.result(id).says[name] as Number).toDouble()
        val made = one.met.filter { it.way == "out_calls" }
        fun three(some: List<Invented.Contact>) = some.groupingBy { it.who }.eachCount().values.sortedDescending().take(3).sum() * 100.0 / some.size
        val end = one.end
        assertEquals(three(made.filter { it.at > end - 182 * DAY }), says("first_callees", "three_in_100"), 4.0)
        val all = one.met.filter { it.way.endsWith("_calls") && it.at > end - 84 * DAY }
        assertEquals(all.count { it.way == "out_calls" } * 100.0 / all.size, says("who_calls", "yours_in_100"), 5.0)
        assertEquals("a stranger's number is a person as well", 12.0, says("first_callees", "people"), 1.0)
        assertEquals((one.calls.size + one.spoken.size) / 400.0, says("calls_usual", "middle"), 1.0)
        val weeks = (0 until 12).map { w -> one.met.filter { it.who != "The hikers" && it.at in end - (w + 1) * 7 * DAY until end - w * 7 * DAY } }
        assertEquals(weeks.map { w -> w.map { it.who }.distinct().size }.sorted()[6].toDouble(), says("week_people", "people_a_week"), 1.0)
        assertEquals(three(weeks.flatten()), says("week_people", "three_in_100"), 3.0)
        assertFalse("everything was known", "mind_that" in kept.result("week_people").says)
        // The hours of the calls are the same in every quarter from eight in the morning on.
        val hours = (one.calls + one.spoken).filter { it.from > end - 84 * DAY }.map { (it.from + one.zone(it.from) * 60_000L).mod(DAY) / HOUR }
        assertEquals(hours.count { it in 12..17 } * 100.0 / hours.size, says("call_times", "afternoon_in_100"), 6.0)
    }

    /** A messages figure is what came for the owner alone, and nothing of theirs or of a group. */
    @Test
    fun messagesAreCountedAsTheyCame() {
        for (seed in 782L..783L) {
            val one = Invented(seed, 60, Invented.Habit.STUDENT, gaps = 0.0)
            val figures = Kept.of(one, register = alone).known(Side.ALONE).figures("messages").filter { it.valid }
            val days = Kept.of(one, register = alone).known(Side.ALONE).days.associateBy { it.number }
            val pages = one.read("phone.notices", one.start, one.end).filter { it.text("kind") == "msg" }
            assertTrue("${figures.size}", figures.size > 55)
            for (f in figures) {
                val day = days.getValue(f.day)
                assertEquals("${f.day}", pages.count { it.t0 >= day.from && it.t0 < day.to && it.yes("own") != true && it.text("chat") == null }.toDouble(), f.value!!, 0.0)
            }
        }
    }

    /** With a source taken out a method waits or takes the other source. It never takes silence for solitude. */
    @Test
    fun aSourceIsTakenOut() {
        val one = Invented(784, 100)
        val calls = Kept.of(one, one.without("phone.calls"), alone)
        for (m in methods) {
            // Few texts are left to reply to, so these two may still be waiting for days.
            val right = when {
                m in fromGuna -> setOf(Standing.LACKS)
                m.id in onCalls -> setOf(Standing.LACKS)
                m.reads.any { "reply_minutes" in it } -> setOf(Standing.RUNS, Standing.WAITS)
                else -> setOf(Standing.RUNS)
            }
            assertTrue("${m.id}: ${calls.result(m.id).standing}", calls.result(m.id).standing in right)
        }
        val notices = Kept.of(one, one.without("phone.notices"), alone)
        assertEquals(Standing.LACKS, notices.result("messages_usual").standing)
        for (id in listOf("contact_week", "contact_phases", "week_people")) assertEquals("calls stand in", setOf("calls"), notices.result(id).also { assertEquals(id, Standing.RUNS, it.standing) }.used.keys)
        for (left in listOf(calls, notices)) assertTrue("${left.result("week_people").says}", "mind_that" in left.result("week_people").says)
        val none = Kept.of(one, one.without("health.*", "phone.*"), alone)
        for (m in methods) for (side in Side.entries) assertTrue(m.id, none.result(m.id, side).let { it.standing == Standing.LACKS && it.says.isEmpty() })
    }

    // By hand

    private class Rung(val day: Int, val number: String, val name: String? = null, val out: Boolean = true, val hour: Int = 13)

    private fun says(id: String, days: Int, some: List<Rung>): Map<String, Any?> {
        val method = alone.method(id)!!
        val calls = some.map { c -> (c.day * DAY + c.hour * HOUR).let { t -> Episode(Kind.CALL, t, t + HOUR / 6, 0.99, c.name ?: c.number, mapOf("way" to if (c.out) "out" else "in", "number" to c.number)) } }.sortedBy { it.from }
        val known = object : Known by Kept(emptyList()).known(Side.WITH) {
            override val days = (0 until days).map { Day(it.toLong(), it * DAY + 4 * HOUR, (it + 1) * DAY + 4 * HOUR, false) }
            override val zones = app.aniki.engine.Zones(java.util.TreeMap(mapOf(0L to 0)))
            override fun episodes(kind: Kind) = if (kind == Kind.CALL) calls else emptyList()
        }
        val figures = (0 until days).map { Figure("calls", it.toLong(), 1.0, "list", 1.0, emptyMap()) }
        return Computations.all.getValue(method.compute).of(Work(method, listOf(figures), known))
    }

    private fun number(n: Int) = "0555010%02d".format(n)

    @Test
    fun theSharesAreCounted() {
        // One person under a number with and without its country, and with a name only once.
        val some = (0 until 100).map { d ->
            when {
                d < 40 -> Rung(d, if (d % 2 == 0) number(1) else "+99" + number(1).drop(1), "Friend 1".takeIf { d == 7 })
                d < 60 -> Rung(d, number(2))
                d < 70 -> Rung(d, number(3))
                else -> Rung(d, number(4 + d % 10))
            }
        }
        val said = says("first_callees", 100, some)
        assertEquals(listOf<Any?>("Friend 1", 40, 70, 13, 100), listOf("first", "first_in_100", "three_in_100", "people", "calls").map { said[it] })
        assertTrue("${said["in_words"]}", "Friend 1 gets 40 of 100" in "${said["in_words"]}" && "a few people more" in "${said["in_words"]}")
        val even = says("first_callees", 100, (0 until 100).map { Rung(it, number(it % 20)) })
        assertEquals(1.0, even["evenness"] as Double, 1e-9)
        assertTrue("${even["in_words"]}", "more evenly" in "${even["in_words"]}")
        val single = says("first_callees", 100, (0 until 100).map { Rung(it, number(1)) })
        assertEquals(0.0, single["evenness"] as Double, 1e-9)
    }

    @Test
    fun tooFewCallsAreWaitedFor() {
        fun missing(id: String, days: Int, some: List<Rung>) = (runCatching { says(id, days, some) }.exceptionOrNull() as NotYet).days
        assertEquals("thirty in a hundred days are sixty in two hundred", 100, missing("first_callees", 100, (0 until 30).map { Rung(it, number(1)) }))
        assertEquals("calls that came in don't count", 84, missing("first_callees", 100, (0 until 90).map { Rung(it, number(1), out = false) }))
        assertTrue(missing("circle_turnover", 200, (0 until 200).map { Rung(it, number(1)) }) > 100)
    }

    @Test
    fun theCircleIsCompared() {
        // Ten people in the first half year, and four of them in the second beside six others.
        val some = (0 until 364).map { d -> Rung(d, number(if (d < 182) d % 10 else 6 + d % 10)) }
        val said = says("circle_turnover", 364, some)
        assertEquals(listOf<Any?>(16, 4, 25, 6, 6), listOf("people", "both", "both_in_100", "new", "no_longer").map { said[it] })
        assertTrue("${said["in_words"]}", "about as many" in "${said["in_words"]}")
    }

    @Test
    fun whoCallsAndWhen() {
        val some = (1..80).map { Rung(it, number(if (it % 4 == 0) 2 else 1), out = it % 4 == 0 || it % 8 == 1, hour = if (it % 10 == 0) 2 else 19) }
        val who = says("who_calls", 81, some)
        assertEquals(listOf<Any?>(30, 80, number(1), 60, 10), listOf("yours", "calls", "first", "with_first", "yours_with_first").map { who[it] })
        val times = says("call_times", 81, some)
        assertEquals("a call at two belongs to the day before, and its hour is two", listOf<Any?>("between six and midnight", 10), listOf("fullest", "night_in_100").map { times[it] })
    }

    /** The entry expects the share to stay within 15 in 100. For somebody who doesn't change, chance alone must hardly break that. */
    @Test
    fun whatIsExpectedCanBeKept() {
        val r = Random(785)
        val kept = (0 until 400).count {
            val slope = 0.3 + r.nextDouble()
            val weights = (1..12).map { rank -> rank.toDouble().pow(-slope) }
            fun half() = List(182) { d ->
                var x = r.nextDouble() * weights.sum()
                val n = weights.indexOfFirst { w -> x -= w; x <= 0 }.coerceAtLeast(0)
                Rung(d, number(n))
            }.filter { r.nextDouble() < 0.5 }
            fun three() = (says("first_callees", 182, half())["three_in_100"] as Int)
            abs(three() - three()) <= 15
        }
        assertTrue("$kept of 400", kept >= 360)
    }
}
