package app.aniki.ui

import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import app.aniki.Aniki
import app.aniki.engine.Against
import app.aniki.engine.Lies
import app.aniki.engine.Measure
import app.aniki.engine.Newest
import app.aniki.engine.Register
import app.aniki.engine.Usual
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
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

/** What is unusual today, in one sentence, and each figure against its range (S5). */
@Composable
fun NowScreen(model: MainModel, actions: Actions, inset: PaddingValues) {
    var stamp by remember { mutableIntStateOf(0) }
    // What is there already can be read while the newest hours are being worked out.
    LaunchedEffect(Unit) { if (model.story.refresh()) stamp++ }
    val both = besides("now" to stamp, model) { Nows(model.getApplication(), model.story(it), model.worked(it)).now() }
    val side = LocalSide.current
    val now = both?.here
    val there = both?.there
    val others = there?.lines?.associateBy { it.page }.orEmpty()
    fun beside(hit: Hit) = others[hit.page]?.takeIf { it.about != hit.about }?.let { Hit(hit.page, hit.title, "${hit.about}\n${side.other.title}: ${it.about}") } ?: hit
    ListPage(inset) {
        item { Heading("Now", "Whether anything is unusual for you.") }
        if (now != null) item { Text(now.says, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = EDGE, vertical = 8.dp)) }
        if (now != null && there != null && there.says != now.says) item { Quiet("${side.other.title}: ${there.says}", Modifier.padding(horizontal = EDGE)) }
        if (now?.lasted != null) item { Text(now.lasted, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = EDGE, vertical = 4.dp)) }
        item { AskBar(model, actions) }
        if (now != null) item { Quiet(now.about, Modifier.padding(horizontal = EDGE)) }
        for ((title, some) in now?.days.orEmpty()) {
            item { Title(title) }
            items(some) { GaugeLine(NowLine(beside(it.hit), it.gauge, it.far), actions) }
        }
        val waiting = now?.waiting.orEmpty()
        if (waiting.isNotEmpty()) item { Title("Not compared yet") }
        items(waiting) { HitLine(beside(it), actions) }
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
