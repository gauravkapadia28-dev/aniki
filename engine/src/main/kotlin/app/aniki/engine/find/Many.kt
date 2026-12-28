package app.aniki.engine.find

import kotlin.math.min

const val WRONG_SHARE = 0.02

/** How many times likelier a link has become since it was named with the certainty start: 1 at the start. */
fun evidence(sure: Double, start: Double): Double {
    val s = min(1 - 1e-12, sure)
    return s / (1 - s) * (1 - start) / start
}

/**
 * some: the evidence of every question that is asked, standing or not.
 * Returns the least evidence with which one may stand, or null if none may.
 */
fun mayStand(some: List<Double>, share: Double): Double? {
    val ordered = some.sortedDescending()
    var least: Double? = null
    for ((i, e) in ordered.withIndex()) {
        val limit = ordered.size.toDouble() / (share * (i + 1))
        if (e >= limit) least = limit
    }
    return least
}

/**
 * All questions side by side, day by day, under one limit. size: the number of positions. idle: how many more
 * questions are asked that have no days, because a measure is missing. The answer is in the course of each trail.
 */
fun followAll(trails: List<Trail>, size: Int, idle: Int) {
    for (t in 0 until size) {
        val counted = trails.map { it.day(t) }
        val some = trails.filter { t >= it.start }.map { evidence(it.course.belief.sure(), PRIOR) }
        val least = mayStand(some + List(idle) { 1.0 }, WRONG_SHARE)
        for (i in trails.indices) {
            val one = trails[i]
            if (counted[i]) one.judge(t, least != null && evidence(one.course.belief.sure(), PRIOR) >= least)
        }
    }
}
