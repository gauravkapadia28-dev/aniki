package app.aniki.engine

import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Whether something is more or less than before (E5, E9, E25), on days whose level is known. */
class TrendsTest {
    private val method = Register.own.method("steps_trend")!!
    private val nobody = Kept(emptyList()).known(Side.WITH)

    private fun raw(figures: List<Figure>, known: Known = nobody) = Trends.computes.getValue("trend").of(Work(method, listOf(figures), known))
    private fun of(values: List<Double>) = says(figures(values))
    private fun says(figures: List<Figure>, known: Known = nobody) = Statement.of(Result(method.id, 1, Side.WITH, Standing.RUNS, Json.fields(Json.write(raw(figures, known)))))!!

    /** The cautions in it were found with the dice 9000. People whose level stays, wanders or jumps, with days that hang together and a week in them. What is called 80% sure has to come true 80 times in 100. */
    @Test
    fun itIsRightAsOftenAsItSays() {
        val r = Random(9_100)
        val tomorrow = ArrayList<Pair<Double, Double>>()
        val all = List(30_000) {
            val pace = r.nextDouble() * 0.6
            val wander = if (it % 3 == 0) 0.0 else 0.08 * r.nextDouble()
            val jump = if (it % 3 == 2) r.nextGaussian() else 0.0
            val on = 40 + r.nextInt(100)
            val weekend = r.nextGaussian()
            var level = 0.0
            var hold = 0.0
            val days = List(28 * 5 + r.nextInt(40)) { i ->
                level += wander * r.nextGaussian() + if (i == on) jump else 0.0
                hold = pace * hold + r.nextGaussian()
                level + hold + if (Rhythms.weekday(20_000L + i) >= 5) weekend else 0.0
            }
            val n = 84 + r.nextInt(days.size - 28 - 84 + 1)
            val said = raw(figures(days.take(n)))
            val held = days.drop(n).take(7).count { d -> d > said["before"] as Double }
            val up = said["says"] == method.with["up"]
            tomorrow += said["tomorrow"] as Double to if (days[n] > said["before"] as Double == up) 1.0 else 0.0
            said["sure"] as Double to if (held > 3 == up) 1.0 else 0.0
        }
        fun kept(name: String, all: List<Pair<Double, Double>>, to: Double) {
            for (from in listOf(0.5, 0.6, 0.7, 0.8, 0.9).filter { it < to }) all.filter { it.first >= from && it.first < if (from + 0.1 >= to) 1.0 else from + 0.1 }.let { some ->
                println("$name from %.2f: says %.3f, is %.3f, %d times".format(from, some.map { it.first }.average(), some.map { it.second }.average(), some.size))
                assertTrue("$name $from: ${some.size}", some.size > 300)
                assertEquals("$name $from", some.map { it.first }.average(), some.map { it.second }.average(), 0.05)
            }
        }
        kept("week", all, 1.0)
        kept("tomorrow", tomorrow, 1.0)
    }

    private val r = Random(9_200)
    private fun around(level: Double, days: Int) = List(days) { level + 1_000 * r.nextGaussian() }

    @Test
    fun itSaysWhichWayAndKeepsTheScore() {
        val more = of(around(6_000.0, 120) + around(9_000.0, 28))
        assertEquals("You walk more than you did in the months before", more.says)
        assertTrue("${more.sure} ${more.rivalSure} ${more.change}", more.sure > 0.85 && more.rivalSure < 0.1 && more.change!! in 8..28)
        val less = of(around(6_000.0, 112) + around(9_000.0, 84) + around(5_000.0, 28))
        assertEquals("You walk less than you did in the months before", less.says)
        assertEquals("judged at the end of every seventh day", 20, less.kept.size)
        assertTrue("it once said the opposite", less.kept.any { it.sure < 0.2 })
    }

    @Test
    fun whereNothingChangedItIsNotSure() {
        val said = List(40) { of(around(6_000.0, 150)) }
        assertTrue("${said.map { it.sure }.average()}", said.map { it.sure }.average() < 0.65)
        assertTrue(said.count { it.rivalSure > 0.5 } > 30)
        of(List(100) { 80.0 }).run { assertTrue("always the same: $sure", sure == 0.5 && rivalSure > 0.9) }
    }

    /** E20: the watch was new on the 60th day, and counts more than the phone did. That is no change of its owner. */
    @Test
    fun anotherSourceIsNoChange() {
        val days = figures(around(5_000.0, 60), way = "phone") + figures(around(8_000.0, 60), first = 20_060)
        assertEquals(24, (runCatching { raw(days) }.exceptionOrNull() as NotYet).days)
    }

    /** E9: what is left without the only source is nothing, and what another one gets wrong shows. */
    @Test
    fun aSourceIsTakenOut() {
        val truth = around(6_000.0, 120) + around(9_000.0, 60)
        val known = object : Known by nobody {
            override val sources = listOf("alone", "misled", "unused")
            override fun without(source: String, measure: String) = when (source) {
                "alone" -> figures(truth.map { null })
                "misled" -> figures(truth.mapIndexed { i, v -> if (i < 120) v + 6_000 else v }, way = "phone")
                else -> figures(truth)
            }
        }
        val without = says(figures(truth), known).without.associateBy { it.source }
        assertEquals(setOf("alone", "misled"), without.keys)
        assertEquals(null, without.getValue("alone").sure)
        assertTrue("it would say the opposite", without.getValue("misled").sure!! < 0.2)
    }

    /** E24: it can't be surer than the days that it rests on. */
    @Test
    fun doubtfulDaysMakeItDoubtful() {
        val days = figures(around(6_000.0, 120) + around(9_000.0, 28))
        val doubted = says(days.map { Figure(it.measure, it.day, it.value, it.way, it.share, it.seen, sure = 0.6) })
        assertTrue("${doubted.sure}", doubted.sure < 0.81 && doubted.rests < 0.61)
    }
}
