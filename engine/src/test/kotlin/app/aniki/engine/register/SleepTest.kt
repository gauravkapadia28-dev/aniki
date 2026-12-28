package app.aniki.engine.register

import app.aniki.engine.Computations
import app.aniki.engine.Invented
import app.aniki.engine.Kept
import app.aniki.engine.Register
import app.aniki.engine.Rhythms
import app.aniki.engine.Side
import app.aniki.engine.Span
import app.aniki.engine.Standing
import app.aniki.engine.Statements
import app.aniki.engine.Work
import app.aniki.engine.figures
import app.aniki.engine.median
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos

private const val MIN = 60_000L
private const val HOUR = 3_600_000.0
private const val DAY = 86_400_000L

/** The chapter `sleep.json` on people whose nights are known. The seeds are not those that anything was tuned on. */
class SleepTest {
    private val methods = Register.own.methods.filter { it.chapter == "sleep" }

    /** Those that read what was entered in Guna, and so have nothing to say without it. */
    private val fromGuna = methods.filter { m -> m.reads.flatten().any { name -> Register.own.measure(name)?.ways?.all { it.entered } == true } }
    private val device = methods - fromGuna.toSet()

    /** What two months are too short for. */
    private val slow = setOf("sleep_through_the_year", "waking_through_the_year", "sleep_phases", "timing_phases")
    private val nobody = Kept(emptyList()).known(Side.WITH)

    /** The last nights that really were, with the hours of the clock at which they began and ended. */
    private fun nights(one: Invented) = one.sleeps.filter { it.length > 3 * HOUR && it.to < one.end && it.from > one.start }.sortedBy { it.from }
    private fun clock(one: Invented, t: Long) = (t + one.zone(t) * MIN).mod(DAY) / HOUR

    @Test
    fun allRunAfterTwoMonthsAndAgreeWithTheLife() {
        for (habit in Invented.Habit.entries) {
            val one = Invented(661, 60, habit)
            val kept = Kept.of(one)
            for (method in fromGuna) assertEquals("$habit, ${method.id}", Standing.LACKS, kept.result(method.id).standing)
            for (method in device) assertEquals("$habit, ${method.id}: ${kept.result(method.id).trouble}", if (method.id in slow) Standing.WAITS else Standing.RUNS, kept.result(method.id).standing)
            fun number(method: String, name: String) = kept.result(method).says[name] as Double
            val nights = nights(one)
            val slept = one.sleeps.filter { it.length > 3 * HOUR }.map { n -> (n.length - one.awakenings.sumOf { it.shared(n) }) / HOUR }
            assertEquals("$habit", slept.median(), number("sleep_usual", "middle"), 0.6)
            val began = Rhythms.clock(nights.takeLast(14).map { clock(one, it.from) }).second
            assertEquals("$habit", began, number("falling_asleep_rhythm", "spread"), 0.35 + began * 0.2)

            // The index of the last four weeks, minute by minute, from the sleeps that really were.
            val end = nights.last().to
            val same = (end - 28 * DAY until end - DAY step 5 * MIN).let { some -> some.count { t -> one.sleeps.any { t >= it.from && t < it.to } == one.sleeps.any { t + DAY >= it.from && t + DAY < it.to } } / some.count().toDouble() }
            println("$habit: index ${number("sleep_regularity", "index")} for ${200 * same - 100}, awake ${number("awake_at_night", "yours")}, jet lag ${number("social_jet_lag", "apart")}")
            assertEquals("$habit", 200 * same - 100, number("sleep_regularity", "index"), 10.0)

            val (free, other) = nights.partition { Rhythms.weekday(Math.floorDiv(it.to + one.zone(it.to) * MIN, DAY)) >= 5 }.toList().map { some -> Rhythms.clock(some.map { clock(one, (it.from + it.to) / 2) }).first }
            // Nights by day and by turns have no middle worth the name.
            if (habit != Invented.Habit.SHIFTS) assertEquals("$habit", (free - other + 12).mod(24.0) - 12, number("social_jet_lag", "apart"), 0.5)
            // Of the time awake a watch sees about half. What it saw has to arrive.
            val saw = kept.known(Side.WITH).figures("night_awake").filter { it.valid }.map { it.value!! }.average()
            val truth = nights.map { n -> one.awakenings.sumOf { it.shared(n) } / MIN.toDouble() }.average()
            assertTrue("$habit: awake for $saw of $truth minutes", saw in truth * 0.35..truth * 1.1)
        }
    }

    /** Whether the phone was used in the night is held against the life, with the watch and without it. */
    @Test
    fun thePhoneInTheNight() {
        val one = Invented(664, 60, Invented.Habit.STUDENT)
        val nights = nights(one).associateBy { n -> Math.floorDiv(n.to + one.zone(n.to) * MIN, DAY) }
        for (book in listOf(one, one.without("health.*"))) {
            val right = Kept.of(one, book).known(Side.WITH).figures("night_screen").filter { it.valid }.mapNotNull { f -> nights[f.day]?.let { n -> one.sessions.sumOf { it.shared(n) } > 3 * MIN == f.value!! > 3 } }
            println("the phone in the night: right on ${right.count { it }} of ${right.size}")
            assertTrue(right.size > 40 && right.count { it } > right.size * 0.9)
        }
    }

    /** With a source taken out a method gets less certain or waits. It doesn't say the opposite. */
    @Test
    fun aSourceIsTakenOut() {
        val one = Invented(662, 60)
        val all = Kept.of(one)
        val phone = Kept.of(one, one.without("health.*"))
        assertEquals("the phone stands in for the watch", setOf("phone"), phone.result("sleep_usual").used.getValue("sleep_hours").keys)
        assertEquals(all.result("sleep_usual").says["middle"] as Double, phone.result("sleep_usual").says["middle"] as Double, 0.6)
        assertEquals(all.result("social_jet_lag").says["apart"] as Double, phone.result("social_jet_lag").says["apart"] as Double, 0.5)
        for (id in listOf("awake_at_night", "deep_usual", "rem_usual")) assertEquals("the phone can't see it", Standing.LACKS, phone.result(id).standing)
        for (m in methods.filter { it.compute == "tendency" }) {
            val (a, b) = listOf(all, phone).map { it.result(m.id).says }
            assertTrue("${m.id}: $a, $b", a["says"] == b["says"] || (b["sure"] as Double) < 0.7)
        }
        val none = Kept.of(one, one.without("health.*", "phone.*"))
        for (method in methods) for (side in Side.entries) assertTrue(method.id, none.result(method.id, side).let { it.standing == Standing.LACKS && it.says.isEmpty() })
    }

    @Test
    fun atTheBeginningItSaysHowLongItWaits() {
        val kept = Kept.of(Invented(663, 8))
        assertEquals(Standing.WAITS, kept.result("sleep_usual").standing)
        assertTrue("${kept.result("sleep_usual").more}", kept.result("sleep_usual").more in 6..8)
    }

    private fun says(id: String, values: List<Double?>): Map<String, Any?> = Register.own.method(id)!!.let { m ->
        Computations.all.getValue(m.compute).of(Work(m, listOf(figures(values).filter { it.valid }), nobody))
    }

    /** What two months are too short for, on years that are known. */
    @Test
    fun theSlowOnesFindWhatThereIs() {
        val r = Random(665)
        fun year(i: Int) = cos(2 * PI * (20_000 + i - 15) / 365.2425)
        val hours = says("sleep_through_the_year", List(1_000) { 7 + 0.5 * year(it) + r.nextGaussian() * 0.8 })
        assertTrue("$hours", hours["highest"] in setOf("December", "January", "February") && hours["sure"] as Double > 0.9)
        assertEquals(1.0, hours["swing"] as Double, 0.3)
        val woke = says("waking_through_the_year", List(1_000) { 7 + 0.5 * year(it) + r.nextGaussian() * 0.8 })
        assertTrue("$woke", woke["highest"] in setOf("December", "January", "February"))
        val short = says("sleep_phases", List(200) { (if (it / 40 % 2 == 0) 7.5 else 5.5) + r.nextGaussian() * 0.6 })
        assertEquals("$short", 2, short["phases"])
        // Nights whose middle goes back and forth over midnight are close together.
        val late = says("timing_phases", List(200) { (if (it / 40 % 2 == 0) -0.5 else 2.5) + r.nextGaussian() * 0.6 })
        assertEquals("$late", 2, late["phases"])
        assertTrue("phases" !in says("timing_phases", List(200) { r.nextGaussian() * 0.6 }))
    }

    /**
     * Of what is called 80% sure, 80 in 100 come true. The nights to come decide, on many people. A rota of shifts comes
     * round again so evenly that it is right more often than it says, and never less.
     */
    @Test
    fun itIsRightAsOftenAsItSays() {
        val r = Random(666)
        val said = (40_000L..42_499L).flatMap { seed ->
            val habit = Invented.Habit.entries[(seed % 5).toInt()]
            val one = Invented(seed, 130, habit, phone = false)
            // Midnight tells most of these people apart too easily, so each has an hour of their own.
            val began = nights(one).map { (clock(one, it.from) + 12).mod(24.0) - 12 }
            List(2) {
                // People of all kinds: with a week ahead, those near the middle never truly have a sure one.
                val limit = began.sorted()[(began.size * (0.1 + 0.8 * r.nextDouble())).toInt()]
                val n = 28 + r.nextInt(began.size - Statements.AHEAD - 28)
                val says = says("after_midnight", began.take(n).map { it - limit })
                val yes = says["says"] == "On most nights you fall asleep after midnight"
                val came = began.drop(n).take(Statements.AHEAD).count { it > limit }
                habit to (says["sure"] as Double to if (came * 2 > Statements.AHEAD == yes) 1.0 else 0.0)
            }
        }
        val (shifts, others) = said.filter { it.second.first in 0.75..0.85 }.partition { it.first == Invented.Habit.SHIFTS }.toList().map { some -> some.map { it.second } }
        for (some in listOf(shifts, others)) println("says ${some.map { it.first }.average()}, is ${some.map { it.second }.average()}, ${some.size} times")
        assertTrue(shifts.size > 100 && others.size > 200)
        assertEquals(others.map { it.first }.average(), others.map { it.second }.average(), 0.05)
        assertTrue(shifts.map { it.second }.average() > shifts.map { it.first }.average() - 0.05)
    }
}
