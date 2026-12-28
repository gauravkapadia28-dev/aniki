package app.aniki.engine

import kotlin.math.abs
import kotlin.math.min

/** Whether some figures of a chapter still tell what all of it told (S20). */
object LeftAlone {
    /** With fewer dates than this a measure says too little to be compared. */
    private const val DATES = 7

    /** The measures of [whole] that have enough dates to be compared. */
    fun compared(whole: List<Figure>): Set<String> = dates(whole).keys

    /**
     * The measures that [part] knows: on at least half of the dates of [whole] it gives nearly the same number, which is one that differs by no more than a
     * quarter of the way from the lowest to the highest. [clocks] are the measures that are hours of the clock, where 23 and 1 are two hours apart.
     */
    fun known(whole: List<Figure>, part: List<Figure>, clocks: Set<String>): Set<String> {
        val there = part.filter { it.valid }.associateBy { it.measure to it.day }
        return dates(whole).filter { (measure, some) ->
            val clock = measure in clocks
            val values = some.map { it.value!! }
            val near = (if (clock) arc(values) else values.max() - values.min()) / 4
            2 * some.count { f -> there[measure to f.day]?.let { apart(f.value!!, it.value!!, clock) <= near } == true } >= some.size
        }.keys
    }

    private fun dates(whole: List<Figure>) = whole.filter { it.valid }.groupBy { it.measure }.filterValues { it.size >= DATES }

    private fun apart(a: Double, b: Double, clock: Boolean) = if (!clock) abs(a - b) else (a - b).mod(24.0).let { min(it, 24 - it) }

    /** The shortest stretch of the clock that holds all of [hours]: what is left of the day beside the widest gap between two of them. */
    private fun arc(hours: List<Double>): Double {
        val round = hours.map { it.mod(24.0) }.sorted()
        return 24 - (round.zipWithNext { a, b -> b - a } + (round.first() + 24 - round.last())).max()
    }
}
