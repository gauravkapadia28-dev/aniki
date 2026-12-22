package app.aniki.record

import android.content.Context
import android.os.Debug
import android.os.Process
import android.os.health.HealthStats
import android.os.health.SystemHealthManager
import android.os.health.UidHealthStats
import app.aniki.core.DayCost
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Taken
import app.aniki.store.Ledger
import org.json.JSONObject
import java.util.TimeZone

/**
 * Adds up what the recorder takes from the battery, source by source, and puts it into the ledger once an hour.
 *
 * The sources report what they had the phone do for them, and their processor time is measured. Android keeps a
 * count of its own for every app, without saying which part of the app it was; that is stored beside it.
 */
class CostBook(private val context: Context) {
    private var counts = HashMap<String, Taken>()
    private var from = 0L
    private var process = 0L
    private var android: Counted? = null

    fun open(now: Long) {
        counts = HashMap()
        from = now
        process = Process.getElapsedCpuTime()
        android = Counted.now(context)
    }

    fun of(id: String): Taken = counts.getOrPut(id) { Taken() }

    /** Runs [work] and notes its processor time under [id]. */
    inline fun <T> measured(id: String, work: () -> T): T {
        val before = Debug.threadCpuTimeNanos()
        try {
            return work()
        } finally {
            ran(id, Debug.threadCpuTimeNanos() - before)
        }
    }

    fun ran(id: String, nanos: Long) {
        if (nanos > 0) of(id).busyNs += nanos
    }

    /** The entry for the time since [open], which then begins again. */
    fun close(now: Long, zone: (Long) -> Int): Entry {
        // What no source accounts for: the screens, and announcements that were heard but not worth storing.
        val rest = (Process.getElapsedCpuTime() - process) * 1_000_000 - counts.values.sumOf { it.busyNs }
        if (rest > 0) of(REST).busyNs += rest
        val since = android
        val here = Counted.now(context)
        val entry = Entry.packed(
            STREAM, minOf(from, now), now, zone(minOf(from, now)), 1,
            Json.obj(
                "capacity_mAh" to Capacity.best(context),
                "mAh" to counts.mapValues { it.value.charge }.filterValues { it > 0 },
                "android" to if (since != null && here != null) here.since(since) else null,
            ),
        )
        open(now)
        return entry
    }

    /** Android's own count for this app since the battery was last full. */
    private class Counted(val busyMs: Long, val awakeMs: Long, val satellitesMs: Long, val sensorsMs: Long) {
        /** Android begins again when the battery is full, so a smaller count is a new one. */
        fun since(before: Counted): Map<String, Any> {
            val anew = busyMs < before.busyMs
            fun part(now: Long, then: Long) = (if (anew) now else maxOf(now - then, 0)) / 1000.0
            return mapOf(
                "busy_s" to part(busyMs, before.busyMs), "awake_s" to part(awakeMs, before.awakeMs),
                "satellites_s" to part(satellitesMs, before.satellitesMs), "sensors_s" to part(sensorsMs, before.sensorsMs),
            )
        }

        companion object {
            fun now(context: Context): Counted? = runCatching {
                val stats: HealthStats = context.getSystemService(SystemHealthManager::class.java).takeMyUidSnapshot()
                fun number(key: Int) = if (stats.hasMeasurement(key)) stats.getMeasurement(key) else 0
                fun timers(key: Int) = if (stats.hasTimers(key)) stats.getTimers(key).values.sumOf { it.time } else 0
                Counted(
                    number(UidHealthStats.MEASUREMENT_USER_CPU_TIME_MS) + number(UidHealthStats.MEASUREMENT_SYSTEM_CPU_TIME_MS),
                    timers(UidHealthStats.TIMERS_WAKELOCKS_PARTIAL),
                    if (stats.hasTimer(UidHealthStats.TIMER_GPS_SENSOR)) stats.getTimerTime(UidHealthStats.TIMER_GPS_SENSOR) else 0,
                    timers(UidHealthStats.TIMERS_SENSORS),
                )
            }.getOrNull()
        }
    }

    companion object {
        const val STREAM = "recorder.cost"

        /** The rounds themselves. */
        const val ROUNDS = "rounds"
        const val REST = "rest"
        private const val DAY = 24 * 60 * 60_000L
        private const val HOUR = 3_600_000.0

        /** What each of the last [back] days took, up to and including today. */
        fun days(ledger: Ledger, now: Long, back: Int = 8): List<DayCost> {
            val hours = HashMap<Long, Double>()
            val shares = HashMap<Long, HashMap<String, Double>>()
            for (stored in ledger.read(STREAM, now - back * DAY, now)) {
                val e = stored.entry
                val day = day(e.t0, e.zone)
                hours.merge(day, (e.t1 - e.t0) / HOUR, Double::plus)
                val content = runCatching { JSONObject(Entry.text(e.enc, e.body)) }.getOrNull() ?: continue
                val taken = content.optJSONObject("mAh") ?: continue
                val holds = content.optDouble("capacity_mAh", Capacity.USUAL)
                for (id in taken.keys()) shares.getOrPut(day) { HashMap() }.merge(id, taken.getDouble(id) * 100 / holds, Double::plus)
            }
            return hours.keys.sorted().map { DayCost(it, hours.getValue(it), shares[it].orEmpty()) }
        }

        /** What Android counted over the last [back] days: seconds, by name. */
        fun counted(ledger: Ledger, now: Long, back: Int = 7): Map<String, Double> {
            val sums = LinkedHashMap<String, Double>()
            for (stored in ledger.read(STREAM, now - back * DAY, now)) {
                val part = runCatching { JSONObject(Entry.text(stored.entry.enc, stored.entry.body)).optJSONObject("android") }.getOrNull() ?: continue
                for (name in part.keys()) sums.merge(name, part.getDouble(name), Double::plus)
            }
            return sums
        }

        /** Days counted from 1970 in local time. */
        fun day(t: Long, zone: Int = TimeZone.getDefault().getOffset(t) / 60_000): Long = Math.floorDiv(t + zone * 60_000L, DAY)
    }
}
