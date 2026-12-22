package app.aniki.core

/** Battery level at a moment. [screen] is null when it isn't known. */
class Charge(val t: Long, val level: Double, val plugged: Boolean, val screen: Boolean? = null)

/** How fast the battery fell while the device was off the charger. */
class Drain(val hours: Double, val lost: Double) {
    val perHour: Double? get() = if (hours >= 1.0) lost / hours else null

    companion object {
        /**
         * Adds up the falls between neighbouring readings that are at most [maxGapMs] apart, both off the
         * charger and, when [screen] is given, both with the screen in that state.
         */
        fun of(readings: List<Charge>, screen: Boolean? = null, maxGapMs: Long = 2 * 60 * 60_000L): Drain {
            var ms = 0L
            var lost = 0.0
            val sorted = readings.sortedBy { it.t }
            for ((a, b) in sorted.zip(sorted.drop(1))) {
                if (a.plugged || b.plugged || b.t - a.t > maxGapMs || b.level > a.level) continue
                if (screen != null && (a.screen != screen || b.screen != screen)) continue
                ms += b.t - a.t
                lost += a.level - b.level
            }
            return Drain(ms / 3_600_000.0, lost)
        }
    }
}
