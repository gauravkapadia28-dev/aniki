package app.aniki.engine.find

import kotlin.math.sqrt

class Guess(val right: Int, val judged: Int, val by: String, val lag: Int)

private class GuessRow(val chance: Double, val lag: Int, val x: String, val sign: Int)

private fun guessLess(a: GuessRow, b: GuessRow?): Boolean {
    if (b == null) return true
    if (a.chance != b.chance) return a.chance < b.chance
    if (a.lag != b.lag) return a.lag < b.lag
    return a.x < b.x
}

/**
 * How often the best of the other measures told on which side of usual an entry would lie.
 * At each review the one that went best with the entries so far is chosen, and it is judged on the 28 days after.
 * Returns (right, judged, id of the last one chosen, its lag), or None if nothing was judged.
 */
fun guessed(series: Map<String, DoubleArray>, told: String, others: List<String>, first: Long): Guess? {
    val size = series.getValue(told).size
    var right = 0
    var judged = 0
    var chosen: Triple<String, Int, Int>? = null
    for (t in 0 until size) {
        val pick = chosen
        if (pick != null) {
            val (x, lag, sign) = pick
            val a = series.getValue(x)[t - lag]
            val b = series.getValue(told)[t]
            if (!a.isNaN() && !b.isNaN() && a != 0.0 && b != 0.0) {
                judged += 1
                if ((a * b > 0) == (sign > 0)) right += 1
            }
        }
        if (Math.floorMod(first + t, REVIEW.toLong()).toInt() != 0) continue
        var best: GuessRow? = null
        for (lag in 0 until 2) {
            for (x in others.sorted()) {
                val xs = series.getValue(x)
                val ys = series.getValue(told)
                val some = pairs(xs.copyOfRange(0, minOf(t + 1, xs.size)), ys.copyOfRange(0, minOf(t + 1, ys.size)), lag)
                var xx = 0.0
                var yy = 0.0
                var xy = 0.0
                for ((p, q) in some) {
                    xx += p * p
                    yy += q * q
                    xy += p * q
                }
                if (some.size < PAIRS || xx == 0.0 || yy == 0.0) continue
                val row = GuessRow(Bell.chance(xy / sqrt(xx * yy), some.size), lag, x, if (xy > 0) 1 else -1)
                if (guessLess(row, best)) best = row
            }
        }
        val row = best
        if (row != null) chosen = Triple(row.x, row.lag, row.sign)
    }
    val last = chosen
    return if (judged > 0) Guess(right, judged, last!!.first, last.second) else null
}
