package app.aniki.engine

import app.aniki.engine.kit.shown
import kotlin.math.abs
import kotlin.math.roundToInt

/** One answer to a question: who gives it, what was written for the date, and how [sure] it is in percent. */
class Possible(val rival: Rival, val row: Forecast, val sure: Int)

/** What to show where several methods answer the same question (E35). */
object SideBySide {
    /** A range is meant to hold 8 times in 10, and counts as if it had been tried ten times before. */
    private const val HELD = 8
    private const val TRIED = 10

    /**
     * The answers to the [question] for the date [first], one to three, from all [entries] that speak of it. Whoever leads comes first, or if it wrote nothing
     * for that date, the same method over all days, or the next one. The others were scored on enough dates, and follow by how they did against the leader
     * on the dates that both have. Which of them differ enough to stand beside it is for `shown` to say. Empty where nobody wrote anything for that date.
     */
    fun of(
        question: Question, first: Long, entries: List<NightForecasts>, register: Register, figures: (Side, String) -> List<Figure>, finished: (Side, Long) -> Boolean, looked: (Side, String) -> Set<Long> = { _, _ -> emptySet() },
    ): List<Possible> {
        var rows = emptyList<Contest.Row>()
        val outcome = Forecasts.contests(entries, register, figures, finished, looked, rows = { asked, some -> if (asked == question) rows = some }).outcomes[question] ?: return emptyList()
        val scores = rows.sortedBy { it.written }.groupBy { it.rival }.mapValues { (_, some) -> some.distinctBy { it.date }.filter { it.score != null }.associate { it.date to it.score!! } }
        val written = written(question, entries, register)

        fun sure(rival: Rival, row: Forecast): Double {
            row.yes?.let { return 100 * maxOf(it, 1 - it) }
            val some = scores[rival].orEmpty()
            // A range that held is scored by its width alone.
            val held = some.count { (date, score) -> written[rival to date]?.let { score <= it.high!! - it.low!! } == true }
            return 100.0 * (held + HELD) / (some.size + TRIED)
        }
        val leads = scores[outcome.leader].orEmpty()
        val others = scores.filterValues { it.size >= Forecasts.DAYS_TO_LEAD }.map { (rival, some) ->
            rival to some.filterKeys { it in leads }.map { (date, score) -> score - leads.getValue(date) }.ifEmpty { listOf(Double.MAX_VALUE) }.average()
        }.sortedWith(compareBy({ it.second }, { it.first })).map { it.first }
        // A second version of the same chances says nothing that the first doesn't, see [Chances].
        val all = (listOf(outcome.leader, outcome.leader.copy(choice = Chances.plain(outcome.leader.choice)), outcome.leader.copy(choice = Forecasts.ALL)).filter { written[it to first] != null }.take(1) + others).distinctBy { it.copy(choice = Chances.plain(it.choice)) }
            .mapNotNull { rival -> written[rival to first]?.let { Triple(rival, it, sure(rival, it)) } }
        if (all.isEmpty()) return emptyList()
        val kept = shown(all.mapIndexed { i, (_, row, sure) -> "$i" to (row.yes?.let { doubleArrayOf(sure, 100 * it, 100 * it) } ?: doubleArrayOf(sure, row.low!!, wide(row.low!!, row.high!!))) })
        return kept.map { all[it.toInt()] }.map { (rival, row, sure) -> Possible(rival, row, sure.roundToInt()) }
    }

    /** `shown` takes what has no width at all for a chance. */
    private fun wide(low: Double, high: Double) = if (high > low) high else low + 1e-9 * maxOf(1.0, abs(low))

    /** What each wrote first for each date that it speaks of, in the form of the [question]. What is played ahead has the usual one with it. */
    private fun written(question: Question, entries: List<NightForecasts>, register: Register): Map<Pair<Rival, Long>, Forecast> {
        val out = HashMap<Pair<Rival, Long>, Forecast>()
        val usual = HashMap<Long, Forecast>()
        val side = question.side.name.lowercase()
        val mine = entries.filter { it.side == side && it.view == question.view }.map { entry ->
            entry to entry.all.filter { it.measure == question.measure && it.below == question.below && it.above == question.above && (it.yes != null || it.low != null && it.high != null) }
        }
        val newest = mine.flatMap { it.second }.filter { it.method in Forecasts.OWN }.groupBy { it.method }.mapValues { (_, some) -> some.maxOf { it.version ?: 0 } }
        for ((entry, rows) in mine) for (row in rows) {
            val rival = Rival(row.method ?: continue, row.version ?: continue, row.choice ?: continue)
            val method = register.method(rival.method, rival.version)
            if (method != null && (entry.from..entry.to).none { Forecasts.counts(method, it) }) continue
            out.putIfAbsent(rival to entry.from, row)
            if (row.version != newest[row.method] || row.yes != null) continue
            val (low, high) = (row.fields["base"] as? List<*>)?.filterIsInstance<Number>()?.takeIf { it.size == 2 } ?: continue
            usual.putIfAbsent(entry.from, Forecast(mapOf("method" to Forecasts.USUAL.method, "version" to Forecasts.USUAL.version, "choice" to Forecasts.USUAL.choice, "measure" to row.measure, "low" to low, "high" to high)))
        }
        for ((date, row) in usual) out.putIfAbsent(Forecasts.USUAL to date, row)
        return out
    }
}
