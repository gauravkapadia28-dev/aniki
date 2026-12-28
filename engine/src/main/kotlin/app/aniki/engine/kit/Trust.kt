package app.aniki.engine.kit

import app.aniki.engine.Statements
import app.aniki.engine.find.Bell
import app.aniki.engine.find.Draws
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

class Moments(val s: Double, val g3: Double, val g4: Double)

class IsItStillSo(val joint: Double, val q: Double, val chance: Double)

class Mixed(val middle: Double, val spread: Double, val share: Double)

class RowOnOneSide(val longest: Int, val usual: Int, val crossings: Int, val fewest: Int)

class LineAboveBelow(val low: Double, val middle: Double, val high: Double)

class WorseSince(val day: Int, val since: Int)

class OneReading(val value: Double, val error: Double)

fun moments(d: List<Double>): Moments {
    val n = d.size
    val m = d.sum() / n
    val v = d.sumOf { (it - m) * (it - m) } / n
    return Moments(
        m / sqrt(v),
        d.sumOf { (it - m) * (it - m) * (it - m) } / n / v.pow(1.5),
        d.sumOf { (it - m) * (it - m) * (it - m) * (it - m) } / n / (v * v),
    )
}

/** The chance that the mean of the differences lies above 0 (Bailey and López de Prado). */
fun sureWithFew(d: List<Double>, hurdle: Double = 0.0): Double {
    val m = moments(d)
    val s = m.s
    val g3 = m.g3
    val g4 = m.g4
    return Bell.below((s - hurdle) * sqrt((d.size - 1).toDouble()) / sqrt(max(1e-9, 1 - g3 * s + (g4 - 1) / 4 * s * s)))
}

fun daysNeeded(d: List<Double>): Double {
    val m = moments(d)
    val s = m.s
    val g3 = m.g3
    val g4 = m.g4
    return 1 + (1 - g3 * s + (g4 - 1) / 4 * s * s) * (1.645 / s).pow(2)
}

/** The s that the luckiest of these tries would have if all were worth nothing. */
fun bestOfMany(allS: List<Double>): Double {
    val n = allS.size
    val m = allS.sum() / n
    val spread = sqrt(allS.sumOf { (it - m) * (it - m) } / (n - 1))
    return spread * (0.4227843 * Bell.quantile(1 - 1.0 / n) + 0.5772157 * Bell.quantile(1 - 1 / (Math.E * n)))
}

/** table: a row for each day, a column for each rival, higher is better. How often is the best of one half in the lower half of the other? */
fun winnerDisappoints(table: List<DoubleArray>): Double {
    val n = table.size
    val k = table[0].size
    val cut = List(9) { n * it / 8 }
    val sums = List(8) { i -> DoubleArray(k) { j -> (cut[i] until cut[i + 1]).sumOf { t -> table[t][j] } } }
    var bad = 0
    var allOf = 0
    for (mask in 0 until 256) {
        if (Integer.bitCount(mask) != 4) continue
        val a = DoubleArray(k) { j -> (0 until 8).filter { ((mask shr it) and 1) == 1 }.sumOf { i -> sums[i][j] } }
        val b = DoubleArray(k) { j -> (0 until 8).filter { ((mask shr it) and 1) == 0 }.sumOf { i -> sums[i][j] } }
        var best = 0
        for (j in 1 until k) {
            if (a[j] > a[best]) best = j
        }
        val placeThere = 1 + b.count { it < b[best] }
        allOf += 1
        if (placeThere.toDouble() / (k + 1) < 0.5) bad += 1
    }
    return bad.toDouble() / allOf
}

/** gains: for each rule its gain day by day. The chance that the best of worthless rules looks as good (White). */
fun wholeSearch(gains: List<DoubleArray>, draws: Draws, tries: Int = 2000): Double {
    val n = gains[0].size
    val means = gains.map { it.sum() / n }
    val own = means.max()
    var hits = 0
    for (i in 0 until tries) {
        val days = mutableListOf<Int>()
        var t = draws.pick(n)
        while (days.size < n) { // blocks of chance length, 7 days on average
            days.add(t)
            t = if (draws.next() < 1.0 / 7) draws.pick(n) else (t + 1).mod(n)
        }
        val best = gains.indices.maxOf { index -> days.sumOf { gains[index][it] } / n - means[index] }
        if (best >= own) hits += 1
    }
    return (hits + 1).toDouble() / (tries + 1)
}

fun hiddenCause(t: Double, days: Int): Double {
    val f = abs(t) / sqrt((days - 2).toDouble())
    return 0.5 * (sqrt(f * f * f * f + 4 * f * f) - f * f)
}

fun howOftenAbove(before: List<Double>, after: List<Double>): Double {
    var total = 0.0
    for (a in after) {
        for (b in before) {
            total += if (a > b) 1.0 else if (a == b) 0.5 else 0.0
        }
    }
    return total / (before.size * after.size)
}

fun howLarge(before: List<Double>, after: List<Double>): Double {
    val m = before.size
    val mb = before.sum() / m
    val s = sqrt(before.sumOf { (it - mb) * (it - mb) } / (m - 1))
    return (after.sum() / after.size - mb) / s * (1 - 3.0 / (4 * m - 5))
}

/** Do the effects of several stretches differ? Returns the joint effect, the sum and its chance. */
fun isItStillSo(effects: List<Double>, errors: List<Double>): IsItStillSo {
    val w = errors.map { 1.0 / (it * it) }
    val joint = effects.indices.sumOf { effects[it] * w[it] } / w.sum()
    val q = effects.indices.sumOf { (effects[it] - joint) * (effects[it] - joint) * w[it] }
    return IsItStillSo(joint, q, 1 - chiBelow(q, effects.size - 1))
}

fun mixed(study: Double, spread: Double, own: Double, error: Double): Mixed {
    val a = 1.0 / (spread * spread)
    val b = 1.0 / (error * error)
    return Mixed((study * a + own * b) / (a + b), sqrt(1 / (a + b)), b / (a + b))
}

/** Returns (longest row, longest usual, crossings, fewest usual). */
fun rowOnOneSide(values: List<Double>, middleBefore: Double): RowOnOneSide {
    val side = values.filter { it != middleBefore }.map { it > middleBefore }
    val n = side.size
    var longest = if (n > 0) 1 else 0
    var row = longest
    var cross = 0
    for (i in 1 until n) {
        if (side[i] == side[i - 1]) {
            row += 1
        } else {
            row = 1
            cross += 1
        }
        longest = maxOf(longest, row)
    }
    var total = 0.0
    var fewest = 0
    for (c in 0 until n) { // the lowest 5% of n - 1 throws of a coin
        total += exp(Statements.gamma(n.toDouble()) - Statements.gamma(c + 1.0) - Statements.gamma((n - c).toDouble()) - (n - 1) * ln(2.0))
        if (total >= 0.05) {
            fewest = c
            break
        }
    }
    return RowOnOneSide(longest, Math.rint(log2(n.toDouble()) + 3).toInt(), cross, fewest)
}

/** x: values by position without weekday, season and yesterday. */
fun lineAboveBelow(x: DoubleArray): LineAboveBelow {
    val known = x.filter { !it.isNaN() }
    val steps = mutableListOf<Double>()
    for (i in 0 until x.size - 1) {
        val a = x[i]
        val b = x[i + 1]
        if (!a.isNaN() && !b.isNaN()) steps.add(abs(b - a))
    }
    val m = known.sum() / known.size
    val s = steps.sum() / steps.size
    return LineAboveBelow(m - 2.66 * s, m, m + 2.66 * s)
}

/** scores: how far off a method was, by day. Returns the first day on which it was seen to know you less well, and since when. */
fun worseSince(scores: List<Double>, usual: Double, spread: Double): WorseSince? {
    var s = 0.0
    var since = 0
    for ((i, v) in scores.withIndex()) {
        s = max(0.0, s + (v - usual) / spread - 0.5)
        if (s == 0.0) since = i + 1
        if (s > 5) return WorseSince(i, since)
    }
    return null
}

fun oneReading(middleBefore: Double, spread: Double, value: Double, error: Double): OneReading {
    val share = spread * spread / (spread * spread + error * error)
    return OneReading(middleBefore + share * (value - middleBefore), sqrt(share) * error)
}
