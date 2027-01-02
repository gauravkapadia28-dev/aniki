package app.aniki.engine

import app.aniki.core.Json
import app.aniki.engine.find.Around
import app.aniki.engine.find.Asked
import app.aniki.engine.find.Beside
import app.aniki.engine.find.Note
import app.aniki.engine.find.Question
import app.aniki.engine.find.Subject
import app.aniki.engine.kit.whatToHold
import kotlin.math.abs

/** That [from] may bring about [to], each a group of measures or one of [Causes.DAYS]. [origin] is a source, or the words "by reason". [lag] is set where a question says how many days later, and [nights] whether each of its two is measured in the night. */
class Arrow(val from: String, val to: String, val origin: String, val lag: Int? = null, internal val nights: Pair<Boolean, Boolean>? = null)

/** Something on the day [back] days before that of the outcome: a measure, or one of [Causes.DAYS]. */
data class Held(val what: String, val back: Int)

/**
 * What to [hold] still when one number is laid beside another, and what may [never] be held still, because the first brings it about. [missing] should be
 * held still too, but nothing of its kind is recorded: these are the measures that would do. Where one of the two isn't on the map, [known] is false, and only the least is held still.
 */
class Hold(val known: Boolean, val hold: List<Held>, val never: List<Held> = emptyList(), val missing: List<String> = emptyList())

/**
 * The map of what may bring about what (84.11). It says what has to be held still when two numbers are compared, and is never shown as a finding. Its arrows
 * go between groups of measures and are written by hand, in `register/causes.json`, before any day is looked at. What was asked beforehand counts as well.
 */
class Causes(written: String, register: Register, asked: List<Question> = emptyList()) {
    private val all = Json.fields(written)

    @Suppress("UNCHECKED_CAST")
    private val groups = all["groups"] as Map<String, String>
    private val byHand = (all["arrows"] as List<*>).map { one -> (one as Map<*, *>).let { Arrow(it["from"] as String, it["to"] as String, it["origin"] as String) } }

    /** What is on the map. A measure that only a question names is not on it by that. */
    private val named = byHand.flatMapTo(HashSet()) { listOf(it.from, it.to) }
    private val measures = register.measures.associateBy { it.id }

    /** A group as it is at one time of the day. What is measured in the night belongs to the date of the morning after it, so it comes before the day. */
    private data class Part(val group: String, val night: Boolean)

    /** A part on a date, counted from that of the outcome, which is 0. */
    private data class Node(val part: Part, val date: Int) {
        val half get() = 2 * date + if (part.night) 0 else 1
    }

    private val parts: Map<Part, List<Measure>> = register.measures.mapNotNull { m -> part(m)?.let { it to m } }.groupBy({ it.first }, { it.second }) + (Part(DAY_KIND, false) to emptyList())

    /** The questions that the map can't take in, because they would close a circle within one day, go back in time, or say that something brings about the weather. */
    val refused: List<Question>
    val arrows: List<Arrow>

    init {
        for (arrow in byHand) {
            require(arrow.origin.isNotBlank()) { "the arrow from ${arrow.from} to ${arrow.to} has no source" }
            require(arrow.to !in OUTWARD) { "nothing brings about ${arrow.to}" }
        }
        circle(byHand)?.let { throw IllegalArgumentException("within one day it goes round in a circle: ${it.joinToString(", ")}") }
        val taken = ArrayList(byHand)
        refused = asked.filter { link ->
            val from = measures[link.x]?.let(::part) ?: return@filter false
            val to = measures[link.y]?.let(::part) ?: return@filter false
            if (from.group == to.group) return@filter false
            val arrow = Arrow(from.group, to.group, link.origin, link.lag, from.night to to.night)
            (to.group in OUTWARD || steps(arrow, -arrow.lag!!..0).isEmpty() || circle(taken + arrow) != null).also { if (!it) taken += arrow }
        }
        arrows = taken
    }

    /** The group of a [measure], or null if the map has none for it. */
    fun group(measure: String): String? = measures[measure]?.let { m -> (groups[m.id] ?: groups[m.family] ?: m.family).takeIf { it in named } }

    private fun part(m: Measure): Part? = group(m.id)?.let { Part(it, it == SLEEP || m.id.startsWith("night_") || m.ways.all { way -> way.during == During.NIGHT }) }

    /** Where an [arrow] goes on the dates in [span]: within a day where time allows it, and otherwise from one day to the next. */
    private fun steps(arrow: Arrow, span: IntRange): List<Pair<Node, Node>> = parts.keys.filter { it.group == arrow.from && (arrow.nights == null || it.night == arrow.nights.first) }.flatMap { from ->
        parts.keys.filter { it.group == arrow.to && (arrow.nights == null || it.night == arrow.nights.second) }.flatMap { to ->
            // Of two that lead to each other, such as sleep and a look at the phone in the night, sleep goes on to the next one.
            val waits = from.group == SLEEP && byHand.any { it.from == to.group && it.to == SLEEP }
            val later = arrow.lag ?: if (to.night && (!from.night || waits)) 1 else 0
            span.filter { it - later in span }.map { Node(from, it - later) to Node(to, it) }.filter { (a, b) -> a.half <= b.half }
        }
    }

    private fun circle(arrows: List<Arrow>): List<String>? {
        val steps = arrows.flatMap { steps(it, 0..0) }
        fun walk(at: Node, way: List<Node>): List<Node>? = if (at in way) way.drop(way.indexOf(at)) + at else steps.filter { it.first == at }.firstNotNullOfOrNull { walk(it.second, way + at) }
        return steps.map { it.first }.distinct().firstNotNullOfOrNull { walk(it, emptyList()) }?.map { it.part.group }
    }

    /**
     * What to hold still to see what [x] does to [y] after [lag] days. Two numbers of the same date can come in any order: the one that leads to the other
     * counts as the first. [recorded] says which measures have any days, and whether any day has a kind.
     */
    fun hold(x: String, y: String, lag: Int, recorded: (String) -> Boolean = { true }): Hold {
        fun always(y: String) = listOf(Held(WEEKDAY, 0), Held(SEASON, 0), Held(y, 1))
        val (from, to) = listOf(x, y).map { id -> measures[id]?.let(::part) ?: return Hold(false, always(y)) }
        // What leads to the first of the two can lie a day before it, or as long as a question says.
        val span = -(lag + maxOf(1, arrows.maxOf { it.lag ?: 0 }))..0
        val steps = arrows.flatMap { steps(it, span) }
        fun leads(from: Node, to: Node): Boolean {
            val seen = linkedSetOf(from)
            do { val before = seen.size; seen += steps.filter { it.first in seen }.map { it.second } } while (seen.size > before)
            return to in seen
        }
        val a = Node(from, -lag)
        val b = Node(to, 0)
        if (lag == 0 && a != b && (b.half < a.half || !leads(a, b) && leads(b, a))) return hold(y, x, 0, recorded)
        val nodes = (steps.flatMap { it.toList() } + a + b).associateBy { it.toString() }
        val says = whatToHold(steps.map { (c, e) -> "$c" to "$e" }, "$a", "$b")
        // A number of the same family in the same hours rests partly on the same readings, and would take away what is looked for.
        fun isBeside(node: Node, m: Measure) = listOf(a to x, b to y).any { (at, id) -> abs(at.half - node.half) <= 1 && measures.getValue(id).family == m.family }
        fun of(node: Node) = parts[node.part].orEmpty().filterNot { isBeside(node, it) }.map { Held(it.id, -node.date) }.ifEmpty { if (node.part.group == DAY_KIND) listOf(Held(DAY_KIND, -node.date)) else emptyList() }
        val hold = says.hold.map { of(nodes.getValue(it)) }
        return Hold(
            true, (always(y) + hold.flatten().filter { recorded(it.what) }).distinct(), says.never.flatMap { of(nodes.getValue(it)) }.filter { it !in always(y) },
            hold.filter { some -> some.none { recorded(it.what) } }.flatten().map { it.what }.distinct(),
        )
    }

    /** The line that tells what was held still (S9). */
    fun line(hold: Hold): String = "Held still: " + hold.hold.map { NAMES[it.what] ?: measures[it.what]?.title ?: it.what }.distinct().joinToString(", ") + "."

    companion object {
        const val WEEKDAY = "weekday"
        const val SEASON = "season"
        const val DAY_KIND = "day_kind"

        /** What belongs to a day and is no measure. */
        val DAYS = listOf(WEEKDAY, SEASON, DAY_KIND)
        private const val SLEEP = "sleep"
        private val NAMES = mapOf(WEEKDAY to "weekday", SEASON to "season", DAY_KIND to "kind of day")

        /** These have arrows out and none in. */
        private val OUTWARD = setOf("weather", WEEKDAY, SEASON)

        val own: Causes by lazy { Causes(checkNotNull(Causes::class.java.getResource("/register/causes.json")).readText(), Register.own, Asked.own + Register.own.questions.map { Question(it.x, it.y, it.lag, it.sign, it.origin) }) }
    }
}

/** A finding about something that the map doesn't know is never shown as quite sure, because nobody can say what else plays a part (97.16). */
object OffTheMap : Beside {
    override val id = "what_to_hold_still"
    override val after = 0.6
    private val known by lazy { Register.own.measures.mapTo(HashSet()) { it.id } }

    override fun of(subject: Subject, around: Around): Note? =
        if (listOfNotNull(subject.x, subject.y).any { it in known && Causes.own.group(it) == null }) Note("What else plays a part here isn't on the map.", most = 0.8) else null
}
