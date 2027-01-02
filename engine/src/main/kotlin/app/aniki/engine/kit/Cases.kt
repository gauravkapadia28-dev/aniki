package app.aniki.engine.kit

import app.aniki.engine.find.Belief
import app.aniki.engine.find.Bell
import app.aniki.engine.find.ENDS
import app.aniki.engine.find.PRIOR
import app.aniki.engine.find.Trail
import kotlin.math.exp
import kotlin.math.sqrt

val CASE_SIZES = listOf(0.4, 0.8)
const val MATCHES = 4
const val REACH_DAYS = 45
const val PLACEBOS = 20

class MatchedDays(val position: Int, val score: Double)

class AfterDays(val position: Int, val score: Double)

class BeforeStarts(val position: Int, val score: Double)

/** Belief of 5c with larger sizes, because a case is a whole day or event. x is always 1. One of a smaller weight says less, whichever way it points. */
class CaseBelief : Belief() {
    fun case(y: Double, sign: Int, weight: Double = 1.0) {
        val begins = none * ENDS * PRIOR / (1 - PRIOR)
        val ends = (small + large) * ENDS
        val n = none - begins + ends
        val s = (small * (1 - ENDS) + begins / 2) *
            exp(weight * (sign * CASE_SIZES[0] * y - CASE_SIZES[0] * CASE_SIZES[0] / 2))
        val l = (large * (1 - ENDS) + begins / 2) *
            exp(weight * (sign * CASE_SIZES[1] * y - CASE_SIZES[1] * CASE_SIZES[1] / 2))
        val total = n + s + l
        none = n / total
        small = s / total
        large = l / total
    }
}

/** A question about cases among the trails of 5c. scores: position -> score of the case that is finished on that day.
 *  It shares the limit with the links. weights: how much each counts, by the same positions, 1 where none is given. */
class CaseTrail(val scores: Map<Int, Double>, sign: Int, start: Int = 0, val weights: Map<Int, Double> = emptyMap()) :
    Trail(DoubleArray(0), DoubleArray(0), 0, sign, start) {
    init {
        course.belief = CaseBelief()
    }

    override fun day(t: Int): Boolean {
        if (t < start || !scores.containsKey(t)) return false
        (course.belief as CaseBelief).case(scores.getValue(t), sign, weights[t] ?: 1.0)
        course.days += 1
        return true
    }
}

/** The days without it that are nearest to t, of the same kind and at most 45 days away, among the first `size`. The earlier one first if two are as near. */
fun matches(t: Int, yes: List<Boolean?>, kind: IntArray, y: DoubleArray, size: Int = y.size): List<Int> {
    val out = mutableListOf<Int>()
    for (off in 1..REACH_DAYS) {
        for (u in listOf(t - off, t + off)) {
            if (u in 0 until size && yes[u] == false && kind[u] == kind[t] && !y[u].isNaN()) out.add(u)
            if (out.size == MATCHES) return out
        }
    }
    return out
}

/** y: cleaned values of the outcome, yes: True, False or None by day, kind: the kind of each day.
 *  Nothing after the position `until` is looked at. */
fun matchedDays(y: DoubleArray, yes: List<Boolean?>, kind: IntArray, until: Int): List<MatchedDays> {
    val ys = y.copyOf(minOf(until + 1, y.size))
    val yeses = yes.take(until + 1)
    fun off(t: Int): Double? {
        val some = matches(t, yeses, kind, ys)
        return if (some.size < MATCHES || ys[t].isNaN()) null else ys[t] - middle(some.map { ys[it] })
    }
    val plain = (0 until ys.size).filter { yeses[it] == false }.mapNotNull { off(it) }
    if (plain.size < PLACEBOS) return emptyList()
    val s = sqrt(plain.sumOf { it * it } / plain.size)
    return if (s > 0) {
        (0 until ys.size).filter { yeses[it] == true && off(it) != null }
            .map { MatchedDays(it, off(it)!! / s) }
    } else emptyList()
}

/** y: cleaned values. days: the positions of the events. The score of an event is the sum of the values from `begin` to `end` days
 *  after it, divided by the root of their number. At least half of them must be known. Days of another event are left out. */
fun afterDays(y: DoubleArray, days: List<Int>, begin: Int, end: Int): List<AfterDays> {
    val out = mutableListOf<AfterDays>()
    for (e in days) {
        val some = mutableListOf<Double>()
        for (t in e + begin..e + end) {
            if (t in 0 until y.size && !y[t].isNaN() &&
                !days.any { o -> o != e && o + begin <= t && t <= o + end && o > e }
            ) {
                some.add(y[t])
            }
        }
        if (2 * some.size >= end - begin + 1) out.add(AfterDays(e, some.sum() / sqrt(some.size.toDouble())))
    }
    return out
}

/** x: raw values of the cause. starts: positions at which the thing starts. inside: True on days inside a spell.
 *  The mean of the days from `begin` to `end` before the start, as a place among the same days before other days. */
fun beforeStarts(x: DoubleArray, starts: List<Int>, inside: List<Boolean>, begin: Int, end: Int): List<BeforeStarts> {
    fun mean(t: Int): Double? {
        val some = mutableListOf<Double>()
        for (u in t - begin..t - end) {
            if (u in 0 until x.size && !x[u].isNaN()) some.add(x[u])
        }
        return if (2 * some.size >= begin - end + 1) some.sum() / some.size else null
    }
    val out = mutableListOf<BeforeStarts>()
    for (s in starts) {
        val own = mean(s)
        if (own == null) continue
        val others = mutableListOf<Double>()
        for (off in 7..REACH_DAYS step 7) {
            for (u in listOf(s - off, s + off)) {
                if (u in 0 until x.size && !inside[u] && u !in starts && mean(u) != null) {
                    others.add(mean(u)!!)
                }
            }
        }
        if (others.size < 6) continue
        val less = others.count { it < own }
        val equal = others.count { it == own }
        out.add(BeforeStarts(s, Bell.quantile((less + 0.5 * equal + 0.5) / (others.size + 1))))
    }
    return out
}
