package app.aniki.engine.kit

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

class Waves(val mean: Double, val waves: List<DoubleArray>, val left: Double)

class DayWave(val mean: Double, val swing: Double, val top: Double, val count: Int)

/** The mean, each wave's (a, b), and what is left as a mean of squares. */
fun waves(points: List<Point>, turns: List<Double>): Waves? {
    val rows = points.map { pt ->
        val row = mutableListOf<Double>()
        for (p in turns) {
            row.add(cos(2 * PI * pt.t / p))
            row.add(sin(2 * PI * pt.t / p))
        }
        row.toDoubleArray()
    }
    val y = DoubleArray(points.size) { points[it].value }
    val fit = ridge(rows, y, 0.0) ?: return null
    var left = 0.0
    for (i in points.indices) {
        val d = points[i].value - line(fit, rows[i])
        left += d * d
    }
    left /= points.size
    val pairs = List(turns.size) { i ->
        doubleArrayOf(fit.weights[2 * i], fit.weights[2 * i + 1])
    }
    return Waves(fit.level, pairs, left)
}

/** The best of one, two or three waves (24, 12 and 8 hours). */
fun dayWave(points: List<Point>): DayWave? {
    var bestCost: Double? = null
    var bestW: Waves? = null
    var bestTurns: List<Double>? = null
    val n = points.size
    for (k in listOf(1, 2, 3)) {
        val turns = listOf(24.0, 12.0, 8.0).take(k)
        val w = waves(points, turns) ?: break
        val cost = n * ln(maxOf(w.left, 1e-12)) + (2 * k + 1) * ln(n.toDouble())
        if (bestCost != null && cost >= bestCost) break
        bestCost = cost
        bestW = w
        bestTurns = turns
    }
    if (bestW == null) return null
    val w = bestW
    val turns = bestTurns!!
    fun curve(h: Double): Double {
        var s = w.mean
        for (i in 0 until minOf(w.waves.size, turns.size)) {
            val a = w.waves[i][0]
            val b = w.waves[i][1]
            val p = turns[i]
            s += a * cos(2 * PI * h / p) + b * sin(2 * PI * h / p)
        }
        return s
    }
    val top = (0 until 288).maxWithOrNull(
        compareBy({ i: Int -> curve(i / 12.0) }, { i: Int -> -i }),
    )!! / 12.0
    return DayWave(
        w.mean,
        sqrt(w.waves[0][0] * w.waves[0][0] + w.waves[0][1] * w.waves[0][1]),
        top,
        turns.size,
    )
}

/** How much of the ups and downs a wave of this length explains, from 0 to 1 (Lomb and Scargle). */
fun power(points: List<Point>, turn: Double): Double {
    val m = points.sumOf { it.value } / points.size
    val whole = points.sumOf { (it.value - m) * (it.value - m) }
    if (whole == 0.0) return 0.0
    val w = 2 * PI / turn
    val off = atan2(
        points.sumOf { sin(2 * w * it.t) },
        points.sumOf { cos(2 * w * it.t) },
    ) / (2 * w)
    val c = points.sumOf { (it.value - m) * cos(w * (it.t - off)) }
    val s = points.sumOf { (it.value - m) * sin(w * (it.t - off)) }
    val cc = points.sumOf { cos(w * (it.t - off)) * cos(w * (it.t - off)) }
    val ss = points.sumOf { sin(w * (it.t - off)) * sin(w * (it.t - off)) }
    return ((if (cc > 1e-9) c * c / cc else 0.0) +
        (if (ss > 1e-9) s * s / ss else 0.0)) / whole
}
