package app.aniki.ui

import app.aniki.engine.Case
import app.aniki.engine.During
import app.aniki.engine.Register
import app.aniki.engine.Shape
import app.aniki.engine.find.Aside
import app.aniki.engine.find.Event
import app.aniki.engine.find.FoundCase
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Other
import app.aniki.engine.find.STANDS
import app.aniki.engine.find.Stand
import app.aniki.engine.find.What
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** What Aniki found, said in plain words: the sentence of a link, what it rests on, and what changed after an event. */
class LinkWords(private val register: Register, private val date: (Long) -> String, private val value: (Double, String) -> String) {

    /** The one sentence of a link: what goes with what, and after how long. */
    fun sentence(x: String, y: String, lag: Int, sign: Int): String {
        val both = night(x) == night(y)
        val highX = high(x)
        val yPhrase = if (sign == 1) high(y) else low(y)
        val said = when {
            lag == 0 -> when {
                both -> "$highX and $yPhrase mostly come together."
                night(x) -> "After $highX, the day mostly brings $yPhrase."
                sign == 1 -> "After ${high(y)}, the day mostly brings ${high(x)}."
                else -> "After ${high(y)}, the day mostly brings ${low(x)}."
            }
            lag == 1 -> when {
                !night(y) -> "The day after $highX mostly brings $yPhrase."
                night(x) -> "After $highX, the next night mostly brings $yPhrase."
                else -> "After a day with $highX, the next night mostly brings $yPhrase."
            }
            else -> {
                val days = if (lag == 3) "Three days" else "Two days"
                if (night(y)) "$days after $highX, the night mostly brings $yPhrase." else "$days after $highX, there is mostly $yPhrase."
            }
        }
        return said.replaceFirstChar { it.uppercase() }
    }

    /** The entry of the register that a found [case] comes from. One that asks for both directions has an id for each. */
    fun case(case: FoundCase): Case? = register.cases.firstOrNull { it.id == case.id.substringBefore('>') }

    /** The one sentence of a case: what there is on, after or before the days that it is about. */
    fun sentence(found: FoundCase): String {
        val case = case(found) ?: return found.title
        val phrase = if (found.sign == 1) high(found.outcome) else low(found.outcome)
        val mostly = "there ${if (several(phrase)) "are" else "is"} mostly $phrase"
        return when (case.shape) {
            Shape.AFTER -> "In the days after ${case.words}, $mostly."
            Shape.BEFORE -> "In the days before ${case.words}, $mostly."
            Shape.MATCHED -> when (case.lag) {
                0 -> "On ${case.words}, $mostly."
                1 -> if (night(found.outcome)) "After ${case.words}, the next night mostly brings $phrase." else "The day after ${case.words}, $mostly."
                else -> "${DAYS.getOrNull(case.lag) ?: "${case.lag}"} days after ${case.words}, $mostly."
            }
        }
    }

    /** The facts of a case, as those of a link. How strong it is counts only in the direction that the sentence names. */
    fun facts(case: FoundCase, asked: Int): List<Pair<String, String>> = listOfNotNull(
        "How sure" to "${percent(case.sure)}% sure" + if (case.state == Stand.TRIAL && case.sure >= STANDS) ", which isn't enough yet among ${questions(asked)}" else "",
        case.middle?.let { middle ->
            val far = case.sign * middle
            "How strong" to (if (far >= 0.8) "Strong" else if (far >= 0.4) "Modest" else "Weak")
        },
        "Rests on" to if (case.cases == 1) "1 time" else "${case.cases} times",
        "Asked since" to "Before Aniki looked, so all your days count",
        "What else could explain it" to "Chance, with ${100 - percent(case.believed)}%",
        "What would change it" to "Times on which it doesn't hold. Below 50% it counts as faded",
    )

    /** The facts of a link, as name and text, each only when it is there. */
    fun facts(link: FoundLink, asked: Int): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val percent = percent(link.sure)
        out += "How sure" to "$percent% sure" + if (waits(link)) ", which isn't enough yet among ${questions(asked)}" else ""
        link.size?.let { size ->
            val r = abs(size.r)
            val strong = when {
                r >= 0.40 -> "Strong"
                r >= 0.26 -> "Modest"
                else -> "Weak"
            }
            out += "How strong" to "$strong, it accounts for about ${max(1, (r * r * 100).roundToInt())}% of the day-to-day difference"
        }
        link.thirds?.let { thirds ->
            val unit = register.measure(link.y)?.unit.orEmpty()
            val lead = if (link.lag == 0) "With" else "After"
            out += "$lead ${high(link.x)}" to "${value(thirds.many, unit)} in the middle"
            out += "$lead ${low(link.x)}" to "${value(thirds.few, unit)} in the middle"
        }
        out += "Rests on" to (if (link.days == 1) "1 day" else "${link.days} days")
        when (link.origin) {
            Origin.ADVANCE -> out += "Asked since" to "Before Aniki looked, so all your days count"
            Origin.YOURS -> link.named?.let { out += "Asked since" to "You saved it on ${date(it)}" }
            Origin.SEARCH -> link.named?.let { out += "Asked since" to date(it) }
        }
        link.rival?.let { rival ->
            val text = when (rival.kind) {
                Other.CHANCE -> "Chance, with ${100 - percent(link.believed)}%"
                Other.THIRD -> rival.other?.let { "\"${register.measure(it)?.title ?: it}\", which goes with both" }
                Other.REVERSE -> "The other way round: the second may come first"
            }
            text?.let { out += "What else could explain it" to it }
        }
        for (condition in link.conditions) {
            if (condition.state != Stand.STANDS) continue
            val text = if (condition.z == WEEKEND) {
                if (condition.above) "on weekends" else "on weekdays"
            } else {
                val measure = register.measure(condition.z) ?: continue
                if (condition.above) "while there is ${measure.high}" else "while there is ${measure.low}"
            }
            out += "Stronger" to text
        }
        out += "What would change it" to "Days on which it doesn't hold. Below 50% it counts as faded"
        return out
    }

    /** How a link on trial stands so far, and whether the shared limit still holds it back. */
    fun soFar(link: FoundLink, asked: Int): String = soFar(link.state, link.sure, waits(link), asked)

    /** The same of a question about cases. All of these share the limit. */
    fun soFar(case: FoundCase, asked: Int): String = soFar(case.state, case.sure, case.sure >= STANDS, asked)

    private fun soFar(state: Stand, sure: Double, waits: Boolean, asked: Int): String = when {
        state != Stand.TRIAL -> ""
        waits -> "${percent(sure)}% so far, which isn't enough yet among ${questions(asked)}"
        else -> "${percent(sure)}% so far"
    }

    /** The title of an event that happened on a date. */
    fun title(event: Event): String = when (event.kind) {
        What.TRIP -> "After the trip from ${date(event.lastBefore + 1)} to ${date(event.firstAfter - 1)}"
        What.HOME -> "After you moved home around ${date(event.firstAfter)}"
        What.WORK -> "After your place of work changed around ${date(event.firstAfter)}"
    }

    /** One line for each measure that changed after the event, or that nothing changed. */
    fun lines(event: Event): List<String> {
        if (event.changed.isEmpty()) return listOf("Nothing was clearly different afterwards")
        return event.changed.map { change ->
            val name = register.measure(change.measure)?.title ?: change.measure
            val way = if (change.shift > 0) "higher than before" else "lower than before"
            val lasting = if (change.lasted) ", and it stayed so" else ", at first"
            val why = event.explained[change.measure]?.let { ", but there was $it at that time" }.orEmpty()
            "$name: $way$lasting$why"
        }
    }

    fun day(number: Long): String = date(number)

    /** What the tools say beside a finding, each with its title and the way to its page (S9). */
    fun more(aside: Aside): List<UseLine> = aside.told.filter { it.note != null }.sortedBy { it.tool }.map { told ->
        val tool = register.tools.firstOrNull { it.id == told.tool }
        UseLine(told.note!!.line, tool?.title, tool?.let { Page.tool(it.id) })
    }
    fun written(x: Double, unit: String): String = value(x, unit)

    /** How sure a link is, as its facts and its page say it. */
    fun sure(link: FoundLink): String = sure(link.sure)
    fun sure(sure: Double): String = "${percent(sure)}% sure"

    private fun night(id: String): Boolean =
        id == NIGHT_OUTSIDE || register.measure(id)?.ways?.firstOrNull()?.during == During.NIGHT

    private fun high(id: String): String = register.measure(id)?.high ?: id

    private fun low(id: String): String = register.measure(id)?.low ?: id

    private fun waits(link: FoundLink): Boolean = link.state == Stand.TRIAL && link.origin != Origin.SEARCH && link.sure >= STANDS

    private fun percent(sure: Double): Int = (sure * 100).roundToInt().coerceAtMost(99)

    private fun questions(asked: Int): String = if (asked == 1) "1 question" else "$asked questions"

    companion object {
        const val NOT_WHY = "It says what goes together, not why."

        private const val NIGHT_OUTSIDE = "night_outside"
        private const val WEEKEND = "weekend"
        private val SMALL = Regex(" (of|at|in|for|from|awake|done|outdoors) ?")
        private val DAYS = listOf("", "", "Two", "Three", "Four", "Five", "Six", "Seven")

        /** Whether a phrase like "many hours at work" speaks of several things: the word before the first small one ends in an s. */
        internal fun several(phrase: String): Boolean = phrase.split(SMALL)[0].let { it.endsWith("s") && !it.endsWith("ss") }
    }
}
