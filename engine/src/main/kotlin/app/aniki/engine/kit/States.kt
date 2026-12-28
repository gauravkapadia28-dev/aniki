package app.aniki.engine.kit

import app.aniki.engine.find.Draws
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

class States(
    val fit: Double,
    val means: List<Double>,
    val spreads: List<Double>,
    val steps: List<List<Double>>,
    val chances: List<Double>,
)

class Hills(val top: List<Hill>, val valley: Double?) {
    class Hill(val height: Double, val x: Double, val y: Double)
}

class OneBringsNext(val more: Double, val fade: Double)

/** x: one number a day, NaN for a gap. */
fun states(x: DoubleArray, k: Int, draws: Draws, starts: Int = 20): States {
    val known = x.filter { !it.isNaN() }.sorted()
    val sc0 = scale(known)
    val s0 = if (sc0 != 0.0) sc0 else 1.0
    var bestFit: Double? = null
    var bestMu = mutableListOf<Double>()
    var bestSd = mutableListOf<Double>()
    var bestStep = listOf<List<Double>>()
    var bestAt = listOf<Double>()
    for (start in 0 until starts) {
        val mu = (0 until k).map { known[draws.pick(known.size)] }.sorted().toMutableList()
        val sd = MutableList(k) { s0 }
        val step: MutableList<MutableList<Double>> =
            if (k > 1) {
                MutableList(k) { i ->
                    MutableList(k) { j -> if (i == j) 0.9 else 0.1 / (k - 1) }
                }
            } else {
                mutableListOf(mutableListOf(1.0))
            }
        var at = MutableList(k) { 1.0 / k }
        var last: Double? = null
        var fit = 0.0
        var f = mutableListOf<MutableList<Double>>()
        for (turn in 0 until 100) {
            f = mutableListOf()
            val scales = mutableListOf<Double>()
            for (t in x.indices) {
                val v = x[t]
                var p: List<Double> = if (t == 0) {
                    at.toList()
                } else {
                    (0 until k).map { j ->
                        (0 until k).sumOf { i -> f.last()[i] * step[i][j] }
                    }
                }
                if (!v.isNaN()) {
                    p = (0 until k).map { j ->
                        p[j] * (exp(-0.5 * ((v - mu[j]) / sd[j]).pow(2)) / (sd[j] * sqrt(2 * Math.PI)) + 1e-300)
                    }
                }
                val c = p.sum()
                f.add(p.map { it / c }.toMutableList())
                scales.add(c)
            }
            fit = 0.0
            for (t in x.indices) if (!x[t].isNaN()) fit += ln(scales[t])
            var b = MutableList(k) { 1.0 }
            val g = arrayOfNulls<List<Double>>(x.size)
            val count = MutableList(k) { MutableList(k) { 0.0 } }
            for (t in x.size - 1 downTo 0) {
                val w = (0 until k).map { i -> f[t][i] * b[i] }
                var c = w.sum()
                g[t] = w.map { it / c }
                if (t > 0) {
                    val v = x[t]
                    val e = (0 until k).map { j ->
                        if (v.isNaN()) {
                            1.0
                        } else {
                            exp(-0.5 * ((v - mu[j]) / sd[j]).pow(2)) / (sd[j] * sqrt(2 * Math.PI)) + 1e-300
                        }
                    }
                    val joint = (0 until k).map { i ->
                        (0 until k).map { j -> f[t - 1][i] * step[i][j] * e[j] * b[j] }
                    }
                    c = joint.sumOf { row -> row.sum() }
                    for (i in 0 until k) {
                        for (j in 0 until k) count[i][j] += joint[i][j] / c
                    }
                    b = (0 until k).map { i ->
                        (0 until k).sumOf { j -> step[i][j] * e[j] * b[j] }
                    }.toMutableList()
                    c = b.sum()
                    b = b.map { it / c }.toMutableList()
                }
            }
            for (j in 0 until k) {
                var w = 0.0
                for (t in x.indices) if (!x[t].isNaN()) w += g[t]!![j]
                if (w < 1) continue
                mu[j] = x.indices.filter { !x[it].isNaN() }.sumOf { t -> g[t]!![j] * x[t] } / w
                sd[j] = maxOf(
                    0.1 * s0,
                    sqrt(x.indices.filter { !x[it].isNaN() }.sumOf { t -> g[t]!![j] * (x[t] - mu[j]).pow(2) } / w),
                )
                val total = count[j].sum()
                step[j] = (0 until k).map { i ->
                    (count[j][i] + (if (i == j) 1.0 else 0.1)) / (total + 1 + 0.1 * (k - 1))
                }.toMutableList()
            }
            at = g[0]!!.toMutableList()
            if (last != null && abs(fit - last!!) < 1e-4) break
            last = fit
        }
        if (bestFit == null || fit > bestFit!!) {
            bestFit = fit
            bestMu = mu.toMutableList()
            bestSd = sd.toMutableList()
            bestStep = step.map { it.toList() }
            bestAt = f.last().toList()
        }
    }
    val order = (0 until k).sortedBy { bestMu[it] }
    return States(
        bestFit!!,
        order.map { bestMu[it] },
        order.map { bestSd[it] },
        order.map { i -> order.map { j -> bestStep[i][j] } },
        order.map { bestAt[it] },
    )
}

/** The hills of the density of pairs of numbers, highest first, and the lowest point between the first two as a share of the lower hill. */
fun hills(points: List<Point>, size: Int = 25): Hills {
    val n = points.size
    val h = n.toDouble().pow(-1.0 / 6.0)
    val lo = listOf(points.minOf { it.t }, points.minOf { it.value })
    val hi = listOf(points.maxOf { it.t }, points.maxOf { it.value })
    fun dens(x: Double, y: Double): Double =
        points.sumOf { exp(-((x - it.t).pow(2) + (y - it.value).pow(2)) / (2 * h * h)) } / n
    val gx = (0 until size).map { i -> lo[0] + (hi[0] - lo[0]) * i / (size - 1) }
    val gy = (0 until size).map { i -> lo[1] + (hi[1] - lo[1]) * i / (size - 1) }
    val d = gx.map { x -> gy.map { y -> dens(x, y) } }
    val top = mutableListOf<Hills.Hill>()
    for (i in 0 until size) {
        for (j in 0 until size) {
            val here = d[i][j]
            var high = true
            for (a in maxOf(0, i - 2) until minOf(size, i + 3)) {
                for (b in maxOf(0, j - 2) until minOf(size, j + 3)) {
                    if (here < d[a][b]) high = false
                }
            }
            if (high) top.add(Hills.Hill(here, gx[i], gy[j]))
        }
    }
    top.sortWith(
        compareByDescending<Hills.Hill> { it.height }.thenByDescending { it.x }.thenByDescending { it.y },
    )
    if (top.size < 2) return Hills(top, null)
    val p = top[0]
    val q = top[1]
    val a = p.x
    val b = p.y
    val c = q.x
    val e = q.y
    val valley = (0..20).minOf { s ->
        dens(a + (c - a) * s / 20, b + (e - b) * s / 20)
    } / q.height
    return Hills(top, valley)
}

/** days: minutes from 0 of the unlocks in order. usual: rate a minute by hour. called: which of them a notice called for. */
fun oneBringsNext(days: List<List<Double>>, usual: List<Double>, called: List<List<Boolean>>): OneBringsNext {
    var best: Double? = null
    var bestA = 0.0
    var bestB = 0.0
    for (a100 in 0 until 95 step 5) {
        for (minutes in listOf(1, 2, 3, 5, 10, 20)) {
            val a = a100 / 100.0
            val b = 1.0 / minutes
            var mu = 1.0
            var whole = 0.0
            var fit = 0.0
            for (turn in 0 until 20) {
                var own = 0.0
                fit = 0.0
                for ((d, c) in days.zip(called)) {
                    var near = 0.0
                    var last: Double? = null
                    for ((t, by) in d.zip(c)) {
                        if (last != null) near = (near + 1) * exp(-b * (t - last!!))
                        last = t
                        if (by) continue
                        val base = usual[(t / 60).toInt() % 24] * mu
                        val rate = maxOf(1e-12, base + a * b * near)
                        own += base / rate
                        fit += ln(rate)
                    }
                }
                whole = usual.sum() * 60 * days.size
                val new = own / whole
                if (abs(new - mu) < 1e-6) break
                mu = maxOf(1e-6, new)
            }
            var boost = 0.0
            for (d in days) for (t in d) boost += a * (1 - exp(-b * (1440 - t)))
            fit -= mu * whole + boost
            if (best == null || fit > best!! + 1e-9) {
                best = fit
                bestA = a
                bestB = b
            }
        }
    }
    return OneBringsNext(bestA, bestB)
}
