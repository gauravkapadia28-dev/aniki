package app.aniki.record.sources

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageStatsManager
import android.net.ConnectivityManager
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Group
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.Way

private const val DAY = 24 * 60 * 60_000L
private const val HOUR = 60 * 60_000L

/** One row that Android gave for an app in a stretch of one interval. */
class AppTotalRow(val span: String, val begin: Long, val app: String, val millis: Long)

/**
 * The stretches that are over, with the apps of each and what they came to. [rows] are plain rows, so this can be
 * tried without Android's totals.
 */
fun appTotals(rows: List<AppTotalRow>, now: Long, erased: Long?, without: Set<String>, zone: (Long) -> Int): List<Entry> {
    val out = ArrayList<Entry>()
    for ((span, length) in SPANS) {
        val byBegin = rows.filter { it.span == span }.groupBy { it.begin }
        val begins = byBegin.keys.sorted()
        for ((i, begin) in begins.withIndex()) {
            if (erased != null && begin < erased) continue
            val next = begins.getOrNull(i + 1)
            val ends = begin + length
            if (ends > now && next == null) continue
            val until = if (next != null) minOf(ends, next) else ends
            val apps = LinkedHashMap<String, Long>()
            for (row in byBegin.getValue(begin)) {
                if (row.app in without) continue
                apps[row.app] = (apps[row.app] ?: 0) + row.millis
            }
            val kept = apps.filterValues { it > 0 }.map { listOf(it.key, it.value) }
            if (kept.isEmpty()) continue
            val json = Json.obj("span" to span, "until" to until, "rows" to kept)
            out += Entry.packed("phone.app_totals", begin, begin, zone(begin), kept.size, json, "$span:$begin")
        }
    }
    return out
}

/** One bucket that Android's count of data gave: an app by its uid, on one network, in a stretch of hours. */
class AppDataBucket(val uid: Int, val network: String, val begin: Long, val end: Long, val received: Long, val sent: Long)

/** What Android's count of data brought: the entries, and the end of the last stretch that was kept. */
class AppDataKept(val entries: List<Entry>, val until: Long?)

/**
 * The stretches that are over, with the apps of each and the bytes either way. [buckets] are plain, so this can be
 * tried without Android's count.
 */
fun appData(
    buckets: List<AppDataBucket>, now: Long, erased: Long?, without: Set<String>,
    packages: (Int) -> List<String>, zone: (Long) -> Int,
): AppDataKept {
    val out = ArrayList<Entry>()
    var until: Long? = null
    val byBegin = buckets.groupBy { it.begin }
    for (begin in byBegin.keys.sorted()) {
        if (erased != null && begin < erased) continue
        val some = byBegin.getValue(begin)
        val end = some.maxOf { it.end }
        if (end + 2 * HOUR > now) continue
        val rows = LinkedHashMap<Pair<String, String>, LongArray>()
        for (bucket in some) {
            val names = packages(bucket.uid)
            if (names.any { it in without }) continue
            if (bucket.received == 0L && bucket.sent == 0L) continue
            val app = if (names.isNotEmpty()) names.sorted().joinToString("+") else when (bucket.uid) {
                NetworkStats.Bucket.UID_REMOVED -> "removed"
                NetworkStats.Bucket.UID_TETHERING -> "hotspot"
                else -> "Android"
            }
            val sum = rows.getOrPut(app to bucket.network) { LongArray(2) }
            sum[0] += bucket.received
            sum[1] += bucket.sent
        }
        val kept = rows.filterValues { it[0] != 0L || it[1] != 0L }.map { (key, sum) -> listOf(key.first, key.second, sum[0], sum[1]) }
        if (kept.isEmpty()) continue
        val json = Json.obj("rows" to kept)
        out += Entry.packed("phone.app_data", begin, end - 1, zone(begin), kept.size, json, "$begin")
        until = end
    }
    return AppDataKept(out, until)
}

private val SPANS = linkedMapOf(
    "day" to DAY, "week" to 7 * DAY, "month" to 30 * DAY, "year" to 365 * DAY,
)

/** Android's own sums of app use, for each day, week, month and year that it still holds. */
class AppTotals : Source("app_totals", "App use before Aniki", "Android's own totals, up to two years back.", Group.PHONE, Way.KEPT) {
    override val needs get() = listOf(PhoneNeed.USAGE)
    override val every get() = ONCE_A_DAY
    override val heavy get() = true
    override val parts get() = listOf(Part.APP)

    override fun visit(r: Recording) = r.look(Doors.APP_TOTALS) { look ->
        val usage = r.context.getSystemService(UsageStatsManager::class.java)
        val now = r.now()
        val without = r.without(Part.APP)
        val erased = r.ledger.newest("recorder.erased")?.entry?.t0
        val rows = ArrayList<AppTotalRow>()
        for ((interval, span) in listOf(
            UsageStatsManager.INTERVAL_DAILY to "day", UsageStatsManager.INTERVAL_WEEKLY to "week",
            UsageStatsManager.INTERVAL_MONTHLY to "month", UsageStatsManager.INTERVAL_YEARLY to "year",
        )) {
            val stats = usage.queryUsageStats(interval, 0, now) ?: emptyList()
            look.saw(stats.size)
            for (s in stats) {
                val app = s.packageName.orEmpty()
                if (app.isNotEmpty()) rows += AppTotalRow(span, s.firstTimeStamp, app, s.totalTimeInForeground)
            }
        }
        look.keep(appTotals(rows, now, erased, without, r::zone))
        Unit
    }
}

/** Android's count of the data each app sent and received, in stretches of two hours. */
class AppData : Source("app_data", "Data of each app", "How much each app sent and received, never what.", Group.PHONE, Way.KEPT) {
    override val needs get() = listOf(PhoneNeed.USAGE)
    override val every get() = ONCE_A_DAY
    override val heavy get() = true
    override val parts get() = listOf(Part.APP)

    override fun visit(r: Recording) = r.look(Doors.APP_DATA) { look ->
        val manager = r.context.getSystemService(NetworkStatsManager::class.java)
        val now = r.now()
        val from = r.ledger.mark(MARK)?.toLongOrNull()?.minus(4 * HOUR) ?: (now - 90 * DAY)
        val without = r.without(Part.APP)
        val erased = r.ledger.newest("recorder.erased")?.entry?.t0
        val buckets = ArrayList<AppDataBucket>()
        @Suppress("DEPRECATION")
        val networks = listOf(ConnectivityManager.TYPE_MOBILE to "mobile", ConnectivityManager.TYPE_WIFI to "wifi")
        for ((type, network) in networks) {
            val stats = manager.queryDetails(type, null, from, now)
            val got = ArrayList<AppDataBucket>()
            if (stats != null) stats.use { answer ->
                val bucket = NetworkStats.Bucket()
                while (answer.hasNextBucket()) {
                    answer.getNextBucket(bucket)
                    got += AppDataBucket(bucket.uid, network, bucket.startTimeStamp, bucket.endTimeStamp, bucket.rxBytes, bucket.txBytes)
                }
            }
            look.saw(got.size)
            buckets += got
        }
        val packages = r.context.packageManager
        val kept = appData(buckets, now, erased, without, { uid -> packages.getPackagesForUid(uid)?.toList().orEmpty() }, r::zone)
        if (kept.entries.isEmpty() || kept.until == null) look.keep(emptyList()) else look.keep(kept.entries, MARK, "${kept.until}")
        Unit
    }

    private companion object {
        const val MARK = "app_data.until"
    }
}
