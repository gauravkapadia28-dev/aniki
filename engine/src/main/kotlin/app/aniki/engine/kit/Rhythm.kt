package app.aniki.engine.kit

import app.aniki.engine.find.Draws
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class RunOf(val at: Int, val mean: Double)

class PulseClock(val hour: Double, val swing: Double, val beats: Double, val k: Double)

class TwoLines(val high: Double, val phase: Int, val miss: Double)

class SwingsBack(val c1: Double, val c2: Double, val days: Double?, val left: Double?)

class OrderInDays(val order: Double, val most: List<Int>)

class RhythmFound(val days: Double, val power: Double, val chance: Double)

/** The squared size of a Morlet wavelet of 24 hours at noon. Null if over a quarter of the 48 hours
 *  on either side is empty. */
fun waveletDay(hours: DoubleArray, noon: Int): Double? {
    val x = hours.copyOf()
    var i = 0
    while (i < x.size) {
        if (x[i].isNaN()) {
            var j = i
            while (j < x.size && x[j].isNaN()) j += 1
            if (0 < i && j < x.size && j - i <= 3) {
                for (q in i until j) {
                    x[q] = x[i - 1] + (x[j] - x[i - 1]) * (q - i + 1) / (j - i + 1)
                }
            }
            i = j
        } else {
            i += 1
        }
    }
    for (side in listOf((noon - 48) until noon, (noon + 1) until (noon + 49))) {
        var empty = 0
        for (t in side) {
            if (t < 0 || t >= x.size || x[t].isNaN()) empty += 1
        }
        if (empty > 12) return null
    }
    val known = x.filter { !it.isNaN() }
    val m = known.sum() / known.size
    val s = sqrt(known.sumOf { (it - m) * (it - m) } / known.size)
    if (s == 0.0) return null
    val scaleH = 24 * (6 + sqrt(2.0 + 36.0)) / (4 * PI)
    var re = 0.0
    var im = 0.0
    for (t in maxOf(0, noon - 96) until minOf(x.size, noon + 97)) {
        if (x[t].isNaN()) continue
        val u = (t - noon) / scaleH
        val g = PI.pow(-0.25) * exp(-u * u / 2) * (x[t] - m) / s
        re += g * cos(6 * u)
        im -= g * sin(6 * u)
    }
    return (re * re + im * im) / scaleH
}

/** The first run of `length` values with the lowest (or highest) mean. */
fun runOf(values: DoubleArray, length: Int, lowest: Boolean): RunOf? {
    var best: RunOf? = null
    for (i in 0..(values.size - length)) {
        val some = mutableListOf<Double>()
        for (v in values.copyOfRange(i, i + length)) {
            if (!v.isNaN()) some.add(v)
        }
        if (some.size < 0.8 * length) continue
        val m = some.sum() / some.size
        val b = best
        if (b == null || (if (lowest) m < b.mean - 1e-9 else m > b.mean + 1e-9)) {
            best = RunOf(i, m)
        }
    }
    return best
}

/** Detrended fluctuation analysis: the slope of log F(n) against log n. */
fun scaling(x: DoubleArray, lengths: List<Int>, bendOrder: Int = 2): Double? {
    val known = x.filter { !it.isNaN() }
    val m = known.sum() / known.size
    var total = 0.0
    val y = mutableListOf<Double>()
    for (v in x) {
        total += if (v.isNaN()) 0.0 else v - m
        y.add(total)
    }
    val points = mutableListOf<DoubleArray>()
    for (n in lengths) {
        var squares = 0.0
        var pieces = 0
        var a = 0
        while (a <= x.size - n) {
            var gap = false
            for (v in x.copyOfRange(a, a + n)) if (v.isNaN()) gap = true
            if (gap) {
                a += n
                continue
            }
            val rows = List(n) { i ->
                DoubleArray(bendOrder) { pIndex ->
                    val p = pIndex + 1
                    (2.0 * i / (n - 1) - 1).pow(p)
                }
            }
            val fit = ridge(rows, y.subList(a, a + n).toDoubleArray(), 0.0)
            if (fit == null) {
                a += n
                continue
            }
            var sq = 0.0
            for (r in 0 until n) {
                val d = y[a + r] - line(fit, rows[r])
                sq += d * d
            }
            squares += sq / n
            pieces += 1
            a += n
        }
        if (pieces >= 6) {
            points.add(doubleArrayOf(ln(n.toDouble()), 0.5 * ln(squares / pieces)))
        }
    }
    if (points.size < 3) return null
    val fit = ridge(points.map { doubleArrayOf(it[0]) }, points.map { it[1] }.toDoubleArray(), 0.0)
    return fit!!.weights[0]
}

/** Forger's model: the hours of the lowest x, one for each day from the 15th on. */
fun bodyClock(lux: DoubleArray, days: Int): List<Double> {
    var x = -0.084
    var z = -1.096
    var n = 0.456
    val h = 1.0 / 12
    class Change(val x: Double, val z: Double, val n: Double)
    fun change(x: Double, z: Double, n: Double, light: Double): Change {
        val a = 0.05 * sqrt(maxOf(0.0, light) / 9500.0)
        val b = 33.75 * (1 - n) * a * (1 - 0.4 * x) * (1 - 0.4 * z)
        return Change(
            PI / 12 * (z + b),
            PI / 12 * (0.23 * (z - 4 * z.pow(3) / 3) - x * ((24.0 / (0.99669 * 24.2)).pow(2) + 0.55 * b)),
            60 * (a * (1 - n) - 0.0075 * n),
        )
    }
    val out = mutableListOf<Double>()
    var lowX: Double? = null
    var lowT = 0.0
    for (i in 0 until days * 288) {
        val light = lux[i / 6]
        val k1 = change(x, z, n, light)
        val k2 = change(x + h / 2 * k1.x, z + h / 2 * k1.z, n + h / 2 * k1.n, light)
        val k3 = change(x + h / 2 * k2.x, z + h / 2 * k2.z, n + h / 2 * k2.n, light)
        val k4 = change(x + h * k3.x, z + h * k3.z, n + h * k3.n, light)
        x += h / 6 * (k1.x + 2 * k2.x + 2 * k3.x + k4.x)
        z += h / 6 * (k1.z + 2 * k2.z + 2 * k3.z + k4.z)
        n += h / 6 * (k1.n + 2 * k2.n + 2 * k3.n + k4.n)
        if (lowX == null || x < lowX!!) {
            lowX = x
            lowT = (i + 1) * h
        }
        if ((i + 1) % 288 == 0) {
            if (i / 288 >= 14) out.add(lowT)
            lowX = null
        }
    }
    return out
}

/** The best hour, swing, beats per step and k of a pulse fitted to the blocks of a day. */
fun pulseClock(blocksOfDay: List<DoubleArray>): PulseClock? {
    var bestLeft: Double? = null
    var bestHour = 0.0
    var bestSwing = 0.0
    var bestBeats = 0.0
    var bestK = 0.0
    for (hour4 in 0 until 96) {
        val rows = blocksOfDay.map { b ->
            doubleArrayOf(-cos(PI / 12 * (b[0] - hour4 / 4.0)), b[2])
        }
        for (k100 in listOf(0, 30, 50, 70, 80, 90, 95, 98)) {
            val k = k100 / 100.0
            val a = mutableListOf<DoubleArray>()
            val b = mutableListOf<Double>()
            for (i in 1 until rows.size) {
                if (abs(blocksOfDay[i][0] - blocksOfDay[i - 1][0] - 1.0 / 12) > 1e-6) continue
                a.add(
                    doubleArrayOf(
                        rows[i][0] - k * rows[i - 1][0],
                        rows[i][1] - k * rows[i - 1][1],
                    ),
                )
                b.add(blocksOfDay[i][1] - k * blocksOfDay[i - 1][1])
            }
            val fit = if (b.size > 10) ridge(a, b.toDoubleArray(), 0.0) else null
            if (fit == null || fit.weights[0] < 0) continue
            var left = 0.0
            for (i in a.indices) {
                val d = b[i] - line(fit, a[i])
                left += d * d
            }
            val bl = bestLeft
            if (bl == null || left < bl) {
                bestLeft = left
                bestHour = hour4 / 4.0
                bestSwing = fit.weights[0]
                bestBeats = fit.weights[1]
                bestK = k
            }
        }
    }
    return if (bestLeft == null) null else PulseClock(bestHour, bestSwing, bestBeats, bestK)
}

/** The hour at which the pressure to sleep meets the line. */
fun fallsAsleep(pressure: Double, woke: Double, high: Double, phase: Int): Double? {
    for (i in 0 until 48 * 12) {
        val t = woke + i / 12.0
        if (1 - (1 - pressure) * exp(-(t - woke) / 18.2) >= high + 0.10 * sin(2 * PI * (t - phase) / 24)) {
            return t
        }
    }
    return null
}

/** The line that best fits when sleep came: high, phase, and mean miss in hours. */
fun twoLines(nights: List<DoubleArray>): TwoLines? {
    var best: TwoLines? = null
    for (h in 35 until 86 step 5) {
        for (phase in 0 until 24) {
            var s = 0.5
            var off = 0.0
            var n = 0
            for (i in nights.indices) {
                val woke = nights[i][0]
                val asleep = nights[i][1]
                val slept = nights[i][2]
                val t = fallsAsleep(s, woke, h / 100.0, phase)
                if (i >= 5) {
                    off += if (t != null) minOf(6.0, abs(t - asleep)) else 6.0
                    n += 1
                }
                s = (1 - (1 - s) * exp(-(asleep - woke) / 18.2)) * exp(-slept / 4.2)
            }
            val b = best
            if (n != 0 && (b == null || off / n < b.miss - 1e-12)) {
                best = TwoLines(h / 100.0, phase, off / n)
            }
        }
    }
    return best
}

/** Fit value = a + b · slow - c · quick with b and c not below 0. */
fun echo(effort: DoubleArray, value: DoubleArray, quick: Double, slow: Double): Fit {
    var q = 0.0
    var s = 0.0
    val rows = mutableListOf<DoubleArray>()
    val y = mutableListOf<Double>()
    for (i in 0 until minOf(effort.size, value.size)) {
        val e = effort[i]
        val v = value[i]
        val add = if (e.isNaN()) 0.0 else e
        val qn = q * exp(-1.0 / quick) + add
        val sn = s * exp(-1.0 / slow) + add
        q = qn
        s = sn
        if (!v.isNaN()) {
            rows.add(doubleArrayOf(s, -q))
            y.add(v)
        }
    }
    val yArr = y.toDoubleArray()
    val fit = ridge(rows, yArr, 0.0)
    if (fit != null && fit.weights.minOrNull()!! >= 0) return fit
    val mean = y.sum() / y.size
    var best = Fit(mean, doubleArrayOf(0.0, 0.0))
    var left = y.sumOf { (it - mean) * (it - mean) }
    for (i in 0..1) {
        val one = ridge(rows.map { doubleArrayOf(it[i]) }, yArr, 0.0)
        if (one == null || one.weights[0] < 0) continue
        var now = 0.0
        for (j in rows.indices) {
            val d = y[j] - line(one, doubleArrayOf(rows[j][i]))
            now += d * d
        }
        if (now < left) {
            best = Fit(
                one.level,
                if (i == 0) doubleArrayOf(one.weights[0], 0.0) else doubleArrayOf(0.0, one.weights[0]),
            )
            left = now
        }
    }
    return best
}

/** The swing of two days back and one day back: c1, c2, days of a turn or null, and what is left after a day. */
fun swingsBack(x: DoubleArray): SwingsBack {
    val rows = mutableListOf<DoubleArray>()
    val y = mutableListOf<Double>()
    for (t in 2 until x.size) {
        if (x[t].isNaN() || x[t - 1].isNaN() || x[t - 2].isNaN()) continue
        rows.add(doubleArrayOf(x[t - 1], x[t - 2]))
        y.add(x[t])
    }
    val fit = ridge(rows, y.toDoubleArray(), 0.0)!!
    val c1 = fit.weights[0]
    val c2 = fit.weights[1]
    if (c1 * c1 + 4 * c2 >= 0) return SwingsBack(c1, c2, null, null)
    val left = sqrt(-c2)
    return SwingsBack(c1, c2, 2 * PI / acos(c1 / (2 * left)), left)
}

/** The order of each three days in a row: 1 if all six orders are equally common, and the most common one. */
fun orderInDays(x: DoubleArray): OrderInDays {
    val count = mutableMapOf<List<Int>, Int>()
    for (i in 0 until x.size - 2) {
        val a = x[i]
        val b = x[i + 1]
        val c = x[i + 2]
        if (a.isNaN() || b.isNaN() || c.isNaN()) continue
        val values = doubleArrayOf(a, b, c)
        val k = (0..2).sortedWith(compareBy({ values[it] }, { it }))
        count[k] = (count[k] ?: 0) + 1
    }
    val n = count.values.sum()
    var sum = 0.0
    for (v in count.values) {
        val p = v.toDouble() / n
        sum += p * ln(p)
    }
    val keys = count.keys.sortedWith(compareBy({ it[0] }, { it[1] }, { it[2] }))
    var most = keys[0]
    for (k in keys) {
        if (count[k]!! > count[most]!!) most = k
    }
    return OrderInDays(-sum / ln(6.0), most)
}

/** Periods of 3 to 60 days with four turns or more: days, power, chance. */
fun rhythmFound(x: DoubleArray, draws: Draws, tries: Int = 1000): RhythmFound {
    val size = x.size
    val some = x.indices.filter { !x[it].isNaN() }.map { Point(it.toDouble(), x[it]) }
    val grid = mutableListOf<Double>()
    var f = 1.0 / 60
    while (f <= 1.0 / 3) {
        if (f * size >= 4) grid.add(1 / f)
        f += 1.0 / (5 * size)
    }
    fun top(p: List<Point>): Int {
        var best = 0
        var bestPower = power(p, grid[0])
        for (k in 1 until grid.size) {
            val pw = power(p, grid[k])
            if (pw > bestPower || (pw == bestPower && grid[k] > grid[best])) {
                best = k
                bestPower = pw
            }
        }
        return best
    }
    val ownIndex = top(some)
    val ownPower = power(some, grid[ownIndex])
    var hits = 0
    for (i in 0 until tries) {
        val o = blocks(size, 7, draws)
        val y = o.map { x[it] }
        val points = y.indices.filter { !y[it].isNaN() }.map { Point(it.toDouble(), y[it]) }
        if (power(points, grid[top(points)]) >= ownPower) hits += 1
    }
    return RhythmFound(grid[ownIndex], ownPower, (hits + 1).toDouble() / (tries + 1))
}
