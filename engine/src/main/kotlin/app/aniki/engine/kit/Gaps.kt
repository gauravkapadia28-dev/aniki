package app.aniki.engine.kit

class Step(val days: Int, val share: Double)

/** Whole days between one event and the next, and how long the stretch that isn't over yet has lasted.
 *  The steps of Kaplan and Meier: (days, share of stretches that last longer). */
fun timeBetween(lengths: List<Int>, running: Int): List<Step> {
    val out = mutableListOf<Step>()
    var left = 1.0
    for (n in lengths.distinct().sorted()) {
        val atRisk = lengths.count { it >= n } + (if (running >= n) 1 else 0)
        left *= 1 - lengths.count { it == n }.toDouble() / atRisk
        out.add(Step(n, left))
    }
    return out
}

fun lasts(steps: List<Step>, days: Int): Double {
    var s = 1.0
    for (step in steps) {
        if (step.days <= days) s = step.share
    }
    return s
}

/** The chance that the running stretch ends within `ahead` days: half a stretch is added to each side, so it is never 0 or 1. */
fun within(lengths: List<Int>, running: Int, ahead: Int): Double {
    val alive = lengths.filter { it > running }
    return (alive.count { it <= running + ahead } + 0.5) / (alive.size + 1)
}

/** The first number of days after which at most this share still runs. Null if the steps end above it. */
fun longerThan(steps: List<Step>, share: Double): Int? {
    for (step in steps) {
        if (step.share <= share) return step.days
    }
    return null
}
