package app.aniki.engine.find

import kotlin.math.exp

const val PRIOR = 0.2
val SIZES = listOf(0.2, 0.4)
const val ENDS = 1.0 / 3650
const val STANDS = 0.95
const val FADES = 0.5
const val RETURNS = 28

open class Belief {
    var none = 1 - PRIOR
    var small = PRIOR / 2
    var large = PRIOR / 2

    fun sure(): Double = small + large

    fun step(x: Double, y: Double, sign: Int) {
        val begins = none * ENDS * PRIOR / (1 - PRIOR)
        val ends = (small + large) * ENDS
        val n = none - begins + ends
        val s = (small * (1 - ENDS) + begins / 2) * exp(sign * SIZES[0] * x * y - SIZES[0] * SIZES[0] * x * x / 2)
        val l = (large * (1 - ENDS) + begins / 2) * exp(sign * SIZES[1] * x * y - SIZES[1] * SIZES[1] * x * x / 2)
        val total = n + s + l
        none = n / total
        small = s / total
        large = l / total
    }

    fun copy(): Belief {
        val b = Belief()
        b.none = none
        b.small = small
        b.large = large
        return b
    }
}

enum class Stand { TRIAL, STANDS, FADED }

class Move(val at: Int, val to: Stand)

/** How the certainty of one link went. */
open class Course {
    open var belief = Belief()
    var state = Stand.TRIAL
    val moves = mutableListOf<Move>()
    var days = 0
}

/**
 * Leads one link through the days. x, y: cleaned values by position. start: the first position that counts.
 * kinds: the kind of phase by position, or -1.
 */
open class Trail(
    val x: DoubleArray,
    val y: DoubleArray,
    val lag: Int,
    val sign: Int,
    val start: Int,
    val kinds: IntArray? = null,
) {
    val course = Course()
    val kept = HashMap<Int, Belief>()
    val scored = HashMap<Int, Int>()

    /** Takes in one more day. Returns whether it counted. */
    open fun day(t: Int): Boolean {
        val c = course
        if (t < start) return false
        if (kinds != null && t > 0 && kinds[t] != -1 && kinds[t - 1] != -1 && kinds[t] != kinds[t - 1]) {
            kept[kinds[t - 1]] = c.belief.copy()
            if (scored.getOrDefault(kinds[t], 0) >= RETURNS && kept.containsKey(kinds[t])) c.belief = kept.getValue(kinds[t]).copy()
        }
        if (t < lag || x[t - lag].isNaN() || y[t].isNaN()) return false
        c.belief.step(x[t - lag], y[t], sign)
        c.days += 1
        if (kinds != null && kinds[t] != -1) scored[kinds[t]] = scored.getOrDefault(kinds[t], 0) + 1
        return true
    }

    /** Moves the state. may: whether a link may come to stand for the first time today, if it is sure enough. */
    fun judge(t: Int, may: Boolean) {
        val c = course
        val sure = c.belief.sure()
        if (c.state != Stand.STANDS && sure >= STANDS && (may || c.state == Stand.FADED)) {
            c.state = Stand.STANDS
            c.moves.add(Move(t, Stand.STANDS))
        } else if (c.state == Stand.STANDS && sure < FADES) {
            c.state = Stand.FADED
            c.moves.add(Move(t, Stand.FADED))
        }
    }
}

/** One link by itself. Returns its Course. */
fun follow(x: DoubleArray, y: DoubleArray, lag: Int, sign: Int, start: Int, kinds: IntArray? = null): Course {
    val one = Trail(x, y, lag, sign, start, kinds)
    for (t in start until y.size) {
        if (one.day(t)) one.judge(t, true)
    }
    return one.course
}
