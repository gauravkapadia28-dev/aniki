package app.aniki.engine.kit

import app.aniki.engine.find.Draws
import kotlin.math.abs

class DatesAgain(val own: Double, val chance: Double)

class WeekShape(val own: List<Double>, val chance: Double)

/** An order of n days in which whole blocks change places. What is left at the end stays there. */
fun blocks(n: Int, size: Int, draws: Draws): List<Int> {
    val order = (0 until n / size).toMutableList()
    for (i in order.size - 1 downTo 1) {
        val j = draws.pick(i + 1)
        val swap = order[i]
        order[i] = order[j]
        order[j] = swap
    }
    val out = mutableListOf<Int>()
    for (b in order) {
        for (d in 0 until size) out.add(size * b + d)
    }
    for (t in size * (n / size) until n) out.add(t)
    return out
}

/** n days made of blocks drawn with return, for the range of a number. */
fun drawnAgain(n: Int, size: Int, draws: Draws): List<Int> {
    val out = mutableListOf<Int>()
    while (out.size < n) {
        val s = draws.pick(maxOf(1, n - size + 1))
        for (t in s until minOf(n, s + size)) out.add(t)
    }
    return out.take(n)
}

/** All dates of a kind moved along the calendar by the same number of days, round the end. */
fun moved(days: List<Int>, n: Int, by: Int): List<Int> {
    return days.map { Math.floorMod(it + by, n) }.sorted()
}

/** The chance that dates moved at random give as large a number. measure: a function of a list of days. */
fun datesAgain(
    days: List<Int>,
    n: Int,
    measure: (List<Int>) -> Double,
    draws: Draws,
    tries: Int,
    least: Int = 14,
    byWeek: Boolean = false,
): DatesAgain {
    val own = measure(days.sorted())
    var hits = 0
    for (i in 0 until tries) {
        var by = least + draws.pick(n - 2 * least + 1)
        if (byWeek) by = 7 * maxOf(1, by / 7)
        if (measure(moved(days, n, by)) >= own) hits += 1
    }
    return DatesAgain(own, (hits + 1).toDouble() / (tries + 1))
}

/** The share of the other dates on which the number is at least as large. Null with fewer than 40. */
fun againstOtherDates(measure: (Int) -> Double?, date: Int, others: List<Int>): Double? {
    val own = measure(date)
    val some = others.map { measure(it) }.filterNotNull()
    return if (own == null || some.size < 40) null
    else (1 + some.count { abs(it) >= abs(own) }).toDouble() / (1 + some.size)
}

/** x: pairs (weekday, value or null) in order of the days. The mean of each weekday, pulled toward the
 *  whole mean as if by 4 days, and how often shuffling the days inside each week spreads the means as far. */
fun weekShape(x: List<Pair<Int, Double?>>, draws: Draws, tries: Int = 1000): WeekShape {
    val some = x.mapNotNull { it.second }
    val whole = some.sum() / some.size
    fun means(pairs: List<Pair<Int, Double?>>): List<Double> {
        val s = DoubleArray(7)
        val n = IntArray(7)
        for ((d, v) in pairs) {
            if (v != null) {
                s[d] += v
                n[d] += 1
            }
        }
        return List(7) { (s[it] + 4 * whole) / (n[it] + 4) }
    }
    fun spread(m: List<Double>): Double {
        val mean = m.sum() / 7
        return m.sumOf { (it - mean) * (it - mean) }
    }
    val own = means(x)
    var asFar = 0
    for (t in 0 until tries) {
        val out = mutableListOf<Pair<Int, Double?>>()
        for (i in 0 until x.size step 7) {
            val week = x.subList(i, minOf(i + 7, x.size))
            val v = week.map { it.second }.toMutableList()
            for (j in v.size - 1 downTo 1) {
                val k = draws.pick(j + 1)
                val swap = v[j]
                v[j] = v[k]
                v[k] = swap
            }
            for (index in week.indices) out.add(Pair(week[index].first, v[index]))
        }
        if (spread(means(out)) >= spread(own) - 1e-12) asFar += 1
    }
    return WeekShape(own, (asFar + 1).toDouble() / (tries + 1))
}
