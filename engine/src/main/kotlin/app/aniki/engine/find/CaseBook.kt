package app.aniki.engine.find

import app.aniki.engine.Case
import app.aniki.engine.KindOfDay
import app.aniki.engine.Known
import app.aniki.engine.Night
import app.aniki.engine.OnlyNamed
import app.aniki.engine.Register
import app.aniki.engine.Shape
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

/**
 * One direction of a question about cases. [scores] are in spreads, by the position on which the case was finished.
 * They are null where a measure is missing, or what marks the days.
 */
class CaseAsked(val case: Case, val id: String, val sign: Int, val scores: Map<Int, Double>?)

/** Days with something against days without it, the days after an event, and those before a start. */
object CaseBook {
    /**
     * Every row of [cases] with the scores of its cases. Each score is worked out from the days up to the one on which its case
     * was finished, so no later day changes one. [go] throws when the time is up.
     */
    fun of(table: Table, known: Known, cases: List<Case>, markings: Map<String, Marking> = Pieces.markings, go: () -> Unit = {}): List<CaseAsked> {
        if (cases.isEmpty()) return emptyList()
        val size = (table.last - table.first).toInt()
        // A marking may ask for the same again for every day.
        val seen = Night.Remembered(known, Register.own.spells, Register.own.rows) { emptyList() }
        val kinds by lazy {
            val some = KindOfDay.kinds(seen, then = true)
            IntArray(size) { some[table.first + it]?.ordinal ?: -1 }
        }
        val marked = HashMap<Pair<String, List<String>>, Map<Int, Boolean>?>()
        return cases.flatMap { case ->
            go()
            val y = (if (case.shape == Shape.BEFORE) table.raw else table.clean)[case.measure]?.copyOf(size)
            val mark = case.mark to case.of
            if (y != null && mark !in marked) {
                marked[mark] = markings[case.mark]?.let { said(it, OnlyNamed(seen, case.of)) }?.entries?.associate { (it.key - table.first).toInt() to it.value }?.filterKeys { it < size }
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
     */
    private fun matched(clean: DoubleArray, yes: Map<Int, Boolean>, kinds: IntArray, lag: Int): Map<Int, Double> {
        val y = DoubleArray(clean.size) { if (it + lag < clean.size) clean[it + lag] else Double.NaN }
        val days = List(y.size) { if (kinds[it] < 0) null else yes[it] }
        fun off(t: Int, until: Int): Double? {
            if (y[t].isNaN()) return null
            val some = matches(t, days, kinds, y, until + 1)
            return if (some.size < MATCHES) null else y[t] - middle(some.map { y[it] })
        }
        val out = HashMap<Int, Double>()
        var settled = 0
        var squares = 0.0
        var count = 0
        for (t in 0 until y.size - lag) {
            while (settled + REACH_DAYS <= t) {
                if (days[settled] == false) off(settled, t)?.let { squares += it * it; count += 1 }
                settled += 1
            }
            if (days[t] != true) continue
            val own = off(t, t) ?: continue
            var all = squares
            var n = count
            for (u in settled..t) if (days[u] == false) off(u, t)?.let { all += it * it; n += 1 }
            if (n >= PLACEBOS && all > 0) out[t + lag] = own / sqrt(all / n)
        }
        return out
    }

    private fun after(y: DoubleArray, yes: Map<Int, Boolean>, begin: Int, end: Int): Map<Int, Double> =
        apart(yes, end - begin) { t -> if (t + end in y.indices) afterDays(y, listOf(t), begin, end).singleOrNull()?.score else null }.mapKeys { it.key + end }

    /**
     * Only a day that was surely without it is laid beside the days before a start: one inside of a spell has to be missing from
     * what is marked. What came after the start is left out, so there are six such days at most, and all of them are needed.
     */
    private fun before(x: DoubleArray, yes: Map<Int, Boolean>, begin: Int, end: Int): Map<Int, Double> {
        val inside = List(x.size) { yes[it] != false }
        return apart(yes, begin - end) { t -> if (t >= 0) beforeStarts(x.copyOf(t + 1), listOf(t), inside, begin, end).singleOrNull()?.score else null }
    }

    /** The scores of the days on which it happened, without those whose days overlap with the days of one that counts already. One without a score doesn't count. */
    private fun apart(yes: Map<Int, Boolean>, span: Int, score: (Int) -> Double?): Map<Int, Double> {
        val out = LinkedHashMap<Int, Double>()
        var last: Int? = null
        for (t in yes.filterValues { it }.keys.sorted()) {
            if (last != null && t - last <= span) continue
            out[t] = score(t) ?: continue
            last = t
        }
        return out
    }
}
