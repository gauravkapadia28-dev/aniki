package app.aniki.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * Whether something has been more or less of late than it was before. That is a statement as well: it says that most of
 * the days of the next seven dates will lie on the same side of what was usual before, so they can show it wrong (E25).
 */
object Trends {
    /** So many of the last valid days are held against those before. */
    private const val LATE = 28

    /** What is usual before comes from at most so many valid days. Like [LATE] it is whole weeks, so that no weekday weighs more in it. */
    private const val BEFORE = 84

    /**
     * What was usual before is itself known from some weeks only, and a level that has just moved often moves back. So the
     * odds are taken for less than the late days alone would give. Found on invented days, and tested on others.
     */
    private const val CAUTION = 0.55

    /** One day is nearer to the late ones than a week's majority is known to be, so less is taken off. Found on the invented days of dice 9000 as well. */
    private const val CAUTION_TOMORROW = 0.85

    /**
     * At the end of one day: what was usual [before], what it was of [late], how [sure] it was that most of the days of
     * the next week are above that, how likely [tomorrow] is to be, the late days that weren't just the same, and how
     * many days the week was [expected] to bring.
     */
    private class Moved(val before: Double, val late: Double, val sure: Double, val tomorrow: Double, val above: List<Boolean>, val expected: Int)

    /** What was said at the end of [day], how sure it was of more, how many days [came] in the week after, and how many of them [held] as more. */
    private class Kept(val day: Long, val said: Double, val held: Double, val came: Int) {
        val outcome get() = Statements.outcome(held, came)
    }

    val computes = mapOf(
        /**
         * Whether the last 28 valid days lie above or below the middle of up to 84 before them. The entry has the words
         * for `up` and for `down`. `before` and `late` are the two middles, in the unit of the measure. `tomorrow` is how
         * likely the date after the newest one is to lie on the side that the statement says.
         */
        "trend" to Computation { work ->
            val words = listOf("up", "down").associateWith { requireNotNull(work.method.with[it] as? String) { "it has no words for \"$it\"" } }
            // A day that was recorded in another way would look like a change (E20).
            val days = Usual.like(work.first)
            val least = work.method.days
            require(least >= 2 * LATE) { "it needs days of late and days before" }
            if (days.size < least) throw NotYet(least - days.size)
            val today = work.today
            val now = moved(days, today)
            val up = now.sure >= 0.5
            work.only(days.takeLast(BEFORE + LATE))
            // What it would have said at the end of every seventh day, and what came of it once the week was over.
            val newest = work.first.last().day
            val kept = generateSequence(days[least - 1].day) { it + Statements.AHEAD }.takeWhile { it + Statements.AHEAD <= newest || it + Statements.AHEAD < today }.mapNotNull { day ->
                work.go()
                val then = moved(days.filter { it.day <= day }, day)
                val next = days.filter { it.day in day + 1..day + Statements.AHEAD }
                if (next.isEmpty()) null else Kept(day, then.sure, came(next, then.before), next.size)
            }.toList()
            mapOf(
                "says" to words.getValue(if (up) "up" else "down"), "sure" to maxOf(now.sure, 1 - now.sure), "days" to work.rests.values.first().size, "before" to now.before, "late" to now.late,
                "tomorrow" to if (up) now.tomorrow else 1 - now.tomorrow,
                "rests" to days.takeLast(LATE).map { it.sure }.average(), "rival" to "Nothing has changed, and it is chance", "rival_sure" to chance(now.above), "change" to turns(now.above, now.expected, up),
                "kept" to kept.map { listOf(it.day, if (up) it.said else 1 - it.said, if (up) it.held else it.came - it.held, it.came) },
                "score" to kept.takeIf { it.isNotEmpty() }?.map { (it.said - it.outcome).pow(2) }?.average(), "scored" to kept.size, "without" to without(work, days, kept, up),
            )
        },
    )

    private fun moved(days: List<Figure>, day: Long): Moved {
        val late = days.takeLast(LATE).map { checkNotNull(it.value) }
        val before = days.dropLast(LATE).takeLast(BEFORE).map { checkNotNull(it.value) }.median()
        // Scales and step counts are round numbers. A day that is just as before speaks for neither side.
        val above = late.filter { it != before }.map { it > before }
        val expected = Statements.expected(days.map { it.day }, day)
        val rests = listOf(Ground("days", days.takeLast(LATE).map { it.sure }.average()))
        fun sure(of: Int, caution: Double): Double {
            val sure = if (above.isEmpty()) 0.5 else Statements.most(above, of).let { 1 / (1 + ((1 - it) / it).pow(caution)) }
            return Witnesses.handOn(sure, 0.5, rests).coerceIn(1 - Witnesses.MOST, Witnesses.MOST)
        }
        return Moved(before, late.median(), sure(expected, CAUTION), sure(1, CAUTION_TOMORROW), above, expected)
    }

    /** How many of [next] lie above what was usual [before]. Those that are just the same count half. */
    private fun came(next: List<Figure>, before: Double) = next.count { it.value!! > before } + next.count { it.value == before } / 2.0

    /** How likely it is that the days fall to both sides like a coin, if that was as likely as not to begin with. */
    private fun chance(above: List<Boolean>): Double {
        if (above.isEmpty()) return Witnesses.MOST
        val weight = Statements.weight(above)
        val n = above.size * weight
        val yes = above.count { it } * weight
        return (1 / (1 + exp(Statements.beta(yes + 1, n - yes + 1) + n * ln(2.0)))).coerceAtMost(Witnesses.MOST)
    }

    /** How many days in a row would have to be the other way before it says the opposite. */
    private fun turns(above: List<Boolean>, expected: Int, up: Boolean): Int? =
        (1..LATE).firstOrNull { n -> (above + List(n) { !up }).takeLast(LATE).let { Statements.most(it, expected) >= 0.5 } != up }

    /** The same with one source taken out at a time (E9), in the order that [Statement] reads. */
    private fun without(work: Work, days: List<Figure>, kept: List<Kept>, up: Boolean): List<List<Any?>> = work.known.sources.mapNotNull { source ->
        work.go()
        val all = work.first.associateBy { it.day }
        val figures = work.known.without(source, work.first.first().measure).filter { Mark.OPEN !in it.marks }
        if (figures.all { it.value == all[it.day]?.value }) return@mapNotNull null
        val seen = figures.minOf { it.day }..figures.maxOf { it.day }
        val less = Usual.like(figures)
        fun after(some: List<Figure>, day: Long) = if (some.size < work.method.days) null else moved(some, day).sure
        fun now(some: List<Figure>) = after(some, seen.last)?.let { if (up) it else 1 - it }
        val both = now(days.filter { it.day in seen }) ?: return@mapNotNull null
        val said = kept.filter { it.day in seen }.mapNotNull { k -> after(less.filter { it.day <= k.day }, k.day)?.let { it to k.outcome } }
        listOf(source, now(less), both, said.sumOf { (p, came) -> Statements.right(p, came) }, said.size)
    }
}
