package app.aniki.engine.kit

import app.aniki.engine.find.Bell
import app.aniki.engine.find.Draws
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

class BothKinds(val good: List<String>, val share: Double)

class LikeWithLike(val byWeights: Double, val both: Double)

class AtTheEdges(val low: Double, val middle: Double, val high: Double)

class WhatToHold(val hold: List<String>, val never: List<String>)

class Twin(val s: Int, val weight: Double)

class Spell(val begin: Int, val end: Int?)

/** Which kinds of days have at least `least` days with it and `least` without, and what share of all days they hold. */
fun bothKinds(yes: List<Boolean?>, kind: List<String?>, least: Int = 5): BothKinds {
    val count = mutableMapOf<String, MutableList<Int>>()
    for (i in 0 until minOf(yes.size, kind.size)) {
        val y = yes[i]
        val k = kind[i]
        if (y == null || k == null) continue
        val c = count.getOrPut(k) { mutableListOf(0, 0) }
        c[if (y) 1 else 0] += 1
    }
    val good = count.filter { minOf(it.value[0], it.value[1]) >= least }.keys.sorted()
    val top = good.sumOf { count[it]!!.sum() }
    val bottom = maxOf(1, count.values.sumOf { it.sum() })
    return BothKinds(good, top.toDouble() / bottom)
}

/** before: what came before each day, as a list of numbers. Two estimates of the effect: by weights, and by foretelling both ways. */
fun likeWithLike(yes: List<Boolean>, before: List<DoubleArray>, y: DoubleArray): LikeWithLike {
    val fit = logistic(before, yes, 1.0)!!
    val p = before.map { odds(fit, it) }
    val share = yes.count { it }.toDouble() / yes.size
    val o = p.sorted()
    var w = yes.indices.map { i -> if (yes[i]) share / p[i] else (1 - share) / (1 - p[i]) }
    val low = Bell.part(w.sorted(), 0.05)
    val high = Bell.part(w.sorted(), 0.95)
    w = w.map { maxOf(low, minOf(high, it)) }
    fun mean(side: Boolean): Double {
        var top = 0.0
        var bottom = 0.0
        for (i in w.indices) {
            if (yes[i] == side) {
                top += w[i] * y[i]
                bottom += w[i]
            }
        }
        return top / bottom
    }
    val both = ridge(yes.indices.map { i -> doubleArrayOf(if (yes[i]) 1.0 else 0.0) + before[i] }, y, 1.0)!!
    return LikeWithLike(mean(true) - mean(false), both.weights[0])
}

fun atTheEdges(withIt: List<Double>, without: List<Double>): AtTheEdges {
    val qs = listOf(0.1, 0.5, 0.9)
    val edges = qs.map { Bell.part(withIt.sorted(), it) - Bell.part(without.sorted(), it) }
    return AtTheEdges(edges[0], edges[1], edges[2])
}

/** arrows: (cause, effect). What has to be held still for the link from a to b, and what must never be. */
fun whatToHold(arrows: List<Pair<String, String>>, a: String, b: String): WhatToHold {
    fun after(n: String): Set<String> {
        val seen = mutableSetOf<String>()
        val todo = mutableListOf(n)
        while (todo.isNotEmpty()) {
            for ((c, e) in arrows) {
                if (c == todo[0] && e !in seen) {
                    seen.add(e)
                    todo.add(e)
                }
            }
            todo.removeAt(0)
        }
        return seen
    }
    val behind = after(a)
    val hold = arrows
        .filter { it.second in listOf(a, b) && it.first !in listOf(a, b) && it.first !in behind }
        .map { it.first }
        .toSet()
    val never = behind.filter { it != b }.toSet()
    return WhatToHold(hold.sorted(), never.sorted())
}

/** rows: the cause today, yesterday, ... The coefficients are held smooth: their second differences are made small. */
fun smoothLags(rows: List<DoubleArray>, y: DoubleArray, hold: Double): Fit? {
    val k = rows[0].size
    val full = rows.map { doubleArrayOf(1.0) + it }
    val a = List(k + 1) { i -> DoubleArray(k + 1) { j -> full.sumOf { r -> r[i] * r[j] } } }
    val b = DoubleArray(k + 1) { i -> full.indices.sumOf { full[it][i] * y[it] } }
    for (c in 0 until k - 2) {
        val d = mapOf(c + 1 to 1.0, c + 2 to -2.0, c + 3 to 1.0)
        for (i in d.keys) {
            for (j in d.keys) a[i][j] += hold * d[i]!! * d[j]!!
        }
    }
    val x = solve(a, b)
    return if (x == null) null else Fit(x[0], x.copyOfRange(1, k + 1))
}

/** numbers: a row for each day. Fills one gap ten times from the 10 days that resemble the day most. */
fun tenWays(numbers: List<DoubleArray>, day: Int, column: Int, draws: Draws): List<Double>? {
    val near = mutableListOf<Pair<Double, Int>>()
    for (t in numbers.indices) {
        val r = numbers[t]
        if (t == day || r[column].isNaN()) continue
        val some = mutableListOf<Double>()
        for (i in r.indices) {
            val u = r[i]
            val v = numbers[day][i]
            if (i != column && !u.isNaN() && !v.isNaN()) some.add((u - v) * (u - v))
        }
        for (step in listOf(-1, 1)) {
            if (t + step in numbers.indices && day + step in numbers.indices) {
                val u = numbers[t + step][column]
                val v = numbers[day + step][column]
                if (!u.isNaN() && !v.isNaN()) some.add((u - v) * (u - v))
            }
        }
        if (some.isNotEmpty()) near.add(Pair(some.sum() / some.size, t))
    }
    val top = near.sortedWith(compareBy({ it.first }, { it.second })).take(10)
    if (top.size != 10) return null
    return (0 until 10).map { numbers[top[draws.pick(top.size)].second][column] }
}

/** days: a row of numbers for each day. The 10 earlier stretches of 28 days nearest to the one before `begin`, with weights that add up to 1. */
fun twin(days: List<DoubleArray>, begin: Int, starts: Iterable<Int>, ahead: Int = 28): List<Twin>? {
    val own = days.subList(begin - 28, begin)
    val near = mutableListOf<Pair<Double, Int>>()
    for (s in starts) {
        val part = days.subList(s - 28, s)
        val d = mutableListOf<Double>()
        for (i in 0 until minOf(own.size, part.size)) {
            val v = alike(own[i], part[i], 1)
            if (v != null) d.add(v)
        }
        if (d.size >= 21) near.add(Pair(d.sum() / d.size, s))
    }
    val ordered = near.sortedWith(compareBy({ it.first }, { it.second }))
    val kept = mutableListOf<Pair<Double, Int>>()
    for ((d, s) in ordered) {
        if (kept.all { abs(s - it.second) >= 14 }) kept.add(Pair(d, s))
        if (kept.size == 10) break
    }
    if (kept.size < 10) return null
    val w = kept.map { 1 / maxOf(1e-6, it.first) }
    val total = w.sum()
    return kept.indices.map { Twin(kept[it].second, w[it] / total) }
}

/** The parts of a day as ratios on the logarithm: each against the mean of those after it. Zeros count as 5 minutes. */
fun logParts(minutes: List<Double>): List<Double> {
    val x = minutes.map { ln(maxOf(5.0, it)) }
    val out = mutableListOf<Double>()
    for (i in 0 until x.size - 1) {
        val rest = x.subList(i + 1, x.size)
        out.add(sqrt(rest.size / (rest.size + 1.0)) * (x[i] - rest.sum() / rest.size))
    }
    return out
}

/** How much oftener a far-out night follows a reason than comes without one, as if 5 evenings without effect had been seen. */
fun weightOfReason(withReason: Int, farWith: Int, alone: Int, farAlone: Int): Double {
    val share = farAlone.toDouble() / alone
    return if (share > 0) ((farWith + 5 * share) / (withReason + 5)) / share else 1.0
}

/** score: by night, a gap as NaN. A spell begins on the first of two nights in a row above the limit and ends on the first of three
 * nights in a row between `low` and `high`. Gaps are stepped over. Fewer than 4 days between two make them one. */
fun spells(score: DoubleArray, limit: Double, low: Double, high: Double): List<Spell> {
    val known = score.indices.filter { !score[it].isNaN() }
    val out = mutableListOf<Spell>()
    var begin: Int? = null
    var i = 0
    while (i < known.size) {
        if (begin == null) {
            if (i + 1 < known.size && score[known[i]] > limit && score[known[i + 1]] > limit) begin = known[i]
        } else if (i + 2 < known.size && (i until i + 3).all { low <= score[known[it]] && score[known[it]] <= high }) {
            out.add(Spell(begin!!, known[i]))
            begin = null
        }
        i += 1
    }
    if (begin != null) out.add(Spell(begin!!, null))
    val joined = mutableListOf<Spell>()
    for (sp in out) {
        if (joined.isNotEmpty() && sp.begin - joined.last().end!! < 4) {
            joined[joined.size - 1] = Spell(joined.last().begin, sp.end)
        } else {
            joined.add(sp)
        }
    }
    return joined
}
