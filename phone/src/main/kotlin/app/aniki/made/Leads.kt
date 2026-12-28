package app.aniki.made

import app.aniki.core.Entry
import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.NightForecasts
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.find.OUTLOOK
import app.aniki.engine.find.TONIGHT
import app.aniki.store.Ledger

/** Which stored forecasts have earned their place on the screen (E17). */
class Leads(private val ledger: Ledger, private val made: Both) {
    /** The row for [measure] whose [view] begins with the date [first], if such forecasts lead, and null otherwise. */
    fun lead(side: Side, measure: String, view: String, first: Long): Forecast? {
        val entries = entries(side, measure, view, OUTLOOK)
        val row = entries.firstOrNull { it.from == first }?.all?.first() ?: return null
        return row.takeIf { leads(side, measure, entries, row.version, if (view == Forecasts.WEEK) Forecasts.WEEKS_TO_LEAD else Forecasts.DAYS_TO_LEAD) }
    }

    /** Whether the forecasts for the rest of today lead for [measure]. Each date counts once, by the first that was written for it. */
    fun tonightLeads(side: Side, measure: String): Boolean =
        leads(side, measure, entries(side, measure, Forecasts.TODAY, TONIGHT).distinctBy { it.from }, Tonight.VERSION, Forecasts.DAYS_TO_LEAD)

    /** The entries of a [view] that speak of [measure] by [method], with those rows alone, in the order in which they were written. */
    private fun entries(side: Side, measure: String, view: String, method: String): List<NightForecasts> =
        ledger.read(Forecasts.STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).sortedBy { it.id }.mapNotNull { stored ->
            val entry = NightForecasts.read(Entry.text(stored.entry.enc, stored.entry.body))?.takeIf { it.side == side.name.lowercase() && it.view == view }
            val rows = entry?.all?.filter { it.method == method && it.measure == measure }.orEmpty()
            if (entry == null || rows.isEmpty()) null else NightForecasts.of(side, view, entry.from, entry.to, rows)
        }

    private fun leads(side: Side, measure: String, entries: List<NightForecasts>, version: Int?, least: Int): Boolean {
        val kept = made.of(side)
        val until = kept.chapters().filter { it.settled }.maxOfOrNull { it.to }?.let { kept.zones().day(it) } ?: return false
        val figures by lazy { kept.figures(measure) }
        val scored = Forecasts.score(entries, Register.own, { _, _ -> figures }, { _, day -> day < until }).filter { it.version == version }
        return Forecasts.leads(scored, least)
    }
}
