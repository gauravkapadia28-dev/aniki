package app.aniki.ui

import android.text.format.DateFormat
import android.text.format.DateUtils
import app.aniki.Aniki
import app.aniki.core.Checks
import app.aniki.core.Streams
import app.aniki.engine.During
import app.aniki.engine.Figure
import app.aniki.engine.Kind
import app.aniki.engine.Known
import app.aniki.engine.Mark
import app.aniki.engine.Measure
import app.aniki.engine.Method
import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Rows
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.engine.Statement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.SimpleTimeZone
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A method with how it stands, what came of it in words, as a picture and in numbers, and what it rests on. */
class MethodStory(val title: String, val question: String, val state: String, val words: String?, val lasts: String?, val picture: Columns?, val says: List<Pair<String, String>>, val rests: List<Hit>, val about: List<Pair<String, String>>, val part: LifePart? = null)

/** What is known of a measure: its sources in the order in which they are trusted, the last days, and what the tools say of it. */
class MeasureStory(val title: String, val about: String, val ways: List<Pair<String, String>>, val days: List<Hit>, val more: List<UseLine> = emptyList())

/** A tool, the question that it answers, and what it goes by. */
class ToolStory(val title: String, val question: String, val rests: List<UseLine>)

/** One number of one day, and the entries of its source on that day. */
class FigureStory(val title: String, val facts: List<Pair<String, String>>, val entries: List<Hit>)

/** Tells of the figures and of what the methods of the register made of them, for one version. *Now*, *Portrait* and the question bar take what they show from here. */
class Worked(private val app: Aniki, private val story: Story, private val register: Register = Register.own.on(story.side)) {
    val side: Side get() = story.side
    private val made get() = app.made.of(side)
    private val told = Results(register) { x, unit -> value(x, unit) }

    /** What a method can look at, for whoever wants to work something out on the spot. */
    val known: Known get() = app.made.known(side)

    suspend fun results(): Map<String, Result> = withContext(Dispatchers.IO) { made.results() }

    /** The figures of a date, by their measure. */
    suspend fun figures(date: Long): Map<String, Figure> = withContext(Dispatchers.IO) { made.figures(date).associateBy { it.measure } }

    /** Every method, chapter by chapter, with how it stands (E6). */
    suspend fun methods(): List<Hits> = withContext(Dispatchers.IO) {
        val results = made.results()
        Register.CHAPTERS.map { (chapter, title) -> Hits(title, register.methods.filter { it.chapter == chapter }.map { Hit(Page.method(it.id), it.title, listOfNotNull(state(results[it.id]), told.sentence(it, results[it.id])).joinToString(". ")) }) }.filter { it.some.isNotEmpty() }
    }

    suspend fun method(id: String): MethodStory? = withContext(Dispatchers.IO) {
        val method = register.method(id) ?: return@withContext null
        val result = made.results()[id]
        MethodStory(
            method.title, method.question, state(result), told.sentence(method, result), told.lasts(result), told.picture(method, result), told.numbers(method, result, ::plain),
            method.reads.flatten().mapNotNull { register.measure(it) }.map { m -> Hit(Page.measure(m.id), m.title, used(m, result)) }, about(method, result), LifePart.of(method.chapter),
        )
    }

    /** T8 and E7: which method, in which version, over which days, by which yardstick. */
    private fun about(method: Method, result: Result?): List<Pair<String, String>> = listOfNotNull(
        result?.from?.let { from -> "Days" to story.dates(from, checkNotNull(result.to)) },
        (result?.says?.get("of_days") as? String)?.let { "Which days" to it },
        "Needs" to "${method.days} days", "Comes from" to method.origin,
        method.yardstick?.let { "Compared with" to "${it.people} (${it.year})" }, method.yardstick?.let { "Read in" to "${it.source}. There: ${it.stands}" },
        "What it expects" to Results.expects(method), "Version" to "${result?.version ?: method.version}",
    )

    fun tool(id: String): ToolStory? = register.tools.firstOrNull { it.id == id }?.let { tool ->
        ToolStory(
            tool.title, tool.question ?: "It looks closer at what was found.",
            tool.of.map { of ->
                val name = of.substringAfter(':')
                val measure = register.measure(name)
                when {
                    name == "*" -> UseLine("All your numbers", null, null)
                    measure != null && !of.startsWith("rows:") -> UseLine(measure.title, null, Page.measure(name))
                    else -> UseLine(Rows.title(name), null, if (Rows.isStream(name)) Page.uses(name) else null)
                }
            }.distinctBy { it.title },
        )
    }

    private fun used(measure: Measure, result: Result?): String {
        val ways = result?.used?.get(measure.id) ?: return "Not used so far"
        return ways.entries.sortedByDescending { it.value }.joinToString(", ") { (way, n) -> "${if (n == 1) "1 day" else "$n days"} from ${measure.way(way)?.title ?: way}" }.replaceFirstChar { it.uppercase() }
    }

    fun state(result: Result?): String = when (result?.standing) {
        null -> "Not worked out yet. That happens while the phone is on the charger."
        Standing.RUNS -> "Worked out"
        Standing.WAITS -> if (result.more == 1) "Waits for one more day" else if (result.more < LONG) "Waits for ${result.more} more days" else "Waits for about ${(result.more / 365.25).roundToInt()} more years"
        Standing.LACKS -> "Waits for a source. Nothing tells ${result.lacks.joinToString(" or ") { "\"${register.measure(it)?.title ?: it}\"" }} yet"
        Standing.BROKE -> "It didn't work: ${result.trouble}"
    }

    suspend fun measure(id: String): MeasureStory? = withContext(Dispatchers.IO) {
        val measure = register.measure(id) ?: return@withContext null
        val last = made.dates()?.last
        val days = if (last == null) emptyList() else made.figures(id, last - DAYS, last).reversed()
        MeasureStory(
            measure.title, if (measure.derived) "A number for each day, made of other numbers." else "A number for each day, from the first of its sources that saw enough of it.",
            measure.ways.mapIndexed { i, w -> (if (i == 0) "First" else "Or else") to if (measure.derived) w.title else "${w.title}, if it saw ${percent(w.least)} of ${part(w.during)}" } +
                listOfNotNull(if (measure.derived) "Made of" to measure.ways.flatMap { it.of }.distinct().joinToString(", ") { register.measure(it)?.title ?: Rows.title(it.substringAfter(':')) } else null),
            days.map { f -> Hit(Page.figure(id, f.day), date(f.day), "${value(f, measure)}${notes(f, measure).let { if (it.isEmpty()) "" else ", ${it.joinToString(", ")}" }}") },
            made.about(id).map { (by, line) -> register.tools.firstOrNull { it.id == by }.let { UseLine(line, it?.title, it?.let { tool -> Page.tool(tool.id) }) } },
        )
    }

    suspend fun figure(id: String, day: Long): FigureStory? = withContext(Dispatchers.IO) {
        val measure = register.measure(id) ?: return@withContext null
        val figure = made.figures(id, day, day).firstOrNull() ?: return@withContext null
        val span = made.day(day)?.takeIf { it.number == day }
        val way = measure.way(figure.way)
        // The night of a day lies before it.
        val from = span?.let { if (way?.during == During.NIGHT || way?.kind == Kind.SLEEP) it.from - NIGHT else it.from }
        FigureStory(
            measure.title,
            listOfNotNull("When" to date(day), "How much" to value(figure, measure), way?.let { "From" to it.title }) +
                // How much of a day was seen stands at the numbers that one like this is made of.
                measure.ways.filter { !measure.derived }.mapNotNull { w -> figure.seen[w.id]?.let { "Seen by ${w.title}" to "${percent(it)} of ${part(w.during)}" + if (it < w.least) ", too little" else "" } } +
                notes(figure, measure).map { "Mind that" to it },
            if (measure.derived) madeOf(measure, day) else if (span == null || from == null) emptyList() else way?.reads.orEmpty().filter { app.ledger.touched(listOf(it), from, span.to) }.sorted().map { Hit(Page.entries(it, from, span.to), Streams.describe(it).title, "The entries of that time, word for word") },
        )
    }

    /** The numbers that day has of what [measure] is made of. It can look at earlier days too, which stand on their own pages. */
    private fun madeOf(measure: Measure, day: Long): List<Hit> {
        val there = made.figures(day).associateBy { it.measure }
        return measure.ways.flatMap { it.of }.distinct().mapNotNull(register::measure).map { Hit(Page.measure(it.id), it.title, there[it.id]?.let { f -> value(f, it) } ?: "Blank") }
    }

    /** What becomes of each kind of reading (T8), as it stands now. */
    suspend fun uses(): UseWords = withContext(Dispatchers.IO) { UseWords(register, made.results(), made.found(), ::state) }

    // In words

    fun value(figure: Figure, measure: Measure): String = figure.value?.let { value(it, measure.unit) } ?: "Blank"

    /** A number the way somebody would say it. */
    fun value(x: Double, unit: String): String = when (unit) {
        "hours" -> span(x * HOUR)
        "minutes" -> span(x * HOUR / 60)
        "clock" -> DateFormat.getTimeFormat(app).apply { timeZone = SimpleTimeZone(0, "there") }.format(Date(Math.floorMod((x * HOUR).roundToLong(), 24 * HOUR)))
        else -> number(x).let { n -> "$n ${if (n == "1" && unit in COUNTED) unit.removeSuffix("s") else unit}" }
    }

    /** A usual range as somebody would say it, whole for what is counted and with the unit said once when both ends share it. */
    fun range(low: Double, high: Double, unit: String): String {
        var lo = low
        var hi = high
        if (unit in COUNTED) {
            lo = ceil(lo)
            hi = floor(hi)
        }
        if (hi >= 1_000) {
            lo = (lo / 100).roundToLong() * 100.0
            hi = (hi / 100).roundToLong() * 100.0
        }
        val a = value(lo, unit)
        val b = value(hi, unit)
        if (a == b || lo > hi) return value((low + high) / 2, unit)
        val plain = Regex("-?[0-9][0-9,]*(\\.[0-9]+)?")
        val suffix = when (unit) {
            "clock" -> null
            "hours", "minutes" -> a.substringAfterLast(' ', "").takeIf { it in setOf("h", "min", "s", "days") && it == b.substringAfterLast(' ', "") }?.let { " $it" }
            else -> (" $unit").takeIf { a.endsWith(it) && b.endsWith(it) }
                ?: if (unit in COUNTED) (" ${unit.removeSuffix("s")}").takeIf { a.endsWith(it) && b.endsWith(it) } else null
        }
        val first = suffix?.takeIf { plain.matches(a.removeSuffix(it)) }?.let { a.removeSuffix(it) } ?: a
        return "$first to $b"
    }

    private fun span(ms: Double) = if (ms.roundToLong() == 0L) "0 min" else Checks.span(ms.roundToLong())

    /** What has to be known of a figure before anybody makes something of it. */
    private fun notes(f: Figure, measure: Measure): List<String> = listOfNotNull(
        if (f.value != null) null else if (measure.derived) (if (Mark.OPEN in f.marks) null else "something that it is made of was missing") else if (f.seen.isEmpty()) "nobody saw it" else "too little of it was seen", if (Mark.OPEN in f.marks) "the day isn't over" else null,
        if (Mark.THIN in f.marks) "thinly recorded" else null, if (Mark.SPARING in f.marks) "while saving the battery" else null,
    )

    private fun part(during: During) = when (during) {
        During.DAY -> "the day"
        During.NIGHT -> "the night"
        During.AWAKE -> "the time awake"
    }

    private fun plain(value: Any?): String? = when (value) {
        is String -> value
        is Boolean -> if (value) "yes" else "no"
        is Number -> number(value.toDouble())
        else -> null
    }

    private fun number(x: Double) = if (abs(x) >= 100 || x == Math.rint(x)) String.format("%,d", x.roundToLong()) else "%.${if (abs(x) < 10) 2 else 1}f".format(x).trimEnd('0').trimEnd { !it.isDigit() }
    private fun percent(x: Double) = "${(x * 100).roundToInt()}%"
    private fun date(number: Long) = story.date(number, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE)

    /** What came of the methods that make no statement, for *Portrait*: by the method, in a sentence and with what lasts beside it. */
    fun sentence(method: Method, result: Result?, bare: Boolean = false): String? = told.sentence(method, result, bare)?.let { listOfNotNull(it, told.lasts(result)).joinToString(" ") }

    /** What came of a method as columns, if that can be drawn. */
    internal fun picture(method: Method, result: Result?): Columns? = told.picture(method, result)

    /** What each method concludes, for the place where the versions are compared. How sure a statement is moves a little with every entry, and that alone is no other conclusion. */
    suspend fun sentences(): Map<String, String> = withContext(Dispatchers.IO) {
        val results = made.results()
        register.methods.mapNotNull { m -> results[m.id]?.let { r -> Statement.of(r)?.let { "${it.says}, ${(it.sure * 20).roundToInt() * 5}% sure" } ?: sentence(m, r) }?.let { m.id to it } }.toMap()
    }

    companion object {
        /** What comes in whole numbers. */
        val COUNTED = setOf("steps", "trips", "times", "apps", "notifications", "calls", "messages")

        /** Two years and more are told in years. */
        private const val LONG = 730
        private const val HOUR = 3_600_000L
        private const val NIGHT = 14 * HOUR
        private const val DAYS = 60L
    }
}
