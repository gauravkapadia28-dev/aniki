package app.aniki.engine.register

import app.aniki.engine.Invented
import app.aniki.engine.Kept
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Standing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000.0

/** The chapter `sleep.json` on people whose nights are known. The seeds are not those that anything was tuned on. */
class SleepTest {
    private val methods = Register.own.methods.filter { it.chapter == "sleep" }

    @Test
    fun allRunAfterTwoMonths() {
        for (habit in Invented.Habit.entries) {
            val one = Invented(661, 60, habit)
            val kept = Kept.of(one)
            for (method in methods) assertEquals("$habit, ${method.id}: ${kept.result(method.id).trouble}", Standing.RUNS, kept.result(method.id).standing)
            val nights = one.sleeps.filter { it.length > 3 * HOUR }.map { n -> (n.length - one.awakenings.sumOf { it.shared(n) }) / HOUR }.sorted()
            assertEquals("$habit", nights[nights.size / 2], kept.result("sleep_usual").says["middle"] as Double, 0.6)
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
        val none = Kept.of(one, one.without("health.*", "phone.*"))
        for (method in methods) for (side in Side.entries) assertTrue(method.id, none.result(method.id, side).let { it.standing == Standing.LACKS && it.says.isEmpty() })
    }

    @Test
    fun atTheBeginningItSaysHowLongItWaits() {
        val kept = Kept.of(Invented(663, 8))
        assertEquals(Standing.WAITS, kept.result("sleep_usual").standing)
        assertTrue("${kept.result("sleep_usual").more}", kept.result("sleep_usual").more in 6..8)
    }
}
