package app.aniki.engine.find

import app.aniki.engine.Known
import app.aniki.engine.Role
import app.aniki.engine.Span

/** What has a date of its own (E16). There is no search for dates on which something changed. */
enum class What { TRIP, HOME, WORK }

/**
 * Something that happened on a date, and what was different afterwards. All are dates. [explained] has, by measure, what
 * else could explain a difference.
 */
class Event(val kind: What, val lastBefore: Long, val firstAfter: Long, val changed: List<Changed>, val explained: Map<String, String>)

/** An update or a new device, in words. */
class Change(val date: Long, val what: String)

object Dated {
    private const val AWAY = 2
    private const val SETTLED = 14
    private const val NEAR = 7L

    private class When(val kind: What, val lastBefore: Long, val firstAfter: Long)

    fun of(known: Known, table: Table, changes: List<Change>): List<Event> =
        (trips(table) + moves(known, What.HOME, Role.HOME) + moves(known, What.WORK, Role.WORK))
            .sortedWith(compareBy({ it.lastBefore }, { it.kind }))
            .mapNotNull { event(table, it, changes) }

    private fun trips(table: Table): List<When> {
        val hours = table.raw["home_hours"] ?: return emptyList()
        val out = ArrayList<When>()
        var from = -1
        // The newest day isn't over: it is read as a gap, which ends a run.
        for (t in hours.indices) {
            if (t < hours.size - 1 && hours[t] == 0.0) {
                if (from < 0) from = t
            } else if (from >= 0) {
                if (t - from >= AWAY) out += When(What.TRIP, table.first + from - 1, table.first + t)
                from = -1
            }
        }
        return out
    }

    private fun moves(known: Known, kind: What, role: Role): List<When> {
        val stays = known.stays(role).filter { it.what != null }.sortedBy { it.from }
        val places = known.days.dropLast(1).mapNotNull { day ->
            stays.filter { day.span.touches(Span(it.from, it.to)) }.maxByOrNull { it.length }?.let { day.number to it.what!! }
        }
        return (SETTLED..places.size - SETTLED).mapNotNull { i ->
            val old = places[i - 1].second
            val new = places[i].second
            val moved = old != new && places.subList(i - SETTLED, i).all { it.second == old } && places.subList(i, i + SETTLED).all { it.second == new }
            if (moved) When(kind, places[i - 1].first, places[i].first) else null
        }
    }

    /** Null where there is no measure to compare. */
    private fun event(table: Table, event: When, changes: List<Change>): Event? {
        val lastBefore = (event.lastBefore - table.first).toInt()
        val firstAfter = (event.firstAfter - table.first).toInt()
        val values = table.raw.mapValues { (measure, raw) -> alike(raw, table.recorded.getValue(measure), lastBefore) }
        if (values.values.all { compare(it, lastBefore, firstAfter) == null }) return null
        val changed = afterEvent(values, lastBefore, firstAfter)

        val near = event.lastBefore - NEAR..event.firstAfter + NEAR
        val words = changes.filter { it.date in near }.sortedBy { it.date }.map { it.what }
        val explained = LinkedHashMap<String, String>()
        for (one in changed) {
            val source = if (anotherSource(table, one.measure, near)) listOf("another source for this number") else emptyList()
            val all = (words + source).distinct()
            if (all.isNotEmpty()) explained[one.measure] = all.joinToString(", ")
        }
        return Event(event.kind, event.lastBefore, event.firstAfter, changed, explained)
    }

    /** The finished days that were recorded as the last one before the event was. Without this a new watch would look like a trip. */
    private fun alike(raw: DoubleArray, recorded: Array<String?>, lastBefore: Int): DoubleArray {
        val way = (minOf(lastBefore, raw.size - 1) downTo 0).firstOrNull { !raw[it].isNaN() }?.let { recorded[it] }
        return DoubleArray(raw.size - 1) { if (way != null && recorded[it] == way) raw[it] else Double.NaN }
    }

    private fun anotherSource(table: Table, measure: String, near: LongRange): Boolean {
        val recorded = table.recorded.getValue(measure)
        var before: String? = null
        for (t in 0 until recorded.size - 1) {
            val now = recorded[t] ?: continue
            if (before != null && now != before && table.first + t in near) return true
            before = now
        }
        return false
    }
}
