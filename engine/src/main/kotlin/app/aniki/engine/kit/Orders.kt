package app.aniki.engine.kit

import app.aniki.engine.find.Bell
import kotlin.math.abs
import kotlin.math.sqrt

class Point(val t: Double, val value: Double)

fun middle(some: List<Double>): Double = Bell.part(some.sorted(), 0.5)

/** The usual spread: 1.4826 times the middle distance from the middle. The plain spread where that is 0. */
fun scale(some: List<Double>): Double {
    val m = middle(some)
    val d = 1.4826 * middle(some.map { abs(it - m) })
    if (d > 0) return d
    val a = some.sum() / some.size
    return sqrt(some.sumOf { (it - a) * (it - a) } / some.size)
}

/** The middle of the slopes between all pairs of points (t, value). */
fun slope(points: List<Point>): Double? {
    val s = mutableListOf<Double>()
    for (i in points.indices) {
        val a = points[i]
        for (j in i + 1 until points.size) {
            val b = points[j]
            if (b.t != a.t) s.add((b.value - a.value) / (b.t - a.t))
        }
    }
    return if (s.isNotEmpty()) middle(s) else null
}

fun ranks(some: List<Double>): List<Double> {
    val order = some.sorted()
    return some.map { v ->
        order.count { it < v } + (order.count { it == v } + 1) / 2.0
    }
}

fun correlation(a: List<Double>, b: List<Double>): Double? {
    val ma = a.sum() / a.size
    val mb = b.sum() / b.size
    val aa = a.sumOf { (it - ma) * (it - ma) }
    val bb = b.sumOf { (it - mb) * (it - mb) }
    if (aa == 0.0 || bb == 0.0) return null
    var sum = 0.0
    for (i in 0 until minOf(a.size, b.size)) sum += (a[i] - ma) * (b[i] - mb)
    return sum / sqrt(aa * bb)
}

fun rankLink(a: List<Double>, b: List<Double>): Double? = correlation(ranks(a), ranks(b))

/** The steps that never fall and lie closest to the values. */
fun rising(values: List<Double>, weights: List<Double>): DoubleArray {
    val out = mutableListOf<DoubleArray>()
    for (i in 0 until minOf(values.size, weights.size)) {
        val v = values[i]
        val w = weights[i]
        out.add(doubleArrayOf(v, w, 1.0))
        while (out.size > 1 && out[out.size - 2][0] >= out[out.size - 1][0]) {
            val b = out.removeAt(out.size - 1)
            val a = out.removeAt(out.size - 1)
            out.add(doubleArrayOf((a[0] * a[1] + b[0] * b[1]) / (a[1] + b[1]), a[1] + b[1], a[2] + b[2]))
        }
    }
    val result = mutableListOf<Double>()
    for (step in out) {
        for (i in 0 until step[2].toInt()) result.add(step[0])
    }
    return result.toDoubleArray()
}

/** x: the values by position, None for a gap. How many days there would be if none resembled the one before. */
fun daysThatCount(x: DoubleArray): Double {
    val known = x.filter { !it.isNaN() }
    val n = known.size
    val m = known.sum() / n
    val whole = known.sumOf { (it - m) * (it - m) } / n
    if (whole == 0.0) return n.toDouble()
    var s = 0.0
    for (k in 1..minOf(28, x.size - 1)) {
        val some = mutableListOf<Double>()
        for (t in k until x.size) {
            if (!x[t].isNaN() && !x[t - k].isNaN()) {
                some.add((x[t] - m) * (x[t - k] - m))
            }
        }
        if (some.size < 10) break
        val r = some.sum() / some.size / whole
        if (r <= 0) break
        s += (1 - k.toDouble() / n) * r
    }
    return minOf(n.toDouble(), n.toDouble() / (1 + 2 * s))
}

/** Each effect drawn towards the mean of all, the more the less sure it is. */
fun pulled(effects: List<Double>, errors: List<Double>): List<Double> {
    val m = effects.sum() / effects.size
    val v = maxOf(
        0.0,
        effects.sumOf { (it - m) * (it - m) } / maxOf(1, effects.size - 1) -
            errors.sumOf { it * it } / errors.size,
    )
    return (0 until minOf(effects.size, errors.size)).map { i ->
        val e = effects[i]
        val s = errors[i]
        m + (e - m) * (if (v + s * s > 0) v / (v + s * s) else 0.0)
    }
}

/** Where `now` stands among earlier windows, from 0 to 1. */
fun place(windows: List<Double>, now: Double): Double {
    val less = windows.count { it < now }
    val equal = windows.count { it == now }
    return (less + 0.5 * equal + 0.5) / (windows.size + 1)
}

/** True for a reading that stands alone: more than 5 spreads from the middle of the 5 before and the 5 after, while the next
 * reading is back. */
fun slips(values: DoubleArray): List<Boolean> {
    fun off(i: Int, j: Int): Boolean {
        val around = mutableListOf<Double>()
        for (u in maxOf(0, i - 5) until i) around.add(values[u])
        for (u in i + 1 until minOf(values.size, i + 6)) around.add(values[u])
        if (around.size < 6) return false
        val m = middle(around)
        val s = 1.4826 * middle(around.map { abs(it - m) })
        return s > 0 && abs(values[j] - m) > 5 * s
    }
    return (0 until values.size).map { i -> off(i, i) && i + 1 < values.size && !off(i, i + 1) }
}
