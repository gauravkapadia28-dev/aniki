package app.aniki.engine.find

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

const val SIDE_DAYS = 28
const val SIDE_LEAST = 21
const val SIDE_REACH = 42

class Compared(val chance: Double, val shift: Double, val first: Double, val second: Double)

class Changed(val measure: String, val chance: Double, val shift: Double, val lasted: Boolean)

/**
 * value: position -> raw value or NaN, of the days recorded alike. Returns null while a side has fewer than 21 days,
 * otherwise (chance, difference, in the first half, in the second half), in spreads of the bell curve.
 */
fun compare(value: DoubleArray, lastBefore: Int, firstAfter: Int): Compared? {
    val before = (lastBefore downTo max(-1, lastBefore - SIDE_REACH) + 1)
        .filter { !value[it].isNaN() }
        .take(SIDE_DAYS)
        .reversed()
    val after = (firstAfter until min(value.size, firstAfter + SIDE_REACH))
        .filter { !value[it].isNaN() }
        .take(SIDE_DAYS)
    if (before.size < SIDE_LEAST || after.size < SIDE_LEAST) return null
    val pool = (before + after).map { value[it] }
    val n = pool.size
    fun score(v: Double): Double {
        val less = pool.count { it < v }
        val equal = pool.count { it == v }
        return Bell.quantile((less + 0.5 * equal) / n)
    }
    val b = before.map { score(value[it]) }
    val a = after.map { score(value[it]) }
    val mb = b.sum() / b.size
    val ma = a.sum() / a.size
    val squares = b.sumOf { (it - mb) * (it - mb) } + a.sumOf { (it - ma) * (it - ma) }
    if (squares == 0.0) return null
    var nextTo = 0.0
    for ((days, some, m) in listOf(Triple(before, b, mb), Triple(after, a, ma))) {
        for (i in 1 until some.size) {
            if (days[i] == days[i - 1] + 1) nextTo += (some[i] - m) * (some[i - 1] - m)
        }
    }
    val phi = min(0.8, max(0.0, nextTo / squares + 3.0 / n))
    val f = (1 + phi) / (1 - phi)
    val t = (ma - mb) / sqrt(squares / (n - 2) * f * (1.0 / b.size + 1.0 / a.size))
    val half = a.size / 2
    return Compared(
        Bell.student(t, max(3.0, n / f - 2)),
        ma - mb,
        a.subList(0, half).sum() / half - mb,
        a.subList(half, a.size).sum() / (a.size - half) - mb,
    )
}

/**
 * How often a date without an event looked as different: one date a week, all earlier than the event's own days.
 * null below 20 dates.
 */
fun usualWobble(value: DoubleArray, lastBefore: Int, p: Double): Double? {
    val others = mutableListOf<Double>()
    var t = lastBefore - 56
    while (t >= 0) {
        val c = compare(value, t, t + 1)
        if (c != null) others.add(c.chance)
        t -= 7
    }
    if (others.size < 20) return null
    return (1.0 + others.count { it <= p }) / (1 + others.size)
}

/** values: id -> raw values by position. Returns what was different: (id, chance, difference, lasted). */
fun afterEvent(values: Map<String, DoubleArray>, lastBefore: Int, firstAfter: Int): List<Changed> {
    val rows = mutableListOf<Triple<Double, String, Compared>>()
    for (m in values.keys.sorted()) {
        val c = compare(values.getValue(m), lastBefore, firstAfter) ?: continue
        val w = usualWobble(values.getValue(m), lastBefore, c.chance)
        rows.add(Triple(if (w != null && w > 0.1) 1.0 else c.chance, m, c))
    }
    rows.sortWith(compareBy({ it.first }, { it.second }))
    val out = mutableListOf<Changed>()
    for ((p, m, c) in rows.take(Bell.passing(rows.map { it.first }, SHARE))) {
        out.add(Changed(m, p, c.shift, c.first * c.second > 0 && abs(c.second) >= 0.5 * abs(c.first)))
    }
    return out
}
