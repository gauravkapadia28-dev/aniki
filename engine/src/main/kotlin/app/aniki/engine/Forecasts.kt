package app.aniki.engine

import app.aniki.core.Json
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What one method expects (E17), as a row of a night's entry. It keeps the [fields] as they were written, so that one
 * that this version doesn't know isn't lost. Such a row is not scored.
 *
 * Either `yes` says how likely a yes is, which is a figure of `measure` below `below`, above `above` or both, or `low` and
 * `high` span where the figure lies 8 times in 10. In the week view a yes is that most days that came are one, and the
 * range is for their mean. `base` is the same for a usual day or week, made from the same days: a number, or two.
 * In the view of today `mark` says so many hours after the day began the row was written.
 */
class Forecast(val fields: Map<String, Any?>) {
    val method get() = fields["method"] as? String
    val version get() = number("version")?.toInt()
    val choice get() = fields["choice"] as? String
    val measure get() = fields["measure"] as? String
    val yes get() = number("yes")
    val below get() = number("below")
    val above get() = number("above")
    val low get() = number("low")
    val high get() = number("high")
    val mark get() = number("mark")?.toInt()

    private fun number(name: String) = (fields[name] as? Number)?.toDouble()

    /** What tells the rows of one night and date apart: one method may speak of several numbers. */
    val key get() = listOf(method, choice, measure, below != null, above != null, mark)

    internal val known get() = fields.keys.all { it in NAMES } && choice in Forecasts.CHOICES

    private companion object {
        val NAMES = setOf("method", "version", "choice", "measure", "yes", "below", "above", "low", "high", "base", "moved", "mark")
    }
}

/** All forecasts of one night for one side and one view, for the dates from [from] to [to], as `made.forecast` holds them. */
class NightForecasts private constructor(private val fields: Map<String, Any?>) {
    val side get() = fields["side"] as String
    val view get() = fields["view"] as String
    val from get() = (fields["from"] as Number).toLong()
    val to get() = (fields["to"] as Number).toLong()
    val all: List<Forecast> get() = (fields["all"] as List<*>).filterIsInstance<Map<*, *>>().map { row -> Forecast(row.entries.associate { "${it.key}" to it.value }) }

    fun json(): String = Json.write(fields)

    companion object {
        fun of(side: Side, view: String, from: Long, to: Long, all: List<Forecast>) =
            NightForecasts(linkedMapOf("side" to side.name.lowercase(), "view" to view, "from" to from, "to" to to, "all" to all.map { it.fields }))

        /** Null where it is no such entry. */
        fun read(text: String): NightForecasts? {
            val fields = runCatching { Json.fields(text) }.getOrNull() ?: return null
            val whole = fields["side"] is String && fields["view"] is String && fields["from"] is Number && fields["to"] is Number && fields["all"] is List<*>
            return if (whole) NightForecasts(fields) else null
        }
    }
}

/** How one forecast fared, and how the usual one did on the same days. Less is better. [from] is its first date. */
class Scored(
    val side: Side, val view: String, val from: Long, val method: String, val version: Int, val choice: String, val score: Double, val base: Double,
    /** What the forecast was about. Two scores can only be held against each other where this is the same. */
    val asked: String = "",
    val measure: String = "",
)

/** How much [better] than the usual day, on average over [days] forecasts, with its standard [error], which needs two. */
class Compared(val better: Double, val error: Double?, val days: Int)

object Forecasts {
    /** Where the entries of the nights are in the ledger. */
    const val STREAM = "made.forecast"
    const val DAY = "day"
    const val WEEK = "week"

    /** The rest of the day that is going on. */
    const val TODAY = "today"
    const val ALL = "all"
    const val PHASE = "phase"
    const val LIKE = "like"
    val CHOICES = setOf(ALL, PHASE, LIKE)

    /** Methods that speak of every measure, so the register has no entry for them. */
    private val OWN = setOf("outlook", "tonight")

    /** So many scored forecasts, before a measure's [OWN] forecasts can take the place of its usual range (E17). */
    const val DAYS_TO_LEAD = 28
    const val WEEKS_TO_LEAD = 12

    /** The computations whose results have a form that can be scored. */
    val FORMS = setOf("tendency", "trend", "usual")

    private const val DATES = 7

    /** So many dates back tell how many days a week brings. */
    private const val LATE = 4 * DATES

    /** A day or a week that is missed costs the width of the range, and ten times the distance: 2 / (1 - 0.8). */
    private const val MISSED = 10.0

    /**
     * The rows for a [result] of [method]. One that holds [Next.KEY] says itself what it expects. Of the others only
     * `tendency` and `trend` say how likely something is, and only `usual` names a range, each of one measure.
     */
    fun rows(method: Method, result: Result, view: String, figures: (String) -> List<Figure>, choice: String = ALL): List<Forecast> {
        if (result.standing != Standing.RUNS || result.method != method.id || view != DAY && view != WEEK) return emptyList()
        val next = result.says[Next.KEY] as? List<*> ?: return listOfNotNull(formed(method, result, view, figures, choice))
        return next.filterIsInstance<Map<*, *>>().mapNotNull { told(method, result, view, it, figures, choice) }
    }

    private fun formed(method: Method, result: Result, view: String, figures: (String) -> List<Figure>, choice: String): Forecast? {
        if (method.compute !in FORMS) return null
        val measure = method.reads.firstOrNull()?.firstOrNull { it in result.used } ?: return null
        val days = rested(method, result, figures(measure))
        if (days.isEmpty()) return null
        val told = if (method.compute == "usual") range(days, view) else chance(method, result, view, days)
        return told?.let { row(method, result, choice, measure, it) }
    }

    private fun row(method: Method, result: Result, choice: String, measure: String, told: Map<String, Any?>) =
        Forecast(linkedMapOf("method" to method.id, "version" to result.version, "choice" to choice, "measure" to measure) + told)

    /** One entry of a result's [Next.KEY], with the usual from the days of the number that it is about. */
    private fun told(method: Method, result: Result, view: String, said: Map<*, *>, figures: (String) -> List<Figure>, choice: String): Forecast? {
        if ((said["view"] ?: method.view.name.lowercase()) != view) return null
        val measure = said["measure"] as? String ?: return null
        val days = likewise(method, result, measure, figures(measure))
        fun number(name: String) = (said[name] as? Number)?.toDouble()
        val yes = number("yes")
        val form = if (yes != null) {
            val below = number("below")
            val above = number("above")
            if (days.isEmpty() || below == null && above == null) return null
            linkedMapOf("yes" to yes, "below" to below, "above" to above, "base" to usualYes(days, view, below, above, false)).filterValues { it != null }
        } else {
            val low = number("low") ?: return null
            val high = number("high") ?: return null
            if (days.size < Usual.LEAST) return null
            linkedMapOf("low" to low, "high" to high, "base" to usualSpan(days, view))
        }
        return row(method, result, choice, measure, form)
    }

    /** The days that the result was made from: recorded in the ways it used, and as sparingly or thinly as most of late. */
    private fun rested(method: Method, result: Result, figures: List<Figure>): List<Figure> {
        val from = result.from ?: return emptyList()
        val to = result.to ?: return emptyList()
        val ways = result.used.values.flatMap { it.keys }.toSet()
        return common(figures.filter { it.valid && it.day in from..to && it.way in ways && counts(method, it.day) })
    }

    /** As [rested], for a number that the method may not have read: without ways of the result, those of the most common way of late. */
    private fun likewise(method: Method, result: Result, measure: String, figures: List<Figure>): List<Figure> {
        val days = (result.from ?: Long.MIN_VALUE)..(result.to ?: Long.MAX_VALUE)
        val some = figures.filter { it.valid && it.day in days && counts(method, it.day) }
        val ways = result.used[measure]?.keys ?: return Usual.like(some)
        return common(some.filter { it.way in ways })
    }

    private fun common(some: List<Figure>): List<Figure> {
        val marks = some.takeLast(Usual.WINDOW).groupingBy { it.marks }.eachCount().maxByOrNull { it.value }?.key
        return some.filter { it.marks == marks }
    }

    /** Whether the method speaks of this date at all. */
    private fun counts(method: Method, day: Long): Boolean = when (method.with["on"]) {
        "weekdays" -> Math.floorMod(day + 3, 7L) < 5
        "weekends" -> Math.floorMod(day + 3, 7L) >= 5
        else -> true
    }

    /** `tomorrow` and `sure` are about what the statement says, which is turned back into how likely a yes is. */
    private fun chance(method: Method, result: Result, view: String, days: List<Figure>): Map<String, Any?>? {
        val said = result.says["says"] as? String ?: return null
        val p = (result.says[if (view == DAY) "tomorrow" else "sure"] as? Number)?.toDouble() ?: return null
        val trend = method.compute == "trend"
        val holds = when (said) {
            method.with[if (trend) "up" else "yes"] -> true
            method.with[if (trend) "down" else "no"] -> false
            else -> return null
        }
        // A trend's yes is a day above what was usual before, whichever way it says.
        val below = if (trend) null else (method.with["below"] as? Number)?.toDouble()
        val above = ((if (trend) result.says["before"] else method.with["above"]) as? Number)?.toDouble()
        if (below == null && above == null) return null
        return linkedMapOf("yes" to if (holds) p else 1 - p, "below" to below, "above" to above, "base" to usualYes(days, view, below, above, trend)).filterValues { it != null }
    }

    /** How likely a yes is for a usual day or week. */
    private fun usualYes(days: List<Figure>, view: String, below: Double?, above: Double?, trend: Boolean): Double {
        fun share(some: List<Figure>) = some.sumOf { yes(checkNotNull(it.value), below, above, trend) } / some.size
        val usual = if (view == DAY) days.map { share(listOf(it)) } else weeks(days).map { most(share(it)) }
        return (usual.sum() + 0.5) / (usual.size + 1)
    }

    /** The range of a usual day, or of the mean of a usual week. */
    private fun usualSpan(days: List<Figure>, view: String): List<Double> =
        tenths(if (view == DAY) days.map { checkNotNull(it.value) } else weeks(days).map { week -> week.map { it.value!! }.average() })

    private fun range(days: List<Figure>, view: String): Map<String, Any?>? {
        val usual = Usual.of(days) ?: return null
        val values = days.map { checkNotNull(it.value) }
        if (view == DAY) return linkedMapOf("low" to usual.low, "high" to usual.high, "base" to usualSpan(days, view))
        // The mean of a week varies less than a day does, the less so the more neighbouring days resemble each other.
        val mean = values.average()
        val pairs = days.zipWithNext().filter { (a, b) -> b.day == a.day + 1 }.map { (a, b) -> (a.value!! - mean) * (b.value!! - mean) }
        val spread = values.sumOf { (it - mean) * (it - mean) } / values.size
        val r = if (pairs.isEmpty() || spread == 0.0) 0.0 else (pairs.average() / spread).coerceIn(0.0, 0.9)
        val shrink = sqrt((1 + r) / (1 - r) / expected(days)).coerceAtMost(1.0)
        return linkedMapOf(
            "low" to (mean - (usual.middle - usual.low) * shrink).coerceAtLeast(values.min()), "high" to (mean + (usual.high - usual.middle) * shrink).coerceAtMost(values.max()),
            "base" to usualSpan(days, view),
        )
    }

    private fun expected(days: List<Figure>): Int = (days.count { it.day > days.last().day - LATE } * DATES / LATE.toDouble()).roundToInt().coerceAtLeast(1)

    /** The weeks among [days], counted back from the last one. Those with less than half of the usual number of days tell too little of a week. */
    private fun weeks(days: List<Figure>): List<List<Figure>> {
        val least = expected(days)
        return days.groupBy { (days.last().day - it.day) / DATES }.values.filter { it.size * 2 >= least }
    }

    /** The 10th and the 90th percentile, straight between two values. */
    private fun tenths(values: List<Double>): List<Double> {
        val sorted = values.sorted()
        return listOf(0.1, 0.9).map { q ->
            val at = q * (sorted.size - 1)
            val i = at.toInt()
            sorted[i] + (at - i) * (sorted[minOf(i + 1, sorted.size - 1)] - sorted[i])
        }
    }

    /** 1 for a yes and 0 for a no. A day just as before speaks for neither side of a trend. */
    private fun yes(value: Double, below: Double?, above: Double?, trend: Boolean): Double =
        if (trend && value == above) 0.5 else if ((below == null || value < below) && (above == null || value > above)) 1.0 else 0.0

    private fun most(share: Double) = if (share > 0.5) 1.0 else if (share < 0.5) 0.0 else 0.5

    /**
     * How the rows of [entries], in the order in which they were written, fared by the [figures] of their side (E9). A row
     * is scored once all its dates lie in [finished] chapters, on the days that came. Of two rows for the same date the
     * first counts.
     */
    fun score(entries: Iterable<NightForecasts>, register: Register, figures: (Side, String) -> List<Figure>, finished: (Side, Long) -> Boolean): List<Scored> {
        val seen = HashMap<String, HashSet<String>>()
        val byDay = HashMap<Pair<Side, String>, Map<Long, Figure>>()
        // Years of rows say the same few things, which are kept once.
        val texts = HashMap<String, String>()
        fun once(text: String) = texts.getOrPut(text) { text }
        return entries.flatMap { entry ->
            val side = Side.entries.firstOrNull { it.name.lowercase() == entry.side }
            val there = seen.getOrPut(once("${entry.side} ${entry.view} ${entry.from}")) { HashSet() }
            val rows = entry.all.filter { there.add(once(it.key.joinToString(" "))) }
            val view = listOf(DAY, WEEK, TODAY).firstOrNull { it == entry.view }
            if (side == null || view == null || entry.to - entry.from !in 0 until DATES || !(entry.from..entry.to).all { finished(side, it) }) return@flatMap emptyList()
            rows.mapNotNull { row ->
                val method = row.method?.let(register::method)
                val name = method?.id ?: row.method?.takeIf { it in OWN } ?: return@mapNotNull null
                val measure = row.measure?.takeIf { register.measure(it) != null } ?: return@mapNotNull null
                if (!row.known) return@mapNotNull null
                val all = byDay.getOrPut(side to measure) { figures(side, measure).filter { it.valid }.associateBy { it.day } }
                val came = (entry.from..entry.to).filter { method == null || counts(method, it) }.mapNotNull { all[it]?.value }
                if (came.isEmpty()) return@mapNotNull null
                val (score, base) = fared(row, method?.compute == "trend", came) ?: return@mapNotNull null
                // A trend asks about what was usual on its own days, so two choices of days can ask different things.
                Scored(side, view, entry.from, name, row.version ?: return@mapNotNull null, once(row.choice!!), score, base, once("$measure ${row.below} ${row.above}"), once(measure))
            }
        }
    }

    /**
     * Which choice of days leads for each method of each side, where it isn't all of them. All days lead until another
     * choice has scored better on at least 28 dates (12 weeks) on which both were written, by more than two standard
     * errors of the difference, and the same holds for every later change. [scored] are replayed date by date from the
     * first, so the same forecasts always give the same lead.
     */
    fun leads(scored: List<Scored>, register: Register): Map<Pair<Side, String>, String> {
        val others = scored.filter { it.choice != ALL }.mapTo(HashSet()) { it.side to it.method }
        val own = scored.filter { (it.side to it.method) in others }.groupBy { it.side to it.method }
        return own.mapNotNull { (key, some) ->
            val method = register.method(key.second) ?: return@mapNotNull null
            val week = method.view == View.WEEK
            val least = if (week) WEEKS_TO_LEAD else DAYS_TO_LEAD
            val dates = some.filter { it.view == (if (week) WEEK else DAY) && it.version == method.version }.groupBy { it.from }.toSortedMap()
            /** By how much the second scored better than the first. */
            val between = HashMap<Pair<String, String>, Running>()
            var lead = ALL
            for (rows in dates.values) {
                for (a in rows) for (b in rows) if (a.choice != b.choice && a.asked == b.asked) between.getOrPut(a.choice to b.choice) { Running() }.add(a.score - b.score)
                CHOICES.filter { it != lead }.mapNotNull { c -> between[lead to c]?.takeIf { it.days >= least && it.mean > 2 * checkNotNull(it.error) }?.let { c to it.mean } }
                    .maxByOrNull { it.second }?.let { lead = it.first }
            }
            if (lead == ALL) null else key to lead
        }.toMap()
    }

    /**
     * Whether forecasts were better than their base often and clearly enough (E17). [scores] are those of one method,
     * measure and view, so that there is one for each date.
     */
    fun leads(scores: List<Scored>, least: Int): Boolean {
        val all = compare(scores) ?: return false
        val error = all.error ?: return false
        return all.days >= least && all.better > 2 * error
    }

    /** The score of the row and that of its base, or null where the row has neither form. */
    private fun fared(row: Forecast, trend: Boolean, came: List<Double>): Pair<Double, Double>? {
        val p = row.yes
        val low = row.low
        val high = row.high
        val base = row.fields["base"]
        return when {
            p != null && low == null && high == null -> {
                if (row.below == null && row.above == null) return null
                val usual = (base as? Number)?.toDouble() ?: return null
                val outcome = most(came.sumOf { yes(it, row.below, row.above, trend) } / came.size)
                brier(p, outcome) to brier(usual, outcome)
            }
            p == null && low != null && high != null -> {
                val (from, to) = (base as? List<*>)?.filterIsInstance<Number>()?.map { it.toDouble() }?.takeIf { it.size == 2 } ?: return null
                val value = came.average()
                interval(low, high, value) to interval(from, to, value)
            }
            else -> null
        }
    }

    /** The squared distance. */
    internal fun brier(said: Double, came: Double) = (said - came) * (said - came)

    /** The interval score for a range that should hold 8 times in 10. */
    internal fun interval(low: Double, high: Double, came: Double) = high - low + MISSED * maxOf(low - came, came - high, 0.0)

    /**
     * How much better than their base the forecasts of one method, view and choice were, or null when there are none.
     * Neighbouring days resemble each other, so for the error they count for fewer than they are.
     */
    fun compare(scored: List<Scored>): Compared? {
        val all = Running()
        for (one in scored.sortedBy { it.from }) all.add(one.base - one.score)
        return if (all.days == 0) null else Compared(all.mean, all.error, all.days)
    }

    /** The mean of differences that come one after the other, and its standard error, without keeping them. */
    private class Running {
        var days = 0
            private set
        private var first = 0.0
        private var last = 0.0
        private var sum = 0.0
        private var squares = 0.0
        private var pairs = 0.0

        // Taken from the first one on, so that differences that are all alike leave no rounding behind.
        private var from = 0.0

        fun add(difference: Double) {
            if (days == 0) from = difference
            val x = difference - from
            if (days == 0) first = x else pairs += last * x
            last = x
            sum += x
            squares += x * x
            days++
        }

        val mean get() = from + sum / days

        val error: Double? get() {
            if (days < 2) return null
            val m = sum / days
            val spread = (squares - days * m * m).coerceAtLeast(0.0)
            // As in Statements.weight, and never above 1, so that the error is never below the plain one.
            val r = if (spread > 0) (pairs - m * (2 * sum - first - last) + (days - 1) * m * m) / spread else 0.0
            val weight = ((1 - r) / (1 + r)).coerceIn(0.1, 1.0)
            return sqrt(spread / (days - 1) / (days * weight))
        }
    }
}
