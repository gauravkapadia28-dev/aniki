package app.aniki.engine

import app.aniki.core.Json
import app.aniki.engine.find.OUTLOOK
import app.aniki.engine.kit.logScore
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
    val key get() = listOf(method, version, choice, measure, below != null, above != null, mark)

    internal val known get() = fields.keys.all { it in NAMES } && choice?.let(Chances::plain) in Forecasts.CHOICES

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
    val measure: String = "",
    /** The limits of a yes or no. A range has none. */ val below: Double? = null, val above: Double? = null,
    /** How likely a yes was said to be, and what came: 1, 0, or a half for a week with as many days on one side as on the other. */ val yes: Double? = null, val came: Double? = null,
) {
    /** How a yes or no fared by the other score, which punishes being surely wrong (95.4). It is only ever shown, and never decides who leads. */
    val log: Double? get() = if (yes == null || came == null) null else came * logScore(yes, true) + (1 - came) * logScore(yes, false)

    /** What the forecast was about. Two scores can only be held against each other where this is the same. */
    val question get() = Question(side, view, measure, below, above)
    val rival get() = Rival(method, version, choice)
}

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

    /** The last days, as many as did best of late (E33). */
    const val STRETCH = "stretch"

    /** The last 28 days that a method could use. */
    const val LAST28 = "last28"
    val CHOICES = setOf(ALL, PHASE, LIKE, STRETCH, LAST28)

    /** Methods that speak of every measure, so the register has no entry for them. */
    internal val OWN = setOf("outlook", "tonight")

    /** The computations whose ranges say what is usual. */
    val USUALS = setOf("usual", "usual_week")

    /** The usual day or week that a row carries with it, where no method has written it. */
    internal val USUAL = Rival("usual", 0, ALL)

    /** So many scored forecasts, before another method, version or choice of days can lead (E36). */
    const val DAYS_TO_LEAD = 28

    /** The computations whose results have a form that can be scored. */
    val FORMS = setOf("tendency", "trend", "usual")

    private const val DATES = 7

    /** The entries of so many nights and views are remembered while rows are looked for that were written twice. */
    private const val NIGHTS = 64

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
    internal fun counts(method: Method, day: Long): Boolean = when (method.with["on"]) {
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
    fun score(entries: Iterable<NightForecasts>, register: Register, figures: (Side, String) -> List<Figure>, finished: (Side, Long) -> Boolean): List<Scored> =
        ArrayList<Scored>().also { out -> told(entries, register, figures, finished) { _, _, _, scored -> scored?.let(out::add) } }

    /**
     * All rows that were written about one question, in their order. There can be a million in five years, and a phone gives an app little
     * memory, so each is a few numbers here: which of the [rivals] wrote it, for which date, as which of all rows by [order], and how it and its base fared, or NaN.
     */
    private class Rows {
        val rivals = ArrayList<Rival>()
        private val places = HashMap<Rival, Int>()
        private var who = IntArray(16)
        private var dates = LongArray(16)
        private var order = IntArray(16)
        private var scores = DoubleArray(32)
        var size = 0
            private set

        fun add(rival: Rival, date: Long, at: Int, scored: Scored?) {
            if (size == who.size) {
                val more = size + size / 2
                who = who.copyOf(more)
                dates = dates.copyOf(more)
                order = order.copyOf(more)
                scores = scores.copyOf(2 * more)
            }
            who[size] = places.getOrPut(rival) { rivals.add(rival); rivals.size - 1 }
            dates[size] = date
            order[size] = at
            scores[2 * size] = scored?.score ?: Double.NaN
            scores[2 * size + 1] = scored?.base ?: Double.NaN
            size++
        }

        fun rival(i: Int) = rivals[who[i]]
        fun date(i: Int) = dates[i]
        fun order(i: Int) = order[i]
        fun score(i: Int) = scores[2 * i].takeIf { !it.isNaN() }
        fun base(i: Int) = scores[2 * i + 1].takeIf { !it.isNaN() }
    }

    /** Hands each row to [take], with how it fared if its dates have come. */
    private fun told(entries: Iterable<NightForecasts>, register: Register, figures: (Side, String) -> List<Figure>, finished: (Side, Long) -> Boolean, take: (Question, Rival, Long, Scored?) -> Unit) {
        // Two entries for the same date are written within a night or two.
        val seen = object : LinkedHashMap<String, HashSet<String>>() {
            override fun removeEldestEntry(eldest: Map.Entry<String, HashSet<String>>) = size > NIGHTS
        }
        val byDay = HashMap<Pair<Side, String>, Map<Long, Figure>>()
        for (entry in entries) {
            val side = Side.entries.firstOrNull { it.name.lowercase() == entry.side }
            val there = seen.getOrPut("${entry.side} ${entry.view} ${entry.from}") { HashSet() }
            val rows = entry.all.filter { there.add(it.key.joinToString(" ")) }
            val view = listOf(DAY, WEEK, TODAY).firstOrNull { it == entry.view }
            if (side == null || view == null || entry.to - entry.from !in 0 until DATES) continue
            val over = (entry.from..entry.to).all { finished(side, it) }
            for (row in rows) {
                val method = row.method?.let { id -> row.version?.let { register.method(id, it) } ?: register.method(id) }
                val name = method?.id ?: row.method?.takeIf { it in OWN } ?: continue
                val measure = row.measure?.let(register::measure)?.id ?: continue
                if (!row.known) continue
                val rival = Rival(name, row.version ?: continue, row.choice!!)
                // A trend asks about what was usual on its own days, so two choices of days can ask different things.
                val scored = if (!over) null else scored(row, method, side, view, entry) { byDay.getOrPut(side to measure) { figures(side, measure).filter { it.valid }.associateBy { it.day } } }
                take(Question(side, view, measure, row.below, row.above), rival, entry.from, scored)
            }
        }
    }

    private fun scored(row: Forecast, method: Method?, side: Side, view: String, entry: NightForecasts, figures: () -> Map<Long, Figure>): Scored? {
        val all = figures()
        val came = (entry.from..entry.to).filter { method == null || counts(method, it) }.mapNotNull { all[it]?.value }
        if (came.isEmpty()) return null
        val trend = method?.compute == "trend"
        val (score, base) = fared(row, trend, came) ?: return null
        return Scored(side, view, entry.from, row.method!!, row.version!!, row.choice!!, score, base, row.measure!!, row.below, row.above, row.yes, row.yes?.let { outcome(row, trend, came) })
    }

    /**
     * Who leads each question that was answered (E35, E36), see [Contest]. Of the rows, in the order in which they were written, those of
     * every version take part that can still be run. So a new version leads only once it has done better than the one before it (E34). The forecasts of [OWN] carry the usual one
     * with them, and that one is a rival as well. Of the forecasts that were played ahead, the dates that were [looked] at don't count, by version of
     * the analysis and view, where there are enough others.
     */
    fun contests(
        entries: Iterable<NightForecasts>, register: Register, figures: (Side, String) -> List<Figure>, finished: (Side, Long) -> Boolean, looked: (Side, String) -> Set<Long> = { _, _ -> emptySet() },
        /** Gets what each question was decided from. */ rows: (Question, List<Contest.Row>) -> Unit = { _, _ -> }, /** Gets each that was scored. */ each: (Scored) -> Unit = {},
    ): Contests = led(register, looked, rows) { take -> told(entries, register, figures, finished) { question, rival, from, scored -> scored?.let(each); take(question, rival, from, scored) } }

    /** The same from scores alone. */
    fun contests(scored: List<Scored>, register: Register): Contests = led(register, { _, _ -> emptySet() }, { _, _ -> }) { take -> for (it in scored) take(it.question, it.rival, it.from, it) }

    private fun led(register: Register, looked: (Side, String) -> Set<Long>, hand: (Question, List<Contest.Row>) -> Unit, all: ((Question, Rival, Long, Scored?) -> Unit) -> Unit): Contests {
        val runs = (register.methods + register.rivals).toSet()
        val kept = LinkedHashMap<Question, Rows>()
        val newest = HashMap<String, Int>()
        var count = 0
        all { question, rival, from, scored ->
            val at = count++
            val own = rival.method in OWN
            if (own) newest.merge(rival.method, rival.version, ::maxOf)
            if (own || register.method(rival.method, rival.version) in runs) kept.getOrPut(question) { Rows() }.add(rival, from, at, scored)
        }
        // Of what no method of the register writes, only the newest version can be run.
        fun Rows.which(also: (Int) -> Boolean = { true }) = (0 until size).filter { i -> rival(i).let { it.method !in OWN || it.version == newest[it.method] } && also(i) }
        fun Rows.own(i: Int) = rival(i).method in OWN
        fun Rows.row(i: Int) = Contest.Row(rival(i), date(i), 2L * order(i), score(i))
        val seen = HashMap<Pair<Side, String>, Set<Long>>()
        fun usual(rival: Rival) = rival == USUAL || register.method(rival.method, rival.version)?.compute in USUALS
        val outcomes = kept.mapNotNull { (question, rows) ->
            val dates = if (rows.rivals.none { it.method == OUTLOOK }) emptySet() else seen.getOrPut(question.side to question.view) { looked(question.side, question.view) }
            val fresh = rows.which { rows.rival(it).method == OUTLOOK && rows.score(it) != null && rows.date(it) !in dates }.distinctBy(rows::date).size >= DAYS_TO_LEAD
            val some = rows.which { !fresh || rows.date(it) !in dates }
            // The usual one comes second, so that a method that has written one for the same night goes before it.
            val told = some.map { rows.row(it) } + some.filter { rows.own(it) }.map { Contest.Row(USUAL, rows.date(it), 2L * rows.order(it) + 1, rows.base(it)) }
            hand(question, told)
            Contest.of(told, usual = ::usual)?.let { question to it }
        }.toMap()

        // What a method was asked last in the view that it is shown in decides about its days. An old version is only shown where it leads.
        val versions = HashMap<Pair<Side, String>, Int>()
        val choices = HashMap<Pair<Side, String>, String>()
        val asking = HashMap<Pair<Side, String>, ArrayList<Question>>()
        for ((question, rows) in kept) for (id in rows.rivals.mapTo(LinkedHashSet()) { it.method }) asking.getOrPut(question.side to id) { ArrayList() } += question
        for ((key, questions) in asking) {
            val present = register.method(key.second) ?: continue
            fun last(only: Boolean) = questions.filter { it.view == present.view.name.lowercase() }.mapNotNull { q ->
                val rows = kept.getValue(q)
                rows.which { i -> rows.rival(i).let { it.method == key.second && (!only || it.version == present.version) } }.maxWithOrNull(compareBy(rows::date, rows::order))?.let { Triple(rows.date(it), rows.order(it), q) }
            }.maxWithOrNull(compareBy({ it.first }, { it.second }))?.third
            val asked = last(only = true) ?: last(only = false) ?: continue
            val outcome = outcomes[asked] ?: continue
            val leading = outcome.leader.takeIf { it.method == key.second }
            if (leading != null && leading.version != present.version) versions[key] = leading.version
            val rows = kept.getValue(asked)
            val some = rows.which { i -> rows.rival(i).let { it.method == key.second && it.version == (leading?.version ?: present.version) } }
            // All days lead until another choice has earned it, so where they said nothing there is nothing to be better than.
            if (some.all { rows.rival(it).choice == ALL } || some.none { rows.rival(it).choice == ALL }) continue
            val own = if (leading != null && outcome.changes.isNotEmpty()) outcome else Contest.of(some.map { rows.row(it) }) { true }
            // A trend's limit moves, so all days can seem silent where they only ask about another one by now. Who stands in for them has earned nothing.
            own?.changes?.lastOrNull()?.takeIf { it.days >= DAYS_TO_LEAD }?.to?.choice?.let(Chances::plain)?.takeIf { it != ALL }?.let { choices[key] = it }
        }
        return Contests(outcomes, choices, versions)
    }

    /**
     * Who leads each question, and with which choice of days each method is shown, where that isn't all of them. Where a method leads
     * that is the choice with which it does. Else its own choices are held against each other alone: that another method is better still says nothing about them.
     * [versions] has the old version of each method for which one leads.
     */
    class Contests(val outcomes: Map<Question, Contest.Outcome>, val choices: Map<Pair<Side, String>, String>, val versions: Map<Pair<Side, String>, Int> = emptyMap())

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
                val outcome = outcome(row, trend, came)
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

    private fun outcome(row: Forecast, trend: Boolean, came: List<Double>) = most(came.sumOf { yes(it, row.below, row.above, trend) } / came.size)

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
