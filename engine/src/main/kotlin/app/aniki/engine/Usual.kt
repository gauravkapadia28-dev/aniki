package app.aniki.engine

import kotlin.math.abs

/** What is usual for one measure: the [middle], and the [spread] around it as a standard deviation would have it. [days] is how many it comes from. */
class Usual(val middle: Double, val spread: Double, val days: Int, val from: Long, val to: Long) {
    /** How many spreads [value] lies away from the middle, or null when all days were the same. */
    fun far(value: Double): Double? = if (spread > 0) (value - middle) / spread else null

    companion object {
        const val WINDOW = 60
        const val LEAST = 14

        /** From the middle distance to the standard deviation, as in a bell curve. One wild day hardly moves it. */
        private const val BELL = 1.4826

        val computes = mapOf(
            "usual" to Computation { work ->
                val some = work.only(like(work.first).takeLast(WINDOW))
                val usual = of(some) ?: throw NotYet(LEAST - some.size)
                mapOf("middle" to usual.middle, "spread" to usual.spread, "days" to usual.days)
            },
        )

        /**
         * The range over the last 60 valid days that were recorded [like] the day in question, or null before the 14th
         * (E5). Days that were recorded in another way, or only thinly, are not compared (E20).
         */
        fun of(figures: List<Figure>, like: Figure? = null): Usual? {
            val some = like(figures, like).takeLast(WINDOW)
            if (some.size < LEAST) return null
            val values = some.map { checkNotNull(it.value) }
            val middle = values.median()
            return Usual(middle, values.map { abs(it - middle) }.median() * BELL, some.size, some.first().day, some.last().day)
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
