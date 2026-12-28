package app.aniki.engine.kit

import kotlin.math.abs
import kotlin.math.exp

class Fit(val level: Double, val weights: DoubleArray)

/** The x with a·x = b, by elimination with the largest pivot first. Null if there is no single answer. */
fun solve(a: List<DoubleArray>, b: DoubleArray): DoubleArray? {
    val n = b.size
    val m = a.indices.map { a[it] + b[it] }.toMutableList()
    for (i in 0 until n) {
        var p = i
        for (r in i + 1 until n) {
            if (abs(m[r][i]) > abs(m[p][i])) p = r
        }
        if (abs(m[p][i]) < 1e-12) return null
        val swap = m[i]
        m[i] = m[p]
        m[p] = swap
        for (r in i + 1 until n) {
            val f = m[r][i] / m[i][i]
            for (c in i..n) m[r][c] -= f * m[i][c]
        }
    }
    val x = DoubleArray(n)
    for (i in n - 1 downTo 0) {
        var s = 0.0
        for (c in i + 1 until n) s += m[i][c] * x[c]
        x[i] = (m[i][n] - s) / m[i][i]
    }
    return x
}

/** rows: the inputs of each day, without a 1 in front. `hold` keeps the coefficients small, never the constant. */
fun ridge(rows: List<DoubleArray>, y: DoubleArray, hold: Double): Fit? {
    val k = rows[0].size
    val a = List(k + 1) { DoubleArray(k + 1) }
    val b = DoubleArray(k + 1)
    for (index in rows.indices) {
        val row = rows[index]
        val v = y[index]
        val full = doubleArrayOf(1.0) + row
        for (i in 0..k) {
            b[i] += full[i] * v
            for (j in 0..k) a[i][j] += full[i] * full[j]
        }
    }
    for (i in 1..k) a[i][i] += hold
    val x = solve(a, b)
    return if (x == null) null else Fit(x[0], x.copyOfRange(1, k + 1))
}

fun line(fit: Fit, row: DoubleArray): Double {
    var s = fit.level
    for (i in 0 until minOf(fit.weights.size, row.size)) s += fit.weights[i] * row[i]
    return s
}

/** The same for a chance: ln(p / (1 - p)) = constant + coefficients · inputs. Twenty-five steps of Newton. */
fun logistic(rows: List<DoubleArray>, yes: List<Boolean>, hold: Double): Fit? {
    val k = rows[0].size
    var w = DoubleArray(k + 1)
    for (step in 0 until 25) {
        val a = List(k + 1) { DoubleArray(k + 1) }
        val b = DoubleArray(k + 1)
        for (index in rows.indices) {
            val row = rows[index]
            val v = yes[index]
            val full = doubleArrayOf(1.0) + row
            var z = 0.0
            for (i in 0..k) z += w[i] * full[i]
            val p = 1.0 / (1 + exp(-maxOf(-30.0, minOf(30.0, z))))
            for (i in 0..k) {
                b[i] += full[i] * ((if (v) 1.0 else 0.0) - p)
                for (j in 0..k) a[i][j] += full[i] * full[j] * p * (1 - p)
            }
        }
        for (i in 0..k) {
            a[i][i] += if (i == 0) 1e-6 else hold
            if (i > 0) b[i] -= hold * w[i]
        }
        val d = solve(a, b)
        if (d == null) return null
        w = DoubleArray(k + 1) { i -> w[i] + maxOf(-2.0, minOf(2.0, d[i])) }
        if (d.maxOf { abs(it) } < 1e-9) break
    }
    return Fit(w[0], w.copyOfRange(1, k + 1))
}

fun odds(fit: Fit, row: DoubleArray): Double {
    return 1.0 / (1 + exp(-maxOf(-30.0, minOf(30.0, line(fit, row)))))
}

val HOLDS = listOf(1.0, 10.0, 100.0)

/** The mean miss on days that were not learnt from: fit on the days before, judge on the next 28, move on by 28. */
fun ahead(
    rows: List<DoubleArray>,
    y: DoubleArray,
    fitted: (List<DoubleArray>, DoubleArray, Double) -> Fit?,
    miss: (Fit, DoubleArray, Double) -> Double,
    first: Int,
    hold: Double,
): Double? {
    var off = 0.0
    var n = 0
    var t = first
    while (t < y.size) {
        val fit = fitted(rows.subList(0, t), y.copyOfRange(0, t), hold)
        for (i in t until minOf(y.size, t + 28)) {
            if (fit != null) {
                off += miss(fit, rows[i], y[i])
                n += 1
            }
        }
        t += 28
    }
    return if (n > 0) off / n else null
}

/** The strength of the hold that does best on later blocks. The larger one if two are level. */
fun held(
    rows: List<DoubleArray>,
    y: DoubleArray,
    fitted: (List<DoubleArray>, DoubleArray, Double) -> Fit?,
    miss: (Fit, DoubleArray, Double) -> Double,
    first: Int,
): Double {
    var bestOff: Double? = null
    var bestHold = 100.0
    for (hold in HOLDS) {
        val off = ahead(rows, y, fitted, miss, first, hold)
        if (off != null && (bestOff == null || off <= bestOff)) {
            bestOff = off
            bestHold = hold
        }
    }
    return bestHold
}
