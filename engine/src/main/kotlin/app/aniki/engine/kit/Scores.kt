package app.aniki.engine.kit

import app.aniki.engine.find.Bell
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

const val LUCK = 0.01

fun logScore(chanceGiven: Double, came: Boolean): Double {
    val p = minOf(0.98, maxOf(0.02, chanceGiven))
    return -ln(if (came) p else 1 - p)
}

class Honest(val steps: List<Point>, val off: Double)

/** forecasts: (chance, came). The steps that only go up, and how far they lie from the chances, as a mean. */
fun honest(forecasts: List<Pair<Double, Boolean>>): Honest {
    val o = forecasts.sortedWith(compareBy({ it.first }, { it.second }))
    val both = mutableMapOf<Double, DoubleArray>()
    for ((p, c) in o) {
        val s = both.getOrPut(p) { doubleArrayOf(0.0, 0.0) }
        s[0] += if (c) 1.0 else 0.0
        s[1] += 1.0
    }
    val ps = both.keys.sorted()
    val st = rising(
        ps.map { both[it]!![0] / both[it]!![1] },
        ps.map { both[it]!![1] },
    )
    return Honest(
        ps.indices.map { Point(ps[it], st[it]) },
        ps.indices.sumOf { abs(ps[it] - st[it]) * both[ps[it]]!![1] } / o.size,
    )
}

class TakesTheLead(val takes: Boolean, val ahead: Double?)

/** The scores of both on the days since the last change of lead on which both were scored, in order. Lower is better.
 *  Whether the rival takes over, and by how many errors it is ahead. */
fun takesTheLead(leader: List<Double>, rival: List<Double>, attempts: Int): TakesTheLead {
    val d = (0 until minOf(leader.size, rival.size)).map { leader[it] - rival[it] }
    val n = d.size
    if (n < 28) return TakesTheLead(false, null)
    val m = d.sum() / n
    val x = d.map { it - m }
    val v = x.sumOf { it * it } / n
    if (v == 0.0) return TakesTheLead(false, null)
    var s = 0.0
    for (i in 0 until x.size - 1) s += x[i] * x[i + 1]
    val r = maxOf(0.0, minOf(0.8, s / n / v))
    val z = m / sqrt(v * (1 + r) / (1 - r) / n)
    return TakesTheLead(z >= Bell.quantile(1 - LUCK / attempts), z)
}

/** answers: (id, how sure in %, low, high) with the leader first and the others in the order of their scores.
 *  A chance p is (id, sure, p, p). Up to three that differ, if the leader is under 70% or another is within 10
 *  points of it. Two answers differ if less than half of the shorter range lies in the other; two chances differ
 *  if they lie on different sides of 50. */
fun shown(answers: List<Pair<String, DoubleArray>>): List<String> {
    val first = answers[0]
    if (first.second[0] >= 70 && answers.drop(1).all { first.second[0] - it.second[0] > 10 }) {
        return listOf(first.first)
    }
    fun differ(a: Pair<String, DoubleArray>, b: Pair<String, DoubleArray>): Boolean {
        if (a.second[1] == a.second[2] && b.second[1] == b.second[2]) {
            return (a.second[1] > 50) != (b.second[1] > 50)
        }
        val lap = minOf(a.second[2], b.second[2]) - maxOf(a.second[1], b.second[1])
        return lap < 0.5 * minOf(a.second[2] - a.second[1], b.second[2] - b.second[1])
    }
    val kept = mutableListOf(first)
    for (a in answers.drop(1)) {
        if (kept.size < 3 && kept.all { differ(a, it) }) kept.add(a)
    }
    return kept.map { it.first }
}
