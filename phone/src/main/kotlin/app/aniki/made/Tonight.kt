package app.aniki.made

import app.aniki.core.Entry
import app.aniki.engine.Figure
import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.NightForecasts
import app.aniki.engine.Part
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.find.Bell
import app.aniki.engine.find.MARKS
import app.aniki.engine.find.Past
import app.aniki.engine.find.TONIGHT
import app.aniki.engine.find.Whole
import app.aniki.engine.find.restOfDay
import app.aniki.store.Ledger

/** What the day that is going on may add up to (E27, S13), from how far past days had still to go at the same hour. */
class Tonight(private val ledger: Ledger, private val made: Both) {
    /** [whole] is the answer, and [base] the range of whole days alike. */
    class Told(val whole: Whole, val base: List<Double>)

    /** [told] is only worked out where it is needed, because most openings of Now find it written already. */
    private class Today(val date: Long, val hours: Double, work: () -> Map<String, Told>) {
        val told by lazy(work)
    }

    /** The whole day for each measure of which it can be told at [now]. */
    fun of(side: Side, now: Long): Map<String, Whole> = today(side, now)?.told?.mapValues { it.value.whole }.orEmpty()

    /** Writes down what is expected for each version, once after each of the [MARKS]. Trouble here leaves the screen be. */
    @Synchronized
    fun write(now: Long) {
        try {
            for (side in Side.entries) {
                val today = today(side, now) ?: continue
                val mark = MARKS.lastOrNull { it <= today.hours } ?: continue
                val before = ledger.read(Forecasts.STREAM, now - 2 * DAY, now + DAY, Int.MAX_VALUE).mapNotNull { NightForecasts.read(Entry.text(it.entry.enc, it.entry.body)) }
                    .filter { it.side == side.name.lowercase() && it.view == Forecasts.TODAY && it.from == today.date }
                if (before.any { entry -> entry.all.any { (it.mark ?: 0) >= mark } }) continue
                if (today.told.isEmpty()) continue
                val rows = today.told.map { (measure, told) ->
                    Forecast(
                        linkedMapOf(
                            "method" to TONIGHT, "version" to VERSION, "choice" to Forecasts.ALL, "measure" to measure,
                            "low" to told.whole.low, "high" to told.whole.high, "base" to told.base, "mark" to mark,
                        ),
                    )
                }
                val entry = NightForecasts.of(side, Forecasts.TODAY, today.date, today.date, rows)
                val key = "${entry.side}/${entry.view}/${today.date}/${before.size + 1}"
                ledger.append(listOf(Entry.packed(Forecasts.STREAM, now, now, made.of(side).zones().at(now), 1, entry.json(), key)))
            }
        } catch (e: Exception) {
            // The recorder lives in the same process.
        } catch (e: OutOfMemoryError) {
        }
    }

    private fun today(side: Side, now: Long): Today? {
        val kept = made.of(side)
        val date = kept.dates()?.last ?: return null
        val zones = kept.zones()
        // As on the screen: the last day that was worked out, unless a new one has begun since.
        val calendar = zones.day(now)
        if (date != calendar && !(date == calendar - 1 && now < zones.time(calendar, MORNING))) return null
        val day = kept.day(date) ?: return null
        val written = kept.chapters().lastOrNull() ?: return null
        val hours = (written.to - day.from) / HOUR.toDouble()
        if (hours < 1) return null
        return Today(date, hours) { told(side, date, hours) }
    }

    private fun told(side: Side, date: Long, hours: Double): Map<String, Told> {
        val kept = made.of(side)
        val told = LinkedHashMap<String, Told>()
        for (measure in Register.own.on(side).measures) {
            val parts = kept.parts(measure.id)
            if (parts.isEmpty()) continue
            val figures = kept.figures(measure.id)
            val soFar = figures.lastOrNull { it.day == date }?.value ?: continue
            told[measure.id] = told(figures, parts, date, soFar, hours) ?: continue
        }
        return told
    }

    companion object {
        const val VERSION = 1

        /** What can be told of the date [date] that has [soFar] after so many [hours], from the [figures] and [parts] of the days before it. */
        fun told(figures: List<Figure>, parts: List<Part>, date: Long, soFar: Double, hours: Double): Told? {
            val before = figures.filter { it.valid && it.day < date }
            val newest = before.lastOrNull() ?: return null
            val alike = before.filter { it.alike(newest) }.associateBy { it.day }
            val past = parts.mapNotNull { p -> alike[p.day]?.let { Past(Bell.weekday(p.day) >= 5, p.values, it.value!!) } }
            val whole = restOfDay(past, soFar, hours, Bell.weekday(date) >= 5) ?: return null
            val totals = past.map { it.total }.sorted()
            return Told(whole, listOf(Bell.fair(totals, 0.1), Bell.fair(totals, 0.9)))
        }

        private const val HOUR = 3_600_000L
        private const val DAY = 24 * HOUR
        private const val MORNING = 4.0
    }
}
