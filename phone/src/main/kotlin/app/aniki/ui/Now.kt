package app.aniki.ui

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.aniki.Aniki
import app.aniki.R
import app.aniki.engine.Against
import app.aniki.engine.Lies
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

/** What *Now* shows: whether anything is unusual in one sentence, what has [lasted], what the figures are held against, and the figures under the dates they belong to. */
class NowStory(val says: String, val lasted: String?, val about: String, val days: List<Pair<String, List<NowLine>>>, val waiting: List<Hit>) {
    val lines get() = days.flatMap { it.second }.map { it.hit } + waiting
}

/** Finds the newest figures of one version and puts them into words (S5). */
class Nows(private val app: Aniki, private val story: Story, private val worked: Worked, private val register: Register = Register.own.on(story.side)) {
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
                "${list(some.map { it.measure.title })}: far from usual several times in a row."
            },
            when {
                ready.isNotEmpty() -> "Your latest figures, each held against your own days before it. The bar is where about 8 of 10 days lie."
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

    private companion object {
        const val NAMED = 3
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
    val band = fresh("now band", 60_000) { model.story.band() }
    val today = fresh("now today", 60_000) { model.aheads.today() }
    val tomorrow = fresh("now tomorrow", 60_000) { model.aheads.tomorrow() }
    val week = fresh("now week", 60_000) { model.aheads.week() }
    // The card of tomorrow can name a forecast, and that is noted before its day comes.
    LaunchedEffect(tomorrow?.seen, tomorrow?.told) { tomorrow?.let { model.aheads.note(it, card = true) } }
    val clock = here?.first ?: System.currentTimeMillis()
    val noticed = here?.second
    val lines = now?.days.orEmpty().flatMap { it.second }
    val waiting = now?.waiting.orEmpty()
    val causes = noticed?.causes.orEmpty()
    val quiet = noticed?.quiet
    val off = noticed?.off.orEmpty()
    val things = noticed?.things.orEmpty()
    var usualOpen by rememberSaveable { mutableStateOf(false) }
    var cameOpen by rememberSaveable { mutableStateOf(false) }
    // Until somebody taps it, it is open for as long as hardly anything has come in.
    var missingTapped by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val missingOpen = missingTapped ?: (here != null && things.size < 3)
    ListPage(inset) {
        item { StatusLine(board, clock, actions) }
        items(board.troubles, key = { "trouble $it" }) { Notice(it) }
        if (now != null) item {
            Column(Modifier.padding(horizontal = EDGE, vertical = 4.dp)) {
                Text(now.says, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                now.lasted?.let { Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp)) }
                if (now.days.isEmpty()) Quiet(now.about, Modifier.padding(top = 4.dp))
            }
        }
        if (both?.apart == true) item { Apart(Page.VERSIONS, actions) }
        band?.let { b -> item { BandOf(b) { actions.timeline() } } }
        today?.let { item { TodayCard(it, actions) } }
        tomorrow?.let { item { AheadCard(it) { actions.open(Page.TOMORROW) } } }
        week?.let { item { AheadCard(it) { actions.open(Page.WEEK) } } }
        if (lines.isNotEmpty() || waiting.isNotEmpty()) {
            val about = if (lines.isEmpty()) "Each needs 14 days first" else {
                val n = lines.count { it.far }
                when {
                    lines.size == 1 -> if (n == 0) "1 figure, as usual" else "1 figure, and it is unusual"
                    n == 0 -> "${lines.size} figures, all as usual"
                    n == 1 -> "1 of ${lines.size} figures is unusual"
                    else -> "$n of ${lines.size} figures are unusual"
                }
            }
            item { Fold("Against your usual days", about, usualOpen) { usualOpen = !usualOpen } }
            if (usualOpen) {
                for ((title, some) in now?.days.orEmpty()) {
                    item { Title(title) }
                    items(some, key = { "gauge ${it.hit.page}" }) { GaugeLine(it, actions) }
                }
                if (waiting.isNotEmpty()) {
                    item { Title("Not compared yet") }
                    items(waiting, key = { "wait ${it.page}" }) { HitLine(it, actions) }
                }
            }
        }
        val newest = things.maxByOrNull { it.at }
        item { Fold("What came in last", if (noticed == null) null else newest?.let { "${it.title}, ${since(it, clock)}" } ?: "Nothing yet", cameOpen) { cameOpen = !cameOpen } }
        if (cameOpen) {
            if (noticed != null && things.isEmpty()) item { Quiet("Nothing yet", Modifier.padding(horizontal = EDGE, vertical = 8.dp)) }
            items(things, key = { "thing ${it.title}" }) { ThingLine(it, clock, actions) }
        }
        if (causes.isNotEmpty() || quiet != null) {
            item { Fold("What is missing", held(causes) ?: quiet, missingOpen) { missingTapped = !missingOpen } }
            if (missingOpen) {
                itemsIndexed(causes, key = { i, _ -> "cause $i" }) { _, cause -> CauseCard(cause, actions) }
                quiet?.let { item { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 8.dp)) } }
                if (off.isNotEmpty()) item { Quiet("Switched off by you, and not read: ${off.joinToString(", ")}.", Modifier.padding(horizontal = EDGE, vertical = 8.dp)) }
            }
        }
        item { AskLine(actions) }
    }
}

@Composable
private fun StatusLine(board: Board, now: Long, actions: Actions) {
    val context = LocalContext.current
    val whenItIs = DateUtils.formatDateTime(
        context, now,
        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL,
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Dot(if (board.recording) Color(0xFF2E9E5B) else MaterialTheme.colorScheme.outline, 9.dp)
            Text(
                if (board.recording) "Recording" else "Paused, nothing is read",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(start = 10.dp),
            )
            Quiet(whenItIs, Modifier.padding(start = 8.dp))
        }
        if (!board.recording) Button(onClick = actions.go, Modifier.padding(top = 8.dp)) { Text("Record") }
    }
}

@Composable
private fun TodayCard(story: AheadStory, actions: Actions) = Card(
    Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 6.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(
            story.title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp).semantics { heading() },
        )
        val plans = story.plans.take(3)
        for (row in plans) TodayRow(row, actions)
        val more = story.plans.size - plans.size
        if (more > 0) Quiet("and $more more", Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        for (row in story.usual) TodayRow(row, actions)
        if (story.plans.isEmpty() && story.usual.isEmpty()) Quiet(story.line, Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
    }
}

@Composable
private fun TodayRow(row: AheadRow, actions: Actions) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { actions.open(row.page) }.padding(horizontal = 14.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(row.title, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyLarge)
    Text(row.value, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End)
}

@Composable
private fun AheadCard(story: AheadStory, open: () -> Unit) = Card(
    Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 6.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(story.title, style = MaterialTheme.typography.titleMedium)
            Quiet(story.line)
        }
        Icon(painterResource(R.drawable.ic_into), contentDescription = null, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun ThingLine(thing: Thing, now: Long, actions: Actions) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { actions.open(thing.page) }.padding(horizontal = EDGE, vertical = 7.dp)) {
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
private fun CauseCard(cause: Cause, actions: Actions) = Card(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 5.dp)) {
    Row(Modifier.clickable { actions.open(cause.page) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(cause.title, style = MaterialTheme.typography.titleMedium)
            Quiet(cause.about, Modifier.padding(top = 2.dp))
        }
        cause.need?.let { need -> need.action?.let { FilledTonalButton(onClick = { actions.allow(need) }) { Text(it) } } }
    }
}

/** The words say all that the line below them shows, so a screen reader has no need of it. */
@Composable
private fun GaugeLine(line: NowLine, actions: Actions) = Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { actions.open(line.hit.page) }.padding(horizontal = EDGE, vertical = 7.dp), verticalArrangement = Arrangement.Center) {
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
