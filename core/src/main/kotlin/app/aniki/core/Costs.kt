package app.aniki.core

/** What one source has taken from the phone. */
class Taken {
    /** Processor time, in nanoseconds. */
    var busyNs = 0L
    var awakeMs = 0L
    var fixes = 0
    var satelliteFixes = 0

    /** Drawn by a sensor, in milliampere-seconds. */
    var drawn = 0.0

    /**
     * In milliampere-hours. The rates are those of a usual phone. They put the sources in order and come close
     * to the total; Android's own count in the battery settings is the one that decides.
     */
    val charge: Double
        get() = (busyNs / 1e9 * BUSY + awakeMs / 1000.0 * AWAKE + drawn) / 3600 + fixes * FIX + satelliteFixes * SATELLITE_FIX

    private companion object {
        const val BUSY = 200.0
        const val AWAKE = 100.0
        const val FIX = 0.15
        const val SATELLITE_FIX = 0.4
    }
}

/** What one day took, in percent of what the battery holds. [day] counts from 1970 in local time. */
class DayCost(val day: Long, val hours: Double, val bySource: Map<String, Double>) {
    val total: Double get() = bySource.values.sum()
}

/** Keeps the recorder within its share of the battery. */
object Budget {
    /** Percent of a full battery a day, for everything together. */
    const val LIMIT = 2.0

    /** For how many days a source is held back. After that it gets another try. */
    const val HOLD = 3

    /** The part of a day that has to be recorded before it counts. */
    private const val HOURS = 12.0

    /**
     * Which sources are held back on [today], each with the day it returns. After two days in a row over the
     * limit, that is the dearest of those that [can] be held back.
     */
    fun held(days: List<DayCost>, today: Long, can: Set<String>): Map<String, Long> {
        val over = days.filter { it.hours >= HOURS && it.total > LIMIT }.associateBy { it.day }
        val out = HashMap<String, Long>()
        for (day in over.keys.sorted()) {
            val two = listOf(over[day - 1] ?: continue, over.getValue(day))
            fun cost(id: String) = two.sumOf { it.bySource[id] ?: 0.0 }
            val dearest = can.maxByOrNull(::cost)?.takeIf { cost(it) > 0 } ?: continue
            val until = day + HOLD + 1
            if (today in day + 1 until until) out[dearest] = maxOf(out[dearest] ?: 0, until)
        }
        return out
    }
}
