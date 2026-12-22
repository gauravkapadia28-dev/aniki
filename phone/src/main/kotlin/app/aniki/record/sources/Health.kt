package app.aniki.record.sources

import android.content.Context
import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Streams
import app.aniki.record.Errand
import app.aniki.record.Group
import app.aniki.record.Look
import app.aniki.record.Looks
import app.aniki.record.PhoneNeed
import app.aniki.record.Prefs
import app.aniki.record.Recording
import app.aniki.record.Way
import app.aniki.record.has
import app.aniki.store.Ledger
import kotlinx.coroutines.runBlocking
import java.time.Instant

/**
 * What other apps, Samsung Health above all, have put into Health Connect, Android's own health store.
 *
 * It lives on the phone; reading it needs no internet. Each kind of record has its own permission and is
 * read on its own, so refusing one leaves the rest.
 */
class Health : Errand(
    "health", "Health Connect", "Sleep, heart rate, steps, weight and whatever else your health apps share on the phone.", Group.BODY, Way.KEPT,
) {
    override val needs get() = listOf(PhoneNeed.HEALTH)
    override val patience get() = 60_000L

    override fun missing(context: Context): String? = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> null
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> "Health Connect needs an update or isn't installed"
        else -> "This Android version has no Health Connect"
    }

    override fun run(r: Recording) = Import(r.context, r.ledger, r.looks, r.now()).all()

    /** Each kind of record is a look of its own, with a right of its own. */
    private class Import(private val context: Context, private val ledger: Ledger, private val looks: Looks, private val now: Long) {
        private val client = HealthConnectClient.getOrCreate(context)

        fun all() {
            val granted = runBlocking { client.permissionController.getGrantedPermissions() }
            Prefs(context).healthGranted = HEALTH_TYPES.count { it.permission in granted }
            // Once a day it looks two weeks back, for records that were corrected or came in late.
            val deep = now - (ledger.mark(DEEP)?.toLongOrNull() ?: 0) > 20 * HOUR
            var worked = 0
            var failure: Exception? = null
            for (type in HEALTH_TYPES) {
                if (type.permission !in granted) continue
                try {
                    looks.look(Doors.HEALTH, type.name, type.permission.substringAfterLast('.')) { look -> runBlocking { one(type, look, deep, HISTORY in granted) } }
                    worked++
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Exception) {
                    failure = IllegalStateException("${type.name}: ${e.message ?: e.javaClass.simpleName}", e)
                }
            }
            if (deep && worked > 0) ledger.mark(DEEP, "$now")
            failure?.let { throw it }
        }

        private suspend fun one(type: HealthType<*>, look: Look, deep: Boolean, history: Boolean) {
            val mark = "health.${type.name}.until"
            val until = ledger.mark(mark)?.toLongOrNull()
            if (until == null) {
                // The first time, as far back as there is anything: 30 days, or years where that is allowed.
                var to = now
                var empty = 0
                repeat(if (history) 60 else 1) {
                    if (empty < 6) empty = if (window(type, look, to - 30 * DAY, to) == 0) empty + 1 else 0
                    to -= 30 * DAY
                }
            } else {
                window(type, look, if (deep) minOf(until, now - 14 * DAY) else until - DAY, now)
            }
            look.keep(emptyList(), mark, "$now")
        }

        private suspend fun <T : Record> window(type: HealthType<T>, look: Look, from: Long, to: Long): Int {
            var page: String? = null
            var seen = 0
            do {
                val answer = client.readRecords(
                    ReadRecordsRequest(type.kind, TimeRangeFilter.between(Instant.ofEpochMilli(from), Instant.ofEpochMilli(to)), pageToken = page),
                )
                look.saw(answer.records.size)
                seen += answer.records.size
                val known = ledger.known(Streams.HEALTH + type.name, answer.records.map(::key))
                for ((app, records) in answer.records.filter { key(it) !in known }.groupBy { it.metadata.dataOrigin.packageName }) {
                    val stored = look.keep(records.map { entry(type, it) })
                    if (stored > 0) count(ledger, type.name, app, stored)
                }
                page = answer.pageToken
            } while (page != null)
            return seen
        }

        /** A corrected record comes with a new time of change and is stored beside the old one. */
        private fun key(record: Record) = record.metadata.run { "$id@${lastModifiedTime.toEpochMilli()}" }

        private fun entry(type: HealthType<*>, record: Record): Entry {
            val span = type.span(record)
            val from = span.from.toEpochMilli()
            val meta: Metadata = record.metadata
            val fields = listOf(
                "app" to meta.dataOrigin.packageName,
                "device" to meta.device?.let { listOfNotNull(it.manufacturer, it.model).joinToString(" ").ifEmpty { null } },
                "how" to meta.recordingMethod,
                "modified" to meta.lastModifiedTime.toEpochMilli(),
            ) + type.fields(record)
            val zone = span.zone?.totalSeconds?.div(60) ?: (java.util.TimeZone.getDefault().getOffset(from) / 60_000)
            return Entry.packed(Streams.HEALTH + type.name, from, maxOf(from, span.to.toEpochMilli()), zone, 1, Json.write(fields.toMap()), key(record))
        }
    }

    companion object {
        const val BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
        const val HISTORY = "android.permission.health.READ_HEALTH_DATA_HISTORY"
        private const val HOUR = 60 * 60_000L
        private const val DAY = 24 * HOUR
        private const val DEEP = "health.deep"
        private const val WRITERS = "health.writers"

        /** Everything there is to ask for. Any of it can be left out. */
        val permissions: Set<String> get() = HEALTH_TYPES.map { it.permission }.toSet() + BACKGROUND + HISTORY

        /** True once at least one kind of record may be read. */
        fun allowed(context: Context): Boolean =
            if (Build.VERSION.SDK_INT >= 34) HEALTH_TYPES.any { context.has(it.permission) } else Prefs(context).healthGranted > 0

        private fun count(ledger: Ledger, type: String, app: String, more: Int) {
            val writers = writers(ledger).mapValues { it.value.toMutableMap() }.toMutableMap()
            val by = writers.getOrPut(type) { mutableMapOf() }
            by[app] = (by[app] ?: 0) + more
            ledger.mark(WRITERS, writers.flatMap { (t, apps) -> apps.map { (a, n) -> "$t|$a|$n" } }.joinToString("\n"))
        }

        /** How many records of each kind each app has written so far. */
        fun writers(ledger: Ledger): Map<String, Map<String, Int>> = ledger.mark(WRITERS).orEmpty().lines()
            .map { it.split('|') }.filter { it.size == 3 }
            .groupBy({ it[0] }, { it[1] to it[2].toInt() }).mapValues { it.value.toMap() }
    }
}
