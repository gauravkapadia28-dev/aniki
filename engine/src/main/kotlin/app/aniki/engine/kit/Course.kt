package app.aniki.engine.kit

import app.aniki.engine.find.Bell.weekday
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class FromBefore(val next: DoubleArray, val off: List<Double>)

class InTurns(val levels: Map<Int, Double>, val wave: DoubleArray, val weekdays: DoubleArray)

class Yearly(val height: Double, val top: Double, val drift: Double, val left: Double)

class HasAUsual(val pull: Double, val spread: Double)

class LineThroughFew(val mean: Double, val error: Double)

class DaysForMean(val trust: Double, val days: Double?)

class PulledBack(val k: Double, val course: Double, val noise: Double)

class TwoMonths(val other: Double, val same: Double)

class OftenEnough(val mean: Double, val highest: Double, val lowest: Double)

/** Tomorrow = Σ c · one of the last `lags` days. Returns the next `ahead` values and, for each distance, the root mean square miss. */
fun fromBefore(x: DoubleArray, lags: Int, hold: Double, ahead: Int): FromBefore? {
    val rows = mutableListOf<DoubleArray>()
    val y = mutableListOf<Double>()
    for (t in lags until x.size) {
        var gap = false
        for (u in t - lags..t) if (x[u].isNaN()) gap = true
        if (gap) continue
        rows.add(DoubleArray(lags) { k -> x[t - 1 - k] })
        y.add(x[t])
    }
    val fit = if (y.size > lags + 20) ridge(rows, y.toDoubleArray(), hold) else null
    if (fit == null) return null
    fun play(last: DoubleArray): DoubleArray {
        val past = last.map { if (it.isNaN()) 0.0 else it }.toMutableList()
        for (i in 0 until ahead) {
            past.add(line(fit, DoubleArray(lags) { k -> past[past.size - 1 - k] }))
        }
        return past.drop(last.size).toDoubleArray()
    }
    val off = List(ahead) { mutableListOf<Double>() }
    for (t in lags until x.size) {
        var gap = false
        for (u in t - lags until t) if (x[u].isNaN()) gap = true
        if (gap) continue
        val values = play(x.copyOfRange(t - lags, t))
        for (i in values.indices) {
            if (t + i < x.size && !x[t + i].isNaN()) {
                val d = values[i] - x[t + i]
                off[i].add(d * d)
            }
        }
    }
    return FromBefore(
        play(x.copyOfRange(x.size - lags, x.size)),
        off.map { sqrt(it.sum() / it.size) },
    )
}

fun whereItStands(now: List<Double>, others: List<Double>): Double {
    if (others.isEmpty()) return now.sum() / now.size
    val n = now.size
    return (now.sum() + 14 * others.sum() / others.size) / (n + 14)
}

/** One table of coefficients for all targets, of which only the strongest directions of its forecasts are kept. */
fun severalAtOnce(rows: List<DoubleArray>, targets: List<DoubleArray>, hold: Double, kept: Int): List<Fit> {
    val fits = targets.map { ridge(rows, it, hold)!! }
    val k = rows[0].size
    val m = targets.size
    val said = fits.map { f -> DoubleArray(rows.size) { i -> line(f, rows[i]) - f.level } }
    val s = List(m) { i ->
        DoubleArray(m) { j ->
            (0 until said[i].size).sumOf { t -> said[i][t] * said[j][t] }
        }
    }
    val keep = directions(s).take(kept).map { it.direction }
    val p = List(m) { i ->
        DoubleArray(m) { j ->
            keep.sumOf { d -> d[i] * d[j] }
        }
    }
    return List(m) { i ->
        Fit(fits[i].level, DoubleArray(k) { c ->
            (0 until m).sumOf { j -> p[i][j] * fits[j].weights[c] }
        })
    }
}

/** The T of e^(-days / T) that fits the correlations after 1, 2, 3, 5 and 7 days best. */
fun recoveryTime(x: DoubleArray): Double? {
    val known = x.filter { !it.isNaN() }
    val m = known.sum() / known.size
    val variance = known.sumOf { (it - m) * (it - m) } / known.size
    val r = linkedMapOf<Int, Double>()
    for (d in listOf(1, 2, 3, 5, 7)) {
        val some = mutableListOf<Double>()
        for (t in d until x.size) {
            if (!x[t].isNaN() && !x[t - d].isNaN()) {
                some.add((x[t] - m) * (x[t - d] - m))
            }
        }
        if (some.size >= 28) r[d] = some.sum() / some.size / variance
    }
    if (r.isEmpty()) return null
    return (1..120).map { it / 4.0 }.minByOrNull { T ->
        r.entries.sumOf { (d, v) ->
            val e = v - exp(-d / T)
            e * e
        }
    }
}

/** value = level of its period + one yearly wave + weekday + rest, fitted by going round. */
fun inTurns(values: List<Double>, period: List<Int>, dayOfYear: List<Int>, date: List<Long>): InTurns {
    val level = mutableMapOf<Int, Double>()
    for (p in period) level[p] = 0.0
    var a = 0.0
    var b = 0.0
    var week = DoubleArray(7)
    val size = maxOf(1e-9, sqrt(values.sumOf { it * it } / values.size))
    fun wave(d: Int): Double = a * cos(2 * PI * d / 365.25) + b * sin(2 * PI * d / 365.25)
    for (turn in 0 until 200) {
        var change = 0.0
        for (p in level.keys.toList()) {
            var total = 0.0
            var count = 0
            for (i in values.indices) {
                if (period[i] == p) {
                    total += values[i] - wave(dayOfYear[i]) - week[weekday(date[i])]
                    count += 1
                }
            }
            val new = total / count
            change = maxOf(change, abs(new - level[p]!!))
            level[p] = new
        }
        val points = values.indices.map { i ->
            Point(dayOfYear[i].toDouble(), values[i] - level[period[i]]!! - week[weekday(date[i])])
        }
        val fit = waves(points, listOf(365.25))!!
        change = maxOf(change, abs(fit.waves[0][0] - a), abs(fit.waves[0][1] - b))
        a = fit.waves[0][0]
        b = fit.waves[0][1]
        for (k in 0 until 7) {
            val some = mutableListOf<Double>()
            for (i in values.indices) {
                if (weekday(date[i]) == k) {
                    some.add(values[i] - level[period[i]]!! - wave(dayOfYear[i]))
                }
            }
            week[k] = if (some.isNotEmpty()) some.sum() / some.size else 0.0
        }
        val mean = week.sum() / 7
        for (k in 0 until 7) week[k] -= mean
        if (change < 0.001 * size) break
    }
    return InTurns(level, doubleArrayOf(a, b), week)
}

/** A straight drift and one wave of 365.25 days. Returns (height, day of the year of the top, drift a year, squares left). */
fun yearly(points: List<Point>): Yearly {
    val rows = points.map { pt ->
        doubleArrayOf(
            pt.t / 365.25,
            cos(2 * PI * pt.t / 365.25),
            sin(2 * PI * pt.t / 365.25),
        )
    }
    val y = DoubleArray(points.size) { points[it].value }
    val fit = ridge(rows, y, 0.0)!!
    val c = fit.weights[0]
    val a = fit.weights[1]
    val b = fit.weights[2]
    return Yearly(
        sqrt(a * a + b * b),
        (atan2(b, a) * 365.25 / (2 * PI)).mod(365.25),
        c,
        points.indices.sumOf { i ->
            val d = points[i].value - line(fit, rows[i])
            d * d
        },
    )
}

/** The variance of the change over k days, over k times that of one day. */
fun addUp(x: DoubleArray, k: Int): Double {
    fun variance(j: Int): Double {
        val d = mutableListOf<Double>()
        for (t in j until x.size) {
            if (!x[t].isNaN() && !x[t - j].isNaN()) d.add(x[t] - x[t - j])
        }
        val m = d.sum() / d.size
        return d.sumOf { (it - m) * (it - m) } / d.size
    }
    return variance(k) / (k * variance(1))
}

/** Two numbers for 2,000 series of the same length: the pull back to a middle and the spread of the running sum. */
fun hasAUsual(x: DoubleArray): HasAUsual {
    val known = x.filter { !it.isNaN() }
    val n = known.size
    val d = DoubleArray(n - 1) { known[it + 1] - known[it] }
    val rows = (8 until n - 1).map { t ->
        DoubleArray(8) { idx -> if (idx == 0) known[t] else d[t - idx] }
    }
    val y = DoubleArray(n - 1 - 8) { d[8 + it] }
    val fit = ridge(rows, y, 0.0)!!
    val full = rows.map { doubleArrayOf(1.0) + it }
    val a = List(9) { i ->
        DoubleArray(9) { j ->
            full.sumOf { r -> r[i] * r[j] }
        }
    }
    val s2 = (0 until y.size).sumOf { i ->
        val e = y[i] - line(fit, rows[i])
        e * e
    } / (y.size - 9)
    val pull = fit.weights[0] / sqrt(s2 * solve(a, DoubleArray(9) { if (it == 1) 1.0 else 0.0 })!![1])
    val m = known.sum() / n
    val e = DoubleArray(n) { known[it] - m }
    val lags = (4 * (n / 100.0).pow(0.25)).toInt()
    val variance = e.sumOf { it * it } / n +
        2 * (1..lags).sumOf { k ->
            var product = 0.0
            for (t in k until n) product += e[t] * e[t - k]
            (1 - k.toDouble() / (lags + 1)) * product / n
        }
    var total = 0.0
    var squares = 0.0
    for (v in e) {
        total += v
        squares += total * total
    }
    return HasAUsual(pull, squares / (n * n * variance))
}

/** Readings are alike by v · e^(-days² / (2 L²)). Returns (mean, error) for the day `at`. */
fun lineThroughFew(points: List<Point>, at: Double, wobble: Double): LineThroughFew {
    val m = points.sumOf { it.value } / points.size
    val y = DoubleArray(points.size) { points[it].value - m }
    val variance = maxOf(1e-9, y.sumOf { it * it } / y.size)
    val n = points.size
    var bestFit: Double? = null
    var bestL = 0.0
    var bestShare = 0.0
    var bestK: List<DoubleArray>? = null
    var bestW: DoubleArray? = null
    for (L in listOf(7.0, 14.0, 28.0, 56.0, 112.0, 224.0)) {
        for (share in listOf(0.25, 0.5, 1.0, 2.0)) {
            val k = List(n) { i ->
                DoubleArray(n) { j ->
                    val dt = points[i].t - points[j].t
                    share * variance * exp(-dt * dt / (2 * L * L)) +
                        (if (i == j) wobble * wobble else 0.0)
                }
            }
            val low = List(n) { DoubleArray(n) }
            for (i in 0 until n) {
                for (j in 0..i) {
                    var s = k[i][j]
                    for (c in 0 until j) s -= low[i][c] * low[j][c]
                    low[i][j] = if (i == j) sqrt(maxOf(s, 1e-12)) else s / low[j][j]
                }
            }
            val w = solve(k, y)
            if (w == null) continue
            var fit = 0.0
            for (i in 0 until n) fit -= 0.5 * y[i] * w[i]
            for (i in 0 until n) fit -= ln(low[i][i])
            if (bestFit == null || fit > bestFit!!) {
                bestFit = fit
                bestL = L
                bestShare = share
                bestK = k
                bestW = w
            }
        }
    }
    val k = bestK!!
    val w = bestW!!
    val near = DoubleArray(n) { i ->
        val dt = at - points[i].t
        bestShare * variance * exp(-dt * dt / (2 * bestL * bestL))
    }
    val u = solve(k, near)!!
    var dot = 0.0
    for (i in 0 until n) dot += near[i] * w[i]
    var cov = 0.0
    for (i in 0 until n) cov += near[i] * u[i]
    return LineThroughFew(m + dot, sqrt(maxOf(0.0, bestShare * variance - cov) + wobble * wobble))
}

fun wobble(quietPairs: List<Point>): Double {
    val d = quietPairs.map { it.value - it.t }
    val m = d.sum() / d.size
    return sqrt(d.sumOf { (it - m) * (it - m) } / (d.size - 1)) / sqrt(2.0)
}

/** months: lists of values by month. Returns (trust of one day, days for a trust of 0.8). */
fun daysForMean(months: List<List<Double>>, stick: Double): DaysForMean {
    val inside = months.sumOf { m ->
        val mean = m.sum() / m.size
        m.sumOf { v -> (v - mean) * (v - mean) }
    } / months.sumOf { it.size - 1 }
    val means = months.map { it.sum() / it.size }
    val g = means.sum() / means.size
    val between = maxOf(
        0.0,
        means.sumOf { (it - g) * (it - g) } / (means.size - 1) -
            inside / (months.sumOf { it.size }.toDouble() / months.size),
    )
    val r = between / (between + inside)
    return DaysForMean(r, if (r == 0.0) null else 4 * (1 - r) / r * (1 + stick) / (1 - stick))
}

/** Which of 1, 3, 7, 14 and 28 days foretells the next as many days best, against the mean of all. */
fun overHowMany(x: DoubleArray): Map<Int, Double?> {
    val known = x.filter { !it.isNaN() }
    val m = known.sum() / known.size
    val out = linkedMapOf<Int, Double?>()
    for (w in listOf(1, 3, 7, 14, 28)) {
        var a = 0.0
        var b = 0.0
        for (t in w until x.size - w + 1) {
            val p = (t - w until t).map { x[it] }.filter { !it.isNaN() }
            val q = (t until t + w).map { x[it] }.filter { !it.isNaN() }
            if (2 * p.size < w || 2 * q.size < w) continue
            val mq = q.sum() / q.size
            val mp = p.sum() / p.size
            a += (mq - mp) * (mq - mp)
            b += (mq - m) * (mq - m)
        }
        out[w] = if (b > 0) sqrt(a / b) else null
    }
    return out
}

fun behindTheNoise(r: Double, trustA: Double, trustB: Double): Double? {
    return if (minOf(trustA, trustB) < 0.3) {
        null
    } else {
        maxOf(-1.0, minOf(1.0, r / sqrt(trustA * trustB)))
    }
}

/** days: the values of each day. Returns the share of the ups and downs that lies within days. */
fun withinBetween(days: List<List<Double>>): Double {
    val inside = days.sumOf { d ->
        val mean = d.sum() / d.size
        d.sumOf { v -> (v - mean) * (v - mean) }
    } / days.sumOf { it.size - 1 }
    val means = days.map { it.sum() / it.size }
    val g = means.sum() / means.size
    val each = days.size / days.sumOf { 1.0 / it.size }
    val between = maxOf(
        0.0,
        means.sumOf { (it - g) * (it - g) } / (means.size - 1) - inside / each,
    )
    return inside / (inside + between)
}

/** entries: (hours, value less its middle) in order. Returns (k, the spread of the course, spread of the noise). */
fun pulledBack(entries: List<Point>): PulledBack {
    val variance = entries.sumOf { it.value * it.value } / entries.size
    var bestFit: Double? = null
    var bestK = 0.0
    var bestCourse = 0.0
    var bestNoise = 0.0
    for (i in 0 until 40) {
        val half = exp(ln(1.0) + i / 39.0 * ln(336.0))
        val k = ln(2.0) / half
        for (share in listOf(0.5, 0.6, 0.7, 0.8, 0.9, 1.0)) {
            val p = share * variance
            val noise = maxOf(1 / 12.0, (1 - share) * variance)
            var m = 0.0
            var s = p
            var fit = 0.0
            var last: Double? = null
            for (pt in entries) {
                if (last != null) {
                    val a = exp(-k * (pt.t - last))
                    m = a * m
                    s = a * a * s + (1 - a * a) * p
                }
                val f = s + noise
                fit -= 0.5 * (ln(f) + (pt.value - m) * (pt.value - m) / f)
                val g = s / f
                val newM = m + g * (pt.value - m)
                s = (1 - g) * s
                m = newM
                last = pt.t
            }
            if (bestFit == null || fit > bestFit!! + 1e-9) {
                bestFit = fit
                bestK = k
                bestCourse = sqrt(p)
                bestNoise = sqrt(noise)
            }
        }
    }
    return PulledBack(bestK, bestCourse, bestNoise)
}

/** done: True, False or None by day. often: how often a day it usually comes. */
fun habitStrength(done: List<Boolean?>, often: Double, before: Double = 0.0): Double {
    val m = 0.5.pow(sqrt(often) / 13.0)
    var s = before
    for (d in done) {
        if (d != null) s = m * s + (1 - m) * (if (d) 1.0 else 0.0)
    }
    return s
}

/** first, second: kind -> (share of days, mean). Returns (other kinds, the same kinds otherwise). */
fun twoMonths(first: Map<String, Point>, second: Map<String, Point>): TwoMonths {
    val other = first.keys.sumOf { k ->
        val a = first[k]!!
        val b = second[k]!!
        (b.t - a.t) * (a.value + b.value) / 2
    }
    val same = first.keys.sumOf { k ->
        val a = first[k]!!
        val b = second[k]!!
        (b.value - a.value) * (a.t + b.t) / 2
    }
    return TwoMonths(other, same)
}

/** day: (minute, value) of one day with many readings. The errors of mean, highest and lowest with one reading in `step` minutes. */
fun oftenEnough(day: List<Point>, step: Double): OftenEnough {
    val v = day.map { it.value }
    val truth = listOf(v.sum() / v.size, v.max(), v.min())
    val off = DoubleArray(3)
    for (i in 0 until 10) {
        val some = mutableListOf<Double>()
        var nextAt = day[0].t + i * step / 10
        for (pt in day) {
            if (pt.t >= nextAt) {
                some.add(pt.value)
                nextAt += step * (1 + ((pt.t - nextAt) / step).toInt())
            }
        }
        if (some.isEmpty()) some.add(v[0])
        val said = listOf(some.sum() / some.size, some.max(), some.min())
        for (j in 0..2) {
            val d = said[j] - truth[j]
            off[j] += d * d / 10
        }
    }
    return OftenEnough(sqrt(off[0]), sqrt(off[1]), sqrt(off[2]))
}
