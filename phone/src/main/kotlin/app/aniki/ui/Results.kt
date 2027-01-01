package app.aniki.ui

import app.aniki.engine.Measure
import app.aniki.engine.Method
import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Standing
import app.aniki.engine.View
import app.aniki.engine.Way
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Puts what a method made into a sentence, a picture and a few named numbers. A method that brings no words of its own
 * gets them here by its computation, so an entry in the register is enough for a page that can be read (E6). [value]
 * writes a number in a unit.
 */
internal class Results(private val register: Register, private val value: (Double, String) -> String) {
    private fun measure(method: Method): Measure? = method.reads.firstOrNull()?.firstNotNullOfOrNull { register.measure(it) }

    /** Whether a result that ran found anything, or only found no difference or no phases. */
    fun found(method: Method, result: Result?): Boolean {
        if (result == null || result.standing != Standing.RUNS) return true
        val says = result.says
        return when (method.compute) {
            "week" -> (says["sure"] as? Number)?.toDouble()?.let { it >= CLEAR } ?: false
            "year" -> ((says["sure"] as? Number)?.toDouble()?.let { it >= CLEAR } ?: false) || says["drift"] is Number
            in PHASES -> says["phases"] != null
            else -> true
        }
    }

    /** What came out, or null when there is nothing yet. */
    fun sentence(method: Method, result: Result?, bare: Boolean = false): String? {
        val says = result?.takeIf { it.standing == Standing.RUNS }?.says ?: return null
        ((says["says"] as? String)?.let(method.sentences::get) ?: method.says)?.let { return filled(method, it, says) }
        if (method.sentences.isNotEmpty()) return null
        val unit = measure(method)?.unit.orEmpty()
        // Those that lay all days beside a study speak as if it were about today.
        (says["in_words"] as? String)?.let { return if (method.compute in BESIDE && (it.startsWith("You") || it.startsWith("At night"))) "Over all your days, ${it.replaceFirstChar(Char::lowercase)}." else "$it." }
        return when (method.compute) {
            "usual" -> usual(says, unit, measure(method)?.ways.orEmpty().let { it.isNotEmpty() && it.all(Way::entered) })
            "timing" -> timing(says)
            "day" -> day(method, says)
            "week" -> week(method, says, unit, bare)
            "year" -> year(method, says, unit, bare)
            in PHASES -> phases(method, says, unit)
            else -> (says["says"] as? String)?.let { "$it." }
        }
    }

    /** The sentence of an entry, with its values in the places of their names, or null when one is missing. */
    private fun filled(method: Method, sentence: String, says: Map<String, Any?>): String? {
        var whole = true
        val out = NAMED.replace(sentence) { found ->
            val name = found.groupValues[1]
            when (val value = says[name]) {
                is Number -> value(value.toDouble(), method.units[name].orEmpty()).trim()
                is String -> value
                else -> "".also { whole = false }
            }
        }
        return out.takeIf { whole }
    }

    /** What lasted far out, if anything did (P3). */
    fun lasts(result: Result?): String? = result?.says?.get("lasts") as? String

    private fun usual(says: Map<String, Any?>, unit: String, entered: Boolean): String? {
        val (middle, spread) = says.number("middle") to says.number("spread")
        if (middle == null || spread == null) return null
        // In a bell curve, half of the days lie so near.
        val near = far(spread * 2 / 3, unit)
        // A day without an entry is unknown, so what is usual is about the others alone.
        return "${if (entered) "On the days with an entry it is usually" else "Usually"} ${value(middle, unit)}" + if (spread > 0) ". Half of the days lie within $near of that." else "."
    }

    /** How far apart two values are: hours for times of the clock, and points of a scale without its ends. */
    private fun far(x: Double, unit: String) = value(x, if (unit == "clock") "hours" else if (unit.startsWith("of ") || unit.startsWith("on a scale")) "" else unit).trim()

    private fun timing(says: Map<String, Any?>): String? {
        val (middle, spread) = says.number("middle") to says.number("spread")
        if (middle == null || spread == null) return null
        return "Around ${value(middle, "clock")}. Two days in three lie within ${value(spread, "hours")} of that." +
            (says["nearest"] as? String)?.let { " That is nearest to the $it people of the study." }.orEmpty()
    }

    private fun day(method: Method, says: Map<String, Any?>): String? {
        val (full, empty) = says.number("fullest_from") to says.number("emptiest_from")
        if (full == null || empty == null) return null
        fun span(from: Double, hours: Int) = "between ${value(from, "clock")} and ${value((from + hours) % 24, "clock")}"
        val again = says.number("index")?.takeIf { method.with["kind"] == "sleep" }?.let { " At ${((it + 100) / 2).roundToInt()} of 100 moments you are asleep or awake as you were 24 hours before." }.orEmpty()
        return "Most of it lies ${span(full, 10)}, and least ${span(empty, 5)}.$again"
    }

    private fun week(method: Method, says: Map<String, Any?>, unit: String, bare: Boolean): String? {
        val apart = says.number("apart") ?: return null
        val sure = says.number("sure") ?: 0.0
        val clock = method.with["clock"] == true
        val size = value(abs(apart), if (clock) "hours" else unit)
        val (up, down) = if (clock) "later" to "earlier" else "more" to "less"
        val ends = if (clock) "Latest on ${says["highest"]}s, earliest on ${says["lowest"]}s." else "Most on ${says["highest"]}s, least on ${says["lowest"]}s."
        val certain = if (bare) "" else ", ${percent(sure)} sure"
        return if (sure < CLEAR) "Saturdays and Sundays are not clearly different from the other days."
        else "$ends On Saturdays and Sundays it is $size ${if (apart > 0) up else down} than on the other days$certain."
    }

    private fun year(method: Method, says: Map<String, Any?>, unit: String, bare: Boolean): String? {
        val swing = says.number("swing") ?: return null
        val sure = says.number("sure") ?: 0.0
        val clock = method.with["clock"] == true
        fun size(x: Double) = value(abs(x), if (clock) "hours" else unit)
        val drift = says.number("drift")?.let { " From year to year it goes ${if (it > 0) (if (clock) "later" else "up") else if (clock) "earlier" else "down"} by ${size(it)}." }.orEmpty()
        val certain = if (method.view == View.NONE || bare) "" else ", ${percent(sure)} sure"
        return (if (sure < CLEAR) "The seasons make no clear difference." else "${if (clock) "Latest" else "Most"} in ${says["highest"]}, ${if (clock) "earliest" else "least"} in ${says["lowest"]}, and ${size(swing)} apart$certain.") + drift
    }

    /** Whether there are phases, and in which of them its owner is. */
    fun phases(method: Method, says: Map<String, Any?>, unit: String = measure(method)?.unit.orEmpty()): String? {
        val told = (says["says"] as? String ?: return null).substringAfter(": ").replaceFirstChar { it.uppercase() }
        val (count, now) = says.number("phases")?.toInt() to says.number("now")?.toInt()
        if (count == null || now == null) return "No phases that last. $told."
        // They are in the order of the first measure, the lowest first.
        val middle = ((says["middles"] as? List<*>)?.getOrNull(now - 1) as? List<*>)?.firstOrNull() as? Number
        val name = measure(method)?.title.orEmpty()
        val here = middle?.let { ". In this one, \"$name\" is usually ${value(it.toDouble(), unit)}" }.orEmpty()
        val since = says.number("now_for_days")?.toInt()?.let { if (it == 1) ", since today" else ", for $it days now" }.orEmpty()
        val lasts = says.number("now_usually_lasts")?.let { " It usually lasts about ${it.roundToInt().coerceAtLeast(1).let { n -> if (n == 1) "1 day" else "$n days" }}." }.orEmpty()
        return "There are $count phases that last. You are in ${if (now == 1) "the lowest" else if (now == count) "the highest" else "the middle one"}$since$here.$lasts"
    }

    /** The hours of a day or the days of a week beside each other. */
    fun picture(method: Method, result: Result?): Columns? {
        val says = result?.says ?: return null
        fun some(name: String) = (says[name] as? List<*>)?.map { (it as? Number)?.toDouble() }
        some("hours")?.takeIf { it.size == 24 }?.let { all ->
            val most = all.maxOf { it ?: 0.0 }.takeIf { it > 0 } ?: return null
            return Columns("Hour by hour", all.map { v -> v?.let { it / most } }, listOf(0, 6, 12, 18).map { it to value(it.toDouble(), "clock") }, "How much of each hour it takes, on average")
        }
        // Hours of the clock have no zero to stand on.
        some("weekdays")?.takeIf { it.size == 7 && method.with["clock"] != true }?.let { all ->
            val most = all.maxOf { it ?: 0.0 }.takeIf { it > 0 && all.none { v -> v != null && v < 0 } } ?: return null
            val unit = measure(method)?.unit.orEmpty()
            return Columns("Monday to Sunday", all.map { v -> v?.let { it / most } }, DAYS.withIndex().map { it.index to it.value }, "What is usual on each day, from ${value(all.filterNotNull().min(), unit)} to ${value(most, unit)}", meant = all.indexOf(most).takeIf { (says.number("sure") ?: 0.0) >= CLEAR })
        }
        return null
    }

    /** The numbers behind the sentence, by names that can be read. What only the engine needs is left out. */
    fun numbers(method: Method, result: Result?, plain: (Any?) -> String?): List<Pair<String, String>> {
        val unit = measure(method)?.unit.orEmpty()
        return result?.says.orEmpty().entries.filter { it.key !in INNER && !(it.key == "says" && method.sentences.isNotEmpty()) && !(method.view == View.NONE && (it.key in STATED || it.key.endsWith("_sure"))) }.mapNotNull { (name, value) ->
            val said = when {
                value !is Number -> plain(value)
                name == "middle" -> value(value.toDouble(), unit)
                name == "spread" -> far(value.toDouble(), unit)
                name in SHARES || name.endsWith("_sure") -> percent(value.toDouble())
                else -> plain(value)
            }
            said?.let { (NAMES[name] ?: name.replace('_', ' ').replaceFirstChar { c -> c.uppercase() }) to it }
        }
    }

    private fun Map<String, Any?>.number(name: String) = (this[name] as? Number)?.toDouble()
    private fun percent(x: Double) = "${(x * 100).roundToInt()}%"

    companion object {
        /** Those that lay the mean of all days beside a study. */
        private val BESIDE = setOf("against", "among")

        /** The computations that look for phases. */
        val PHASES = setOf("phases", "phases_of")

        /** Below this, two kinds of days aren't called different. The portrait calls the same "fairly sure". */
        private const val CLEAR = 0.7
        private val NAMED = Regex("\\{([a-z][a-z0-9_]*)\\}")
        private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

        /** They stand in the sentence, or they are for the score that the portrait shows. */
        private val INNER = setOf("in_words", "lasts", "side", "nearest", "fullest_from", "emptiest_from", "index", "highest", "lowest", "apart", "swing", "drift", "score", "scored", "rests", "phases", "now", "now_for_days", "now_usually_lasts", "spreads_from_chance", "of_days", "tomorrow_is")
        private val SHARES = setOf("sure", "share")

        /** A method that only tells what was seen shows no certainty, score or rival (E29). */
        private val STATED = setOf("sure", "score", "scored", "rival")

        /** What a method expects of later days: for one whose view is none, nothing (E29). */
        fun expects(method: Method): String = if (method.view == View.NONE) "Nothing. This is something seen, and too slow for a week to show it wrong." else method.expects
        private val NAMES = mapOf(
            "says" to "It says", "sure" to "How sure", "share" to "Days that were so", "rival" to "What else it could be", "rival_sure" to "How likely that is", "change" to "Days in a row that would change it",
            "middle" to "In the middle", "spread" to "How far the days spread", "days" to "Days it rests on", "weeks" to "Weeks it rests on", "years" to "Years it rests on", "yours" to "Your number", "low" to "Theirs, from", "high" to "Theirs, to",
            "days_below" to "Days below theirs", "days_above" to "Days above theirs", "others" to "Theirs", "lower_in_100" to "Of 100, how many lie lower",
            "stability" to "How alike the days are, from 0 to 1", "variability" to "How broken up a day is, from 0 to 2", "amplitude" to "How far the full hours stand out, from 0 to 1", "now_sure" to "How sure the phase is",
            "evenness" to "How evenly it is spread, from 0 to 1", "before" to "Usual before", "late" to "Usual of late",
        )
    }
}
