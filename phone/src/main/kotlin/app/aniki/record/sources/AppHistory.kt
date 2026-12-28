package app.aniki.record.sources

import android.app.usage.UsageStatsManager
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
