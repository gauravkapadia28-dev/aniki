package app.aniki.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What is said of its owner. A statement is about days that are still to come, so that they can show it wrong: "most of
 * your nights are short" means that most of those of the next seven dates will be. Each names how sure it is, the rival that comes
 * closest and what would change it (E25), and is scored on the days that followed (E9).
 */
object Statements {
    /** A statement is about the days of the next so many dates. */
    const val AHEAD = 7

    /** So many dates back are counted to tell how many days the next [AHEAD] will bring. */
    private const val USUAL = 4 * AHEAD

    /** So many days of late are held against those before, to see whether something is changing. */
    private const val LATE = 28

    /** So many shares between none and all are tried where a source errs. */
    private const val SHARES = 100

    /** A rival that tells two kinds of days apart needs so many of each. */
    private const val FEW = 5

    /** A day that is a yes or a no, the way it is known, and how sure that is. */
    private class One(val day: Long, val yes: Boolean, val way: String?, val sure: Double, /** How reliable the source is, if it stood in for a better one. */ val shown: Record? = null) {
        val free get() = free(day)
    }

    /** What was said at the end of [day], how sure it was of a yes, how many days [came] in the week after, and how many of them [held] as one. */
    private class Kept(val day: Long, val said: Double, val held: Int, val came: Int) {
        val outcome get() = outcome(held.toDouble(), came)
    }

    val computes = mapOf(
        /**
         * Whether most days lie `below` a number, or `above` one, or between both. With `on` it looks at `weekdays` or
         * `weekends` alone. The entry has the words for `yes` and for `no`. `sure` is about most of the days that the
         * next seven dates bring. `tomorrow` is how likely the date after the newest one is to be as the statement says,
         * and is left out where tomorrow may be no day that it speaks of.
         */
        "tendency" to Computation { work ->
            val method = work.method
            val words = listOf("yes", "no").associateWith { requireNotNull(method.with[it] as? String) { "it has no words for \"$it\"" } }
            val told = days(method, work.only(like(method, work.first)))
            if (told.size < method.days) throw NotYet(method.days - told.size)
            val twice = twice(work)
            val days = weighed(told, twice)
            val today = work.today
            val sure = sure(days, expected(days.map { it.day }, today))
            val holds = sure >= 0.5
            // What it would have said at the end of every seventh day, and what came of it once the week was over.
            val newest = work.first.last().day
            val kept = generateSequence(told[method.days - 1].day) { it + AHEAD }.takeWhile { it + AHEAD <= newest || it + AHEAD < today }.mapNotNull { day ->
                work.go()
                val before = told.filter { it.day <= day }
                val came = told.filter { it.day in day + 1..day + AHEAD }
                if (came.isEmpty()) null else Kept(day, sure(weighed(before, twice), expected(before.map { it.day }, day)), came.count { it.yes }, came.size)
            }.toList()
            // The calendar tells whether tomorrow is one of the days of `on`. Nobody knows it of those that only `next` names.
            val on = method.with["on"]
            val tomorrow = if (if (on == null) "next" !in method.with else free(today + 1) == (on == "weekends")) sure(days, 1) else null
            val rival = rivals(days, holds).maxBy { it.second }
            mapOf(
                "says" to words.getValue(if (holds) "yes" else "no"), "sure" to maxOf(sure, 1 - sure), "days" to days.size, "share" to days.count { it.yes } / days.size.toDouble(),
                "rests" to days.map { it.sure }.average(), "rival" to rival.first, "rival_sure" to minOf(rival.second, Witnesses.MOST), "change" to turns(days, holds),
                "kept" to kept.map { listOf(it.day, if (holds) it.said else 1 - it.said, if (holds) it.held else it.came - it.held, it.came) },
                "score" to kept.takeIf { it.isNotEmpty() }?.map { (it.said - it.outcome).pow(2) }?.average(), "scored" to kept.size, "without" to without(work, twice, kept, holds),
            ) + listOfNotNull(tomorrow?.let { "tomorrow" to if (holds) it else 1 - it })
        },
    )

    /** Days that were recorded thinly or while sparing the battery aren't mixed with the others (E20): the more common ones of late count. */
    private fun like(method: Method, all: List<Figure>): List<Figure> {
        val some = when (val on = method.with["on"]) {
            null -> all
            "weekdays" -> all.filterNot { free(it.day) }
            "weekends" -> all.filter { free(it.day) }
            else -> throw IllegalArgumentException("nobody knows which days \"$on\" are")
        }
        val marks = some.takeLast(Usual.WINDOW).groupingBy { it.marks }.eachCount().maxByOrNull { it.value }?.key ?: return emptyList()
        return some.filter { it.marks == marks }
    }

    private fun days(method: Method, some: List<Figure>): List<One> {
        val below = method.number("below", Double.POSITIVE_INFINITY)
        val above = method.number("above", Double.NEGATIVE_INFINITY)
        require(below.isFinite() || above.isFinite()) { "it doesn't say below or above what" }
        return some.map { f -> One(f.day, checkNotNull(f.value).let { it < below && it > above }, f.way, f.sure) }
    }

    /** A day that was told by a [way] standing in as well as by a better one: whether it [said] yes, and whether that was [so]. */
    private class Twice(val day: Long, val way: String, val said: Boolean, val so: Boolean)

    /** What one source tells while a better one is there is known from the days worked out without that. */
    private fun twice(work: Work): List<Twice> {
        val best = work.first.associateBy { it.day }
        val all = work.known.sources.flatMap { source -> work.known.without(source, work.first.first().measure) }.filter { it.valid && best[it.day].let { b -> b != null && b.way != it.way } }.distinctBy { it.day to it.way }
        return days(work.method, all.map { checkNotNull(best[it.day]) }).zip(days(work.method, all)) { b, one -> Twice(one.day, checkNotNull(one.way), one.yes, b.yes) }
    }

    /**
     * The same days, with what each source that stands in has shown of itself up to the last of them (E23). Until it and a
     * better one have told enough days together nobody knows, and its word is taken.
     */
    private fun weighed(days: List<One>, twice: List<Twice>): List<One> {
        val last = days.lastOrNull()?.day ?: return days
        val shown = twice.filter { it.day <= last }.groupBy { it.way }.filterValues { it.size >= Witnesses.LEAST }.mapValues { (_, some) ->
            fun often(so: Boolean, said: Boolean) = some.count { it.so == so && it.said == said }
            Record(often(true, true), often(true, false), often(false, true), often(false, false))
        }
        return days.map { one -> shown[one.way]?.let { One(one.day, one.yes, one.way, one.sure, it) } ?: one }
    }

    /** How many days the dates after [day] are likely to bring: as many as a week had of late, and at least one. */
    internal fun expected(days: List<Long>, day: Long): Int = (days.count { it > day - USUAL && it <= day } * AHEAD / USUAL.toDouble()).roundToInt().coerceAtLeast(1)

    /** How sure it is that most of [expected] days to come are a yes, after [days]. It can't be surer than the days that it rests on (E24). */
    private fun sure(days: List<One>, expected: Int): Double =
        Witnesses.handOn(most(days.map { it.yes }, expected, days.map { it.shown }), 0.5, listOf(Ground("days", days.map { it.sure }.average()))).coerceIn(1 - Witnesses.MOST, Witnesses.MOST)

    /**
     * How likely it is that more than half of the next [expected] days are a yes, after [days]. Half of them counts half.
     * Neighbouring days resemble each other, so they count for fewer than they are. An old day counts like a new one (E30).
     * [shown] has for each day how reliable the source is that told it, or null where it is taken at its word. Of
     * one day this is the share of days that are a yes, as far as it is known.
     */
    fun most(days: List<Boolean>, expected: Int, shown: List<Record?> = days.map { null }): Double {
        val weight = weight(days)
        fun sum(yes: Boolean, record: Record?) = days.indices.count { days[it] == yes && shown[it] === record } * weight
        val a = sum(true, null) + 0.5
        val b = sum(false, null) + 0.5
        // The days ahead hang together as well.
        val ahead = (expected * weight).roundToInt().coerceAtLeast(1)
        fun over(k: Int) = if (k * 2 > ahead) 1.0 else if (k * 2 == ahead) 0.5 else 0.0
        fun ways(k: Int) = gamma(ahead + 1.0) - gamma(k + 1.0) - gamma(ahead - k + 1.0)
        val others = shown.filterNotNull().distinct()
        if (others.isEmpty()) return (0..ahead).sumOf { k -> over(k) * exp(ways(k) + beta(a + k, b + ahead - k) - beta(a, b)) }
        // What a source that errs has told fits each share of days that are really so more or less well.
        val told = others.map { Triple(it, sum(true, it), sum(false, it)) }
        val shares = List(SHARES) { (it + 0.5) / SHARES }
        val fits = shares.map { p -> (a - 1) * ln(p) + (b - 1) * ln(1 - p) + told.sumOf { (r, yes, no) -> (p * r.hit + (1 - p) * r.alarm).let { yes * ln(it) + no * ln(1 - it) } } }
        val top = fits.max()
        val likely = fits.map { exp(it - top) }
        return shares.indices.sumOf { i -> likely[i] * (0..ahead).sumOf { k -> over(k) * exp(ways(k) + k * ln(shares[i]) + (ahead - k) * ln(1 - shares[i])) } } / likely.sum()
    }

    internal fun weight(days: List<Boolean>): Double {
        val mean = days.count { it } / days.size.toDouble()
        if (mean == 0.0 || mean == 1.0) return 1.0
        val r = days.zipWithNext().sumOf { (x, y) -> ((if (x) 1 else 0) - mean) * ((if (y) 1 else 0) - mean) } / (days.size * mean * (1 - mean))
        return ((1 - r) / (1 + r)).coerceIn(0.1, 1.0)
    }

    /** Whether most of the days that [came] held. Half of them is neither. */
    internal fun outcome(held: Double, came: Int) = if (held * 2 > came) 1.0 else if (held * 2 == came.toDouble()) 0.5 else 0.0

    /** What else could be behind it, each with how likely it is if it was as likely as not before. The days are counted the way the statement has it. */
    private fun rivals(days: List<One>, holds: Boolean): List<Pair<String, Double>> {
        val weight = weight(days.map { it.yes })
        fun parted(one: Collection<One>, other: Collection<One>, words: (Int, Int) -> String): Pair<String, Double>? {
            if (one.size < FEW || other.size < FEW) return null
            fun held(x: Collection<One>) = x.count { it.yes == holds }
            fun fits(x: Collection<One>) = beta(held(x) * weight + 1, (x.size - held(x)) * weight + 1)
            fun hundred(x: Collection<One>) = (100.0 * held(x) / x.size).roundToInt()
            return words(hundred(one), hundred(other)) to 1 / (1 + exp(fits(one + other) - fits(one) - fits(other)))
        }
        val (free, work) = days.partition { it.free }
        val way = days.groupingBy { it.way }.eachCount().maxBy { it.value }.key
        val (usual, others) = days.partition { it.way == way }
        val yes = days.count { it.yes } * weight
        return listOfNotNull(
            "Neither: as many days are like that as aren't" to 1 / (1 + exp(beta(yes + 1, days.size * weight - yes + 1) + days.size * weight * ln(2.0))),
            parted(work, free) { a, b -> "It depends on the day: it holds on $a in 100 from Monday to Friday, and on $b in 100 on Saturdays and Sundays" },
            parted(days.dropLast(LATE), days.takeLast(LATE)) { a, b -> "It is changing: it held on $a in 100 days before, and on $b in 100 of the last $LATE" },
            parted(usual, others) { a, b -> "It lies in the recording: it holds on $a in 100 days from the usual source, and on $b in 100 from another" },
        )
    }

    /**
     * How many days in a row would have to be the other way before it says the opposite. More of them never turn it back,
     * so the first number that does is found by halves. As many as have been told, twice over, outweigh all of them, also
     * where a source that errs has told them; if not even that turns it, there is no number to name.
     */
    private fun turns(days: List<One>, holds: Boolean): Int? {
        val yes = days.map { it.yes }
        val shown = days.map { it.shown }
        val expected = expected(days.map { it.day }, days.last().day)
        fun turned(n: Int) = most(yes + List(n) { !holds }, expected, shown + List(n) { null }) >= 0.5 != holds
        var least = 1
        var most = 2 * days.size + AHEAD
        if (!turned(most)) return null
        while (least < most) ((least + most) / 2).let { if (turned(it)) most = it else least = it + 1 }
        return least
    }

    /**
     * The same with one source taken out at a time, for those that matter to it (E9): the source, how sure it still is of
     * what the statement says, how sure all sources together are after the same days, how often it was right on the days
     * that followed, and how often it could be told. The days are judged by all there is. Without days enough it says
     * nothing, and a source for which this wasn't worked out yet isn't named.
     */
    private fun without(work: Work, twice: List<Twice>, kept: List<Kept>, holds: Boolean): List<List<Any?>> = work.known.sources.mapNotNull { source ->
        work.go()
        val all = work.first.associateBy { it.day }
        val figures = work.known.without(source, work.first.first().measure).filter { Mark.OPEN !in it.marks }
        if (figures.all { it.value == all[it.day]?.value }) return@mapNotNull null
        // Only finished chapters are worked out again, so the newest days are missing on both sides.
        val seen = figures.minOf { it.day }..figures.maxOf { it.day }
        val less = days(work.method, like(work.method, figures.filter { it.valid }))
        val whole = weighed(days(work.method, like(work.method, work.first.filter { it.day in seen })), twice)
        fun after(some: List<One>, day: Long) = if (some.size < work.method.days) null else sure(some, expected(some.map { it.day }, day))
        fun now(some: List<One>) = after(some, seen.last)?.let { if (holds) it else 1 - it }
        val both = now(whole) ?: return@mapNotNull null
        val said = kept.filter { it.day in seen }.mapNotNull { k -> after(less.filter { it.day <= k.day }, k.day)?.let { it to k.outcome } }
        listOf(source, now(less), both, said.sumOf { (p, came) -> right(p, came) }, said.size)
    }

    internal fun right(said: Double, came: Double) = if (said >= 0.5) came else 1 - came

    private fun free(day: Long) = Math.floorMod(day + 3, 7L) >= 5

    internal fun beta(a: Double, b: Double) = gamma(a) + gamma(b) - gamma(a + b)

    /** The logarithm of the gamma function, after Lanczos. */
    internal fun gamma(x: Double): Double {
        val c = doubleArrayOf(76.18009172947146, -86.50532032941677, 24.01409824083091, -1.231739572450155, 0.1208650973866179e-2, -0.5395239384953e-5)
        val t = x + 5.5
        return (x + 0.5) * ln(t) - t + ln(sqrt(2 * Math.PI) * (1.000000000190015 + c.withIndex().sumOf { (i, v) -> v / (x + i + 1) }) / x)
    }
}

/**
 * What was said at the end of a [day]: how [sure] it was of what the statement says today, how many days [came] in the
 * seven dates after it, and how many of them [held]. A day that was just as before can count half.
 */
class Verdict(val day: Long, val sure: Double, val held: Double, val came: Int) {
    /** How sure it was of what it said then, whichever that was. */
    val claimed get() = maxOf(sure, 1 - sure)

    /** 1 if the days bore it out, 0 if they didn't, and a half if they were split evenly. */
    val right: Double get() = (held * 2).compareTo(came.toDouble()).let { if (it == 0) 0.5 else if (it > 0 == sure >= 0.5) 1.0 else 0.0 }
}

/** What is left of a statement without a [source]. [whole] is how sure all sources are after the same days. [sure] is null when there would be too few days, and below a half when it would say the opposite. */
class Lesser(val source: String, val sure: Double?, val whole: Double, val right: Double, val scored: Int)

/** A statement as the screens show it. [rests] is how sure the days are that it rests on, and [tomorrow] how likely tomorrow is to be as it says. */
class Statement(
    val method: String, val says: String, val sure: Double, val days: Int, val rests: Double, val rival: String?, val rivalSure: Double, val change: Int?, val kept: List<Verdict>, val without: List<Lesser>, val tomorrow: Double? = null,
    /** Which days it rests on, where it isn't all of them (E31). */
    val of: String? = null,
    /** The date that [tomorrow] is about. */
    val next: Long? = null,
) {
    /** How often the days bore it out so far. */
    val right get() = kept.sumOf { it.right }

    companion object {
        /** What a method says of its owner, or null when it says nothing. */
        fun of(result: Result): Statement? {
            val all = result.says
            fun number(name: String) = (all[name] as? Number)?.toDouble()
            fun rows(name: String) = (all[name] as? List<*>).orEmpty().filterIsInstance<List<*>>()
            fun Any?.number() = (this as Number).toDouble()
            return Statement(
                result.method, all["says"] as? String ?: return null, number("sure") ?: return null, number("days")?.toInt() ?: 0, number("rests") ?: 1.0, all["rival"] as? String, number("rival_sure") ?: 0.0, number("change")?.toInt(),
                // Results from before weeks were judged have no number of days that came, until a night works them out again.
                rows("kept").filter { it.size == 4 }.map { (day, sure, held, came) -> Verdict((day as Number).toLong(), sure.number(), held.number(), came.number().toInt()) },
                rows("without").map { (source, sure, whole, right, scored) -> Lesser("$source", (sure as? Number)?.toDouble(), whole.number(), right.number(), scored.number().toInt()) },
                number("tomorrow"), all["of_days"] as? String, (all["tomorrow_is"] as? Number)?.toLong(),
            )
        }

        /**
         * How all of them have kept: for those that were as good as sure, fairly sure, or hardly sure, how often they
         * were right, how often they should have been, and how often there was something to judge.
         */
        fun score(all: List<Statement>): List<Score> {
            val kept = all.flatMap { it.kept }
            return listOf(0.9, 0.7, 0.5).zip(listOf(1.1, 0.9, 0.7)) { from, to -> kept.filter { it.claimed >= from && it.claimed < to }.let { some -> Score(from, some.sumOf { it.right }, some.sumOf { it.claimed }, some.size) } }.filter { it.times > 0 }
        }
    }
}

/** Of the statements that were at least [from] sure, how many were [right], and how many should have been. */
class Score(val from: Double, val right: Double, val expected: Double, val times: Int)
