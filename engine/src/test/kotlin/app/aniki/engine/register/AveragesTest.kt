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

private const val HOUR = 3_600_000L

/** The chapter `averages.json` on people whose lives are known. */
class AveragesTest {
    private val methods = Register.own.methods.filter { it.chapter == "averages" }

    /** What the watch and the scales of [one] would have written beside the rest. */
    private fun body(one: Invented): Array<Said> {
        val nights = one.sleeps.filter { it.length > 3 * HOUR }
        fun at(t: Long, stream: String, field: String, value: Double) = Said(stream, t, t, "app" to "com.example.watch", field to value)
        return (nights.map { at(it.from + 2 * HOUR, "health.oxygen_saturation", "percent", 95.0) } + nights.take(6).map { at(it.to + 5 * HOUR, "health.vo2max", "ml_kg_min", 35.0) } +
            nights.take(3).map { at(it.to + HOUR, "health.weight", "kg", 81.0) } + at(nights[1].to + HOUR, "health.height", "m", 1.8)).toTypedArray()
    }

    @Test
    fun allRunAndAgreeWithTheLife() {
        for (habit in Invented.Habit.entries) {
            val one = Invented(771, 40, habit)
            val kept = Kept.of(one, one.with(*body(one)))
            for (m in methods) kept.result(m.id).let { r ->
                assertEquals("$habit, ${m.id}: ${r.trouble}", Standing.RUNS, r.standing)
                assertFalse("$habit, ${m.id}: ${r.says["in_words"]}", "{" in "${r.says["in_words"]}")
            }
            fun yours(id: String) = kept.result(id).says["yours"] as Double
            assertEquals("$habit", 25.0, yours("weight_against_others"), 1e-9)
            assertEquals("$habit", 95.0, yours("oxygen_against_others"), 1e-9)
            assertEquals("$habit", 54.0, yours("pulse_against_others"), 3.0)
            assertEquals("$habit", one.trips.sumOf { it.to - it.from } / HOUR.toDouble() / 40, yours("travel_against_others"), 0.5)
            assertEquals("$habit", one.stays.filter { it.spot.name == "home" }.sumOf { it.to - it.from } / HOUR.toDouble() / 40, yours("home_against_others"), 1.5)
        }
    }

    /** Without the watch, the phone's word on sleep and steps comes with what it can't see, and the rest is blank. */
    @Test
    fun aSourceIsTakenOut() {
        val one = Invented(772, 40)
        val phone = Kept.of(one, one.without("health.*"))
        for (id in listOf("steps_against_others", "sleep_against_others")) assertTrue(id, "phone" in "${phone.result(id).says["mind_that"]}")
        for (id in listOf("pulse_against_others", "oxygen_against_others", "fitness_age", "weight_against_others")) assertEquals(id, Standing.LACKS, phone.result(id).standing)
        val none = Kept.of(one, one.without("health.*", "phone.*"))
        for (m in methods) for (side in Side.entries) assertTrue(m.id, none.result(m.id, side).let { it.standing == Standing.LACKS && it.says.isEmpty() })
    }

    /** An export has the height in centimetres, and its rows under Samsung's own names. */
    @Test
    fun theExportStandsIn() {
        val one = Invented(773, 5)
        val t = one.sleeps.first { it.length > 3 * HOUR }.to + HOUR
        val kept = Kept.of(one, one.with(Said("samsung.health.weight", t, t, "columns" to mapOf("weight" to "81.0", "height" to "180.0"))))
        assertEquals(25.0, kept.result("weight_against_others").says["yours"] as Double, 1e-9)
    }
}
