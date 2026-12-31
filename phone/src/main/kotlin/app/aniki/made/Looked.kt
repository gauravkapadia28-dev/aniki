package app.aniki.made

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Side
import app.aniki.store.Ledger

/** Forecasts that were on the screen before their time (E17), so that their scores can be kept apart. */
class Looked(private val ledger: Ledger, private val zone: (Long) -> Int) {
    /** Notes that the forecast of [view] from [date] was looked at, once. */
    fun note(side: Side, view: String, date: Long) {
        val who = side.name.lowercase()
        val key = "$who@$view@$date"
        if (ledger.known(STREAM, listOf(key)).isNotEmpty()) return
        val now = System.currentTimeMillis()
        val entry = Entry.json(STREAM, now, zone(now), "side" to who, "view" to view, "date" to date)
        ledger.append(listOf(Entry(entry.stream, entry.t0, entry.t1, entry.zone, entry.n, entry.enc, entry.body, key)))
    }

    /** The first dates of the forecasts that were looked at. */
    fun dates(side: Side, view: String): Set<Long> = ledger.read(STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).mapNotNull { stored ->
        val o = Json.fields(Entry.text(stored.entry.enc, stored.entry.body))
        if (o["side"] == side.name.lowercase() && o["view"] == view) (o["date"] as? Number)?.toLong() else null
    }.toSet()

    companion object {
        const val STREAM = "made.looked"
    }
}
