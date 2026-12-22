package app.aniki.core

/**
 * Counts how often each sensor reports with the screen on and with it off.
 *
 * A sensor that goes quiet when the screen goes dark is the most common way for a phone to lose data
 * without saying so. Readings can arrive after the screen has changed, so each one is counted for the
 * state at the time it was taken.
 */
class Rates(private val start: Long, screenOn: Boolean) {
    private class Tally(var on: Long = 0, var off: Long = 0)

    private val changes = ArrayDeque<Pair<Long, Boolean>>().apply { add(start to screenOn) }
    private val tallies = sortedMapOf<String, Tally>()
    private var onMs = 0L
    private var offMs = 0L

    fun screen(t: Long, on: Boolean) {
        val (since, was) = changes.last()
        if (on == was) return
        if (was) onMs += t - since else offMs += t - since
        changes.add(t to on)
        while (changes.size > KEEP) changes.removeFirst()
    }

    fun seen(sensor: String, t: Long) {
        val on = changes.lastOrNull { it.first <= t }?.second ?: changes.first().second
        val tally = tallies.getOrPut(sensor) { Tally() }
        if (on) tally.on++ else tally.off++
    }

    /** Readings an hour for each sensor, up to [now]. */
    fun report(now: Long): List<Rate> {
        val onHours = hoursOn(now)
        val offHours = hoursOff(now)
        return tallies.map { (name, tally) ->
            Rate(
                name,
                if (onHours > MIN_HOURS) tally.on / onHours else null,
                if (offHours > MIN_HOURS) tally.off / offHours else null,
                tally.on,
                tally.off,
            )
        }
    }

    fun hoursOn(now: Long): Double = changes.last().let { (since, on) -> (onMs + if (on) now - since else 0) / 3_600_000.0 }

    fun hoursOff(now: Long): Double = changes.last().let { (since, on) -> (offMs + if (on) 0 else now - since) / 3_600_000.0 }

    companion object {
        private const val KEEP = 400
        private const val MIN_HOURS = 0.02

        /** Adds up several reports. Each part is the hours with the screen on, the hours with it off, and the counts per sensor. */
        fun sum(parts: List<Part>): List<Rate> {
            val on = parts.sumOf { it.hoursOn }
            val off = parts.sumOf { it.hoursOff }
            return parts.flatMap { it.counts.entries }.groupBy({ it.key }, { it.value }).toSortedMap().map { (sensor, counts) ->
                val seenOn = counts.sumOf { it.first }
                val seenOff = counts.sumOf { it.second }
                Rate(sensor, if (on > MIN_HOURS) seenOn / on else null, if (off > MIN_HOURS) seenOff / off else null, seenOn, seenOff)
            }
        }
    }

    class Part(val hoursOn: Double, val hoursOff: Double, val counts: Map<String, Pair<Long, Long>>)
}

/** [on] and [off] are readings an hour with the screen on and off; null when that state hardly occurred. */
class Rate(val sensor: String, val on: Double?, val off: Double?, val seenOn: Long, val seenOff: Long)
