package app.aniki.engine

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Numbers of the owner's beside published ones (E8). An entry says in `with`: `over` how many of the last days, whether the
 * source took the `mean` or the middle of them, the `words` for what came out, a `caution` for a way that sees less than the
 * people of the source were seen, and from where on Aniki calls it far out (P3), with what `lasts` then.
 */
object Formulas {
    val computes = mapOf(
        /** Beside the span from `low` to `high`. */
        "against" to Computation { work -> against(work, recent(work)) },

        /** Weight in kilograms by the square of the height in metres, beside a span. The entry reads the weight first. */
        "body_mass" to Computation { work ->
            val tall = tall(work)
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

    /** The last height that was entered. An export has a height of 0 where nobody entered one. */
    private fun tall(work: Work) = work.inputs[1].mapNotNull { it.value }.lastOrNull { it > 0 } ?: throw NotYet(1)

    private fun yardstick(work: Work) = requireNotNull(work.method.yardstick) { "it has nothing to compare with" }
    private fun number(work: Work, name: String) = requireNotNull(yardstick(work).numbers[name]) { "its yardstick has no \"$name\"" }

    /** The days that were recorded alike (E20), all of them, or the last so many if the question is about those and the entry says `over`. */
    private fun recent(work: Work): List<Double> {
        val alike = Usual.like(work.first)
        val some = alike.takeLast(work.method.number("over", alike.size.toDouble()).toInt())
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
        val far = part(with, "far")
        lasting(work, far, own, days)?.let { out["lasts"] = it }
        return out
    }

    /**
     * What lies far out now. A comparison takes all days, and years of them say nothing of the last ones, so this is the
     * middle of the last [NEWEST] days with a reading. An entry that looks at the last days only is taken as it is.
     */
    private fun lasting(work: Work, far: Map<*, *>, own: Double, days: Int): String? {
        if (far.isEmpty()) return null
        val recent = if ("over" in work.method.with) null else Usual.like(work.first).takeLast(NEWEST).map { checkNotNull(it.value) }
        val count = recent?.size ?: days
        if (count < LASTS) return null
        // The weight for the height is worked out of the reading, as the whole is.
        val now = recent?.median()?.let { if (work.method.compute == "body_mass") it / tall(work).pow(2) else it } ?: own
        val beyond = when {
            (far["below"] as? Number)?.let { now < it.toDouble() } == true -> "below"
            (far["above"] as? Number)?.let { now > it.toDouble() } == true -> "above"
            else -> return null
        }
        return "Over the last $count days with a reading it lay $beyond ${say((far[beyond] as Number).toDouble())}."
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

    private const val NEWEST = 7

    /** One day is no reason to call it far out, because it can be a mistake (P3). */
    private const val LASTS = 3
}
