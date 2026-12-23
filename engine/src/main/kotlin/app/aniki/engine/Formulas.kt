package app.aniki.engine

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Numbers of the owner's beside published ones (E8). An entry says in `with`: `over` how many of the last days, whether the
 * source took the `mean` or the middle of them, the `words` for what came out, a `caution` for a way that sees less than the
 * people of the source were seen, and from where on a `doctor` should look at it (P3),
 * with what it `says` then if the usual words don't fit.
 */
object Formulas {
    val computes = mapOf(
        /** Beside the span from `low` to `high`. */
        "against" to Computation { work -> against(work, recent(work)) },

        /** Weight in kilograms by the square of the height in metres, beside a span. The entry reads the weight first. */
        "body_mass" to Computation { work ->
            // An export has a height of 0 where nobody entered one.
            val tall = work.inputs[1].mapNotNull { it.value }.lastOrNull { it > 0 } ?: throw NotYet(1)
            against(work, recent(work).map { it / (tall * tall) }) + ("height" to tall)
        },

        /** Among people whose numbers lie around a `mean` with a spread of `sd`, as in a bell curve. */
        "among" to Computation { work ->
            val some = recent(work)
            val own = one(work, some)
            val far = (own - number(work, "mean")) / number(work, "sd")
            val lower = (bell(far) * 100).roundToInt().coerceIn(1, 99)
            told(work, own, some.size, if (far < -1) "below" else if (far > 1) "above" else "within", "lower_in_100" to lower, "others" to number(work, "mean"))
        },

        /**
         * On a published curve. The yardstick has its points: a number like the owner's, and how the people there fared
         * beside those of the first point. Between two points it goes straight, and beyond the last it stays.
         */
        "curve" to Computation { work ->
            val some = recent(work)
            val own = one(work, some)
            val points = yardstick(work).numbers.map { (x, y) -> x.toDouble() to y }.sortedBy { it.first }
            val side = if (own < points.first().first) "below" else if (own > points.last().first) "above" else "within"
            told(work, own, some.size, side, "in_100" to along(points, own) * 100)
        },

        /**
         * The age at which people in the middle of their group have the number of the owner. The yardstick has such points
         * for several groups, as in `men_24.6`. Outside of a group's ages it only says on which side.
         */
        "age" to Computation { work ->
            val some = recent(work)
            val own = one(work, some)
            val ages = yardstick(work).numbers.entries.groupBy({ it.key.substringBefore('_') }, { it.key.substringAfter('_').toDouble() to it.value }).mapValues { (_, points) ->
                val byAge = points.sortedBy { it.first }
                require(byAge.zipWithNext().all { (a, b) -> a.second > b.second }) { "its numbers don't fall with age" }
                val (young, old) = byAge.first() to byAge.last()
                if (own > young.second) "younger than ${say(young.first)}" else if (own < old.second) "older than ${say(old.first)}"
                else "${along(byAge.map { (age, value) -> value to age }.reversed(), own).roundToInt()}"
            }
            told(work, own, some.size, "within", *ages.map { (group, age) -> group to age }.toTypedArray())
        },
    )

    private fun yardstick(work: Work) = requireNotNull(work.method.yardstick) { "it has nothing to compare with" }
    private fun number(work: Work, name: String) = requireNotNull(yardstick(work).numbers[name]) { "its yardstick has no \"$name\"" }

    /** The last days, of those that were recorded alike (E20). */
    private fun recent(work: Work): List<Double> {
        val some = Usual.like(work.first).takeLast(work.method.number("over", 60.0).toInt())
        if (some.size < work.method.days) throw NotYet(work.method.days - some.size)
        return work.only(some).map { checkNotNull(it.value) }
    }

    private fun one(work: Work, some: List<Double>) = if (work.method.with["take"] == "mean") some.average() else some.median()

    private fun against(work: Work, some: List<Double>): Map<String, Any?> {
        val low = number(work, "low")
        val high = number(work, "high")
        val own = one(work, some)
        return told(
            work, own, some.size, if (own < low) "below" else if (own > high) "above" else "within",
            "low" to low, "high" to high, "days_below" to some.count { it < low }, "days_above" to some.count { it > high },
        )
    }

    /** The result, and the sentence that the entry has for this [side], with the numbers filled in. */
    internal fun told(work: Work, own: Double, days: Int, side: String, vararg more: Pair<String, Any?>): Map<String, Any?> {
        val with = work.method.with
        val out = linkedMapOf("yours" to own, "days" to days, "side" to side, *more)
        val words = requireNotNull(part(with, "words")[side]) { "it has no words for \"$side\"" }
        out["in_words"] = HOLE.replace("$words") { hole -> requireNotNull(out[hole.groupValues[1]]) { "nothing is called ${hole.value}" }.let { if (it is Double) say(it) else "$it" } }
        work.rests.getValue(work.first.first().measure).last().way?.let { part(with, "caution")[it] }?.let { out["mind_that"] = it }
        val doctor = part(with, "doctor")
        if (days >= LASTS && ((doctor["below"] as? Number)?.let { own < it.toDouble() } == true || (doctor["above"] as? Number)?.let { own > it.toDouble() } == true)) out["advice"] = doctor["says"] ?: DOCTOR
        return out
    }

    private fun part(with: Map<String, Any?>, name: String): Map<*, *> = with[name] as? Map<*, *> ?: emptyMap<Any, Any>()

    /** Straight from point to point, which are in order. Beyond the ends it stays as it is there. */
    internal fun along(points: List<Pair<Double, Double>>, x: Double): Double {
        if (x <= points.first().first) return points.first().second
        val (a, b) = points.zipWithNext().firstOrNull { (_, b) -> x <= b.first } ?: return points.last().second
        return a.second + (b.second - a.second) * (x - a.first) / (b.first - a.first)
    }

    /** The share of a bell curve that lies below [far] spreads from its middle, by formula 26.2.17 of Abramowitz and Stegun. */
    internal fun bell(far: Double): Double {
        val t = 1 / (1 + 0.2316419 * abs(far))
        val beyond = exp(-far * far / 2) / sqrt(2 * PI) * t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
        return if (far < 0) beyond else 1 - beyond
    }

    private fun say(x: Double) = String.format(Locale.ROOT, if (abs(x) >= 100) "%,.0f" else "%.1f", x).removeSuffix(".0")

    private val HOLE = Regex("""\{(\w+)\}""")
    private const val DOCTOR = "This lies far from what is usual among others, and it has lasted. A watch can be wrong about it, so it may mean nothing, but show it to a doctor."

    /** One day is no reason for advice, because it can be a mistake (P3). */
    private const val LASTS = 3
}
