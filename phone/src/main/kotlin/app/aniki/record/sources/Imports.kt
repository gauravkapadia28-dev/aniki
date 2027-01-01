package app.aniki.record.sources

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ContentUris
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.CallLog
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.LeftOut
import app.aniki.core.Plans
import app.aniki.record.Group
import app.aniki.record.Look
import app.aniki.record.Looks
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.Way

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR

/**
 * Which app and screen came to the front, read from the phone's own usage log.
 *
 * The log goes back a few days, so a stretch in which the recorder was down is still filled in later.
 */
class Apps : Source("apps", "App use", "Which app came to the front and for how long, to the millisecond.", Group.PHONE, Way.KEPT) {
    override val needs get() = listOf(PhoneNeed.USAGE)
    override val watched get() = MINUTE
    override val parts get() = listOf(Part.APP)

    override fun visit(r: Recording) = r.look(Doors.APPS) { look ->
        val usage = r.context.getSystemService(UsageStatsManager::class.java)
        val without = r.without(Part.APP)
        // The log is written with a short delay; the last seconds are left for next time.
        val end = r.now() - 10_000
        val oldest = end - 10 * DAY
        // When the clock is set right again, Android moves its log along. So it goes on from what is here with a time
        // that can be true, and not from a mark that was made while the clock was wrong.
        val marked = r.ledger.mark(MARK)?.toLongOrNull()?.takeIf { it <= end + MINUTE } ?: oldest
        val stored = r.ledger.until("phone.apps", oldest, end)?.plus(1) ?: oldest
        var from = maxOf(oldest, marked, stored)
        while (from < end) {
            val to = minOf(from + SLICE, end)
            look.keep(listOfNotNull(slice(r, look, usage, from, to, without)), MARK, "$to")
            from = to
        }
    }

    private fun slice(r: Recording, look: Look, usage: UsageStatsManager, from: Long, to: Long, without: Set<String>): Entry? {
        val events = usage.queryEvents(from, to) ?: return null
        val names = LinkedHashMap<String, Int>()
        val rows = ArrayList<List<Any?>>()
        val event = UsageEvents.Event()
        var last = from
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.timeStamp !in from until to) continue
            look.saw(1)
            if (event.packageName in without) continue
            val name = event.packageName.orEmpty() + (event.className?.let { "/$it" } ?: "")
            val row = mutableListOf<Any?>(event.timeStamp - from, event.eventType, names.getOrPut(name) { names.size })
            if (event.eventType == UsageEvents.Event.STANDBY_BUCKET_CHANGED) row += event.appStandbyBucket
            rows += row
            last = maxOf(last, event.timeStamp)
        }
        if (rows.isEmpty()) return null
        val json = Json.obj("names" to names.keys, "rows" to rows)
        return Entry.packed("phone.apps", from, last, r.zone(from), rows.size, json)
    }

    private companion object {
        const val MARK = "apps.until"
        const val SLICE = 2 * HOUR
    }
}

class Calls : Source("calls", "Calls", "Who called or was called, when and for how long.", Group.PEOPLE, Way.KEPT) {
    override val needs get() = listOf(PhoneNeed.CALLS)
    override val watched get() = 2 * MINUTE
    override val parts get() = listOf(Part.PERSON)

    override fun missing(context: Context): String? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) null else "This device makes no phone calls"

    override fun visit(r: Recording) = r.look(Doors.CALLS) { look ->
        val after = r.ledger.mark(MARK)?.toLongOrNull() ?: 0
        val without = LeftOut(r.without(Part.PERSON), ::sameNumber)
        val columns = arrayOf(
            CallLog.Calls._ID, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE, CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME, CallLog.Calls.CACHED_NUMBER_TYPE, CallLog.Calls.FEATURES, CallLog.Calls.PHONE_ACCOUNT_ID,
        )
        var top = after
        val calls = r.context.ask(Doors.CALLS, CallLog.Calls.CONTENT_URI, columns, "${CallLog.Calls._ID} > ?", arrayOf("$after"), CallLog.Calls._ID) {
            val id = getLong(0)
            val began = getLong(1)
            val seconds = getLong(2)
            top = maxOf(top, id)
            if (text(4) in without || text(5) in without) return@ask null
            val json = Json.obj(
                "seconds" to seconds, "type" to getInt(3), "number" to text(4), "name" to text(5),
                "number_type" to long(6), "features" to long(7), "line" to text(8),
            )
            // The key holds the time as well: the list may be emptied and start counting again.
            Entry("phone.calls", began, began + seconds * 1000, r.zone(began), 1, 0, json.toByteArray(), "$id@$began")
        }
        look.saw(calls.size)
        // A list that was emptied starts at 1 again; without this, new calls would stay below the mark for ever.
        if (calls.isEmpty() && after > 0) {
            val newest = r.context.ask(Doors.CALLS, CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls._ID), order = "${CallLog.Calls._ID} DESC") { getLong(0) }.firstOrNull() ?: 0
            if (newest < after) top = 0
        }
        if (calls.isNotEmpty() || top != after) look.keep(calls.filterNotNull(), MARK, "$top")
    }

    private companion object {
        const val MARK = "calls.after"
    }
}

/** The calendar from yesterday to two weeks ahead. An event that is moved or renamed is stored again; the earlier version stays. */
class CalendarEvents : Source("calendar", "Calendar", "Meetings and plans, and how they change.", Group.PEOPLE, Way.KEPT) {
    override val needs get() = listOf(PhoneNeed.CALENDAR)
    override val watched get() = 5 * MINUTE
    override val parts get() = listOf(Part.CALENDAR)

    override fun visit(r: Recording) = r.look(Doors.CALENDAR) { look ->
        val without = r.without(Part.CALENDAR)
        // Numbers of calendars change when an account is added again; their names and owners don't.
        val closed = if (without.isEmpty()) emptyList() else calendars(r.context).filter { it.key in without }.map { it.id }
        val now = r.now()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - DAY)
            ContentUris.appendId(it, now + 14 * DAY)
        }.build()
        val columns = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.TITLE, CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.AVAILABILITY, CalendarContract.Instances.STATUS, CalendarContract.Instances.SELF_ATTENDEE_STATUS,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME, CalendarContract.Instances.HAS_ATTENDEE_DATA, CalendarContract.Instances.ORGANIZER,
        )
        val open = closed.takeIf { it.isNotEmpty() }?.let { "${CalendarContract.Instances.CALENDAR_ID} NOT IN (${it.joinToString()})" }
        val events = r.context.ask(Doors.CALENDAR, uri, columns, open) {
            val begin = getLong(1)
            val json = Json.obj(
                "all_day" to (getInt(3) == 1), "title" to text(4), "place" to text(5), "availability" to long(6), "status" to long(7),
                "answer" to long(8), "calendar" to text(9), "guests" to long(10), "organizer" to text(11), "end" to getLong(2),
            )
            Entry.packed("phone.calendar", begin, maxOf(begin, getLong(2)), r.zone(begin), 1, json, "${getLong(0)}@$begin#${Integer.toHexString(json.hashCode())}")
        }
        look.saw(events.size)
        val stored = r.ledger.read("phone.calendar", now, now + 14 * DAY).sortedBy { it.id }.map { it.entry }
        look.keep(Plans.news(stored, events, now, now + 14 * DAY, without.mapTo(HashSet()) { it.substringBefore('|') }))
        Unit
    }

    /** One calendar on the phone. [key] names it for good. */
    class One(val id: Long, val name: String, owner: String?) {
        val key = "$name|${owner.orEmpty()}"
    }

    companion object {
        /** The names of the calendars, for the owner to choose from. This is a look like any other. */
        fun named(context: Context, looks: Looks): List<One> =
            looks.look(Doors.CALENDAR, "the names of the calendars") { look -> calendars(context).also { look.saw(it.size) } }

        private fun calendars(context: Context): List<One> =
            context.ask(Doors.CALENDAR, CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.OWNER_ACCOUNT)) {
                One(getLong(0), text(1).orEmpty(), text(2))
            }
    }
}

/** App versions, so a sudden change in the data can be traced to an update of the app that made it. Looking up all the names takes a while. */
class Installed : Source("installed", "Apps and their versions", "Which apps are installed and when each was updated.", Group.DEVICE, Way.KEPT) {
    override val every get() = ONCE_A_DAY
    override val heavy get() = true
    override val parts get() = listOf(Part.APP)

    override fun visit(r: Recording) = r.look(Doors.INSTALLED) { look ->
        val packages = r.context.packageManager
        val without = r.without(Part.APP)
        val all = packages.getInstalledPackages(0)
        look.saw(all.size)
        val apps = all.filter { it.packageName !in without }.map {
            val app = it.applicationInfo
            val json = Json.obj(
                "app" to it.packageName,
                "name" to app?.let { info -> packages.getApplicationLabel(info).toString() },
                "version" to it.versionName,
                "code" to it.longVersionCode,
                "installed" to it.firstInstallTime,
                "category" to app?.category?.takeIf { c -> c >= 0 },
                "system" to app?.let { info -> info.flags and ApplicationInfo.FLAG_SYSTEM != 0 },
            )
            val t = maxOf(it.lastUpdateTime, 0)
            Entry("phone.installed", t, t, r.zone(t), 1, 0, json.toByteArray(), "${it.packageName}@${it.longVersionCode}@${it.lastUpdateTime}")
        }
        look.keep(apps)
        Unit
    }
}
