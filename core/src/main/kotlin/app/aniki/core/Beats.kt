package app.aniki.core

import kotlin.math.abs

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

/** One heartbeat: when it came, how long after the one before it, and whether that interval can be believed. */
class Beat(val t: Long, val interval: Double, val usable: Boolean)

/**
 * Makes heartbeats out of the readings in `watch.beats`, which are stored exactly as the watch gave them.
 *
 * With its display on, the watch sends a reading a second, and each carries the beats just before it. With the
 * display off it sends minutes at a time: all the beats of those minutes hang on the first reading and come after
 * its time. The first reading after a start is often such a one, and it has no heart rate of its own yet.
 */
object Beats {
    private const val WINDOW = 5 * 60_000L

    /** Beats that add up to more than this are more than the second before their reading. */
    private const val OWN_MS = 3_000.0

    /** Readings are a second apart and beats are not, so their places may overlap a little. More is a repeat. */
    private const val SLACK_MS = 2_000L

    /** An interval this far from the middle of its neighbours is a missed or an extra beat, or noise. */
    private const val STRAY = 0.2
    private const val AROUND = 5
    private const val ENOUGH_AROUND = 4

    /** What Samsung's heart rate status says: a good reading, or the first one, which has no rate yet. */
    private const val GOOD = 1.0
    private const val FIRST = 0.0
    private const val MANY = 20
    private const val MOSTLY = 0.9

    private class Reading(val t: Long, val rateStatus: Double) {
        val intervals = ArrayList<Double>()
        val flags = ArrayList<Double>()
    }

    /** Every beat of [series], in its place and judged. The columns are those of `watch.beats`. */
    fun read(series: List<Series>): List<Beat> {
        val readings = ArrayList<Reading>()
        for (s in series) {
            for (i in 0 until s.size) {
                val last = readings.lastOrNull()
                // A reading with many beats may be spread over two blocks of the ledger.
                val reading = if (last != null && last.t == s.times[i]) last else Reading(s.times[i], s.channels[3][i]).also { readings += it }
                val interval = s.channels[0][i]
                if (interval.isNaN()) continue
                reading.intervals += interval
                reading.flags += s.channels[1][i]
            }
        }
        // On some watches the flag of every single beat says "doubtful". Then it says nothing.
        val mute = readings.none { r -> r.flags.any { it == 0.0 } }

        val times = ArrayList<Long>()
        val intervals = ArrayList<Double>()
        val trusted = ArrayList<Boolean>()
        var reached = Long.MIN_VALUE / 2
        for (r in readings) {
            val span = r.intervals.sum()
            val packed = span > OWN_MS
            val sound = when {
                r.rateStatus == GOOD || r.rateStatus.isNaN() -> true
                r.rateStatus == FIRST && packed && r.intervals.size >= MANY -> mute || r.flags.count { it == 0.0 } >= MOSTLY * r.flags.size
                else -> false
            }
            var at = if (packed) r.t.toDouble() else r.t - span
            for ((i, interval) in r.intervals.withIndex()) {
                at += interval
                if (at < reached - SLACK_MS) continue
                times += at.toLong()
                intervals += interval
                trusted += sound && (mute || r.flags[i] == 0.0)
            }
            reached = maxOf(reached, at.toLong())
        }
        return List(times.size) { i -> Beat(times[i], intervals[i], trusted[i] && fits(intervals, i)) }
    }

    /** Whether a resting heart can have this interval, and next to its neighbours. */
    private fun fits(intervals: List<Double>, i: Int): Boolean {
        if (intervals[i] !in POSSIBLE) return false
        val around = ArrayList<Double>(2 * AROUND)
        for (j in maxOf(0, i - AROUND)..minOf(intervals.lastIndex, i + AROUND)) if (j != i && intervals[j] in POSSIBLE) around += intervals[j]
        if (around.size < ENOUGH_AROUND) return false
        around.sort()
        val middle = (around[(around.size - 1) / 2] + around[around.size / 2]) / 2
        return abs(intervals[i] - middle) <= STRAY * middle
    }

    private val POSSIBLE = 300.0..2000.0

    /** Reads the night between [from] and [to] off decoded `watch.beats` and battery readings. */
    fun night(from: Long, to: Long, series: List<Series>, battery: List<Charge>): Night {
        val beats = read(series).filter { it.t in from until to }
        val windows = beats.mapTo(HashSet()) { it.t / WINDOW }
        val levels = battery.filter { it.t in from..to }.sortedBy { it.t }
        return Night(from, to, beats.size, beats.count { it.usable }, windows.size * WINDOW / 3_600_000.0, levels.firstOrNull()?.level, levels.lastOrNull()?.level)
    }
}
