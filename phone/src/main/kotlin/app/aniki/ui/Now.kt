package app.aniki.ui

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.aniki.Aniki
import app.aniki.engine.Against
import app.aniki.engine.Lies
import app.aniki.engine.Measure
import app.aniki.engine.Newest
import app.aniki.engine.Register
import app.aniki.engine.Usual
import app.aniki.record.Board
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Date
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Where a figure lies on a line, as shares of its length: the range [from] one place [to] another, and the figure [at] a third. */
class Gauge(val from: Float, val to: Float, val at: Float)

/** A figure with its range, and the page that it opens. */
class NowLine(val hit: Hit, val gauge: Gauge?, val far: Boolean)

/** What *Now* shows: whether anything is unusual in one sentence, what has [lasted] and whether that is one for a doctor, what the figures are held against, and the figures under the dates they belong to. */
class NowStory(val says: String, val lasted: String?, val about: String, val days: List<Pair<String, List<NowLine>>>, val waiting: List<Hit>) {
    val lines get() = days.flatMap { it.second }.map { it.hit } + waiting
}

/** Finds the newest figures of one version and puts them into words (S5). */
class Nows(private val app: Aniki, private val story: Story, private val worked: Worked, private val register: Register = Register.own) {
    suspend fun now(calendar: Long = LocalDate.now().toEpochDay()): NowStory = withContext(Dispatchers.IO) {
        val made = app.made.of(worked.side)
        val last = made.dates()?.last
        val all = if (last == null) emptyList() else Newest.of(register.measures, last, made::figures)
        val (ready, waiting) = all.partition { it.usual != null }
        val far = ready.filter { it.lies.far }.sortedByDescending { abs(it.usual!!.far(it.figure.value!!) ?: 0.0) }
        val lasting = far.filter { it.lasts }
        NowStory(
            when {
                far.isNotEmpty() -> sentence(far, calendar)
                ready.isNotEmpty() -> "Nothing is unusual."
                else -> "Nothing yet to compare."
            },
            lasting.takeIf { it.isNotEmpty() }?.let { some ->
                "${list(some.map { it.measure.title })}: far from usual several times in a row." + if (some.any { body(it.measure) }) " If it stays like that and you don't know why, show it to a doctor." else ""
            },
            when {
                ready.isNotEmpty() -> "Your latest figures, each held against up to ${Usual.WINDOW} of your own days before it. The bar is where about 8 of 10 days lie."
                all.isNotEmpty() -> "What is usual for you can be told after ${Usual.LEAST} days with a figure."
                else -> "The numbers of each day are being gathered."
            },
            ready.groupBy { it.figure.day }.toSortedMap(reverseOrder()).map { (day, some) -> date(day, calendar).replaceFirstChar { it.uppercase() } to some.sortedByDescending { it.lies.far }.map(::line) },
            waiting.map { Hit(Page.measure(it.measure.id), it.measure.title, "${worked.value(it.figure, it.measure)}. ${if (it.missing == 1) "One more day" else "${it.missing} more days"} until it can be compared") },
        )
    }

    private fun sentence(far: List<Against>, calendar: Long): String {
        val named = far.take(NAMED).groupBy { it.figure.day }.toSortedMap(reverseOrder()).map { (day, some) -> "${date(day, calendar)}: ${some.joinToString("; ") { "${it.measure.title}, ${value(it)}, ${lies(it)}" }}" }
        val more = far.size - NAMED
        return "Unusual ${named.joinToString("; and ")}${if (more > 0) "; and $more more" else ""}."
    }

    private fun line(it: Against): NowLine {
        val usual = checkNotNull(it.usual)
        val unit = it.measure.unit
        val (low, high) = edges(it, usual)
        // Nobody would see why a number is called below or above that is written like the end of the range.
        val near = worked.value(it.figure.value!!, unit).let { x -> it.lies == Lies.BELOW && x == low || it.lies == Lies.ABOVE && x == high }
        val range = if (low == high) "always $low" else "usually ${low.removeSuffix(" $unit")} to $high"
        return NowLine(Hit(Page.figure(it.measure.id, it.figure.day), it.measure.title, "${value(it)}, ${if (near) "as usual" else lies(it)}\n${range.replaceFirstChar { c -> c.uppercase() }}"), gauge(it.figure.value!!, usual), it.lies.far)
    }

    /**
     * The ends of a range as they are written. Of what is counted they are whole numbers. The others are rounded as well,
     * unless a figure would then seem to lie within that is called below or above.
     */
    private fun edges(it: Against, usual: Usual): Pair<String, String> {
        val unit = it.measure.unit
        val x = it.figure.value!!
        fun both(low: Double, high: Double) = worked.value(low, unit) to worked.value(high, unit)
        if (unit in Worked.COUNTED && x == Math.rint(x) && ceil(usual.low) <= floor(usual.high)) return both(ceil(usual.low), floor(usual.high))
        if (unit == "hours" || unit == "clock" || unit == "minutes" || abs(usual.high) < 10) return both(usual.low, usual.high)
        val (low, high) = Math.rint(usual.low) to Math.rint(usual.high)
        return if ((x < usual.low) == (x < low) && (x > usual.high) == (x > high)) both(low, high) else both(usual.low, usual.high)
    }

    private fun value(it: Against) = worked.value(it.figure, it.measure) + if (it.soFar) " so far" else ""

    private fun lies(it: Against): String {
        val clock = it.measure.unit == "clock"
        val (under, over) = if (clock) "earlier" to "later" else "below" to "above"
        val usual = if (clock) "than usual" else "usual"
        return when (it.lies) {
            Lies.FAR_BELOW -> "far $under $usual"
            Lies.BELOW -> "a little $under $usual"
            Lies.WITHIN -> "as usual"
            Lies.ABOVE -> "a little $over $usual"
            Lies.FAR_ABOVE -> "far $over $usual"
        }
    }

    private fun gauge(value: Double, usual: Usual): Gauge? {
        val wide = usual.high - usual.low
        if (wide <= 0) return null
        val from = min(usual.low - wide / 2, value)
        val long = max(usual.high + wide / 2, value) - from
        fun at(x: Double) = ((x - from) / long).toFloat()
        return Gauge(at(usual.low), at(usual.high), at(value))
    }

    /** By the calendar, because after midnight the day that somebody is still up from has the date of yesterday. */
    private fun date(day: Long, calendar: Long) = when (day) {
        calendar -> "today"
        calendar - 1 -> "yesterday"
        else -> "on ${story.date(day, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE)}"
    }

    private fun list(some: List<String>) = if (some.size == 1) some.single() else "${some.dropLast(1).joinToString(", ")} and ${some.last()}"

    /** Whether it is a reading of the body, for which there are doctors (P3). */
    private fun body(measure: Measure) = measure.ways.any { way -> way.stream != null && BODY.any { it in way.stream!! } }

    private companion object {
        const val NAMED = 3
        val BODY = listOf("heart_rate", "hrv", "oxygen_saturation", "respiratory_rate", "temperature", "blood_pressure", "blood_glucose", "weight")
    }
}

/** What is being recorded at this moment, what should have come in and didn't, and then whether anything is unusual (S5). */
@Composable
fun NowScreen(board: Board, model: MainModel, actions: Actions, inset: PaddingValues) {
    var stamp by remember { mutableIntStateOf(0) }
    // What is there already can be read while the newest hours are being worked out.
    LaunchedEffect(Unit) { if (model.story.refresh()) stamp++ }
    val both = besides("now" to stamp, model) { Nows(model.getApplication(), model.story(it), model.worked(it)).now() }
    // Its times go on, so it is asked again also when nothing has come in.
    val here = fresh(board.recording to board.since, 5_000) { System.currentTimeMillis().let { it to model.noticed.story(board, it) } }
    val now = both?.here
    val lacks = here?.second?.lacks.orEmpty()
    // More than two would push away what is there.
    val loud = lacks.filter { it.loud }.take(2)
    val (more, quiet) = (lacks - loud.toSet()).partition { it.loud || "because" in it.title }
    ListPage(inset) {
        item { Recording(board, actions) }
        items(board.troubles, key = { "trouble $it" }) { Notice(it) }
        // One thing that should be there and isn't deserves more room than twenty that are.
        items(loud, key = { "loud ${it.title}" }) { LackCard(it, actions) }
        if (here != null && here.second.things.isEmpty()) item {
            Quiet(if (board.recording) "Nothing has come in yet. The first things appear here within a minute or two." else "Nothing has been recorded yet.", Modifier.padding(horizontal = EDGE, vertical = 8.dp))
        }
        items(here?.second?.things.orEmpty(), key = { it.title }) { ThingLine(it, here!!.first, actions) }
        if (more.isNotEmpty()) item { Title("Missing as well") }
        items(more, key = { "more ${it.title}" }) { LackCard(it, actions) }
        if (quiet.isNotEmpty()) item { Title("Not today") }
        items(quiet, key = { "quiet ${it.title}" }) { HitLine(Hit(it.page, "${it.title}.", it.why), actions) }
        here?.second?.off?.takeIf { it.isNotEmpty() }?.let { off ->
            item { Quiet("Switched off by you, and not read: ${off.joinToString(", ")}.", Modifier.padding(horizontal = EDGE, vertical = 8.dp)) }
        }
        item { Title("Anything unusual?") }
        if (now != null) item { Text(now.says, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = EDGE, vertical = 4.dp)) }
        if (both?.apart == true) item { Apart(Page.VERSIONS, actions) }
        if (now?.lasted != null) item { Text(now.lasted, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = EDGE, vertical = 4.dp)) }
        item { AskBar(model, actions) }
        if (now != null) item { Quiet(now.about, Modifier.padding(horizontal = EDGE)) }
        for ((title, some) in now?.days.orEmpty()) {
            item { Title(title) }
            items(some) { GaugeLine(it, actions) }
        }
        val waiting = now?.waiting.orEmpty()
        if (waiting.isNotEmpty()) item { Title("Not compared yet") }
        items(waiting) { HitLine(it, actions) }
    }
}

@Composable
private fun Recording(board: Board, actions: Actions) = Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Dot(if (board.recording) Color(0xFF2E9E5B) else MaterialTheme.colorScheme.outline)
    Text(if (board.recording) "Recording now" else "Paused, nothing is read", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).padding(start = 12.dp).semantics { heading() })
    if (!board.recording) Button(onClick = actions.go) { Text("Record") }
}

@Composable
private fun ThingLine(thing: Thing, now: Long, actions: Actions) = Row(Modifier.fillMaxWidth().clickable { actions.open(thing.page) }.padding(horizontal = EDGE, vertical = 7.dp)) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Quiet(thing.title)
        Text(thing.value, style = MaterialTheme.typography.bodyLarge)
    }
    Column(Modifier.widthIn(max = 132.dp), horizontalAlignment = Alignment.End) {
        Text(since(thing, now), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
        thing.by?.let { Text("from $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End) }
    }
}

/** How long ago something was, or since when it has been so. */
@Composable
private fun since(thing: Thing, now: Long): String {
    val context = LocalContext.current
    val clock = DateFormat.getTimeFormat(context).format(Date(thing.at))
    val today = Noticed.midnight(now)
    val at = when {
        thing.at >= today -> clock
        thing.at >= Noticed.midnight(today - 1) -> "yesterday, $clock"
        else -> "${DateUtils.formatDateTime(context, thing.at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)}, $clock"
    }
    val minutes = (now - thing.at) / 60_000
    return when {
        thing.now -> if (minutes < 1) "now" else "since $at"
        minutes < 1 -> "just now"
        minutes == 1L -> "1 minute ago"
        minutes < 60 -> "$minutes minutes ago"
        else -> if (thing.at >= today) "at $at" else at
    }
}

@Composable
private fun LackCard(lack: Lack, actions: Actions) = Card(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 5.dp)) {
    Row(Modifier.clickable { actions.open(lack.page) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text("${lack.title}.", style = MaterialTheme.typography.titleMedium)
            Quiet(lack.why, Modifier.padding(top = 2.dp))
        }
        lack.need?.let { need -> need.action?.let { FilledTonalButton(onClick = { actions.allow(need) }) { Text(it) } } }
    }
}

/** The words say all that the line below them shows, so a screen reader has no need of it. */
@Composable
private fun GaugeLine(line: NowLine, actions: Actions) = Column(Modifier.fillMaxWidth().clickable { actions.open(line.hit.page) }.padding(horizontal = EDGE, vertical = 7.dp)) {
    val scheme = MaterialTheme.colorScheme
    Text(line.hit.title, style = MaterialTheme.typography.bodyLarge)
    Quiet(line.hit.about)
    if (line.gauge != null) Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(14.dp)) {
        val dot = 6.dp.toPx()
        val long = size.width - 2 * dot
        val high = 8.dp.toPx()
        val middle = size.height / 2
        drawLine(scheme.outlineVariant, Offset(dot, middle), Offset(dot + long, middle), 2.dp.toPx())
        drawRoundRect(scheme.primaryContainer, Offset(dot + line.gauge.from * long, middle - high / 2), Size((line.gauge.to - line.gauge.from) * long, high), CornerRadius(high / 2))
        drawCircle(if (line.far) scheme.error else scheme.primary, dot, Offset(dot + line.gauge.at * long, middle))
    }
}
