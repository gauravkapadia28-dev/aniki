package app.aniki.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * Whether something has been more or less of late than it was before. That is a statement as well: it says that most of
 * the days to come will lie on the same side of what was usual before, so they can show it wrong (E25).
 */
object Trends {
    /** What is usual before comes from at most so many valid days. Like [Statements.AHEAD] it is whole weeks, so that no weekday weighs more in it. */
    private const val BEFORE = 84

    /**
     * What was usual before is itself known from some weeks only, and a level that has just moved often moves back. So the
     * odds are taken for less than the late days alone would give. Found on invented days, and tested on others.
     */
    private const val CAUTION = 0.55

    /** At the end of one day: what was usual [before], what it was of [late], how [sure] it was that most of the next days are above that, and the late days that weren't just the same. */
    private class Moved(val before: Double, val late: Double, val sure: Double, val above: List<Boolean>)

    val computes = mapOf(
        /**
         * Whether the last 28 valid days lie above or below the middle of up to 84 before them. The entry has the words
         * for `up` and for `down`. `before` and `late` are the two middles, in the unit of the measure.
         */
        "trend" to Computation { work ->
            val words = listOf("up", "down").associateWith { requireNotNull(work.method.with[it] as? String) { "it has no words for \"$it\"" } }
            // A day that was recorded in another way would look like a change (E20).
            val days = Usual.like(work.first)
            val least = work.method.days
            require(least >= 2 * Statements.AHEAD) { "it needs days of late and days before" }
            if (days.size < least) throw NotYet(least - days.size)
            val now = moved(days)
            val up = now.sure >= 0.5
            work.only(days.takeLast(BEFORE + Statements.AHEAD))
            // What it would have said at the end of each four weeks, and what came of it.
            val kept = (least..days.size - Statements.AHEAD step Statements.AHEAD).map { n ->
                work.go()
                val then = moved(days.subList(0, n))
                Triple(days[n - 1].day, then.sure, came(days.subList(n, n + Statements.AHEAD), then.before))
            }
            mapOf(
                "says" to words.getValue(if (up) "up" else "down"), "sure" to maxOf(now.sure, 1 - now.sure), "days" to work.rests.values.first().size, "before" to now.before, "late" to now.late,
                "rests" to days.takeLast(Statements.AHEAD).map { it.sure }.average(), "rival" to "Nothing has changed, and it is chance", "rival_sure" to chance(now.above), "change" to turns(now.above, up),
                "kept" to kept.map { (day, sure, came) -> listOf(day, if (up) sure else 1 - sure, if (up) came else Statements.AHEAD - came) },
                "score" to kept.takeIf { it.isNotEmpty() }?.map { (_, sure, came) -> (sure - Statements.outcome(came)).pow(2) }?.average(), "scored" to kept.size, "without" to without(work, days, kept, up),
            )
        },
    )

    private fun moved(days: List<Figure>): Moved {
        val late = days.takeLast(Statements.AHEAD).map { checkNotNull(it.value) }
        val before = days.dropLast(Statements.AHEAD).takeLast(BEFORE).map { checkNotNull(it.value) }.median()
        // Scales and step counts are round numbers. A day that is just as before speaks for neither side.
        val above = late.filter { it != before }.map { it > before }
        val sure = if (above.isEmpty()) 0.5 else Statements.most(above).let { 1 / (1 + ((1 - it) / it).pow(CAUTION)) }
        return Moved(before, late.median(), Witnesses.handOn(sure, 0.5, listOf(Ground("days", days.takeLast(Statements.AHEAD).map { it.sure }.average()))).coerceIn(1 - Witnesses.MOST, Witnesses.MOST), above)
    }

    /** How many of [next] lie above what was usual [before]. Of those that are just the same, half. */
    private fun came(next: List<Figure>, before: Double) = next.count { it.value!! > before } + next.count { it.value == before } / 2

    /** How likely it is that the days fall to both sides like a coin, if that was as likely as not to begin with. */
    private fun chance(above: List<Boolean>): Double {
        if (above.isEmpty()) return Witnesses.MOST
        val weight = Statements.weight(above)
        val n = above.size * weight
        val yes = above.count { it } * weight
        return (1 / (1 + exp(Statements.beta(yes + 1, n - yes + 1) + n * ln(2.0)))).coerceAtMost(Witnesses.MOST)
    }

    /** How many days in a row would have to be the other way before it says the opposite. */
    private fun turns(above: List<Boolean>, up: Boolean): Int? =
        (1..Statements.AHEAD).firstOrNull { n -> (above + List(n) { !up }).takeLast(Statements.AHEAD).let { Statements.most(it) >= 0.5 } != up }

    /** The same with one source taken out at a time (E9), in the order that [Statement] reads. */
    private fun without(work: Work, days: List<Figure>, kept: List<Triple<Long, Double, Int>>, up: Boolean): List<List<Any?>> = work.known.sources.mapNotNull { source ->
        work.go()
        val all = work.first.associateBy { it.day }
        val figures = work.known.without(source, work.first.first().measure).filter { Mark.OPEN !in it.marks }
        if (figures.all { it.value == all[it.day]?.value }) return@mapNotNull null
        val seen = figures.minOf { it.day }..figures.maxOf { it.day }
        val less = Usual.like(figures)
        fun after(some: List<Figure>) = if (some.size < work.method.days) null else moved(some).sure
        fun now(some: List<Figure>) = after(some)?.let { if (up) it else 1 - it }
        val both = now(days.filter { it.day in seen }) ?: return@mapNotNull null
        val said = kept.filter { it.first in seen }.mapNotNull { (day, _, came) -> after(less.filter { it.day <= day })?.let { it to Statements.outcome(came) } }
        listOf(source, now(less), both, said.sumOf { (p, came) -> Statements.right(p, came) }, said.size)
    }
}
