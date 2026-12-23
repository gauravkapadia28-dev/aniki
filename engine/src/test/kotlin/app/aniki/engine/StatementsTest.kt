package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

private const val HOUR = 3_600_000.0

/** What says "80% sure" has to be right 80 times in 100. */
class StatementsTest {
    /** For each of many people a limit is drawn, and it is said after some weeks whether most of the next 28 nights are shorter. The nights to come decide. */
    private fun score(seeds: LongRange): List<Pair<Double, Boolean>> {
        val r = Random(seeds.first)
        return seeds.flatMap { seed ->
            val one = Invented(seed, 130, Invented.Habit.entries[(seed % 5).toInt()], phone = false)
            val nights = one.sleeps.filter { it.length > 3 * HOUR }.sortedBy { it.from }.map { it.length / HOUR }
            List(12) {
                val limit = nights.sorted()[(nights.size * (0.3 + 0.4 * r.nextDouble())).toInt()] + 0.001
                val yes = nights.map { it < limit }
                val n = 28 + r.nextInt(60)
                val sure = Statements.most(yes.take(n))
                val came = yes.drop(n).take(Statements.AHEAD).count { it }
                if (came * 2 == Statements.AHEAD) null else if (sure >= 0.5) sure to (came * 2 > Statements.AHEAD) else 1 - sure to (came * 2 < Statements.AHEAD)
            }.filterNotNull()
        }
    }

    @Test
    fun itIsRightAsOftenAsItSays() {
        val all = score(5_000L..5_249L)
        for ((from, to) in listOf(0.5 to 0.65, 0.65 to 0.75, 0.75 to 0.85, 0.85 to 0.95, 0.95 to 1.01)) all.filter { it.first >= from && it.first < to }.let { some -> println("%.2f to %.2f: says %.3f, is %.3f, %d times".format(from, to, some.map { it.first }.average(), some.count { it.second } / some.size.toDouble(), some.size)) }
        val eighty = all.filter { it.first in 0.75..0.85 }
        assertTrue("${eighty.size}", eighty.size > 200)
        assertEquals(eighty.map { it.first }.average(), eighty.count { it.second } / eighty.size.toDouble(), 0.05)
    }

    @Test
    fun aStatementSaysWhatItRestsOnAndWhatWouldChangeIt() {
        val method = Register.own.method("short_nights")!!
        fun says(values: List<Double>) = Statements.computes.getValue("tendency").of(Work(method, listOf(figures(values)), Kept(emptyList()).known(Side.WITH)))
        val r = Random(7)
        val short = says(List(120) { 6 + r.nextGaussian() })
        assertEquals("Most of your nights are shorter than seven hours", short["says"])
        assertTrue("$short", short["sure"] as Double > 0.95 && (short["rival_sure"] as Double) < 0.5 && (short["change"] as Int) > 30 && (short["score"] as Double) < 0.05 && short["scored"] == 3)
        val few = says(List(28) { 6 + r.nextGaussian() })
        assertTrue("fewer days, sooner another mind", (few["change"] as Int) < (short["change"] as Int))
        // Long at weekends only: the rival has it.
        val week = says(List(120) { if (Math.floorMod(20_000L + it + 3, 7L) >= 5) 9.0 else 6.0 })
        assertTrue("$week", week["rival_sure"] as Double > 0.95)
    }
}
