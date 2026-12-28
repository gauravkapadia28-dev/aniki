package app.aniki.engine.find

import kotlin.math.abs
import kotlin.math.atanh
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

class Size(val r: Double, val low: Double, val high: Double, val days: Int)

class Thirds(val few: Double, val many: Double)

enum class Other { THIRD, REVERSE, CHANCE }

class Rival(val kind: Other, val other: String?)

fun pairs(a: DoubleArray, b: DoubleArray, lag: Int): List<Pair<Double, Double>> {
    val out = mutableListOf<Pair<Double, Double>>()
    for (t in lag until b.size) {
        if (!a[t - lag].isNaN() && !b[t].isNaN()) out.add(a[t - lag] to b[t])
    }
    return out
}

/** The correlation, its range that holds 8 times in 10, and the number of days. None below 28 days. */
fun together(a: DoubleArray, b: DoubleArray, lag: Int): Size? {
    val some = pairs(a, b, lag)
    var xx = 0.0
    var yy = 0.0
    var xy = 0.0
    for ((p, q) in some) {
        xx += p * p
        yy += q * q
        xy += p * q
    }
    if (some.size < PAIRS || xx == 0.0 || yy == 0.0) return null
    val r = max(-0.999999, min(0.999999, xy / sqrt(xx * yy)))
    val off = MOST / sqrt((some.size - 3).toDouble())
    return Size(r, tanh(atanh(r) - off), tanh(atanh(r) + off), some.size)
}

/** The middle of the raw values of y after the third of the days with the lowest x, and after the third with the highest. */
fun thirds(x: DoubleArray, y: DoubleArray, raw: DoubleArray, lag: Int): Thirds? {
    val days = mutableListOf<Pair<Double, Int>>()
    for (t in lag until raw.size) {
        if (!x[t - lag].isNaN() && !y[t].isNaN()) days.add(x[t - lag] to t)
    }
    days.sortWith(compareBy({ it.first }, { it.second }))
    if (days.size < PAIRS) return null
    val k = days.size / 3
    val low = days.take(k).map { raw[it.second] }.sorted()
    val high = days.drop(days.size - k).map { raw[it.second] }.sorted()
    return Thirds(Bell.part(low, 0.5), Bell.part(high, 0.5))
}

/** What else could explain a link best: ("third", id), ("reverse", None) or ("chance", None). */
fun rival(series: Map<String, DoubleArray>, x: String, y: String, lag: Int): Rival {
    val whole = together(series.getValue(x), series.getValue(y), lag) ?: return Rival(Other.CHANCE, null)
    val r = whole.r
    var best = abs(r) / 2
    var which: String? = null
    for (z in series.keys.sorted()) {
        if (z == x || z == y) continue
        for (back in setOf(0, lag).sorted()) {                  // z on the day of y, and on the day of x
            val some = mutableListOf<Triple<Double, Double, Double>>()
            for (t in lag until series.getValue(y).size) {
                if (!series.getValue(x)[t - lag].isNaN() && !series.getValue(y)[t].isNaN() && !series.getValue(z)[t - back].isNaN()) {
                    some.add(Triple(series.getValue(x)[t - lag], series.getValue(y)[t], series.getValue(z)[t - back]))
                }
            }
            if (some.size < CASES) continue
            var xx = 0.0
            var yy = 0.0
            var zz = 0.0
            for ((a, b, c) in some) {
                xx += a * a
                yy += b * b
                zz += c * c
            }
            if (xx == 0.0 || yy == 0.0 || zz == 0.0) continue
            val rxy = some.sumOf { it.first * it.second } / sqrt(xx * yy)
            val rxz = some.sumOf { it.first * it.third } / sqrt(xx * zz)
            val ryz = some.sumOf { it.second * it.third } / sqrt(yy * zz)
            if (abs(rxz) > 0.999 || abs(ryz) > 0.999) continue
            val left = abs((rxy - rxz * ryz) / sqrt((1 - rxz * rxz) * (1 - ryz * ryz)))
            if (left < best) {
                best = left
                which = z
            }
        }
    }
    if (which != null) return Rival(Other.THIRD, which)
    val turned = together(series.getValue(y), series.getValue(x), max(1, lag))
    if (turned != null && turned.r * r > 0 && abs(turned.r) >= abs(r)) return Rival(Other.REVERSE, null)
    return Rival(Other.CHANCE, null)
}
