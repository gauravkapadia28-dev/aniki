package app.aniki.core

/**
 * Turns the time stamp of a sensor event into wall-clock milliseconds.
 *
 * Android stamps events in nanoseconds since boot. Readings can arrive in batches, long after they
 * were taken, so the age of the event is subtracted from the time now. A few devices stamp events
 * from another clock; an age that makes no sense falls back to the time of arrival.
 */
class BootClock(private val wallMillis: () -> Long, private val bootNanos: () -> Long) {
    fun wall(eventNanos: Long): Long {
        val now = wallMillis()
        val age = (bootNanos() - eventNanos) / 1_000_000
        return if (age in -MAX_AHEAD..MAX_AGE) now - age else now
    }

    private companion object {
        const val MAX_AHEAD = 2_000L
        const val MAX_AGE = 2 * 60 * 60_000L
    }
}
