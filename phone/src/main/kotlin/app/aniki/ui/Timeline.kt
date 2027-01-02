package app.aniki.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.aniki.R
import app.aniki.core.Checks
import app.aniki.engine.Register
import app.aniki.engine.Span
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

private enum class Reach(val title: String, val days: Int) { DAY("Day", 1), WEEK("Week", 7), MONTH("Month", 30), YEAR("Year", 365) }

private val LABEL = 58.dp
private val HOURS = 40.dp

/** How high the hours below the lanes are. */
private val HIGH = 18.dp

/** How far a finger has to go sideways to change the date. */
private val SWIPE = 72.dp

/** Further than this above or below the lanes, a finger has left them. */
private val AWAY = 48.dp

/** A colour for everything a time can go into, and one for the words on it. Only the first three are colours; they stay apart for every kind of eye. */
internal class Tint(val fill: Color, val words: Color)

@Composable
internal fun tints(): Map<Tone, Tint> = tints(MaterialTheme.colorScheme, isSystemInDarkTheme())

internal fun tints(scheme: ColorScheme, dark: Boolean): Map<Tone, Tint> {
    val ink = Color(0xFF111111)
    return mapOf(
        Tone.ASLEEP to Tint(if (dark) Color(0xFF338CED) else Color(0xFF257DE0), ink),
        Tone.WORK to Tint(if (dark) Color(0xFFE76624) else Color(0xFFF47230), ink),
        Tone.ELSEWHERE to Tint(if (dark) Color(0xFF00A888) else Color(0xFF00B894), ink),
        Tone.HOME to Tint(scheme.surfaceContainerHighest, scheme.onSurface),
        Tone.WAY to Tint(scheme.outline, scheme.surface),
        Tone.INK to Tint(scheme.onSurfaceVariant, scheme.surface),
    )
}

/** Any day in lanes, or some weeks as strips beside each other. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(model: MainModel, actions: Actions, inset: PaddingValues) {
    var reach by rememberSaveable { mutableStateOf(Reach.DAY) }
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    var stamp by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var picking by remember { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf<Sort?>(null) }
    var name by rememberSaveable { mutableStateOf<String?>(null) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var fresh = 0L
            while (true) {
                if (System.currentTimeMillis() - fresh > ANEW) {
                    coroutineScope {
                        val work = async { model.story.refresh(maxAge = 60_000) }
                        // The newest weeks come first, and can be looked at while the others are being worked out.
                        while (work.isActive) {
                            delay(700)
                            if (busy) stamp++
                        }
                        work.await()
                    }
                    busy = false
                    fresh = System.currentTimeMillis()
                }
                stamp++
                // What the ledger has got meanwhile is read again while somebody looks.
                delay(15_000)
            }
        }
    }
    val dates by produceState<Pair<LongRange, Long>?>(null, stamp) { value = model.story.let { s -> s.range()?.let { it to (s.today() ?: it.last) } } }
    val number = dates?.let { (all, today) -> (chosen ?: today).coerceIn(all) }
    val day by produceState<DayStory?>(null, number, stamp, reach) { if (reach == Reach.DAY && number != null) value = model.story.day(number) }
    val spread by produceState<Spread?>(null, number, stamp, reach) { value = if (reach != Reach.DAY && number != null) model.story.spread(number, reach.days) else null }
    val go = { to: Long -> chosen = to }
    dates?.first?.takeIf { picking }?.let { all ->
        DayPicker(all, number ?: all.last) { picked ->
            picking = false
            if (picked != null) {
                chosen = picked
                reach = Reach.DAY
            }
        }
    }
    val more: @Composable () -> Unit = {
        IconButton(onClick = { model.mark { actions.open(Page.mark(it)) } }) { Icon(painterResource(R.drawable.ic_mark), "Mark this moment") }
        IconButton(onClick = { actions.open(Page.FIND) }) { Icon(painterResource(R.drawable.ic_find), "Find") }
    }
    val goDay = { to: Long -> chosen = to.takeIf { it != dates?.second } }
    // One finger sideways goes one step, as the arrows do. Two fingers go closer or wider, and the date stays.
    val step = { later: Boolean ->
        if (reach == Reach.DAY) day?.let { if (later) it.later else it.earlier }?.let(goDay) else spread?.let { if (later) it.later else it.earlier }?.let(go)
        Unit
    }
    val zoom = { closer: Boolean -> Reach.entries.getOrNull(reach.ordinal + if (closer) -1 else 1)?.let { reach = it } ?: Unit }
    Box(Modifier.fillMaxSize().swiped(rememberUpdatedState(step), rememberUpdatedState(zoom))) {
        ListPage(inset) {
            val shown = day
            val wide = spread
            val pick = { picking = true }
            when {
                reach == Reach.DAY && shown != null -> item {
                    Stepper(shown.weekday, shown.date, "The day before", shown.earlier, "The day after", shown.later, goDay, pick, more)
                }
                reach != Reach.DAY && wide != null -> item {
                    val week = reach == Reach.WEEK
                    Stepper(
                        if (week) if (wide.strips.lastOrNull()?.number == dates?.second) "This week" else "A week" else wide.title,
                        if (week) wide.title else null, "Earlier", wide.earlier, "Later", wide.later, go, pick, more,
                    )
                }
                else -> item { Stepper("Timeline", null, "Earlier", null, "Later", null, {}, null, more) }
            }
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = EDGE).padding(bottom = 10.dp)) {
                    for ((i, one) in Reach.entries.withIndex()) {
                        SegmentedButton(
                            selected = one == reach, onClick = { reach = one },
                            shape = SegmentedButtonDefaults.itemShape(index = i, count = Reach.entries.size),
                            label = { Text(one.title) },
                        )
                    }
                }
            }
            when {
                number == null -> item {
                    Quiet(
                        model.story.trouble?.let { "It didn't work: $it" } ?: if (busy) "Working it out. The first time takes a minute." else "Nothing to show yet. Whatever Aniki records appears here at the minute it happened.",
                        Modifier.padding(horizontal = EDGE, vertical = 12.dp),
                    )
                }
                reach == Reach.DAY -> if (shown != null) dayOf(
                    shown, goDay, actions, { item { AskLine(actions, "day:${shown.number}") } },
                    { wide -> Narrow(shown, sort, name, wide) { s, n -> sort = s; name = n } }, sort, name, { picking = true }, head = false,
                )
                wide != null -> {
                    spreadOf(wide, actions, model.worked(model.story.side)) { picked ->
                        chosen = picked
                        reach = Reach.DAY
                    }
                    item { AskLine(actions, "long") }
                }
            }
        }
    }
}

/**
 * Tells of a finger that went [SWIPE] or more sideways, and of two that spread or closed. Whatever lies inside comes first:
 * a movement that something in there has taken is left alone. One movement is told once, when it is over.
 */
private fun Modifier.swiped(step: State<(Boolean) -> Unit>, zoom: State<(Boolean) -> Unit>) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var spread = 1f
        var two = false
        var mine = false
        // Something else has taken this finger, such as the list that scrolls. A second one still counts.
        var theirs = false
        var gone = Offset.Zero
        do {
            // Two fingers are taken before the list sees them, or it would scroll.
            val first = awaitPointerEvent(PointerEventPass.Initial)
            if (first.changes.count { it.pressed } > 1) {
                two = true
                spread *= first.calculateZoom()
            }
            if (two) first.changes.forEach { it.consume() }
            val event = awaitPointerEvent()
            if (two || theirs) continue
            val finger = event.changes.firstOrNull { it.id == down.id }
            // Android takes a movement back by ending it as one that is used up.
            if (finger == null || finger.isConsumed && (!finger.pressed || finger.positionChangedIgnoreConsumed())) {
                theirs = true
                continue
            }
            if (finger.pressed && finger.positionChangedIgnoreConsumed()) {
                gone = finger.position - down.position
                if (!mine && abs(gone.x) > viewConfiguration.touchSlop && abs(gone.x) > abs(gone.y)) mine = true
            }
            if (mine) finger.consume()
        } while (event.changes.any { it.pressed })
        when {
            two && spread > 1.3f -> zoom.value(true)
            two && spread < 0.77f -> zoom.value(false)
            !two && !theirs && mine && abs(gone.x) >= SWIPE.toPx() -> step.value(gone.x < 0)
        }
    }
}

/** Asks for a date among [all] of them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(all: LongRange, shown: Long, done: (Long?) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = shown * DAY,
        yearRange = LocalDate.ofEpochDay(all.first).year..LocalDate.ofEpochDay(all.last).year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = Math.floorDiv(utcTimeMillis, DAY) in all
        },
    )
    DatePickerDialog(
        onDismissRequest = { done(null) },
        confirmButton = { TextButton(onClick = { done(state.selectedDateMillis?.let { Math.floorDiv(it, DAY) }) }) { Text("Open this day") } },
        dismissButton = { TextButton(onClick = { done(null) }) { Text("Back") } },
    ) { DatePicker(state) }
}

private const val DAY = 24 * 60 * 60_000L

/** A day in full. [pick] asks for another one by its date, where that is offered, and [below] stands under the lanes. */
internal fun LazyListScope.dayOf(
    story: DayStory, go: (Long) -> Unit, actions: Actions, below: LazyListScope.() -> Unit = {}, narrow: (@Composable (Boolean) -> Unit)? = null, sort: Sort? = null, name: String? = null, pick: (() -> Unit)? = null, head: Boolean = true,
) {
    fun holds(m: Moment) = m.sort == Sort.GAP || (sort == null || m.sort == sort) && (name == null || name in m.names)
    if (head) item { Stepper(story.weekday, story.date, "The day before", story.earlier, "The day after", story.later, go, pick) }
    if (story.summary.isNotEmpty()) item { Quiet(story.summary, Modifier.padding(horizontal = EDGE).padding(bottom = if (story.weather == null) 10.dp else 2.dp)) }
    story.weather?.let { item { Quiet(it, Modifier.padding(horizontal = EDGE).padding(bottom = 10.dp)) } }
    story.differs?.let { item { Apart(Page.both(Page.day(story.number)), actions) } }
    lanesOf(story, actions)
    below()
    item { Title("Hour by hour") }
    item { Quiet(story.about, Modifier.padding(horizontal = EDGE).padding(bottom = 6.dp)) }
    if (narrow != null && (story.moments.isNotEmpty() || story.ahead.isNotEmpty())) item { narrow(sort != null) }
    val moments = story.moments.filter(::holds)
    val ahead = story.ahead.filter(::holds)
    if (moments.isEmpty() && ahead.isEmpty()) item { Quiet(if (sort != null) "Nothing of this on this day." else if (story.open || story.lanes.isNotEmpty()) "Nothing yet." else "Nothing was recorded on this day.", Modifier.padding(horizontal = EDGE)) }
    items(moments) { MomentLine(it, actions) }
    if (ahead.isNotEmpty()) item { Title("Still to come") }
    items(ahead) { MomentLine(it, actions) }
    for (filed in story.files) {
        item { Title("From your files: ${filed.title}") }
        items(filed.some) { MomentLine(it, actions) }
        if (filed.more > 0) item { TextButton(onClick = { actions.open(filed.page) }, Modifier.padding(horizontal = 8.dp)) { Text("And ${filed.more} more") } }
    }
    hitsOf(story.others, actions)
    item { TextButton(onClick = { actions.open(Page.erase(Page.day(story.number))) }, Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) { Text("Erase some of this day…") } }
}

internal fun LazyListScope.lanesOf(story: DayStory, actions: Actions) {
    // One line of the list, so that a finger can go along all of it.
    if (story.lanes.isNotEmpty() || story.heart.size > 6) item { Lanes(story, actions) }
}

/** The lanes of a day. A finger that goes along them reads the day out, and opens the moment at which it is lifted. */
@Composable
private fun Lanes(story: DayStory, actions: Actions) {
    // The day is told anew every few seconds, and that must not end the movement.
    val day by rememberUpdatedState(story)
    val act by rememberUpdatedState(actions)
    var at by remember { mutableStateOf<Long?>(null) }
    val ink = MaterialTheme.colorScheme.onSurface
    Box(
        Modifier.fillMaxWidth().pointerInput(Unit) {
            fun moment(finger: Offset): Long? {
                if (finger.y < -AWAY.toPx() || finger.y > size.height + AWAY.toPx()) return null
                val left = (EDGE + LABEL).toPx()
                val long = size.width - EDGE.toPx() - left
                val last = max(day.span.from, min(day.span.to, System.currentTimeMillis()))
                return (day.span.from + ((finger.x - left) / long * day.span.length).toLong()).coerceIn(day.span.from, last)
            }
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val began = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                at = moment(began.position)
                try {
                    val lifted = drag(began.id) { change ->
                        at = moment(change.position)
                        change.consume()
                    }
                    if (lifted) at?.let { act.open(Page.moment(it)) }
                } finally {
                    at = null
                }
            }
        }.drawWithContent {
            drawContent()
            val t = at ?: return@drawWithContent
            val left = (EDGE + LABEL).toPx()
            val x = left + (size.width - EDGE.toPx() - left) * (t - story.span.from) / story.span.length
            drawLine(ink, Offset(x, 0f), Offset(x, size.height - HIGH.toPx()), 2.dp.toPx())
        },
    ) {
        Column {
            for (lane in story.lanes) LaneRow(lane, story, actions)
            if (story.heart.size > 6) HeartRow(story)
            // Lanes without a bar in them would say that nobody slept or went anywhere.
            if (story.lanes.isNotEmpty()) Hours(story)
        }
        at?.let { t ->
            val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
            val roof = WindowInsets.statusBars.getTop(LocalDensity.current)
            Popup(remember(gap, roof) { Above(gap, roof) }) { ReadoutCard(story.readAt(t)) }
        }
    }
}

/** Right above what it belongs to, or at the top of the window if there is no room. */
private class Above(private val gap: Int, private val roof: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset(anchorBounds.left, max(roof, anchorBounds.top - gap - popupContentSize.height))
}

@Composable
private fun ReadoutCard(readout: Readout) = Card(
    Modifier.fillMaxWidth().padding(horizontal = EDGE), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(readout.time, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Quiet("lift your finger to open it")
        }
        for ((what, value) in readout.rows) Row {
            Quiet(what, Modifier.padding(end = 12.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
    }
}

/** Chips for the kinds of thing that there are on this day, and for those that go by one of its names. */
@Composable
private fun Narrow(story: DayStory, sort: Sort?, name: String?, wide: Boolean, choose: (Sort?, String?) -> Unit) = Column {
    val all = story.moments + story.ahead
    val sorts = Sort.entries.filter { s -> s != Sort.GAP && (s == sort || all.any { it.sort == s }) }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = sort == null, onClick = { choose(null, null) }, label = { Text("Everything") })
        for (one in sorts) FilterChip(selected = one == sort, onClick = { choose(if (one == sort) null else one, null) }, label = { Text(one.title) })
    }
    val names = if (!wide) emptyList() else all.filter { it.sort == sort }.flatMap { it.names }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(NAMES)
    if (names.size > 1 || name != null) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (one in (listOfNotNull(name) + names).distinct()) FilterChip(selected = one == name, onClick = { choose(sort, if (one == name) null else one) }, label = { Text(one) })
    }
}

private const val NAMES = 15

/** How often the hours are worked out anew while somebody watches them. */
private const val ANEW = 5 * 60_000L

/** What was found or what belongs together, under its titles. */
internal fun LazyListScope.hitsOf(all: List<Hits>, actions: Actions) {
    for (hits in all) {
        item { Title(hits.title) }
        items(hits.some) { HitLine(it, actions) }
    }
}

@Composable
internal fun HitLine(hit: Hit, actions: Actions) = Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { actions.open(hit.page) }.padding(horizontal = EDGE, vertical = 7.dp), verticalArrangement = Arrangement.Center) {
    Text(hit.title, style = MaterialTheme.typography.bodyLarge)
    if (hit.about.isNotEmpty()) Quiet(hit.about)
}

/** Columns of one colour, that of a [part] of life or the app's own. Those that aren't meant have half the strength. Where nothing is known there is no ground to stand on either. */
@Composable
internal fun ColumnsOf(columns: Columns, part: LifePart? = null) = Column(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 10.dp)) {
    Text(columns.title, style = MaterialTheme.typography.labelLarge)
    Quiet(columns.says)
    val fill = part?.color ?: MaterialTheme.colorScheme.primary
    val ground = MaterialTheme.colorScheme.outline
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    Canvas(Modifier.fillMaxWidth().height(96.dp).padding(top = 8.dp).semantics { contentDescription = "${columns.title}. ${columns.says}" }) {
        val wide = size.width / columns.all.size
        val gap = 2.dp.toPx().coerceAtMost(wide / 4)
        val foot = size.height - 18.dp.toPx()
        for ((i, share) in columns.all.withIndex()) {
            if (share == null) continue
            val high = (share * foot).toFloat()
            if (high > 0) drawRoundRect(if (part == null || columns.meant == null || columns.meant == i) fill else fill.copy(alpha = 0.5f), Offset(i * wide, foot - max(high, 1.dp.toPx())), Size(wide - gap, max(high, 1.dp.toPx())), CornerRadius(2.dp.toPx()))
            drawLine(ground, Offset(i * wide, foot), Offset((i + 1) * wide, foot), 1.dp.toPx())
        }
        // With large text not every name has room. One that would lie on the one before it is left out.
        var free = 0f
        for ((i, name) in columns.names) {
            val text = measurer.measure(name, style, softWrap = false, maxLines = 1)
            val left = i * wide
            if (left < free || left + text.size.width > size.width) continue
            drawText(text, topLeft = Offset(left, foot + 3.dp.toPx()))
            free = left + text.size.width
        }
    }
}

@Composable
private fun Stepper(title: String, under: String?, before: String, earlier: Long?, after: String, later: Long?, go: (Long) -> Unit, pick: (() -> Unit)?, more: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(start = EDGE, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(
        Modifier.weight(1f).then(if (pick == null) Modifier else Modifier.clickable(onClickLabel = "Pick a day", onClick = pick)).padding(vertical = 12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        if (under != null) Quiet(under)
    }
    TextButton(onClick = { earlier?.let(go) }, enabled = earlier != null, modifier = Modifier.semantics { contentDescription = before }) { Text("‹", style = MaterialTheme.typography.headlineSmall) }
    TextButton(onClick = { later?.let(go) }, enabled = later != null, modifier = Modifier.semantics { contentDescription = after }) { Text("›", style = MaterialTheme.typography.headlineSmall) }
    more()
}

@Composable
private fun LaneRow(lane: Lane, story: DayStory, actions: Actions) = Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
    LaneName(lane.title)
    val tints = tints()
    val measurer = rememberTextMeasurer()
    val words = MaterialTheme.typography.labelSmall
    val grid = MaterialTheme.colorScheme.outlineVariant
    val span = story.span
    Canvas(
        Modifier.weight(1f).height(34.dp).semantics { contentDescription = "${lane.title}: ${lane.says}" }.pointerInput(lane) {
            detectTapGestures { at ->
                val scale = size.width / span.length.toFloat()
                fun off(bar: Bar): Float = max(0f, max((bar.from - span.from) * scale - at.x, at.x - (bar.to - span.from) * scale))
                val near = lane.bars.minByOrNull(::off)?.takeIf { off(it) < 16.dp.toPx() }?.page
                actions.open(near ?: Page.moment(span.from + (at.x / scale).toLong()))
            }
        },
    ) {
        lines(story, grid)
        val scale = size.width / span.length.toFloat()
        // Hours that nobody recorded are hatched, or they would look like quiet ones.
        for (gap in story.missed) hatch((gap.from - span.from) * scale, (gap.to - span.from) * scale, grid)
        for (bar in lane.bars) {
            val a = ((bar.from - span.from) * scale).coerceIn(0f, size.width)
            val b = ((bar.to - span.from) * scale).coerceIn(0f, size.width)
            // A little of the ground shows between neighbours.
            val long = max(b - a - 1.dp.toPx(), 1.5.dp.toPx())
            val tint = tints.getValue(bar.tone)
            drawRoundRect(tint.fill, Offset(a, 4.dp.toPx()), Size(long, size.height - 8.dp.toPx()), CornerRadius(3.dp.toPx()), alpha = if (bar.sure < 0.75) 0.5f else 1f)
            if (bar.label.isNotEmpty() && long > 30.dp.toPx()) onBar(measurer, bar.label, words.copy(color = tint.words), a, long)
        }
    }
}

private fun DrawScope.onBar(measurer: TextMeasurer, label: String, style: TextStyle, a: Float, long: Float) {
    val room = (long - 8.dp.toPx()).toInt()
    val text = measurer.measure(label, style, overflow = TextOverflow.Clip, softWrap = false, maxLines = 1)
    // Half a word says less than none.
    if (text.size.width <= room) drawText(text, topLeft = Offset(a + 4.dp.toPx(), (size.height - text.size.height) / 2))
}

internal fun DrawScope.hatch(
    from: Float, to: Float, colour: Color, top: Float = 4.dp.toPx(), bottom: Float = size.height - 4.dp.toPx(),
) = clipRect(from, top, max(to, from + 1), bottom) {
    val high = size.height
    var x = from - high
    while (x < to) {
        drawLine(colour, Offset(x, high), Offset(x + high, 0f), 1.5.dp.toPx())
        x += 6.dp.toPx()
    }
}

/** A faint line at each of the hours that are written below. */
private fun DrawScope.lines(story: DayStory, colour: Color) {
    for ((t, _) in story.hours) {
        val x = (t - story.span.from) * size.width / story.span.length
        drawLine(colour, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
    }
}

@Composable
private fun LaneName(text: String) = Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(LABEL))

@Composable
private fun HeartRow(story: DayStory) = Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
    val low = story.heart.minOf { it.second }
    val high = story.heart.maxOf { it.second }
    Column(Modifier.width(LABEL)) {
        Text("Heart", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("$low to $high", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.weight(1f).height(48.dp).semantics { contentDescription = "Heart: between $low and $high beats a minute" }) {
        lines(story, grid)
        val scale = size.width / story.span.length.toFloat()
        val room = size.height - 8.dp.toPx()
        val path = Path()
        var last = Long.MIN_VALUE / 2
        for ((t, beats) in story.heart) {
            val x = (t - story.span.from) * scale
            val y = 4.dp.toPx() + room * (high - beats) / max(high - low, 1)
            // Where nothing was measured, there is no line.
            if (t - last > 25 * 60_000L) path.moveTo(x, y) else path.lineTo(x, y)
            last = t
        }
        drawPath(path, ink, style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
private fun Hours(story: DayStory) = Row(Modifier.fillMaxWidth().padding(horizontal = EDGE)) {
    Spacer(Modifier.width(LABEL))
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    Canvas(Modifier.weight(1f).height(HIGH)) {
        for ((t, name) in story.hours) {
            val text = measurer.measure(name, style)
            val x = (t - story.span.from) * size.width / story.span.length - text.size.width / 2f
            if (x >= -4.dp.toPx() && x + text.size.width <= size.width + 4.dp.toPx()) drawText(text, topLeft = Offset(x, 2.dp.toPx()))
        }
    }
}

@Composable
internal fun MomentLine(moment: Moment, actions: Actions) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { actions.open(moment.page) }.padding(horizontal = EDGE, vertical = 7.dp),
    verticalAlignment = if (moment.about.isEmpty()) Alignment.CenterVertically else Alignment.Top,
) {
    Text(moment.time, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(76.dp).padding(top = 2.dp), textAlign = TextAlign.Start)
    if (moment.sort == Sort.GAP) Box(Modifier.padding(top = 7.dp, end = 12.dp).size(10.dp).border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(3.dp))) else Mark(moment.tone, Modifier.padding(top = 7.dp, end = 12.dp))
    Column(Modifier.weight(1f)) {
        Text(moment.title, style = MaterialTheme.typography.bodyLarge)
        if (moment.about.isNotEmpty()) Quiet(moment.about)
    }
}

@Composable
private fun Mark(tone: Tone, modifier: Modifier = Modifier) = Box(modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(tints().getValue(tone).fill))

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.spreadOf(spread: Spread, actions: Actions, worked: Worked, pick: (Long) -> Unit) {
    val week = spread.strips.size == Reach.WEEK.days
    item { Quiet(spread.summary, Modifier.padding(horizontal = EDGE).padding(bottom = 10.dp)) }
    if (week) {
        item { WeekRows(spread, pick) }
        item { SpreadHours(spread) }
        item { Quiet("Pinch to go wider or closer. Swipe for the week before. Tap a day to open it.", Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
    } else {
        item { Strips(spread, pick) }
    }
    item { Legend() }
    item { Quiet("Here a day goes from midnight to midnight. By itself it goes from one waking to the next.", Modifier.padding(horizontal = EDGE).padding(bottom = 10.dp)) }
    if (week) {
        if (spread.means.isNotEmpty()) {
            item { Title("On average") }
            items(spread.means, key = { "mean ${it.first}" }) { (id, mean) ->
                val measure = Register.own.measure(id)
                if (measure != null) Into(measure.title, null, worked.value(mean, measure.unit)) { actions.open(Page.measure(id)) }
            }
        }
    } else {
        item { Quiet("Each strip is a day, from midnight at the top to midnight at the bottom. Where it is empty, nothing was recorded. Tap one to open it.", Modifier.padding(horizontal = EDGE, vertical = 12.dp)) }
    }
}

@Composable
internal fun SpreadHours(spread: Spread) = Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 4.dp)) {
    Spacer(Modifier.width(LABEL))
    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween) {
        for (name in spread.hours) Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() = FlowRow(Modifier.padding(start = EDGE + HOURS, end = EDGE, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    for (tone in Tone.entries) if (tone != Tone.INK) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mark(tone)
            Text(tone.title, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** One row for each day of a week, with its label and its parts across the day. */
@Composable
internal fun WeekRows(spread: Spread, pick: (Long) -> Unit) = Column(Modifier.padding(horizontal = EDGE)) {
    val tints = tints()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val today = LocalDate.now().toEpochDay()
    for (strip in spread.strips) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { pick(strip.number) }.semantics { contentDescription = weekSays(strip) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(strip.label.orEmpty(), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(LABEL))
            Canvas(Modifier.weight(1f).height(26.dp)) {
                if (strip.parts.isEmpty()) {
                    if (strip.number <= today) hatch(0f, size.width, grid)
                } else {
                    for ((a, b, tone) in strip.parts) {
                        val x = (a * size.width).toFloat()
                        val w = ((b - a) * size.width).toFloat()
                        if (w > 0f) drawRect(tints.getValue(tone).fill, Offset(x, 0f), Size(w, size.height))
                    }
                }
            }
        }
    }
}

/** The row in words. Sleep lies on top of the place where somebody slept, so its hours aren't counted there once more. */
internal fun weekSays(strip: Strip): String {
    val label = strip.label.orEmpty()
    if (strip.parts.isEmpty()) return "$label: nothing recorded"
    val asleep = strip.parts.filter { it.third == Tone.ASLEEP }
    fun seen(tone: Tone) = strip.parts.filter { it.third == tone }.sumOf { (from, to, _) ->
        to - from - if (tone == Tone.ASLEEP) 0.0 else asleep.sumOf { max(0.0, min(to, it.second) - max(from, it.first)) }
    }
    val parts = Tone.entries.map { it to (seen(it) * DAY).roundToLong() }.filter { it.second >= 60_000 }.joinToString(", ") { (tone, long) -> "${tone.title} ${Checks.span(long)}" }
    return "$label: $parts"
}

@Composable
private fun Strips(spread: Spread, pick: (Long) -> Unit) = Column(Modifier.padding(horizontal = EDGE)) {
    val tints = tints()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val days = spread.strips.size
    Row {
        Canvas(Modifier.width(HOURS).height(360.dp)) {
            for ((i, name) in spread.hours.withIndex()) {
                val text = measurer.measure(name, style, constraints = Constraints(maxWidth = size.width.toInt()))
                drawText(text, topLeft = Offset(0f, (size.height * i / 4 - text.size.height / 2).coerceIn(0f, size.height - text.size.height)))
            }
        }
        Canvas(
            Modifier.weight(1f).height(360.dp).semantics { contentDescription = spread.summary }.pointerInput(spread) {
                detectTapGestures { at -> spread.strips.getOrNull((at.x * days / size.width).toInt())?.let { pick(it.number) } }
            },
        ) {
            val wide = size.width / days
            val gap = if (days > 60) 0f else 2.dp.toPx().coerceAtMost(wide / 5)
            for (i in 0..4) drawLine(grid, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4), 1.dp.toPx())
            for ((i, strip) in spread.strips.withIndex()) for ((a, b, tone) in strip.parts) {
                drawRect(tints.getValue(tone).fill, Offset(i * wide, (a * size.height).toFloat()), Size(wide - gap, ((b - a) * size.height).toFloat()))
            }
        }
    }
    Row {
        Spacer(Modifier.width(HOURS))
        Canvas(Modifier.weight(1f).height(18.dp)) {
            val wide = size.width / days
            for ((i, strip) in spread.strips.withIndex()) strip.label?.let { name ->
                val text = measurer.measure(name, style, softWrap = false, maxLines = 1)
                val x = if (days <= 7) i * wide + (wide - text.size.width) / 2 else i * wide
                if (x + text.size.width <= size.width) drawText(text, topLeft = Offset(x, 3.dp.toPx()))
            }
        }
    }
}
