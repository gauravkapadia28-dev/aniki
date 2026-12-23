package app.aniki.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/** What the chapter on heart and strain works out beside the computations for all. Its words stand in the register, as those for [Formulas] do. */
object Heart {
    val computes = mapOf(
        /** The last seven days beside the sixty before them. With `log` the days are compared by their logarithms, as is usual for the variation from beat to beat. */
        "lately" to Computation { work ->
            val shift = shift(work, 0, work.first.last().day, work.method.with["log"] == true)
            Formulas.told(work, shift.now, shift.days, shift.side, "usual" to shift.usual)
        },

        /** The same for two measures at once. The entry has words for each pair of ways to go, as in `down_up`, and `within` for when one of them stays. */
        "lately_both" to Computation { work ->
            val last = work.inputs.maxOf { it.last().day }
            val a = shift(work, 0, last, log = true)
            val b = shift(work, 1, last, log = false)
            val side = if ("within" in listOf(a.side, b.side)) "within" else listOf(a, b).joinToString("_") { if (it.side == "above") "up" else "down" }
            Formulas.told(work, a.now, minOf(a.days, b.days), side, "usual" to a.usual, "other" to b.now, "other_usual" to b.usual)
        },

        /** How far apart the last days are, as a standard deviation, beside the `mean` of what others have and its `sd`. */
        "steady" to Computation { work ->
            val some = work.only(Usual.like(work.first).takeLast(work.method.number("over", 30.0).toInt()))
            if (some.size < work.method.days) throw NotYet(work.method.days - some.size)
            val own = spread(some.map { checkNotNull(it.value) })
            val numbers = requireNotNull(work.method.yardstick) { "it has nothing to compare with" }.numbers
            val (mean, sd) = numbers.getValue("mean") to numbers.getValue("sd")
            Formulas.told(work, own, some.size, if (own < mean - sd) "below" else if (own > mean + sd) "above" else "within", "others" to mean)
        },

        "fall" to Computation(::fall),
        "spells" to Computation(::spells),

        /** The phases of [Rhythms], said of what the entry is `about`. */
        "phases_of" to Computation { work ->
            val about = requireNotNull(work.method.with["about"] as? String) { "it doesn't say what it is about" }
            Rhythms.computes.getValue("phases").of(work).mapValues { (name, v) -> if (name == "says" || name == "rival") "$about: ${"$v".replaceFirstChar { it.lowercase() }}" else v }
        },
    )

    // This week and before

    private const val WEEK = 7
    private const val BEFORE = 60

    /** A week needs so many days, and what was before it so many. */
    private const val FEW = 3
    private const val LEAST = 14

    private class Shift(val now: Double, val usual: Double, val side: String, val days: Int)

    /**
     * How the week up to [last] lies to the days before it. It counts as another one if it is half a spread of the single
     * days away, and farther than chance would bring it in 95 weeks of 100. Neighbouring days resemble each other, so they
     * count for fewer than they are.
     */
    private fun shift(work: Work, input: Int, last: Long, log: Boolean): Shift {
        val some = Usual.like(work.inputs[input]).filter { it.day > last - WEEK - BEFORE && (!log || it.value!! > 0) }
        val (week, before) = some.partition { it.day > last - WEEK }
        if (week.size < FEW || before.size < LEAST) throw NotYet(maxOf(FEW - week.size, LEAST - before.size))
        work.only(some)
        fun values(figures: List<Figure>) = figures.map { f -> checkNotNull(f.value).let { if (log) ln(it) else it } }
        val old = values(before)
        val usual = old.average()
        val now = values(week).average()
        val spread = spread(old)
        val r = if (spread > 0) (before.zip(old).zipWithNext().filter { (a, b) -> b.first.day == a.first.day + 1 }.map { (a, b) -> (a.second - usual) * (b.second - usual) }.let { if (it.isEmpty()) 0.0 else it.average() } / spread.pow(2)).coerceIn(0.0, 0.8) else 0.0
        val chance = 1.96 * spread * sqrt((1 + r) / (1 - r) * (1.0 / week.size + 1.0 / before.size))
        val limit = maxOf(spread / 2, chance)
        fun back(x: Double) = if (log) exp(x) else x
        return Shift(back(now), back(usual), if (now > usual + limit) "above" else if (now < usual - limit) "below" else "within", some.size)
    }

    private fun spread(values: List<Double>) = values.average().let { mean -> sqrt(values.sumOf { (it - mean).pow(2) } / (values.size - 1)) }

    // From day to night

    /**
     * By how many hundredths the night (read first) lies below the waking day before it (read second), and what most of the
     * next nights will do. It is a statement like those of [Statements], about figures that are worked out here.
     */
    private fun fall(work: Work): Map<String, Any?> {
        val (nights, days) = work.method.reads.map { it.first() }
        val falls = falls(work.inputs[0], work.inputs[1])
        if (falls.size < work.method.days) throw NotYet(work.method.days - falls.size)
        val known = object : Known by work.known {
            override fun without(source: String, measure: String) = falls(work.known.without(source, nights), work.known.without(source, days))
        }
        val inner = Work(work.method, listOf(falls), known) { true.also { work.go() } }
        val says = Statements.computes.getValue("tendency").of(inner)
        val kept = inner.rests.values.single()
        val on = kept.map { it.day }.toSet()
        work.only(work.inputs[0].filter { it.day in on })
        work.only(work.inputs[1].filter { it.day + 1 in on })
        return says + ("usual_fall" to kept.map { checkNotNull(it.value) }.median())
    }

    /** The night of a date is the one that it began with, so the day before it has the date before. A date without the one or the other is blank. */
    private fun falls(nights: List<Figure>, days: List<Figure>): List<Figure> {
        val before = days.associateBy { it.day + 1 }
        return nights.mapNotNull { night ->
            val day = before[night.day] ?: return@mapNotNull null
            val both = night.valid && day.valid && day.value!! > 0
            Figure(night.measure, night.day, if (both) 100 * (1 - night.value!! / day.value!!) else null, night.way, minOf(night.share, day.share), emptyMap(), night.marks + day.marks, night.sure * day.sure)
        }
    }

    // When it ran high

    private const val LAST = 20
    private const val ROW = 3
    private const val WITHIN = 5
    private const val LONGEST = 28

    /** Before a year has passed, a number for two years would be a guess. */
    private const val YEAR = 365

    /**
     * The times at which a measure rose by more than two spreads above its last twenty values and stayed there for three in
     * a row within five days, after Quer and others, 2020. Such a spell is over with the first of three values in a row that
     * lie no more than one spread above what was usual before it. If that takes more than four weeks it is a new level.
     */
    private fun spells(work: Work): Map<String, Any?> {
        val some = work.only(Usual.like(work.first))
        if (some.size < work.method.days) throw NotYet(work.method.days - some.size)
        val v = some.map { checkNotNull(it.value) }
        val found = ArrayList<List<Any?>>()
        var i = LAST
        while (i + ROW <= v.size) {
            work.go()
            val before = v.subList(i - LAST, i)
            val usual = before.average()
            val spread = spread(before)
            val row = i until i + ROW
            // Values from long ago don't say what was usual just before.
            if (some[i].day - some[i - LAST].day > 2 * LAST || some[row.last].day - some[i].day >= WITHIN || row.any { v[it] <= usual + 2 * spread }) {
                i++
                continue
            }
            val over = (row.last + 1..v.size - ROW).firstOrNull { k -> (k until k + ROW).all { v[it] <= usual + spread } }
            val took = over?.let { some[it].day - some[i].day }?.takeIf { it <= LONGEST }
            found += listOf(some[i].day, (i until (over ?: v.size)).filter { some[it].day - some[i].day <= LONGEST }.maxOf { v[it] } - usual, took)
            i = if (took != null) over else (i until v.size).firstOrNull { some[it].day - some[i].day > LONGEST } ?: v.size
        }
        val span = some.last().day - some[LAST].day + 1
        val rate = found.size * 2.0 * YEAR / span
        val numbers = requireNotNull(work.method.yardstick) { "it has nothing to compare with" }.numbers
        val side = when {
            found.isEmpty() -> "none"
            span < YEAR -> "early"
            rate < numbers.getValue("low") -> "below"
            rate > numbers.getValue("high") -> "above"
            else -> "within"
        }
        val took = found.mapNotNull { (it[2] as Long?)?.toDouble() }
        return Formulas.told(work, rate, some.size, side, "times" to if (found.size == 1) "once" else "${found.size} times", "over_days" to span) +
            mapOf("usually_took" to took.takeIf { it.isNotEmpty() }?.median(), "spells" to found)
    }
}
