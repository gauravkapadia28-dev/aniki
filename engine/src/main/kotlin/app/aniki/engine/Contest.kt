package app.aniki.engine

import app.aniki.engine.find.Bell
import app.aniki.engine.kit.LUCK
import app.aniki.engine.kit.takesTheLead
import app.aniki.engine.kit.winnerDisappoints
import kotlin.math.sqrt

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

    /** A leader that has written nothing for so many dates, while others have, can't answer any more. */
    const val SILENT = 28

    /**
     * On the Sunday [date], [to] took the lead from [from]: it was better by [errors] standard errors on [days] dates, against as many [attempts].
     * With no days at all [from] had fallen [SILENT], and [to] stands in for it.
     */
    class Change(val date: Long, val from: Rival, val to: Rival, val days: Int, val errors: Double, val attempts: Int) {
        override fun toString() = "$date $from > $to $days ${"%.3f".format(java.util.Locale.ROOT, errors)} $attempts"
    }

    /** How a rival did: on how many dates it was scored and with which mean, and the last date that it foretold. */
    class Stand(val days: Int, val mean: Double, val until: Long)

    class Outcome(val leader: Rival, val changes: List<Change>, val rivals: Map<Rival, Stand>)

    /**
     * The outcome for the [rows] of one question, in whatever order they come. The first to lead is the one that is [usual] with
     * all days, or else whoever wrote first. Null when there are no rows. [misled] is only ever another one in a test.
     */
    fun of(rows: List<Row>, misled: Double = MISLED, usual: (Rival) -> Boolean): Outcome? {
        if (rows.isEmpty()) return null
        val firsts = rows.sortedWith(compareBy({ it.date }, { it.written }, { it.rival })).groupBy { it.rival }.mapValues { (_, some) -> some.distinctBy { it.date } }.toSortedMap()
        val scores = firsts.mapValues { (_, some) -> some.filter { it.score != null }.let { s -> Line(s.map { it.date }.toLongArray(), s.map { it.score!! }.toDoubleArray()) } }
        val written = firsts.mapValues { (_, some) -> some.map { it.date }.toLongArray() }
        val stands = scores.mapValues { (rival, line) -> Stand(line.dates.size, if (line.dates.isEmpty()) 0.0 else line.scores.average(), written.getValue(rival).last()) }

        /** Who leads where nobody has earned it. */
        fun standard(some: Collection<Rival>): Rival {
            val order = compareBy<Rival>({ firsts.getValue(it).first().written }, { firsts.getValue(it).first().date }, { it })
            return (some.filter { it.choice == Forecasts.ALL && usual(it) }.ifEmpty { some }).minWith(order)
        }

        var leader = standard(firsts.keys)
        val changes = ArrayList<Change>()
        val last = scores.values.mapNotNull { it.dates.lastOrNull() }.maxOrNull() ?: return Outcome(leader, changes, stands)
        var since = Long.MIN_VALUE
        var races = HashMap<Rival, Race>()
        fun lead(change: Change) {
            changes += change
            leader = change.to
            since = change.date
            races = HashMap()
        }
        // The week in which the scores end is judged by the dates that it has.
        for (sunday in sundayOf(written.values.minOf { it.first() })..sundayOf(last) step 7) {
            // What is foretold for a date was written the day before.
            val there = written.filterValues { it.first() <= sunday + 1 }.keys
            val attempts = maxOf(1, there.count { it != leader })
            fun speaks(rival: Rival) = written.getValue(rival).let { dates -> dates.upTo(sunday + 1) > dates.upTo(sunday - SILENT) }
            if (leader in there && !speaks(leader)) {
                val others = there.filter(::speaks)
                if (others.isNotEmpty()) {
                    lead(Change(sunday, leader, standard(others), 0, 0.0, attempts))
                    continue
                }
            }
            val held = scores.getValue(leader)
            val limit = Bell.quantile(1 - LUCK / attempts)
            val better = there.filter { it != leader && speaks(it) }.mapNotNull { rival ->
                val race = races.getOrPut(rival) { Race(held, scores.getValue(rival), since) }
                race.until(sunday)
                race.ahead(attempts, limit)?.let { Better(rival, race.days, it) }
            }
            // Of two that are level the earlier name takes over.
            val best = better.maxWithOrNull(compareBy<Better> { it.errors }.thenByDescending { it.rival }) ?: continue
            if (misleads(scores.filterKeys { it in there }, leader, best.rival, since, sunday, misled)) continue
            lead(Change(sunday, leader, best.rival, best.days, best.errors, attempts))
        }
        return Outcome(leader, changes, stands)
    }

    /** That one method did better than another on the same dates, by how many standard [errors] and on how many [days]. */
    class Ahead(val method: String, val than: String, val errors: Double, val days: Int)

    /** From how many standard errors on one claim is said to be better than another. */
    private const val CLEARLY = 2.0

    /**
     * Which of the methods called [names] did better than which, by the [rows] of one question from the date [since] on (96.24): over all days, or in a season alone.
     * It takes [Forecasts.DAYS_TO_LEAD] dates on which both were scored. Two of which neither is ahead are missing, so "true, but no more than the plain usual" is
     * said of one that is ahead of nobody it is laid beside. Each speaks by its newest version with enough dates, and by the choice of days that it was scored on most often.
     */
    fun between(names: List<String>, rows: List<Row>, since: Long = Long.MIN_VALUE): List<Ahead> {
        val scored = rows.filter { it.score != null && it.date >= since && it.rival.method in names }.sortedWith(compareBy({ it.date }, { it.written })).groupBy { it.rival }.mapValues { (_, some) -> some.distinctBy { it.date }.associate { it.date to it.score!! } }
        val speak = scored.keys.groupBy { it.method }.mapValues { (_, some) -> some.maxWith(compareBy<Rival>({ scored.getValue(it).size >= Forecasts.DAYS_TO_LEAD }, { it.version }, { scored.getValue(it).size }, { it.choice == Forecasts.ALL }).thenByDescending { it.choice }) }
        return names.distinct().flatMap { a ->
            names.distinct().filter { it != a }.mapNotNull { b ->
                val mine = scored[speak[a] ?: return@mapNotNull null].orEmpty()
                val other = scored[speak[b] ?: return@mapNotNull null].orEmpty()
                val dates = mine.keys.filter { it in other }
                if (dates.size < Forecasts.DAYS_TO_LEAD) return@mapNotNull null
                val off = dates.map { other.getValue(it) - mine.getValue(it) }
                // Better by the same on every date: there is no spread that luck could come from.
                val errors = if (off.all { it == off[0] }) (if (off[0] > 0) Double.MAX_VALUE else 0.0) else takesTheLead(dates.map(other::getValue), dates.map(mine::getValue), 1).ahead ?: 0.0
                if (errors >= CLEARLY) Ahead(a, b, errors, dates.size) else null
            }
        }
    }

    private class Better(val rival: Rival, val days: Int, val errors: Double)

    /** By how much a rival did better than [held], who leads, on each date after [since] on which both were scored. It goes on from one Sunday to the next. */
    private class Race(private val held: Line, private val other: Line, since: Long) {
        private var i = held.dates.upTo(since)
        private var j = other.dates.upTo(since)
        private var by = DoubleArray(64)
        private var sum = 0.0
        private var squares = 0.0
        private var level = true
        var days = 0
            private set

        fun until(date: Long) {
            while (i < held.dates.size && j < other.dates.size && held.dates[i] <= date && other.dates[j] <= date) when {
                held.dates[i] < other.dates[j] -> i++
                held.dates[i] > other.dates[j] -> j++
                else -> {
                    val d = held.scores[i++] - other.scores[j++]
                    if (days == by.size) by = by.copyOf(2 * days)
                    by[days++] = d
                    sum += d
                    squares += d * d
                    if (d != by[0]) level = false
                }
            }
        }

        /** By how many errors it is ahead when that is enough to take the lead, and else null. [limit] is how many it takes. */
        fun ahead(attempts: Int, limit: Double): Double? {
            if (days < Forecasts.DAYS_TO_LEAD || sum <= 0) return null
            // Better by the same on every date: there is no spread that luck could come from.
            if (level) return Double.MAX_VALUE
            // Dates that resemble each other only make the errors larger, so most are turned away without looking at each date again.
            val spread = squares / days - sum / days * (sum / days)
            if (spread > 0 && sum / days / sqrt(spread / days) < limit * 0.999) return null
            return takesTheLead(by.asList().subList(0, days), List(days) { 0.0 }, attempts).takeIf { it.takes }?.ahead
        }
    }

    /**
     * Whether the best of one half of the dates does poorly in the other so often that a new leader is not to be trusted yet. Asked of all
     * rivals that were scored on enough dates in common, with the one that leads and the one that wants to among them.
     */
    private fun misleads(scores: Map<Rival, Line>, leader: Rival, next: Rival, since: Long, until: Long, misled: Double): Boolean {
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
        return winnerDisappoints(common.map { date -> DoubleArray(lines.size) { -lines[it].at(date) } }) > misled
    }

    /** The scores of one rival by their dates, the earliest first. */
    private class Line(val dates: LongArray, val scores: DoubleArray) {
        fun between(since: Long, until: Long): List<Long> = dates.asList().subList(dates.upTo(since), dates.upTo(until))
        fun at(date: Long) = scores[dates.binarySearch(date)]
    }

    /** How many of these dates, which are in order, lie on [date] or before it. */
    private fun LongArray.upTo(date: Long) = binarySearch(date).let { if (it >= 0) it + 1 else -it - 1 }

    /** The Sunday with which the week of a date ends. */
    private fun sundayOf(date: Long) = date + 6 - Math.floorMod(date + 3, 7L)
}
