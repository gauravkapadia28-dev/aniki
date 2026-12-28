package app.aniki.engine

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * What is usual for one measure: the [middle], and the [spread] around it as a standard deviation would have it. [values]
 * are the days that it comes from, the smallest first.
 */
class Usual(val middle: Double, val spread: Double, private val values: List<Double>, val from: Long, val to: Long) {
    val days get() = values.size

    // Where most days are alike, such as days without a workout, only the others say how far such a day reaches.
    private val others = if (values.count { it == middle } * 2 > values.size) values.filter { it != middle } else values

    // Many measures reach farther to one side than to the other: a night can end much later than usual, but not much earlier.
    private val down = maxOf(spread, distance(others.filter { it <= middle }, middle))
    private val up = maxOf(spread, distance(others.filter { it >= middle }, middle))

    /** Where most days lie. It never goes beyond what there has been, so nobody usually walks fewer than no steps. */
    val low = maxOf(middle - MOST * down, values.first())
    val high = minOf(middle + MOST * up, values.last())

    /** How many spreads [value] lies away from the middle, or null when all days were the same. */
    fun far(value: Double): Double? = if (spread > 0) (value - middle) / spread else null

    /**
     * How [value] lies to the range. [among] is how many figures are looked at together: the more there are, the farther out
     * one has to lie, or something would be called unusual every day. It also has to be rare among the days themselves,
     * because some measures have a wild day now and then as a matter of course.
     */
    fun lies(value: Double, among: Int = 1): Lies {
        val below = value < middle
        val rare = values.count { if (below) it <= value else it >= value } <= days / RARE
        return when {
            spread > 0 && rare && abs(value - middle) > limit(among, days) * (if (below) down else up) -> if (below) Lies.FAR_BELOW else Lies.FAR_ABOVE
            value < low -> Lies.BELOW
            value > high -> Lies.ABOVE
            else -> Lies.WITHIN
        }
    }

    companion object {
        /** So many of the last valid days decide which way of recording counts. The days that were recorded so all count, however old (E30). */
        const val WINDOW = 60
        const val LEAST = 14

        /** From the middle distance to the standard deviation, as in a bell curve. One wild day hardly moves it. */
        private const val BELL = 1.4826

        /** The same from the mean distance, for measures that are alike on more than half of the days. */
        private const val FLAT = 1.2533

        /** Of a bell curve, 8 days in 10 lie within so many spreads. */
        private const val MOST = 1.2816

        /** One day in so many may have been as far out before. */
        private const val RARE = 40

        /** How often a day would be called unusual if all measures followed the bell curve. Real days are wilder, and with this about one in twenty is. */
        private const val FALSE_ALARM = 0.01

        private fun distance(values: List<Double>, middle: Double) = if (values.isEmpty()) 0.0 else values.map { abs(it - middle) }.let { off -> off.median().takeIf { it > 0 }?.times(BELL) ?: (off.average() * FLAT) }

        /** The same for [values] that are in order. Their distances from the [middle] need no sorting then: they grow to both sides of it. */
        internal fun spread(values: List<Double>, middle: Double): Double {
            var up = values.binarySearch(middle).let { if (it < 0) -it - 1 else it }
            var down = up - 1
            var last = 0.0
            var next = 0.0
            for (i in 0..values.size / 2) {
                last = next
                next = if (down < 0 || up < values.size && values[up] - middle < middle - values[down]) abs(values[up++] - middle) else abs(values[down--] - middle)
            }
            val median = if (values.size % 2 == 1) next else (last + next) / 2
            return if (median > 0) median * BELL else values.sumOf { abs(it - middle) } / values.size * FLAT
        }

        /** Beyond how many spreads one of [among] figures is unusual. A spread that comes from few [days] is itself in doubt, and that takes more. */
        private fun limit(among: Int, days: Int): Double {
            val tail = (1 - (1 - FALSE_ALARM).pow(1.0 / among)) / 2
            // The bell curve's own limit, after Abramowitz and Stegun 26.2.23, and then Student's in its first terms.
            val t = sqrt(-2 * ln(tail))
            val z = t - (2.515517 + 0.802853 * t + 0.010328 * t * t) / (1 + 1.432788 * t + 0.189269 * t * t + 0.001308 * t * t * t)
            // The middle distance knows about as much as a standard deviation from a third of the days.
            val free = days / 3.0
            return z + (z.pow(3) + z) / (4 * free) + (5 * z.pow(5) + 16 * z.pow(3) + 3 * z) / (96 * free * free)
        }

        val computes = mapOf(
            "usual" to Computation { work ->
                val some = work.only(like(work.first))
                val usual = of(some) ?: throw NotYet(LEAST - some.size)
                mapOf("middle" to usual.middle, "spread" to usual.spread, "days" to usual.days)
            },
        )

        /**
         * The range over all valid days that were recorded [like] the day in question, or null before the 14th
         * (E5). Days that were recorded in another way, or only thinly, are not compared (E20).
         */
        fun of(figures: List<Figure>, like: Figure? = null): Usual? {
            val some = like(figures, like)
            if (some.size < LEAST) return null
            val values = some.map { checkNotNull(it.value) }.sorted()
            val middle = values.median()
            return Usual(middle, distance(values, middle), values, some.first().day, some.last().day)
        }

        /** Those of [figures] that were recorded like [one], or in the way that was the most common of late. */
        fun like(figures: List<Figure>, one: Figure? = null): List<Figure> {
            val valid = figures.filter { it.valid }
            val recent = valid.takeLast(WINDOW)
            val model = one ?: recent.maxByOrNull { a -> recent.count { it.alike(a) } } ?: return emptyList()
            return valid.filter { it.alike(model) }
        }
    }
}

/**
 * The middle and the spread that [Usual.of] finds, kept up while days are added one after the other, so that years of
 * them don't have to be sorted again for each night. It comes to the same numbers, to the last digit.
 */
internal class Growing {
    private val alike = HashMap<Triple<String?, Boolean, Boolean>, ArrayList<Double>>()

    private fun of(f: Figure) = alike.getOrPut(Triple(f.way, Mark.THIN in f.marks, Mark.SPARING in f.marks)) { ArrayList() }

    fun add(f: Figure) {
        if (!f.valid) return
        val values = of(f)
        val at = values.binarySearch(f.value!!)
        values.add(if (at < 0) -at - 1 else at, f.value)
    }

    /** Whether there are days enough that were recorded like [one] to say what is usual. */
    fun enough(one: Figure) = of(one).size >= Usual.LEAST

    /** As [Usual.far] of the days that were recorded like [one], of which there are [enough]. */
    fun far(one: Figure): Double? {
        val values = of(one)
        val middle = values.median()
        val spread = Usual.spread(values, middle)
        return if (spread > 0) (one.value!! - middle) / spread else null
    }
}

/** Where a figure lies to its usual range. Only what is far is called unusual. */
enum class Lies {
    FAR_BELOW, BELOW, WITHIN, ABOVE, FAR_ABOVE;

    val far get() = this == FAR_BELOW || this == FAR_ABOVE
}

/**
 * The newest [figure] of a [measure] against the days before it. [usual] is null as long as [missing] more days are needed.
 * [soFar] says that its day isn't over and that it can only grow. [lasts] says that it has been far out, on the same side, for some days.
 */
class Against(val measure: Measure, val figure: Figure, val usual: Usual?, val missing: Int, val lies: Lies, val soFar: Boolean, val lasts: Boolean)

/** What *Now* shows (S5). */
object Newest {
    /** So many figures in a row have to lie far out before that is said to last, and all within a week. */
    private const val ROW = 3
    private const val WEEK = 7

    /** What can only grow until its day is over. */
    private val GROWS = setOf(Take.SUM, Take.COUNT, Take.HIGH, Take.LONGEST)

    /**
     * Each measure on the date [today], or on the day before if today can't be told yet. A measure that nobody saw on
     * either is left out. [figures] gives those of a measure between two dates, the oldest first.
     */
    fun of(measures: List<Measure>, today: Long, figures: (String, Long, Long) -> List<Figure>): List<Against> {
        val all = measures.associateWith { figures(it.id, Long.MIN_VALUE, today) }
        fun usual(m: Measure, one: Figure) = Usual.of(all.getValue(m).filter { it.day < one.day }, one)
        val told = measures.mapNotNull { m -> all.getValue(m).lastOrNull { it.valid }?.takeIf { it.day >= today - 1 }?.let { Triple(m, it, usual(m, it)) } }
        val among = told.count { it.third != null }.coerceAtLeast(1)
        // A day that isn't over can already have more than whole days ever had.
        val early = measures.mapNotNull { m ->
            val f = all.getValue(m).lastOrNull()?.takeIf { it.day == today && !it.valid && it.value != null && m.way(it.way)?.take in GROWS } ?: return@mapNotNull null
            val whole = Figure(f.measure, f.day, f.value, f.way, 1.0, f.seen)
            usual(m, whole)?.takeIf { it.lies(f.value!!, among) == Lies.FAR_ABOVE }?.let { Against(m, f, it, 0, Lies.FAR_ABOVE, soFar = true, lasts = false) }
        }.associateBy { it.measure }
        return (told.map { (m, f, usual) ->
            early[m] ?: if (usual == null) {
                Against(m, f, null, Usual.LEAST - Usual.like(all.getValue(m).filter { it.day < f.day }, f).size, Lies.WITHIN, soFar = false, lasts = false)
            } else {
                val lasts = lasts(all.getValue(m), f, among)
                Against(m, f, usual, 0, lasts ?: usual.lies(f.value!!, among), soFar = false, lasts = lasts != null)
            }
        } + early.values.filter { e -> told.none { it.first == e.measure } }).sortedBy { measures.indexOf(it.measure) }
    }

    /** Where the last few figures all lie, if that is far out. They are held against the days before that week, or a fever would become usual by lasting. */
    private fun lasts(all: List<Figure>, last: Figure, among: Int): Lies? {
        val week = last.day - WEEK
        val row = all.filter { it.valid && it.day > week && it.day <= last.day }.takeLast(ROW)
        val before = Usual.of(all.filter { it.day <= week }, last) ?: return null
        return row.takeIf { it.size == ROW }?.map { before.lies(it.value!!, among) }?.distinct()?.singleOrNull()?.takeIf { it.far }
    }
}
