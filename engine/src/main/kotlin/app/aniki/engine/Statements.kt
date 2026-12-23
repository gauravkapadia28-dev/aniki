package app.aniki.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What is said of its owner. A statement is about days that are still to come, so that they can show it wrong: "most of
 * your nights are short" means that most of the next ones will be. Each names how sure it is, the rival that comes
 * closest and what would change it (E25), and is scored on the days that followed (E9).
 */
object Statements {
    /** A statement is about so many of the next valid days. */
    const val AHEAD = 28

    val computes = mapOf(
        /** Whether most days lie `below` a number. The entry has the words for `yes` and for `no`. */
        "tendency" to Computation { work ->
            val limit = work.method.number("below", Double.NaN)
            require(limit.isFinite()) { "it doesn't say below what" }
            val days = work.first.map { it.day to (checkNotNull(it.value) < limit) }
            val yes = days.map { it.second }
            val sure = most(yes)
            val holds = sure >= 0.5
            // What it would have said at the end of each month, and what came of it.
            val kept = (work.method.days..yes.size - AHEAD step AHEAD).map { n ->
                work.go()
                val said = most(yes.subList(0, n))
                val came = yes.subList(n, n + AHEAD).count { it } * 2 > AHEAD
                listOf(days[n - 1].first, said, came)
            }
            val (free, other) = days.partition { (day, _) -> Math.floorMod(day + 3, 7L) >= 5 }.let { (a, b) -> a.map { it.second } to b.map { it.second } }
            mapOf(
                "says" to work.method.with[if (holds) "yes" else "no"], "sure" to maxOf(sure, 1 - sure), "days" to yes.size, "share" to yes.count { it } / yes.size.toDouble(),
                "rival" to "It depends on the day: ${hundred(other)} in 100 from Monday to Friday, ${hundred(free)} in 100 on Saturdays and Sundays",
                "rival_sure" to split(free, other), "change" to turns(yes, holds),
                "moved" to kept.map { listOf(it[0], it[1]) }, "score" to kept.takeIf { it.isNotEmpty() }?.map { (_, said, came) -> ((said as Double) - (if (came as Boolean) 1 else 0)).let { it * it } }?.average(), "scored" to kept.size,
            )
        },
    )

    /**
     * How likely it is that more than half of the next days are a yes, after [days]. Neighbouring days resemble each
     * other, so they count for fewer than they are.
     */
    fun most(days: List<Boolean>): Double {
        val weight = weight(days)
        val a = days.count { it } * weight + 0.5
        val b = days.count { !it } * weight + 0.5
        // The days ahead hang together as well.
        val ahead = (AHEAD * weight).roundToInt().coerceAtLeast(1)
        return (0..ahead).sumOf { k ->
            val p = exp(gamma(ahead + 1.0) - gamma(k + 1.0) - gamma(ahead - k + 1.0) + beta(a + k, b + ahead - k) - beta(a, b))
            if (k * 2 > ahead) p else if (k * 2 == ahead) p / 2 else 0.0
        }
    }

    private fun weight(days: List<Boolean>): Double {
        val mean = days.count { it } / days.size.toDouble()
        if (mean == 0.0 || mean == 1.0) return 1.0
        val r = days.zipWithNext().sumOf { (x, y) -> ((if (x) 1 else 0) - mean) * ((if (y) 1 else 0) - mean) } / (days.size * mean * (1 - mean))
        return ((1 - r) / (1 + r)).coerceIn(0.1, 1.0)
    }

    /** How likely it is that the two kinds of days differ, if that was as likely as not before. */
    private fun split(a: List<Boolean>, b: List<Boolean>): Double {
        fun one(x: List<Boolean>) = beta(x.count { it } + 1.0, x.count { !it } + 1.0)
        return 1 / (1 + exp(one(a + b) - one(a) - one(b)))
    }

    /** How many days in a row would have to be the other way before it says the opposite. */
    private fun turns(days: List<Boolean>, holds: Boolean): Int? = (1..200).firstOrNull { n -> most(days + List(n) { !holds }) >= 0.5 != holds }

    private fun hundred(days: List<Boolean>) = if (days.isEmpty()) 0 else (100.0 * days.count { it } / days.size).roundToInt()

    private fun beta(a: Double, b: Double) = gamma(a) + gamma(b) - gamma(a + b)

    /** The logarithm of the gamma function, after Lanczos. */
    private fun gamma(x: Double): Double {
        val c = doubleArrayOf(76.18009172947146, -86.50532032941677, 24.01409824083091, -1.231739572450155, 0.1208650973866179e-2, -0.5395239384953e-5)
        val t = x + 5.5
        return (x + 0.5) * ln(t) - t + ln(sqrt(2 * Math.PI) * (1.000000000190015 + c.withIndex().sumOf { (i, v) -> v / (x + i + 1) }) / x)
    }
}
