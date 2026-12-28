package app.aniki.engine.register

import app.aniki.engine.Invented
import app.aniki.engine.Invented.Said
import app.aniki.engine.Kept
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Standing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000.0
private const val DAYS = 100

/** The chapter `body.json` on people whose walks are known. The seeds are not those that anything was tuned on. */
class BodyTest {
    private val methods = Register.own.methods.filter { it.chapter == "body" }

    /** Those that read what was entered in Guna, and so have nothing to say without it. */
    private val fromGuna = methods.filter { m -> m.reads.flatten().any { name -> Register.own.measure(name)?.ways?.all { it.entered } == true } }
    private val device = methods - fromGuna.toSet()

    /** What scales and a watch would have written: from the 72nd day on heavier, and fitter all along. Heavier on weekends as well. */
    private fun body(one: Invented): Array<Said> = one.sleeps.filter { it.length > 3 * HOUR }.flatMapIndexed { i, night ->
        fun at(stream: String, field: String, value: Double) = (night.to + HOUR.toLong()).let { Said(stream, it, it, "app" to "com.example.watch", field to value) }
        val weekend = Math.floorMod(Math.floorDiv(night.to, 86_400_000L) + 3, 7L) >= 5
        listOf(at("health.weight", "kg", 80 + i % 3 * 0.2 + (if (i >= DAYS - 28) 2 else 0) + if (weekend) 0.8 else 0.0), at("health.vo2max", "ml_kg_min", 35 + i * 0.1))
    }.toTypedArray()

    @Test
    fun allRunAndAgreeWithTheLife() {
        for (habit in listOf(Invented.Habit.OFFICE, Invented.Habit.SHIFTS, Invented.Habit.HOME)) {
            val one = Invented(691, DAYS, habit)
            val kept = Kept.of(one, one.with(*body(one)))
            for (m in fromGuna) assertEquals("$habit, ${m.id}", Standing.LACKS, kept.result(m.id).standing)
            for (m in device) kept.result(m.id).let { r ->
                println("$habit ${m.id}: ${r.standing} ${r.more} ${r.trouble} ${r.says - "hours" - "kept" - "without"}")
                val waits = m.id == "steps_year" || m.id == "pace_trend" && r.standing == Standing.WAITS
                assertEquals("$habit, ${m.id}: ${r.trouble}", if (waits) Standing.WAITS else Standing.RUNS, r.standing)
                assertFalse("$habit, ${m.id}: ${r.says["in_words"]}", "{" in "${r.says["in_words"]}")
            }
            val walked = one.trips.filter { it.byFoot && it.carried && it.to < one.end }.filter { it.to > one.end - 60 * 24 * HOUR }.sumOf { it.to - it.from } / 60_000.0 / 60
            println("$habit walked $walked")
            assertEquals("$habit", walked, kept.result("brisk_against_others").says["yours"] as Double, 2 + walked * 0.25)
            assertEquals("$habit", 107.0, kept.result("pace_against_others").says["yours"] as Double, 5.0)
            assertEquals("$habit", "You weigh more than you did before", kept.result("weight_trend").says["says"])
            assertEquals("$habit", "Your watch finds you fitter than it did before", kept.result("fitness_trend").says["says"])
            assertTrue("$habit", kept.result("weight_week").says["apart"] as Double in 0.6..1.0)
        }
    }

    /** With a source taken out a method waits or lacks what it needs, or says that it saw less. */
    @Test
    fun aSourceIsTakenOut() {
        val one = Invented(692, DAYS)
        val phone = Kept.of(one, one.without("health.*"))
        assertEquals("the phone stands in for the watch", setOf("phone"), phone.result("steps_usual").used.getValue("steps").keys)
        assertTrue("phone" in "${phone.result("brisk_against_others").says["mind_that"]}")
        for (id in listOf("weight_trend", "weight_week", "fitness_trend")) assertEquals(id, Standing.LACKS, phone.result(id).standing)
        val none = Kept.of(one, one.without("health.*", "phone.*"))
        for (m in methods) for (side in Side.entries) assertTrue(m.id, none.result(m.id, side).let { it.standing == Standing.LACKS && it.says.isEmpty() })
    }

    @Test
    fun atTheBeginningItSaysHowLongItWaits() {
        val kept = Kept.of(Invented(693, 10))
        for (id in listOf("steps_usual", "steps_week", "steps_trend", "brisk_days")) kept.result(id).let { r ->
            assertEquals(id, Standing.WAITS, r.standing)
            assertTrue("$id ${r.more}", r.more >= 4)
        }
    }

    /** Whoever left the phone at home and walked with the watch did walk, but nobody can say how briskly. */
    @Test
    fun withoutThePhoneThereIsNoPace() {
        val one = Invented(694, 20)
        val night = one.sleeps.filter { it.length > 3 * HOUR }[8]
        // In the night the phone counts nothing.
        val from = night.from + 2 * HOUR.toLong()
        val kept = Kept.of(one, one.with(Said("health.steps", from, from + 600_000, "app" to "com.example.watch", "count" to 1_200)))
        val walk = kept.known(Side.WITH).episodes(app.aniki.engine.Kind.WALK).single { it.from >= from && it.to <= from + 660_000 }
        assertEquals(null, walk.detail["pace"])
        assertEquals(null, walk.detail["brisk"])
    }
}
