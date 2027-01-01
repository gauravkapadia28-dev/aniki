package app.aniki.record.sources

import android.app.usage.EventStats
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Process
import android.os.storage.StorageManager
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Errand
import app.aniki.record.Group
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.Way
import kotlin.math.abs

private const val DAY = 24 * 60 * 60_000L
private const val HOUR = 60 * 60_000L

/** One row that Android gave for an app in a stretch of one interval. */
class AppTotalRow(val span: String, val begin: Long, val app: String, val millis: Long)

/**
 * The stretches that are over, with the apps of each and what they came to. [rows] are plain rows, so this can be
 * tried without Android's totals.
 */
fun appTotals(rows: List<AppTotalRow>, now: Long, erased: Long?, without: Set<String>, zone: (Long) -> Int): List<Entry> =
    stretches(rows, { it.span }, { it.begin }, now, erased) { span, begin, until, some ->
        val apps = LinkedHashMap<String, Long>()
        for (row in some) {
            if (row.app in without) continue
            apps[row.app] = (apps[row.app] ?: 0) + row.millis
        }
        val kept = apps.filterValues { it > 0 }.map { listOf(it.key, it.value) }
        if (kept.isEmpty()) null
        else Entry.packed("phone.app_totals", begin, begin, zone(begin), kept.size, Json.obj("span" to span, "until" to until, "rows" to kept), "$span:$begin")
    }

/** How often something happened in a stretch of one interval and how long it lasted: the screen on, or the lock gone. */
class ScreenTotalRow(val span: String, val begin: Long, val unlocked: Boolean, val times: Int, val millis: Long)

/** The same for the screen. What Android has no total of is left out, because that is unknown and not zero. */
fun screenTotals(rows: List<ScreenTotalRow>, now: Long, erased: Long?, zone: (Long) -> Int): List<Entry> =
    stretches(rows, { it.span }, { it.begin }, now, erased) { span, begin, until, some ->
        val (unlocked, on) = some.partition { it.unlocked }
        fun times(of: List<ScreenTotalRow>) = of.takeIf { it.isNotEmpty() }?.sumOf { it.times }
        fun millis(of: List<ScreenTotalRow>) = of.takeIf { it.isNotEmpty() }?.sumOf { it.millis }
        val json = Json.obj("span" to span, "until" to until, "on" to times(on), "on_ms" to millis(on), "unlocked" to times(unlocked), "unlocked_ms" to millis(unlocked))
        Entry.packed("phone.screen_totals", begin, begin, zone(begin), 1, json, "$span:$begin")
    }

/** What [made] makes of each stretch that is over and began after the last erasure. One ends where the next one of its kind begins. */
private fun <T> stretches(rows: List<T>, span: (T) -> String, begin: (T) -> Long, now: Long, erased: Long?, made: (String, Long, Long, List<T>) -> Entry?): List<Entry> {
    val out = ArrayList<Entry>()
    for ((name, length) in SPANS) {
        val byBegin = rows.filter { span(it) == name }.groupBy(begin)
        val begins = byBegin.keys.sorted()
        for ((i, first) in begins.withIndex()) {
            if (erased != null && first < erased) continue
            val next = begins.getOrNull(i + 1)
            val ends = first + length
            if (ends > now && next == null) continue
            made(name, first, if (next != null) minOf(ends, next) else ends, byBegin.getValue(first))?.let(out::add)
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

private val INTERVALS = listOf(
    UsageStatsManager.INTERVAL_DAILY to "day", UsageStatsManager.INTERVAL_WEEKLY to "week",
    UsageStatsManager.INTERVAL_MONTHLY to "month", UsageStatsManager.INTERVAL_YEARLY to "year",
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
        for ((interval, span) in INTERVALS) {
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

/** Android's own sums of the screen: how long it was on and how often the phone was unlocked. They are never mixed with single events (R18). */
class ScreenTotals : Source("screen_totals", "The screen before Aniki", "How long the screen was on and how often you unlocked it, from Android's own totals, up to two years back.", Group.PHONE, Way.KEPT) {
    /** Until the phone has been unlocked once after its start, Android has no answer. */
    private var locked = false
    override val needs get() = listOf(PhoneNeed.USAGE)
    override val every get() = if (locked) HOUR else ONCE_A_DAY
    override val heavy get() = true

    override fun visit(r: Recording) = r.look(Doors.SCREEN_TOTALS) { look ->
        val usage = r.context.getSystemService(UsageStatsManager::class.java)
        val now = r.now()
        val erased = r.ledger.newest("recorder.erased")?.entry?.t0
        val rows = ArrayList<ScreenTotalRow>()
        locked = false
        for ((interval, span) in INTERVALS) {
            val stats: List<EventStats>? = usage.queryEventStats(interval, 0, now)
            if (stats == null) {
                locked = true
                continue
            }
            for (s in stats) {
                if (s.eventType != UsageEvents.Event.SCREEN_INTERACTIVE && s.eventType != UsageEvents.Event.KEYGUARD_HIDDEN) continue
                look.saw(1)
                rows += ScreenTotalRow(span, s.firstTimeStamp, s.eventType == UsageEvents.Event.KEYGUARD_HIDDEN, s.count, s.totalTime)
            }
        }
        look.keep(screenTotals(rows, now, erased, r::zone))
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

/** The room that an app takes, in megabytes. [data] is without the cache, which Android empties as it likes. */
data class AppSize(val app: String, val own: Long, val data: Long, val cache: Long)

/** Those of [now] that have moved by over 5% and 10 MB since they were stored, and those that weren't [before]. */
fun movedSizes(now: List<AppSize>, before: Map<String, AppSize>): List<AppSize> = now.filter { one ->
    val old = before[one.app] ?: return@filter true
    val was = old.own + old.data
    val by = abs(one.own + one.data - was)
    by > 10 && by > was * 0.05
}

/**
 * How much room each app takes, and how much is free (72.6). Android warns that adding it up may take seconds, so it is
 * done once a week on the charger. [listed] says whether the ledger knows yet which apps there are.
 */
class AppSizes(private val listed: () -> Boolean) : Errand("app_sizes", "Room that apps take", "How much room each app and its data take on the phone, and how much is free, once a week.", Group.DEVICE, Way.KEPT) {
    override val needs get() = listOf(PhoneNeed.USAGE)
    override val every get() = 7 * DAY
    override val apart get() = 7 * DAY - HOUR
    override val heavy get() = true
    override val parts get() = listOf(Part.APP)
    override val patience get() = 5 * 60_000L

    override fun missing(context: Context): String? = if (listed()) null else "The list of apps isn't read yet"

    override fun run(r: Recording) = r.look(Doors.APP_SIZES) { look ->
        val stats = r.context.getSystemService(StorageStatsManager::class.java)
        val without = r.without(Part.APP)
        val apps = r.ledger.newestOfEach("phone.installed").mapNotNull { fields(it.entry)["app"] as? String }.distinct().filter { it !in without }
        val now = apps.mapNotNull { app ->
            if (Thread.interrupted()) throw InterruptedException()
            val size = try {
                stats.queryStatsForPackage(StorageManager.UUID_DEFAULT, app, Process.myUserHandle())
            } catch (e: PackageManager.NameNotFoundException) {
                // It has been removed since the list was read.
                return@mapNotNull null
            }
            look.saw(1)
            AppSize(app, size.appBytes / MB, (size.dataBytes - size.cacheBytes).coerceAtLeast(0) / MB, size.cacheBytes / MB)
        }
        val before = HashMap<String, AppSize>()
        for (s in r.ledger.read("phone.app_sizes", 0, r.now(), Int.MAX_VALUE).sortedBy { it.id }) for (row in fields(s.entry)["rows"] as? List<*> ?: emptyList<Any>()) {
            val (app, own, data, cache) = row as? List<*> ?: continue
            before["$app"] = AppSize("$app", (own as Number).toLong(), (data as Number).toLong(), (cache as Number).toLong())
        }
        val rows = movedSizes(now, before).sortedByDescending { it.own + it.data }.map { listOf(it.app, it.own, it.data, it.cache) }
        val t = r.now()
        look.keep(listOf(Entry.packed("phone.app_sizes", t, t, r.zone(t), maxOf(1, rows.size), Json.obj("free_mb" to stats.getFreeBytes(StorageManager.UUID_DEFAULT) / MB, "rows" to rows))))
        Unit
    }

    private fun fields(e: Entry) = Json.fields(Entry.text(e.enc, e.body))

    private companion object {
        const val MB = 1_000_000L
    }
}
