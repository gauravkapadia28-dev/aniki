package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

/** E30: a day keeps its full weight, however old it is. */
class OldDaysTest {
    private val nobody = Kept(emptyList()).known(Side.WITH)

    /** Whole weeks, so that no day changes its day of the week. */
    private val far = 7 * 52 * 10L

    /** What judges each week that followed isn't compared: at the seam, other weeks follow. */
    private val past = setOf("kept", "score", "scored")

    private val computes = setOf("usual", "tendency", "trend", "against", "among", "curve", "age", "body_mass", "week", "runs", "steady", "lately", "lately_both")

    /** 300 invented days of a measure, with one that nobody saw between the first 194 and the rest, where a week begins, and those first ones moved [back]. */
    private fun days(measure: String, seed: Long, back: Long): List<Figure> {
        val r = Random(seed)
        return figures(List(300) { if (it == 194) null else (if (it < 195) 6.0 else 6.5) + r.nextGaussian() + if (it % 7 < 2) 0.5 else 0.0 })
            .filter { it.valid }.map { Figure(measure, if (it.day < 20_195) it.day - back else it.day, it.value, it.way, it.share, it.seen) }
    }

    private fun says(method: Method, back: Long): Map<String, Any?> {
        val inputs = method.reads.mapIndexed { i, some -> days(some.first(), 40L + i, back) }
        return Computations.all.getValue(method.compute).of(Work(method, inputs, nobody)) - past
    }

    @Test
    fun daysThatAreYearsOldCountAsBefore() {
        val methods = Register.own.methods.filter { it.compute in computes }
        assertEquals(computes, methods.map { it.compute }.toSet())
        // Those with `over` ask about the last days.
        for (method in methods.filter { "over" !in it.with }) assertEquals(method.id, says(method, 0), says(method, far))
    }

    @Test
    fun theUsualRangeAndWhatIsUnusualToday() {
        val sleep = Register.own.measure("sleep_hours")!!
        fun of(back: Long) = days("sleep_hours", 40, back).let { all ->
            val usual = Usual.of(all)!!
            val now = Newest.of(listOf(sleep), all.last().day) { _, from, to -> all.filter { it.day in from..to } }.single()
            listOf(usual.middle, usual.spread, usual.low, usual.high, usual.days, now.usual!!.middle, now.usual!!.days, now.lies)
        }
        assertEquals(of(0), of(far))
    }
}
