package app.aniki.engine.find

import kotlin.math.max
import kotlin.math.sqrt

const val RUNS = 1000
const val DRIFT = 0.08
const val AHEAD = 7

fun back(z: Double, ordered: List<Double>): Double {
    val at = Bell.below(z) * (ordered.size + 1) - 1
    if (at <= 0) return ordered[0]
    if (at >= ordered.size - 1) return ordered[ordered.size - 1]
    val i = at.toInt()
    return ordered[i] + (at - i) * (ordered[i + 1] - ordered[i])
}

/** A standing link into one measure, a day or more later. */
class Push(val x: String, val lag: Int, val sign: Int, val belief: Belief)

/**
 * today: the date of the last position. That day is not over yet, so some measures may have no value for it.
 * pushes: id -> list of Push. Every id in cleaners has at least 28 values and 7 cleaned ones.
 * Returns id -> for each of 1000 runs the values of the 7 days after today.
 */
fun outlook(
    series: Map<String, DoubleArray>,
    cleaners: Map<String, Cleaner>,
    pushes: Map<String, List<Push>>,
    today: Long,
    draws: Draws,
    go: () -> Unit = {},
): Map<String, Array<DoubleArray>> {
    val ids = cleaners.keys.sorted()
    val size = series.getValue(ids[0]).size
    val dates = (0 until size).filter { t -> ids.any { !series.getValue(it)[t].isNaN() } }
    val own = ids.associateWith { m -> series.getValue(m).filter { !it.isNaN() } }
    val spreads = ids.associateWith { cleaners.getValue(it).spread() }
    val memories = ids.associateWith { cleaners.getValue(it).memory() }
    val weekly = ids.associateWith { m -> DoubleArray(7) { k -> cleaners.getValue(m).weekly(k) } }
    val kept = ids.associateWith { m -> pushes[m].orEmpty().filter { it.x in cleaners.keys } }
    val out = ids.associateWith { mutableListOf<DoubleArray>() }
    for (run in 0 until RUNS) {
        if (run % 10 == 0) go()
        val level = HashMap<String, Double>()
        val week = HashMap<String, DoubleArray>()
        val offset = HashMap<String, Double>()
        val strength = HashMap<String, DoubleArray>()
        val surprise = HashMap<String, MutableList<Double>>()
        val days = HashMap<String, MutableList<Double>>()
        for (m in ids) {
            val c = cleaners.getValue(m)
            val s = spreads.getValue(m)
            val phi = memories.getValue(m)
            level[m] = c.middle() + draws.bell() * s * sqrt((1 + phi) / (1 - phi) / c.level.size)
            week[m] = DoubleArray(7) { k ->
                weekly.getValue(m)[k] + draws.bell() * s / sqrt((c.weekN[k] + 4).toDouble())
            }
            val ld = c.lastDate
            offset[m] = if (ld != null && ld >= today - 1) c.lastOffset else 0.0
            val ps = kept.getValue(m)
            strength[m] = DoubleArray(ps.size) { i ->
                val p = ps[i]
                val u = draws.next()
                p.sign * (if (u < p.belief.small) SIZES[0] else if (u < p.belief.small + p.belief.large) SIZES[1] else 0.0)
            }
            surprise[m] = mutableListOf()
            days[m] = mutableListOf()
        }
        for (d in 0..AHEAD) {                               // 0 is today
            val t = dates[draws.pick(dates.size)]
            val fresh = HashMap<String, Double>()
            for (m in ids) {
                val v = series.getValue(m)[t]
                fresh[m] = if (!v.isNaN()) v else own.getValue(m)[draws.pick(own.getValue(m).size)]
            }
            for (m in ids) {
                if (d == 0 && !series.getValue(m)[size - 1].isNaN()) {
                    surprise.getValue(m).add(series.getValue(m)[size - 1])
                    continue
                }
                var pushed = 0.0
                var squares = 0.0
                val ps = kept.getValue(m)
                val gs = strength.getValue(m)
                for (i in ps.indices) {
                    val p = ps[i]
                    val g = gs[i]
                    var came = if (d - p.lag >= 0) surprise.getValue(p.x)[d - p.lag]
                               else series.getValue(p.x)[size - 1 + d - p.lag]
                    if (came.isNaN()) came = 0.0        // a gap pushes nothing
                    pushed += g * came
                    squares += g * g
                }
                surprise.getValue(m).add(pushed + sqrt(max(0.2, 1 - squares)) * fresh.getValue(m))
            }
            for (m in ids) {
                val c = cleaners.getValue(m)
                if (d == 0 && !series.getValue(m)[size - 1].isNaN()) continue
                level[m] = level.getValue(m) + DRIFT * draws.bell()
                offset[m] = memories.getValue(m) * offset.getValue(m) + spreads.getValue(m) * surprise.getValue(m)[d]
                if (d > 0) {
                    days.getValue(m).add(
                        back(level.getValue(m) + week.getValue(m)[Bell.weekday(today + d)] + offset.getValue(m), c.ordered),
                    )
                }
            }
        }
        for (m in ids) out.getValue(m).add(days.getValue(m).toDoubleArray())
    }
    return ids.associateWith { out.getValue(it).toTypedArray() }
}
