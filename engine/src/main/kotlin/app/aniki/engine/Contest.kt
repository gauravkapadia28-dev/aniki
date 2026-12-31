package app.aniki.engine

import app.aniki.engine.kit.takesTheLead
import app.aniki.engine.kit.winnerDisappoints

/** One way to answer a question of a contest: a [method] in one of its versions, with a choice of days. */
data class Rival(val method: String, val version: Int, val choice: String) : Comparable<Rival> {
    override fun compareTo(other: Rival) = ORDER.compare(this, other)
    override fun toString() = "$method@$version/$choice"

    private companion object {
        val ORDER = compareBy<Rival>({ it.method }, { it.version }, { it.choice })
    }
}

/**
 * What several methods foretell for the same dates: a [measure] in a [view] of one version of the analysis. Without a limit
 * it is a range, and else how likely a day [below] or [above] one is. Only where all of this is the same can two be compared.
 */
data class Question(val side: Side, val view: String, val measure: String, val below: Double? = null, val above: Double? = null)

/**
 * Who leads among those that foretell the same (E35, E36). A rival takes the lead only when it did better on at least 28
 * dates that both had foretold, and by so much that luck would do it in fewer than 1 of 100 cases, counted over all
 * attempts. It follows from the stored forecasts alone, and is worked out anew from them each time.
 */
object Contest {
    /** Whoever leads and one that wants to were scored on so many dates before [winnerDisappoints] is asked. */
    const val TESTED = 56

    /** From how large a chance on that the best of one half does poorly in the other, the lead stays where it is. */
    const val MISLED = 0.3

    /** A forecast that [rival] wrote for [date]. Of two for the same date the one that was [written] first counts. [score] is null until the date has come. Less is better. */
    class Row(val rival: Rival, val date: Long, val written: Long, val score: Double? = null)

    /** On the Sunday [date], [to] took the lead from [from]: it was better by [errors] standard errors on [days] dates, against as many [attempts]. */
    class Change(val date: Long, val from: Rival, val to: Rival, val days: Int, val errors: Double, val attempts: Int) {
        override fun toString() = "$date $from > $to $days ${"%.3f".format(java.util.Locale.ROOT, errors)} $attempts"
    }

    /** How a rival did: on how many dates it was scored, and with which mean. */
    class Stand(val days: Int, val mean: Double)

    class Outcome(val leader: Rival, val changes: List<Change>, val rivals: Map<Rival, Stand>)

    /**
     * The outcome for the [rows] of one question, in whatever order they come. The first to lead is the one that is [usual] with
     * all days, or else whoever wrote first. Null when there are no rows.
     */
    fun of(rows: List<Row>, usual: (Rival) -> Boolean): Outcome? {
        if (rows.isEmpty()) return null
        val order = compareBy<Row>({ it.date }, { it.written }, { it.rival })
        val firsts = rows.sortedWith(order).groupBy { it.rival }.mapValues { (_, some) -> some.distinctBy { it.date } }.toSortedMap()
        val scores = firsts.mapValues { (_, some) -> some.filter { it.score != null }.let { s -> Line(s.map { it.date }.toLongArray(), s.map { it.score!! }.toDoubleArray()) } }
        val stands = scores.mapValues { (_, line) -> Stand(line.dates.size, if (line.dates.isEmpty()) 0.0 else line.scores.average()) }
        var leader = firsts.keys.firstOrNull { it.choice == Forecasts.ALL && usual(it) } ?: firsts.values.minWithOrNull { a, b -> compareBy<Row>({ it.written }, { it.date }, { it.rival }).compare(a.first(), b.first()) }!!.first().rival
        val changes = ArrayList<Change>()
        val last = scores.values.mapNotNull { it.dates.lastOrNull() }.maxOrNull() ?: return Outcome(leader, changes, stands)

        var since = Long.MIN_VALUE
        // The week in which the scores end is judged by the dates that it has.
        for (sunday in sundayOf(firsts.values.minOf { it.first().date })..sundayOf(last) step 7) {
            val there = firsts.filterValues { it.first().date <= sunday }.keys
            val attempts = maxOf(1, there.count { it != leader })
            val held = scores.getValue(leader)
            val better = there.filter { it != leader }.mapNotNull { rival ->
                val (own, other) = held.with(scores.getValue(rival), since, sunday)
                ahead(own, other, attempts)?.let { Better(rival, own.size, it) }
            }
            // Of two that are level the earlier name takes over.
            val best = better.maxWithOrNull(compareBy<Better> { it.errors }.thenByDescending { it.rival }) ?: continue
            if (misleads(scores.filterKeys { it in there }, leader, best.rival, since, sunday)) continue
            changes += Change(sunday, leader, best.rival, best.days, best.errors, attempts)
            leader = best.rival
            since = sunday
        }
        return Outcome(leader, changes, stands)
    }

    private class Better(val rival: Rival, val days: Int, val errors: Double)

    /** By how many errors [other] is ahead of [own] when that is enough to take the lead, and else null. */
    private fun ahead(own: List<Double>, other: List<Double>, attempts: Int): Double? {
        if (own.size < Forecasts.DAYS_TO_LEAD) return null
        val by = own.indices.sumOf { own[it] - other[it] }
        if (by <= 0) return null
        // Better by the same on every date: there is no spread that luck could come from.
        if (own.indices.all { own[it] - other[it] == own[0] - other[0] }) return Double.MAX_VALUE
        return takesTheLead(own, other, attempts).takeIf { it.takes }?.ahead
    }

    /**
     * Whether the best of one half of the dates does poorly in the other so often that a new leader is not to be trusted yet. Asked of all
     * rivals that were scored on enough dates in common, with the one that leads and the one that wants to among them.
     */
    private fun misleads(scores: Map<Rival, Line>, leader: Rival, next: Rival, since: Long, until: Long): Boolean {
        val dates = scores.mapValues { (_, line) -> line.between(since, until) }
        var common = dates.getValue(leader).toSortedSet().apply { retainAll(dates.getValue(next).toSet()) }
        if (common.size < TESTED) return false
        val all = arrayListOf(leader, next)
        for (rival in dates.keys.filter { it != leader && it != next }.sortedWith(compareByDescending<Rival> { dates.getValue(it).size }.thenBy { it })) {
            val some = common.toSortedSet().apply { retainAll(dates.getValue(rival).toSet()) }
            if (some.size < TESTED) continue
            common = some
            all += rival
        }
        val lines = all.sorted().map { scores.getValue(it) }
        return winnerDisappoints(common.map { date -> DoubleArray(lines.size) { -lines[it].at(date) } }) > MISLED
    }

    /** The scores of one rival by their dates, the earliest first. */
    private class Line(val dates: LongArray, val scores: DoubleArray) {
        private fun first(after: Long) = dates.binarySearch(after).let { if (it >= 0) it + 1 else -it - 1 }
        fun between(since: Long, until: Long): List<Long> = dates.asList().subList(first(since), first(until))
        fun at(date: Long) = scores[dates.binarySearch(date)]

        /** The scores of both on the dates after [since] and up to [until] on which both have one. */
        fun with(other: Line, since: Long, until: Long): Pair<List<Double>, List<Double>> {
            val a = ArrayList<Double>()
            val b = ArrayList<Double>()
            var i = first(since)
            var j = other.first(since)
            while (i < dates.size && j < other.dates.size && dates[i] <= until && other.dates[j] <= until) when {
                dates[i] < other.dates[j] -> i++
                dates[i] > other.dates[j] -> j++
                else -> {
                    a += scores[i++]
                    b += other.scores[j++]
                }
            }
            return a to b
        }
    }

    /** The Sunday with which the week of a date ends. */
    private fun sundayOf(date: Long) = date + 6 - Math.floorMod(date + 3, 7L)
}
