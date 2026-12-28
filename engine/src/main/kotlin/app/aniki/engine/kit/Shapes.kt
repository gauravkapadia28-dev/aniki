package app.aniki.engine.kit

import app.aniki.engine.find.Bell
import app.aniki.engine.find.Draws
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

class Bend(val c: Double, val level: Double, val slope: Double, val left: Double)

class WayBack(val a: Double, val t: Int, val left: Double)

class HowItGrew(val a: Double, val b: Double, val t: Int, val left: Double)

class StepAndSlope(val step: Double, val stepError: Double, val slope: Double, val slopeError: Double)

class OneWayLimit(val limit: Double?, val shape: DoubleArray)

class CurveOrLine(val share: Double, val curve: (Double) -> Double)

class Pushed(val step: Double, val f: Double, val effect: Double, val low: Double, val high: Double)

/** Flat up to a point c, then a straight line (turned: a line up to c, then flat). c is tried at the 20th, 25th, ... 90th percentile. */
fun bend(x: DoubleArray, y: DoubleArray, turned: Boolean = false): Bend? {
    val o = x.sorted()
    var best: Bend? = null
    for (q in 20..90 step 5) {
        val c = Bell.part(o, q / 100.0)
        val u = DoubleArray(x.size) { i ->
            if (turned) minOf(0.0, x[i] - c) else maxOf(0.0, x[i] - c)
        }
        val fit = ridge(u.map { doubleArrayOf(it) }, y, 0.0) ?: continue
        var left = 0.0
        for (i in 0 until minOf(u.size, y.size)) {
            val d = y[i] - line(fit, doubleArrayOf(u[i]))
            left += d * d
        }
        if (best == null || left < best.left - 1e-12) best = Bend(c, fit.level, fit.weights[0], left)
    }
    return best
}

/** Which of k groups of the same size each value belongs to, 0 for the lowest. Equal values go by their place in the list. */
fun groups(x: DoubleArray, k: Int): List<Int> {
    val order = x.indices.sortedWith(compareBy({ x[it] }, { it }))
    val out = IntArray(x.size)
    for ((p, i) in order.withIndex()) out[i] = p * k / x.size
    return out.toList()
}

/** points: (days since the start, distance from usual). Distance = a · e^(-t / T). */
fun wayBack(points: List<Point>, turns: List<Int>? = null): WayBack? {
    var best: WayBack? = null
    for (T in if (turns.isNullOrEmpty()) (1..60).toList() else turns) {
        val e = points.map { exp(-it.t / T) }
        val a = points.indices.sumOf { e[it] * points[it].value } / e.sumOf { it * it }
        var left = 0.0
        for (i in points.indices) {
            val d = points[i].value - a * e[i]
            left += d * d
        }
        if (best == null || left < best.left - 1e-12) best = WayBack(a, T, left)
    }
    return best
}

/** points: (weeks since the start, weekly median). y = a + b · (1 - e^(-t / T)). */
fun howItGrew(points: List<Point>): HowItGrew? {
    var best: HowItGrew? = null
    for (T in listOf(1, 2, 3, 5, 8, 13, 21)) {
        val rows = points.map { doubleArrayOf(1 - exp(-it.t / T)) }
        val y = DoubleArray(points.size) { points[it].value }
        val fit = ridge(rows, y, 0.0) ?: continue
        var left = 0.0
        for (i in points.indices) {
            val d = points[i].value - line(fit, doubleArrayOf(1 - exp(-points[i].t / T)))
            left += d * d
        }
        if (best == null || left < best.left - 1e-12) best = HowItGrew(fit.level, fit.weights[0], T, left)
    }
    return best
}

/** The natural cubic spline of a value: straight outside the first and last knot. */
fun knots(x: Double, at: List<Double>): DoubleArray {
    fun d(k: Int): Double =
        (maxOf(0.0, x - at[k]).pow(3.0) - maxOf(0.0, x - at[at.size - 1]).pow(3.0)) / (at[at.size - 1] - at[k])
    val out = mutableListOf(x)
    for (k in 0 until at.size - 2) out.add(d(k) - d(at.size - 2))
    return out.toDoubleArray()
}

/** The rank correlation of a and b with other numbers held still. beside: a list of lists. */
fun rankLinkBeside(a: List<Double>, b: List<Double>, beside: List<List<Double>>): Double? {
    fun rest(v: List<Double>): List<Double>? {
        val r = ranks(v)
        val ranked = beside.map { ranks(it) }
        val rows = (0 until ranked[0].size).map { i -> DoubleArray(ranked.size) { ranked[it][i] } }
        val fit = ridge(rows, r.toDoubleArray(), 0.0) ?: return null
        return r.indices.map { i -> r[i] - line(fit, rows[i]) }
    }
    val x = rest(a)
    val y = rest(b)
    return if (x == null || y == null) null else correlation(x, y)
}

/** value = level + slope · t + step (from the date on) + new slope · days after + weekday. */
fun stepAndSlope(points: List<Point>, date: Int, first: Int): StepAndSlope? {
    val rows = points.map { p ->
        val t = p.t.toInt()
        val head = doubleArrayOf(
            (t - date).toDouble() / 28,
            if (t >= date) 1.0 else 0.0,
            maxOf(0, t - date).toDouble() / 28,
        )
        val tail = DoubleArray(6) { k -> if (Bell.weekday((first + t).toLong()) == k + 1) 1.0 else 0.0 }
        head + tail
    }
    val y = DoubleArray(points.size) { points[it].value }
    val fit = ridge(rows, y, 0.0) ?: return null
    val full = rows.map { doubleArrayOf(1.0) + it }
    val n = full.size
    val k = full[0].size
    val left = rows.indices.map { i -> y[i] - line(fit, rows[i]) }
    val a = List(k) { i -> DoubleArray(k) { j -> full.sumOf { it[i] * it[j] } } }
    fun error(i: Int): Double {                       // the i-th row of a inverse, then the sandwich
        val w = solve(a, DoubleArray(k) { j -> if (j == i) 1.0 else 0.0 })!!
        val u = LinkedHashMap<Int, Double>()
        for (idx in points.indices) {
            var s = 0.0
            for (c in 0 until k) s += w[c] * full[idx][c]
            u[points[idx].t.toInt()] = left[idx] * s
        }
        var s = u.values.sumOf { it * it }
        for (lag in 1..7) {
            var part = 0.0
            for ((t, v) in u) {
                val before = u[t - lag]
                if (before != null) part += v * before
            }
            s += 2 * (1 - lag / 8.0) * part
        }
        return sqrt(maxOf(0.0, s) * n / (n - k))
    }
    return StepAndSlope(fit.weights[1], error(2), fit.weights[2] / 28, error(3) / 28)
}

/** The gap at the date between a line through the days before and one through the days after. Nearer days weigh more. */
fun theJump(points: List<Point>, date: Int, width: Int): Double {
    val ends = mutableListOf<Double>()
    for (side in listOf(-1, 1)) {
        val some = points.mapNotNull { p ->
            val t = p.t.toInt()
            if ((t < date) == (side < 0) && abs(t - date) <= width) {
                doubleArrayOf((t - date).toDouble(), p.value, 1 - abs(t - date).toDouble() / (width + 1))
            } else null
        }
        val w = some.sumOf { it[2] }
        val mt = some.sumOf { it[0] * it[2] } / w
        val mv = some.sumOf { it[1] * it[2] } / w
        val tt = some.sumOf { it[2] * (it[0] - mt) * (it[0] - mt) }
        val slope = if (tt > 0) some.sumOf { it[2] * (it[0] - mt) * (it[1] - mv) } / tt else 0.0
        ends.add(mv - mt * slope)
    }
    return ends[1] - ends[0]
}

/** amounts: 0 for a day without it. Sorts the days with it into at most 5 groups of at least 6. */
fun oneWayLimit(
    amounts: DoubleArray,
    outcome: DoubleArray,
    draws: Draws,
    tries: Int = 100,
    least: Int = 6,
): OneWayLimit? {
    val without = mutableListOf<Double>()
    val some = mutableListOf<Point>()
    for (i in 0 until minOf(amounts.size, outcome.size)) {
        val a = amounts[i]
        val y = outcome[i]
        if (a == 0.0) without.add(y) else if (a > 0) some.add(Point(a, y))
    }
    some.sortWith(compareBy({ it.t }, { it.value }))
    val k = minOf(5, some.size / least)
    if (k < 1 || without.size < least) return null
    val parts = mutableListOf<List<Double>>(without)
    for (g in 0 until k) {
        parts.add(some.subList(some.size * g / k, some.size * (g + 1) / k).map { it.value })
    }
    fun curve(groups_: List<List<Double>>): DoubleArray =
        rising(groups_.map { it.sum() / it.size }, groups_.map { it.size.toDouble() })
    val above = IntArray(k + 1)
    for (t in 0 until tries) {
        val c = curve(parts.map { g -> g.map { g[draws.pick(g.size)] } })
        for (g in 1..k) {
            if (c[g] > c[0] + 1e-9) above[g] += 1
        }
    }
    val shape = curve(parts)
    for (g in 1..k) {
        if (above[g] >= 0.9 * tries) return OneWayLimit(some[some.size * (g - 1) / k].t, shape)
    }
    return OneWayLimit(null, shape)
}

/** A smooth curve with 5 knots against a straight line, on blocks of 28 that were not learnt from. */
fun curveOrLine(x: DoubleArray, y: DoubleArray, first: Int): CurveOrLine? {
    val o = x.sorted()
    val at = listOf(0.05, 0.27, 0.5, 0.73, 0.95).map { Bell.part(o, it) }
    if (at.indices.any { it + 1 < at.size && at[it + 1] <= at[it] }) return null
    fun small(v: Double): Double = (v - at[0]) / (at.last() - at[0])
    val places = at.map { small(it) }
    fun miss(fit: Fit, r: DoubleArray, v: Double): Double {
        val d = line(fit, r) - v
        return d * d
    }
    val plain = x.map { doubleArrayOf(small(it)) }
    val bent = x.map { knots(small(it), places) }
    val a = ahead(plain, y, ::ridge, ::miss, first, held(plain, y, ::ridge, ::miss, first))
    val hold = held(bent, y, ::ridge, ::miss, first)
    val b = ahead(bent, y, ::ridge, ::miss, first, hold)
    if (a == null || a == 0.0 || b == null) return null
    val fit = ridge(bent, y, hold)!!
    return CurveOrLine(1 - b / a, { v ->
        line(fit, knots(small(minOf(at.last(), maxOf(at[0], v))), places))
    })
}

/** How many days after `begin` the first of `row` known days in a row lies between low and high. */
fun backInside(x: DoubleArray, begin: Int, low: Double, high: Double, row: Int = 2): Int? {
    var run = mutableListOf<Int>()
    for (t in begin until x.size) {
        if (x[t].isNaN()) continue
        if (low <= x[t] && x[t] <= high) run.add(t) else run = mutableListOf()
        if (run.size == row) return run[0] - begin
    }
    return null
}

/** push: True or False, habit and outcome: cleaned values. How much the push moves the habit, how surely (F), and the effect. */
fun pushed(push: List<Boolean?>, habit: DoubleArray, outcome: DoubleArray, draws: Draws, tries: Int = 500): Pushed? {
    class Row(val p: Boolean, val h: Double, val y: Double)
    val rows = (0 until minOf(push.size, habit.size, outcome.size)).mapNotNull { i ->
        val p = push[i]
        val h = habit[i]
        val y = outcome[i]
        if (p != null && !h.isNaN() && !y.isNaN()) Row(p, h, y) else null
    }
    fun step(some: List<Row>, i: Int): Double? {
        val a = some.filter { it.p }.map { if (i == 1) it.h else it.y }
        val b = some.filter { !it.p }.map { if (i == 1) it.h else it.y }
        return if (a.isNotEmpty() && b.isNotEmpty()) a.sum() / a.size - b.sum() / b.size else null
    }
    val a = rows.filter { it.p }.map { it.h }
    val b = rows.filter { !it.p }.map { it.h }
    if (a.size < 30 || b.size < 30) return null
    fun spread(v: List<Double>): Double {
        val m = v.sum() / v.size
        return v.sumOf { (it - m) * (it - m) }
    }
    val first = step(rows, 1)!!
    val f = first * first /
        ((spread(a) + spread(b)) / (rows.size - 2) * (1.0 / a.size + 1.0 / b.size))
    if (f < 10) return null
    val found = mutableListOf<Double>()
    for (t in 0 until tries) {
        val some = drawnAgain(rows.size, 7, draws).map { rows[it] }
        val h = step(some, 1)
        val y = step(some, 2)
        if (h != null && abs(h) > 1e-9) found.add(y!! / h)
    }
    found.sort()
    return Pushed(first, f, step(rows, 2)!! / first, Bell.part(found, 0.1), Bell.part(found, 0.9))
}
