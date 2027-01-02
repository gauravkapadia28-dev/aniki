package app.aniki.engine.find

import app.aniki.engine.Case
import app.aniki.engine.KindOfDay
import app.aniki.engine.Known
import app.aniki.engine.Night
import app.aniki.engine.OnlyNamed
import app.aniki.engine.Register
import app.aniki.engine.Shape
import app.aniki.engine.kit.CaseTrail
import app.aniki.engine.kit.MATCHES
import app.aniki.engine.kit.PLACEBOS
import app.aniki.engine.kit.REACH_DAYS
import app.aniki.engine.kit.afterDays
import app.aniki.engine.kit.beforeStarts
import app.aniki.engine.kit.matches
import app.aniki.engine.kit.middle
import app.aniki.engine.six.Marking
import app.aniki.engine.six.Pieces
import kotlin.math.sqrt

/** How far a case lay off, in spreads, and how much it counts: less than 1 where it shares its luck with others. */
class Scored(val score: Double, val weight: Double = 1.0)

/**
 * One direction of a question about cases. These are by the position on which each was finished, and null where a measure is
 * missing, or what marks the days.
 */
class CaseAsked(val case: Case, val id: String, val sign: Int, val cases: Map<Int, Scored>?) {
    fun trail(cases: Map<Int, Scored>) = CaseTrail(cases.mapValues { it.value.score }, sign, weights = cases.mapValues { it.value.weight })
}

/** Days with something against days without it, the days after an event, and those before a start. */
object CaseBook {
    /**
     * What two cases have in common when they are laid beside the same day, twice over, as a share of the spread of each. The
     * median of four days has a variance of 0.298 beside the 1 of the day itself, and each of the four bears a quarter of it.
     */
    private const val SHARED = 2 * 0.298 / 4 / 1.298

    /**
     * Every row of [cases] with the scores of its cases. Each score is worked out from the days up to the one on which its case
     * was finished, so no later day changes one. [go] throws when the time is up.
     */
    fun of(table: Table, known: Known, cases: List<Case>, markings: Map<String, Marking> = Pieces.markings, go: () -> Unit = {}): List<CaseAsked> {
        if (cases.isEmpty()) return emptyList()
        val size = (table.last - table.first).toInt()
        // A marking may ask for the same again for every day.
        val seen = Night.Remembered(known, Register.own.spells, Register.own.rows) { emptyList() }
        val then by lazy { KindOfDay.kinds(seen, then = true) }
        val kinds by lazy { IntArray(size) { then[table.first + it]?.ordinal ?: -1 } }
        // What marks a day has to tell it from what there was by then as well.
        val asked = object : Known by seen {
            override val kinds get() = then
        }
        val marked = HashMap<Pair<String, List<String>>, Map<Int, Boolean>?>()
        return cases.flatMap { case ->
            go()
            val y = (if (case.shape == Shape.BEFORE) table.raw else table.clean)[case.measure]?.copyOf(size)
            val mark = case.mark to case.of
            if (y != null && mark !in marked) {
                marked[mark] = markings[case.mark]?.let { said(it, OnlyNamed(asked, case.of)) }?.entries?.associate { (it.key - table.first).toInt() to it.value }?.filterKeys { it < size }
            }
            val yes = marked[mark]
            val scores = if (y == null || yes == null) null else when (case.shape) {
                Shape.MATCHED -> matched(y, yes, kinds, case.lag)
                Shape.AFTER -> after(y, yes, case.begin!!, case.end!!)
                Shape.BEFORE -> before(y, yes, case.begin!!, case.end!!)
            }
            if (case.sign != 0) listOf(CaseAsked(case, case.id, case.sign, scores))
            else listOf(CaseAsked(case, "${case.id}>up", 1, scores), CaseAsked(case, "${case.id}>down", -1, scores))
        }
    }

    /** One that breaks leaves its own questions without days. The others go on. */
    private fun said(marking: Marking, known: Known): Map<Long, Boolean>? = try {
        marking.of(known)
    } catch (e: InterruptedException) {
        throw e
    } catch (e: Exception) {
        null
    } catch (e: StackOverflowError) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    /**
     * What `matchedDays` gives for each case when nothing after it is there yet. It would look at every day again for each of
     * them, and after some years that takes minutes. How far a day without it lies from its like is settled after 45 days.
     * A day of which nobody knows what kind it was is like none.
     *
     * Cases that lie close together are laid beside the same days, so the luck of those days is in all of them. Each weighs less
     * by what it shares with those before it, or a habit of every other day would soon be found to matter where nothing does.
     */
    private fun matched(clean: DoubleArray, yes: Map<Int, Boolean>, kinds: IntArray, lag: Int): Map<Int, Scored> {
        val y = DoubleArray(clean.size) { if (it + lag < clean.size) clean[it + lag] else Double.NaN }
        val days = List(y.size) { if (kinds[it] < 0) null else yes[it] }
        fun like(t: Int, until: Int) = if (y[t].isNaN()) null else matches(t, days, kinds, y, until + 1).takeIf { it.size == MATCHES }
        fun off(t: Int, some: List<Int>) = y[t] - middle(some.map { y[it] })
        val used = IntArray(y.size)
        val out = HashMap<Int, Scored>()
        var settled = 0
        var squares = 0.0
        var count = 0
        for (t in 0 until y.size - lag) {
            while (settled + REACH_DAYS <= t) {
                if (days[settled] == false) like(settled, t)?.let { some -> off(settled, some).let { squares += it * it; count += 1 } }
                settled += 1
            }
            if (days[t] != true) continue
            val own = like(t, t) ?: continue
            var all = squares
            var n = count
            for (u in settled..t) if (days[u] == false) like(u, t)?.let { some -> off(u, some).let { all += it * it; n += 1 } }
            if (n < PLACEBOS || all <= 0) continue
            out[t + lag] = Scored(off(t, own) / sqrt(all / n), 1 / (1 + SHARED * own.sumOf { used[it] }))
            for (u in own) used[u] += 1
        }
        return out
    }

    private fun after(y: DoubleArray, yes: Map<Int, Boolean>, begin: Int, end: Int): Map<Int, Scored> =
        apart(yes, end - begin) { t -> if (t + end in y.indices) afterDays(y, listOf(t), begin, end).singleOrNull()?.score else null }.mapKeys { it.key + end }

    /**
     * Only a day that was surely without it is laid beside the days before a start: one inside of a spell has to be missing from
     * what is marked. What came after the start is left out, so there are six such days at most, and all of them are needed.
     */
    private fun before(x: DoubleArray, yes: Map<Int, Boolean>, begin: Int, end: Int): Map<Int, Scored> {
        val inside = List(x.size) { yes[it] != false }
        return apart(yes, begin - end) { t -> if (t >= 0) beforeStarts(x.copyOf(t + 1), listOf(t), inside, begin, end).singleOrNull()?.score else null }
    }

    /** The scores of the days on which it happened, without those whose days overlap with the days of one that counts already. One without a score doesn't count. */
    private fun apart(yes: Map<Int, Boolean>, span: Int, score: (Int) -> Double?): Map<Int, Scored> {
        val out = LinkedHashMap<Int, Scored>()
        var last: Int? = null
        for (t in yes.filterValues { it }.keys.sorted()) {
            if (last != null && t - last <= span) continue
            out[t] = Scored(score(t) ?: continue)
            last = t
        }
        return out
    }
}
