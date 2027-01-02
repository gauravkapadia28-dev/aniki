package app.aniki.made

import app.aniki.core.Entry
import app.aniki.engine.Figure
import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.NightForecasts
import app.aniki.engine.Possible
import app.aniki.engine.Question
import app.aniki.engine.Register
import app.aniki.engine.Rival
import app.aniki.engine.Side
import app.aniki.engine.SideBySide
import app.aniki.engine.find.OUTLOOK
import app.aniki.engine.find.TONIGHT
import app.aniki.store.Ledger

/** Ranges that held the day that came, out of all those scored. */
class Came(val right: Int, val of: Int)

/** Which stored forecasts have earned their place on the screen (E17). */
class Leads(private val ledger: Ledger, private val made: Both, private val looked: Looked) {
    /** The row for [measure] whose [view] begins with the date [first], if such forecasts lead, and null otherwise. */
    fun lead(side: Side, measure: String, view: String, first: Long): Forecast? {
        val entries = entries(side, measure, view)
        val row = entries.filter { it.from == first }.flatMap { it.all }.firstOrNull { it.method == OUTLOOK } ?: return null
        val leader = leader(side, measure, view, entries) ?: return null
        return row.takeIf { leader.method == OUTLOOK && leader.version == row.version && leader.choice == row.choice }
    }

    /**
     * What to say of [measure] in the [view] that begins with the date [first] (E35): the answer that leads, and up to two others where it isn't sure
     * enough and they say something else. The form is a range, or how likely a day [below] or [above] a limit is. Empty where the one that leads wrote
     * nothing for that date.
     */
    fun answers(side: Side, view: String, measure: String, first: Long, below: Double? = null, above: Double? = null): List<Possible> {
        val kept = made.of(side)
        val until = kept.chapters().filter { it.settled }.maxOfOrNull { it.to }?.let { kept.zones().day(it) } ?: return emptyList()
        val figures by lazy { kept.figures(measure) }
        return SideBySide.of(Question(side, view, measure, below, above), first, entries(side, measure, view), Register.own, { _, _ -> figures }, { _, day -> day < until }, looked::dates)
    }

    /** Whether the forecasts for the rest of today lead for [measure]. Each date counts once, by the first that was written for it. */
    fun tonightLeads(side: Side, measure: String): Boolean =
        leader(side, measure, Forecasts.TODAY, entries(side, measure, Forecasts.TODAY))?.let { it.method == TONIGHT && it.version == Tonight.VERSION } == true

    /** Of all ranges of [OUTLOOK] scored in [view], how many held the day that came: those of dates nobody looked at, and the others. */
    fun came(side: Side, view: String): Pair<Came, Came> {
        val kept = made.of(side)
        val until = kept.chapters().filter { it.settled }.maxOfOrNull { it.to }?.let { kept.zones().day(it) } ?: return Pair(Came(0, 0), Came(0, 0))
        val figures = HashMap<String, List<Figure>>()
        val all = entries(side, null, view, OUTLOOK)
        val scored = Forecasts.score(all, Register.own, { _, measure -> figures.getOrPut(measure) { kept.figures(measure) } }, { _, day -> day < until })
            .filter { it.method == OUTLOOK && it.view == view }
        val rows = HashMap<Triple<Long, String?, String?>, Pair<Forecast, Long>>()
        for (entry in all) for (row in entry.all) rows.putIfAbsent(Triple(entry.from, row.measure, row.choice), row to entry.to)
        val dates = looked.dates(side, view)
        var unseenRight = 0
        var unseenAll = 0
        var seenRight = 0
        var seenAll = 0
        for (one in scored) {
            val (row, to) = rows[Triple(one.from, one.measure, one.choice)] ?: continue
            val low = row.low ?: continue
            val high = row.high ?: continue
            val values = figures.getOrPut(one.measure) { kept.figures(one.measure) }.filter { it.valid && it.day in one.from..to }
            if (values.isEmpty()) continue
            val value = values.map { it.value!! }.average()
            val held = low <= value && value <= high
            if (one.from in dates) {
                seenAll++
                if (held) seenRight++
            } else {
                unseenAll++
                if (held) unseenRight++
            }
        }
        return Pair(Came(unseenRight, unseenAll), Came(seenRight, seenAll))
    }

    /** The entries of a [view] that speak of [measure], or of all, by [method] or by any, with those rows alone, in the order in which they were written. */
    private fun entries(side: Side, measure: String?, view: String, method: String? = null): List<NightForecasts> =
        ledger.read(Forecasts.STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).sortedBy { it.id }.mapNotNull { stored ->
            val entry = NightForecasts.read(Entry.text(stored.entry.enc, stored.entry.body))?.takeIf { it.side == side.name.lowercase() && it.view == view }
            val rows = entry?.all?.filter { (method == null || it.method == method) && (measure == null || it.measure == measure) }.orEmpty()
            if (entry == null || rows.isEmpty()) null else NightForecasts.of(side, view, entry.from, entry.to, rows)
        }

    /** Who leads the question of the range of [measure], as the night works it out as well. */
    private fun leader(side: Side, measure: String, view: String, entries: List<NightForecasts>): Rival? {
        val kept = made.of(side)
        val until = kept.chapters().filter { it.settled }.maxOfOrNull { it.to }?.let { kept.zones().day(it) } ?: return null
        val figures by lazy { kept.figures(measure) }
        return Forecasts.contests(entries, Register.own, { _, _ -> figures }, { _, day -> day < until }, looked::dates).outcomes[Question(side, view, measure)]?.leader
    }
}
