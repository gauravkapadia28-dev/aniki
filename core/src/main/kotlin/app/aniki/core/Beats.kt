package app.aniki.core

/** What one night of beat-to-beat recording gave. [levelAtStart] and [levelAtEnd] are the watch's battery in percent. */
class Night(
    val from: Long,
    val to: Long,
    val beats: Int,
    val usable: Int,
    val hours: Double,
    val levelAtStart: Double?,
    val levelAtEnd: Double?,
) {
    val share: Double get() = if (beats > 0) usable.toDouble() / beats else 0.0
}

object Beats {
    private const val WINDOW = 5 * 60_000L

    /** A beat counts when the sensor kit calls it good and the interval is one a resting heart can have. */
    fun usable(interval: Double, status: Double): Boolean = status == 0.0 && interval in 300.0..2000.0

    /** Reads the night between [from] and [to] off decoded `watch.beats` and battery readings. */
    fun night(from: Long, to: Long, series: List<Series>, battery: List<Charge>): Night {
        var beats = 0
        var good = 0
        val windows = HashSet<Long>()
        for (s in series) {
            for (i in 0 until s.size) {
                val t = s.times[i]
                val interval = s.channels[0][i]
                if (t !in from until to || interval.isNaN()) continue
                beats++
                if (usable(interval, s.channels[1][i])) good++
                windows += t / WINDOW
            }
        }
        val levels = battery.filter { it.t in from..to }.sortedBy { it.t }
        return Night(from, to, beats, good, windows.size * WINDOW / 3_600_000.0, levels.firstOrNull()?.level, levels.lastOrNull()?.level)
    }
}
