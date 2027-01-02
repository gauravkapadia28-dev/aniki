package app.aniki.engine

import app.aniki.engine.kit.shown
import kotlin.math.roundToInt

/** One answer to a question: who gives it, what was written for the date, and how [sure] it is in percent. */
class Possible(val rival: Rival, val row: Forecast, val sure: Int)

/** What to show where several methods answer the same question (E35). */
object SideBySide {
    /** A range is meant to hold 8 times in 10, and counts as if it had been tried ten times before. */
    private const val HELD = 8
    private const val TRIED = 10

    /**
     * The answers to the [question] for the date [first], one to three, from all [entries] that speak of it. Whoever leads comes first. The others were scored
     * on enough dates, have written something for this one, and follow by how they did against the leader on the dates that both have. Which of them differ
     * enough to stand beside it is for `shown` to say. Empty where the leader wrote nothing for that date.
     */
    fun of(
        question: Question, first: Long, entries: List<NightForecasts>, register: Register, figures: (Side, String) -> List<Figure>, finished: (Side, Long) -> Boolean, looked: (Side, String) -> Set<Long> = { _, _ -> emptySet() },
    ): List<Possible> {
        var rows = emptyList<Contest.Row>()
        val outcome = Forecasts.contests(entries, register, figures, finished, looked) { asked, some -> if (asked == question) rows = some }.outcomes[question] ?: return emptyList()
        val scores = rows.sortedBy { it.written }.groupBy { it.rival }.mapValues { (_, some) -> some.distinctBy { it.date }.filter { it.score != null }.associate { it.date to it.score!! } }
        val written = written(question, entries)

        fun sure(rival: Rival, row: Forecast): Double {
            row.yes?.let { return 100 * maxOf(it, 1 - it) }
            val some = scores[rival].orEmpty()
            // A range that held is scored by its width alone.
            val held = some.count { (date, score) -> written[rival to date]?.let { score <= it.high!! - it.low!! } == true }
            return 100.0 * (held + HELD) / (some.size + TRIED)
        }
        val leads = scores[outcome.leader].orEmpty()
        fun behind(rival: Rival): Double = scores.getValue(rival).filterKeys { it in leads }.map { (date, score) -> score - leads.getValue(date) }.ifEmpty { listOf(Double.MAX_VALUE) }.average()
        val others = (scores.filterValues { it.size >= Forecasts.DAYS_TO_LEAD }.keys - outcome.leader).sortedWith(compareBy(::behind, { it }))
        if (written[outcome.leader to first] == null) return emptyList()
        val all = (listOf(outcome.leader) + others).mapNotNull { rival -> written[rival to first]?.let { Triple(rival, it, sure(rival, it)) } }
        val kept = shown(all.mapIndexed { i, (_, row, sure) -> "$i" to row.yes.let { p -> doubleArrayOf(sure, p?.times(100) ?: row.low!!, p?.times(100) ?: row.high!!) } })
        return kept.map { all[it.toInt()] }.map { (rival, row, sure) -> Possible(rival, row, sure.roundToInt()) }
    }

    /** What each wrote first for each date, in the form of the [question]. What is played ahead has the usual one with it. */
    private fun written(question: Question, entries: List<NightForecasts>): Map<Pair<Rival, Long>, Forecast> {
        val out = HashMap<Pair<Rival, Long>, Forecast>()
        val side = question.side.name.lowercase()
        for (own in listOf(false, true)) for (entry in entries) if (entry.side == side && entry.view == question.view) for (row in entry.all) {
            if (row.measure != question.measure || row.below != question.below || row.above != question.above) continue
            if (row.yes == null && (row.low == null || row.high == null)) continue
            if (!own) out.putIfAbsent(Rival(row.method ?: continue, row.version ?: continue, row.choice ?: continue) to entry.from, row)
            else if (row.method in Forecasts.OWN && row.yes == null) {
                val (low, high) = (row.fields["base"] as? List<*>)?.filterIsInstance<Number>()?.takeIf { it.size == 2 } ?: continue
                out.putIfAbsent(Forecasts.USUAL to entry.from, Forecast(mapOf("method" to Forecasts.USUAL.method, "version" to Forecasts.USUAL.version, "choice" to Forecasts.USUAL.choice, "measure" to row.measure, "low" to low, "high" to high)))
            }
        }
        return out
    }
}
