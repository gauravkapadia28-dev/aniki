package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RhythmsTest {
    @Test
    fun theClockGoesRound() {
        val (middle, spread) = Rhythms.clock(listOf(23.0, -1.0, 1.0, 25.0))
        assertTrue("$middle", middle < 0.01 || middle > 23.99)
        assertEquals(1.0, spread, 0.02)
        assertEquals(7.0, Rhythms.clock(List(5) { 7.0 }).first, 1e-6)
        assertEquals(0.0, Rhythms.clock(List(5) { 7.0 }).second, 1e-3)
    }

    /** Somebody on shifts wakes at all hours, somebody at home doesn't, and both are told as they are. */
    @Test
    fun itFindsWhoIsRegular() {
        for ((habit, nearest) in listOf(Invented.Habit.HOME to "regular", Invented.Habit.SHIFTS to "irregular")) for (seed in 631L..633L) {
            val one = Invented(seed, 40, habit)
            val says = Kept.of(one).result("waking_rhythm").says
            val truth = Rhythms.clock(one.sleeps.filter { it.length > 3 * 3_600_000L && it.to < one.end }.takeLast(14).map { (it.to + one.zone(it.to) * 60_000L).mod(86_400_000L) / 3_600_000.0 }).second
            println("$habit: ${says["spread"]} for $truth")
            assertEquals(truth, says["spread"] as Double, 0.35 + truth * 0.2)
            assertEquals("$habit", nearest, says["nearest"])
        }
    }

    /** Two weeks with too few nights in them are not filled up with older ones. */
    @Test
    fun aGapIsNotFilled() {
        val method = Register.own.method("waking_rhythm")!!
        val some = figures(List(20) { 7.0 } + List(10) { if (it == 9) 7.0 else null }).filter { it.valid }
        val missing = runCatching { Rhythms.computes.getValue("timing").of(Work(method, listOf(some), Kept(emptyList()).known(Side.WITH))) }.exceptionOrNull()
        assertEquals(5, (missing as NotYet).days)
    }
}
