package app.aniki.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What shape the day, the week and the year have, and whether there are phases. A measure in hours of the clock says so
 * with `"clock": true`, so that shortly before midnight and shortly after are close to each other.
 *
 * For the week and the year, `sure` is how likely the days ahead are to show the same. For the phases it is how far that
 * explanation is ahead of the others. It is never above 0.99.
 */
object Rhythms {
    private const val MINUTES = 24 * 60
    private const val YEAR = 365.2425
    private const val MONTH = 28
    private const val SUREST = 0.99

    val computes = mapOf(
        /** When somebody wakes, falls asleep and the like, and how far apart that is from day to day. */
        "timing" to Computation { work ->
            val over = work.method.number("over", 14.0).toInt()
            // Two weeks are two weeks. Older days don't fill the gaps.
            val some = work.first.last().day.let { last -> work.only(work.first.filter { it.day > last - over }) }
            if (some.size < work.method.days) throw NotYet(work.method.days - some.size)
            val (middle, spread) = clock(some.map { checkNotNull(it.value) })
            val others = work.method.yardstick?.numbers.orEmpty()
            mapOf("middle" to middle, "spread" to spread, "days" to some.size, "nearest" to others.minByOrNull { abs(it.value - spread) }?.key)
        },
        "day" to Computation(::day),
        "week" to Computation(::week),
        "year" to Computation(::year),
        "phases" to Computation { work -> Phases.of(work, values(work)) },
    )

    /** The middle of some hours of the clock and their standard deviation in hours. Shortly before midnight and shortly after are close to each other. */
    fun clock(hours: List<Double>): Pair<Double, Double> {
        val x = hours.sumOf { cos(it * PI / 12) } / hours.size
        val y = hours.sumOf { sin(it * PI / 12) } / hours.size
        val length = hypot(x, y).coerceIn(1e-9, 1.0)
        return (atan2(y, x) * 12 / PI).let { if (it < 0) it + 24 else it } to sqrt(-2 * ln(length)) * 12 / PI
    }

    /**
     * How the episodes of a `kind` lie in the day, over all days that were seen. `hours` has the share of each hour of the
     * clock that they take. `stability` is how much one day is like the next (0 to 1), `variability` how broken a day is
     * (0 is smooth, 2 is noise), and `amplitude` how far the ten fullest hours stand out from the five emptiest, all
     * after Witting and others, 1990. `index` is the sleep regularity index of Phillips and others, 2017: how often it is
     * the same as 24 hours before, from 0 for chance to 100.
     */
    private fun day(work: Work): Map<String, Any?> {
        val kind = requireNotNull(Kind.entries.firstOrNull { it.name.lowercase() == work.method.with["kind"] }) { "it doesn't say which episodes" }
        // Nobody knows in which hours of a day the gap was, so a day with a large one can't be laid out by the hour.
        val seen = work.first.filter { it.share >= 0.9 }
        if (seen.isEmpty()) throw NotYet(work.method.days)
        val some = work.only(seen)
        if (some.size < work.method.days) throw NotYet(work.method.days - some.size)
        val valid = some.map { it.day }.toSet()
        // A day goes from waking to waking, so the sleep at its end is counted for the day after.
        val known = work.known.days.filter { (if (kind == Kind.SLEEP) it.number + 1 else it.number) in valid }.map { it.span }.merged()
        val spans = work.known.episodes(kind).map { Span(it.from, it.to) }.merged()

        val inside = Among(spans)
        val looked = Among(known)
        // Date by date, and of the minutes of the one before only for how many were the same, so that years don't fill the memory.
        val hours = ArrayList<Double?>()
        var before: Array<Boolean?>? = null
        var same = 0
        var compared = 0
        for (date in some.first().day - 1..some.last().day + 1) {
            work.go()
            // Each minute of the clock on this date: whether it was so, or null when nobody knows.
            val was = Array(MINUTES) { m -> work.known.zones.time(date, m / 60.0).let { t -> if (looked.has(t)) inside.has(t) else null } }
            for (h in 0 until 24) hours += was.slice(h * 60 until h * 60 + 60).takeIf { null !in it }?.let { hour -> hour.count { it == true } / 60.0 }
            before?.let { a -> for (m in 0 until MINUTES) if (a[m] != null && was[m] != null) { compared++; if (a[m] == was[m]) same++ } }
            before = was
        }
        val profile = (0 until 24).map { h -> (h until hours.size step 24).mapNotNull { hours[it] }.let { if (it.isEmpty()) throw NotYet(1) else it.average() } }
        val all = hours.filterNotNull()
        val mean = all.average()
        val spread = all.sumOf { (it - mean).pow(2) } / all.size
        val steps = hours.zipWithNext().mapNotNull { (a, b) -> if (a == null || b == null) null else (b - a).pow(2) }
        fun window(length: Int) = (0 until 24).map { h -> h to (0 until length).sumOf { profile[(h + it) % 24] } / length }
        val (full, much) = window(10).maxBy { it.second }
        val (empty, little) = window(5).minBy { it.second }
        return mapOf(
            "hours" to profile, "fullest_from" to full, "emptiest_from" to empty,
            "stability" to if (spread > 0) profile.sumOf { (it - mean).pow(2) } / 24 / spread else null, "variability" to if (spread > 0) steps.average() / spread else null,
            "amplitude" to if (much + little > 0) (much - little) / (much + little) else null,
            "index" to if (compared == 0) null else 200.0 * same / compared - 100, "days" to some.size,
        )
    }

    /**
     * What a week looks like: the middle of each day from Monday on, and how far Saturdays and Sundays are `apart` from
     * the days before them. `sure` is how likely the next four weeks together are to differ the same way.
     */
    private fun week(work: Work): Map<String, Any?> {
        val some = values(work).first().also { rest(work, 0, it) }
        val last = some.last().first
        // Counted back from the last day, so that four weeks are enough on whatever day they begin.
        val weeks = some.groupBy { (last - it.first) / 7 }.values.mapNotNull { days ->
            val (free, other) = days.partition { weekday(it.first) >= 5 }
            if (free.isEmpty() || other.size < 2) null else free.map { it.second }.average() - other.map { it.second }.average()
        }
        if (weeks.size < 4) throw NotYet((4 - weeks.size) * 7)
        // Before anything is seen a difference is as likely up as down, which one more week without any stands for.
        val apart = weeks.sum() / (weeks.size + 1)
        val spread = weeks.average().let { mean -> sqrt(weeks.sumOf { (it - mean).pow(2) } / (weeks.size - 1)) }
        // Many people have no week at all, and then every difference is chance.
        val much = weeks.size / 2.0 * ln(1 + weeks.average().pow(2) * weeks.size / (weeks.size - 1) / spread.pow(2)) - ln(weeks.size.toDouble()) / 2
        val real = if (spread > 0) 1 / (1 + exp(-much)) else 1.0
        val middles = (0 until 7).map { d -> some.filter { weekday(it.first) == d }.map { it.second }.takeIf { it.isNotEmpty() }?.median() }
        val known = middles.withIndex().filter { it.value != null }
        val clock = clocked(work)
        return mapOf(
            "weekdays" to middles.map { if (clock) it?.mod(24.0) else it }, "highest" to name(known.maxBy { it.value!! }.index), "lowest" to name(known.minBy { it.value!! }.index), "apart" to weeks.average(),
            "sure" to work.handOn(Witnesses.handOn(sure(abs(apart), spread * sqrt(1.0 / (weeks.size + 1) + 1.0 / 4), weeks.size - 1), 0.5, listOf(Ground("a week", real))), 0.5), "rests" to work.sure, "weeks" to weeks.size, "days" to some.size,
        )
    }

    /**
     * What a year looks like, from two years on: when it is `highest` and `lowest`, and the `swing` between the two,
     * after a wave of a year and a steady drift were laid through the means of four weeks each. `sure` is how likely the
     * next year is to go up and down with this one.
     */
    private fun year(work: Work): Map<String, Any?> {
        val all = values(work).first()
        val first = all.first().first
        val span = all.last().first - first + 1
        if (span < 730) throw NotYet((730 - span).toInt())
        rest(work, 0, all)
        val blocks = all.groupBy { (it.first - first) / MONTH }.toSortedMap().filterValues { it.size >= 7 }.map { (_, days) -> days.map { it.first }.average() to days.map { it.second }.average() }
        // The wave has to be seen at all times of the year, and more than once.
        val most = (span / MONTH).toInt()
        if (blocks.size < most * 3 / 4) throw NotYet((most * 3 / 4 - blocks.size) * 7)
        val rows = blocks.map { (t, _) -> doubleArrayOf(1.0, (t - first) / YEAR, cos(2 * PI * t / YEAR), sin(2 * PI * t / YEAR)) }
        val fit = solve(rows, blocks.map { it.second })
        val left = blocks.indices.map { i -> blocks[i].second - rows[i].indices.sumOf { rows[i][it] * fit[it] } }
        val noise = left.sumOf { it * it } / (blocks.size - 4)
        // Months that hang together tell less than their number.
        val r = if (noise > 0) (left.zipWithNext().sumOf { (a, b) -> a * b } / left.sumOf { it * it }).coerceIn(0.0, 0.8) else 0.0
        val one = 2 * noise * (1 + r) / (1 - r)
        val size = hypot(fit[2], fit[3])
        // Some wave fits any noise, so the nearer it comes to what noise alone would give, the less of it is believed.
        val real = if (size > 0) size * size * size / (size * size + 2 * 2 * one / blocks.size) else 0.0
        val top = atan2(fit[3], fit[2]) * YEAR / 2 / PI
        return mapOf(
            "highest" to month(top), "lowest" to month(top + YEAR / 2), "swing" to 2 * size, "drift" to fit[1],
            "sure" to work.handOn(sure(real, sqrt(one / blocks.size + one / (YEAR / MONTH)), blocks.size - 4), 0.5), "rests" to work.sure, "years" to span / YEAR, "days" to all.size,
        )
    }

    // What they share

    private fun clocked(work: Work) = work.method.with["clock"] == true

    /** The values of each measure by their day, of those days that were recorded alike (E20). */
    private fun values(work: Work): List<List<Pair<Long, Double>>> = work.inputs.map { input ->
        val some = Usual.like(input).map { it.day to checkNotNull(it.value) }
        if (some.size < work.method.days) throw NotYet(work.method.days - some.size)
        if (!clocked(work)) some else clock(some.map { it.second }).first.let { middle -> some.map { (day, v) -> day to middle + (v - middle + 12).mod(24.0) - 12 } }
    }

    internal fun rest(work: Work, input: Int, some: List<Pair<Long, Double>>) {
        val days = some.map { it.first }.toSet()
        work.only(work.inputs[input].filter { it.day in days })
    }

    /** 0 is Monday. */
    internal fun weekday(day: Long) = Math.floorMod(day + 3, 7)
    private fun name(weekday: Int) = DayOfWeek.of(weekday + 1).getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    private fun month(day: Double) = LocalDate.ofEpochDay(floor(day).toLong()).month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

    /** How likely it is that something [far] from nothing isn't on the other side of it, with a doubt of [spread] that is itself known from so many [free] numbers. */
    private fun sure(far: Double, spread: Double, free: Int): Double {
        if (spread <= 0) return if (far > 0) SUREST else 0.5
        // Student's distribution, with the tangent put in for the distance, so that it ends somewhere.
        fun area(to: Double) = (0 until 400).sumOf { cos((it + 0.5) * to / 400).pow(free - 1) } * to / 400
        return (0.5 + area(atan(far / spread / sqrt(free.toDouble()))) / area(PI / 2) / 2).coerceAtMost(SUREST)
    }

    /** Least squares. */
    private fun solve(rows: List<DoubleArray>, y: List<Double>): DoubleArray {
        val n = rows[0].size
        val a = Array(n) { i -> DoubleArray(n + 1) { j -> rows.indices.sumOf { k -> rows[k][i] * if (j < n) rows[k][j] else y[k] } } }
        for (i in 0 until n) {
            val best = (i until n).maxBy { abs(a[it][i]) }
            a[i] = a[best].also { a[best] = a[i] }
            for (k in 0 until n) if (k != i) (a[k][i] / a[i][i]).let { f -> for (j in i..n) a[k][j] -= f * a[i][j] }
        }
        return DoubleArray(n) { a[it][n] / a[it][it] }
    }

    /** Whether a moment lies in one of some spans that are in order and apart. */
    private class Among(private val spans: List<Span>) {
        fun has(t: Long): Boolean = spans.binarySearch { if (it.to <= t) -1 else if (it.from > t) 1 else 0 } >= 0
    }
}

/**
 * Whether the days fall into phases that last. Four explanations are laid beside each other: every day is like any other,
 * it drifts, there are several kinds of days in no order, or there are phases, which is a hidden Markov model of two or
 * three states. Each pays for its numbers, after Schwarz, 1978, and the one that explains the days best is told, with
 * the next best as its rival (E25). The week is taken out before, or every weekend would be a phase.
 */
internal object Phases {
    private const val SAME = "Every day is like any other"
    private const val DRIFT = "It drifts, without phases"
    private const val KINDS = "There are several kinds of days, in no order"
    private const val PHASES = "There are phases that last"

    /** So many explanations are laid beside each other, and each is as likely as the others before the days are heard. */
    private const val EXPLAIN = 4

    /** A state can't be narrower than this, as a share of the spread of all days, or it would shrink to a single day. */
    private const val NARROW = 0.02

    fun of(work: Work, all: List<List<Pair<Long, Double>>>): Map<String, Any?> {
        val last = all.maxOf { it.last().first }
        val some = all.onEachIndexed { i, days -> if (days.size < work.method.days) throw NotYet(work.method.days - days.size) else Rhythms.rest(work, i, days) }
        val first = some.minOf { it.first().first }
        // What is always the same tells no day from another.
        val size = (last - first + 1).toInt()
        val lively = some.filter { days -> even(days, first, size).first.any { !it.isNaN() && abs(it) > 1e-9 } }
        val y = lively.map { even(it, first, size).first }
        if (y.isEmpty()) return mapOf("says" to SAME, "sure" to work.handOn(0.99, 1.0 / EXPLAIN), "rests" to work.sure, "days" to some.maxOf { it.size })
        val n = (0 until y[0].size).count { t -> y.any { !it[t].isNaN() } }
        val cost = ln(n.toDouble()) / 2
        val found = HashMap<String, Double>()
        fun note(what: String, score: Double) = found.merge(what, score, ::maxOf)
        // Each measure may have its own scale, and drift at its own pace.
        val scales = lively.map { scales(it, first, size) }
        note(SAME, scales.sumOf { some -> some.maxOf { it.fits(0.0, 0.0) - it.numbers * cost } } - 2 * y.size * cost)
        note(DRIFT, scales.sumOf { some -> some.maxOf { one -> PACES.maxOf { pace -> SHARES.maxOf { share -> one.fits(pace, share) } } - one.numbers * cost } } - 4 * y.size * cost)
        var best: Pair<Double, States>? = null
        for (k in 2..3) for (lasting in listOf(false, true)) {
            val states = starts(y, k).map { States(y, k, lasting, it, work::go) }.maxBy { it.fits }
            val score = states.fits - (2 * k * y.size + if (lasting) k * (k - 1) else k - 1) * cost
            note(if (lasting) PHASES else KINDS, score)
            if (lasting && (best == null || score > best.first)) best = score to states
        }
        val top = found.values.max()
        val sum = found.values.sumOf { Math.E.pow(it - top) }
        val (told, rival) = found.entries.sortedByDescending { it.value }
        fun sure(score: Double) = work.handOn((Math.E.pow(score - top) / sum).coerceAtMost(0.99), 1.0 / EXPLAIN)
        val says = linkedMapOf<String, Any?>("says" to told.key, "sure" to sure(told.value), "rival" to rival.key, "rival_sure" to sure(rival.value), "rests" to work.sure, "days" to n)
        if (told.key != PHASES) return says

        val states = checkNotNull(best).second
        val belongs = states.belongs.map { p -> p.indices.maxBy { p[it] } }
        // From the lowest of the first measure that changes to the highest.
        val order = (0 until states.k).sortedBy { states.middles[it][0] }
        val now = belongs.last()
        says += mapOf(
            "phases" to states.k, "now" to order.indexOf(now) + 1, "now_sure" to work.handOn(states.belongs.last()[now].coerceAtMost(0.99), 1.0 / states.k), "now_for_days" to belongs.reversed().takeWhile { it == now }.size,
            "now_usually_lasts" to states.lasts(now), "share" to order.map { s -> belongs.count { it == s } / belongs.size.toDouble() }, "lasts" to order.map(states::lasts),
            // The middle of each measure in each phase, in its own unit.
            "middles" to order.map { s -> some.map { days -> days.filter { belongs[(it.first - first).toInt()] == s }.map { it.second }.takeIf { it.isNotEmpty() }?.median() } },
            "began" to belongs.indices.filter { it == 0 || belongs[it] != belongs[it - 1] }.map { listOf(first + it, order.indexOf(belongs[it]) + 1) },
        )
        return says
    }

    /** One value for each day, NaN where nobody knows, without the week, around 0 and with a spread of 1, and the spread that it had. */
    private fun even(days: List<Pair<Long, Double>>, first: Long, size: Int): Pair<DoubleArray, Double> {
        val middle = days.map { it.second }.median()
        val week = days.groupBy({ Rhythms.weekday(it.first) }, { it.second }).mapValues { (_, some) -> if (some.size < 5) 0.0 else some.median() - middle }
        val out = DoubleArray(size) { Double.NaN }
        for ((day, v) in days) out[(day - first).toInt()] = v - week.getValue(Rhythms.weekday(day))
        val known = out.filterNot { it.isNaN() }
        val mean = known.average()
        val spread = sqrt(known.sumOf { (it - mean).pow(2) } / known.size)
        return DoubleArray(size) { if (spread > 0) (out[it] - mean) / spread else out[it] - mean } to spread
    }

    /** The same days on another scale. [logs] is what that takes from how likely they are, and [numbers] how many it needed to be found. */
    private class Scale(val y: DoubleArray, val logs: Double, val numbers: Int) {
        fun fits(pace: Double, share: Double) = drift(y, pace, share) - logs
    }

    /**
     * Many measures reach far to one side, such as messages or steps. A few high days among many low ones look like two
     * kinds of days, and a long tail that drifts looks like phases, so the plainer explanations may bend the scale: the days
     * as they are, or the logarithm of how far each lies from the lowest or from the highest.
     */
    private fun scales(days: List<Pair<Long, Double>>, first: Long, size: Int): List<Scale> {
        val (plain, spread) = even(days, first, size)
        return listOf(Scale(plain, 0.0, 0)) + listOf(1, -1).flatMap { side ->
            val end = days.minOf { it.second * side }
            BENDS.map { bend ->
                // The week is taken out of what is bent, or a weekend that has twice as much would leave a trace.
                val bent = days.map { (day, v) -> day to ln((v * side - end) / spread + bend) }
                even(bent, first, size).let { (some, narrow) -> Scale(some, bent.sumOf { it.second } + days.size * ln(narrow), 1) }
            }
        }
    }

    /** So many spreads lie between the last day of the short side and where the logarithm would end. */
    private val BENDS = listOf(0.1, 0.3, 1.0, 3.0)
    private val PACES = listOf(0.3, 0.5, 0.7, 0.8, 0.9, 0.95, 0.98, 0.995)
    private val SHARES = listOf(0.1, 0.2, 0.35, 0.5, 0.7, 0.85, 1.0)

    /** How well something explains the days that holds on to a share of [pace] of itself each day, and makes up a [share] of what is seen. The rest is noise. It is a Kalman filter. */
    private fun drift(y: DoubleArray, pace: Double, share: Double): Double {
        var at = 0.0
        var doubt = share
        var logs = 0.0
        var squares = 0.0
        var n = 0
        for (v in y) {
            if (!v.isNaN()) {
                val f = doubt + 1 - share
                val off = v - at
                logs += ln(f)
                squares += off * off / f
                at += doubt / f * off
                doubt -= doubt * doubt / f
                n++
            }
            at *= pace
            doubt = pace * pace * doubt + share * (1 - pace * pace)
        }
        return -0.5 * (n * (ln(2 * PI * maxOf(squares / n, NARROW)) + 1) + logs)
    }

    /** Where to begin: the days in [k] parts by the height of each measure, once as they are and once in the mean of the week around them. */
    private fun starts(y: List<DoubleArray>, k: Int): List<IntArray> = y.flatMap { one ->
        listOf(0, 3).map { around ->
            val smooth = one.indices.map { t -> (t - around..t + around).mapNotNull { one.getOrNull(it)?.takeIf { v -> !v.isNaN() } }.let { if (it.isEmpty()) 0.0 else it.average() } }
            val sorted = smooth.sorted()
            val limits = (1 until k).map { sorted[sorted.size * it / k] }
            IntArray(one.size) { t -> limits.count { smooth[t] >= it } }
        }
    }

    /** [k] states with a middle and a spread for each measure, fitted after Baum and Welch. When they aren't [lasting], each day stands by itself. */
    private class States(private val y: List<DoubleArray>, val k: Int, private val lasting: Boolean, start: IntArray, go: () -> Unit) {
        private val size = y[0].size
        val middles = Array(k) { DoubleArray(y.size) }
        private val spreads = Array(k) { DoubleArray(y.size) { 1.0 } }
        private val moves = Array(k) { a -> DoubleArray(k) { b -> if (!lasting) 1.0 / k else if (a == b) 0.8 else 0.2 / (k - 1) } }
        private val begins = DoubleArray(k) { 1.0 / k }

        /** How likely each day belongs to each state. */
        val belongs = Array(size) { t -> DoubleArray(k) { if (start[t] == it) 1.0 else 0.0 } }

        // Kept from round to round, so that years of days aren't laid out anew hundreds of times.
        private val logs = Array(size) { DoubleArray(k) }
        private val says = Array(size) { DoubleArray(k) }
        private val forth = Array(size) { DoubleArray(k) }
        private val scale = DoubleArray(size)

        /** The logarithm of how likely the days are. */
        var fits = Double.NEGATIVE_INFINITY

        init {
            shape()
            for (round in 0 until 200) {
                go()
                val before = fits
                val went = walk()
                if (fits - before < 1e-4) break
                shape()
                for (a in 0 until k) {
                    val sum = went[a].sum() + 1
                    for (b in 0 until k) moves[a][b] = (went[a][b] + 1.0 / k) / sum
                    begins[a] = (belongs.sumOf { it[a] } + 1.0 / k) / (size + 1)
                }
                if (!lasting) for (a in 0 until k) begins.copyInto(moves[a])
            }
        }

        fun lasts(state: Int) = 1 / (1 - moves[state][state])

        private fun shape() {
            for (s in 0 until k) for ((d, one) in y.withIndex()) {
                var n = 1e-9
                var sum = 0.0
                for (t in 0 until size) if (!one[t].isNaN()) { n += belongs[t][s]; sum += belongs[t][s] * one[t] }
                middles[s][d] = sum / n
                var squares = 0.0
                for (t in 0 until size) if (!one[t].isNaN()) squares += belongs[t][s] * (one[t] - middles[s][d]) * (one[t] - middles[s][d])
                spreads[s][d] = maxOf(squares / n, NARROW)
            }
        }

        /** Forward and back once. Returns how often it went from each state to each. */
        private fun walk(): Array<DoubleArray> {
            // A day of which nothing is known speaks for no state.
            for (row in logs) row.fill(0.0)
            for (s in 0 until k) for ((d, one) in y.withIndex()) {
                val middle = middles[s][d]
                val spread = spreads[s][d]
                val flat = ln(2 * PI * spread)
                for (t in 0 until size) if (!one[t].isNaN()) logs[t][s] -= 0.5 * (flat + (one[t] - middle) * (one[t] - middle) / spread)
            }
            val tops = DoubleArray(size) { logs[it].max() }
            for (t in 0 until size) for (s in 0 until k) says[t][s] = (logs[t][s] - tops[t]).let { if (it == 0.0) 1.0 else exp(it) }
            for (t in 0 until size) {
                for (s in 0 until k) forth[t][s] = says[t][s] * if (t == 0) begins[s] else (0 until k).sumOf { forth[t - 1][it] * moves[it][s] }
                scale[t] = forth[t].sum().coerceAtLeast(1e-300)
                for (s in 0 until k) forth[t][s] /= scale[t]
            }
            fits = (0 until size).sumOf { ln(scale[it]) + tops[it] }
            val went = Array(k) { DoubleArray(k) }
            var back = DoubleArray(k) { 1.0 }
            for (t in size - 1 downTo 0) {
                for (s in 0 until k) belongs[t][s] = forth[t][s] * back[s]
                val sum = belongs[t].sum()
                for (s in 0 until k) belongs[t][s] /= sum
                if (t == 0) break
                for (a in 0 until k) for (b in 0 until k) went[a][b] += forth[t - 1][a] * moves[a][b] * says[t][b] * back[b] / scale[t]
                back = DoubleArray(k) { a -> (0 until k).sumOf { b -> moves[a][b] * says[t][b] * back[b] } / scale[t] }
            }
            return went
        }
    }
}
