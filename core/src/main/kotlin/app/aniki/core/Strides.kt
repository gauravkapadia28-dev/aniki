package app.aniki.core

/** Tells from the step counter whether its owner is walking at this moment. */
class Strides {
    private val seen = ArrayDeque<Pair<Long, Double>>()

    /** The counter's total when it was last heard of, or null when it never was. */
    val total: Double? get() = seen.lastOrNull()?.second

    /** [steps] is the counter's total at [t]. It starts again from nothing when the phone does. */
    fun add(t: Long, steps: Double) {
        val last = seen.lastOrNull()
        if (last != null && (t < last.first || steps < last.second)) seen.clear()
        seen.add(t to steps)
        while (seen.first().first < t - SPAN) seen.removeFirst()
    }

    /** Whether the last minute and a half were walked, and the walk still goes on at [now]. */
    fun walking(now: Long): Boolean {
        val (from, few) = seen.firstOrNull() ?: return false
        val (to, many) = seen.last()
        return now - to <= FRESH && to - from >= ENOUGH && (many - few) * 60_000 / (to - from) >= CADENCE
    }

    private companion object {
        const val SPAN = 150_000L
        const val ENOUGH = 90_000L
        const val FRESH = 20_000L

        /** Steps a minute. A stroll has 90 to 110; pottering about the house rarely keeps up 80. */
        const val CADENCE = 80.0
    }
}
