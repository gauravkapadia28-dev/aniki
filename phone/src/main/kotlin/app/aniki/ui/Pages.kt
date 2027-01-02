package app.aniki.ui

import android.app.Activity
import android.text.format.DateUtils
import android.view.WindowManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.aniki.core.Door
import app.aniki.core.Doors
import app.aniki.core.Plain
import app.aniki.core.Words
import app.aniki.engine.Kind
import app.aniki.engine.Side
import app.aniki.engine.Tie
import app.aniki.engine.find.What
import app.aniki.record.Board
import app.aniki.record.Need
import app.aniki.record.Part
import app.aniki.record.Standing
import app.aniki.record.State
import app.aniki.store.Read
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToLong

/** What [load] says, asked again every few seconds for as long as someone is looking. Null until it has answered. */
@Composable
internal fun <T> fresh(key: Any?, every: Long = 5_000, load: suspend () -> T): T? {
    val owner = LocalLifecycleOwner.current
    var answer by remember(key) { mutableStateOf<T?>(null) }
    LaunchedEffect(key) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                answer = load()
                delay(every)
            }
        }
    }
    return answer
}

@Composable
fun PageOf(page: String, board: Board, model: MainModel, actions: Actions, inset: PaddingValues) {
    val id = page.substringAfter(':')
    when (page.substringBefore(':')) {
        "both" -> CompositionLocalProvider(LocalBoth provides true) { PageOf(id, board, model, actions, inset) }
        "versions" -> CompositionLocalProvider(LocalBoth provides true) { VersionsPage(model, actions, inset) }
        "source" -> board.sources.firstOrNull { it.source.id == id }?.let { SourcePage(it, model, actions, inset) }
        "look" -> LookPage(id.toLong(), model, actions, inset)
        "entry" -> EntryPage(id.toLong(), model, actions, inset)
        "leave" -> LeavePage(Part.valueOf(id), model, actions, inset)
        "episode" -> id.split(':', limit = 3).let { (kind, from, what) -> EpisodePage(Kind.valueOf(kind), from.toLong(), what.ifEmpty { null }, model, actions, inset) }
        "place" -> PlacePage(id.toInt(), model, actions, inset)
        "tie" -> TiePage(Tie.valueOf(id.substringBefore(':')), id.substringAfter(':'), model, actions, inset)
        "kind" -> KindPage(Kind.valueOf(id.substringBefore(':')), id.substringAfter(':').ifEmpty { null }, model, actions, inset)
        "day" -> DayPage(id.toLong(), model, actions, inset)
        "methods" -> MethodsPage(model, actions, inset)
        "method" -> MethodPage(id, model, actions, inset)
        "measure" -> MeasurePage(id, model, actions, inset)
        "figure" -> FigurePage(id.substringBefore(':'), id.substringAfter(':').toLong(), model, actions, inset)
        "find" -> FindPage(model, actions, inset)
        "mark" -> MarkPage(id.toLong(), model, actions, inset)
        "marked" -> MarkedPage(id, model, actions, inset)
        "erase" -> ErasePage(id, model, actions, inset)
        "add" -> AddPage(id, model, actions, inset)
        "table" -> TablePage(id, model, actions, inset)
        "entries" -> id.split(':', limit = 3).let { (from, to, stream) -> EntriesPage(page, from.toLong(), to.toLong(), model, actions, inset) { model.log.between(stream, from.toLong(), to.toLong()) } }
        "these" -> EntriesPage(page, null, null, model, actions, inset) { model.log.these(id.split(',').map(String::toLong)) }
        "moment" -> AtPage(id.toLong(), model, actions, inset)
        "passphrase" -> PassphrasePage(model, actions, inset)
        "try" -> TryPage(model, inset)
        "back" -> BackPage(model, actions, inset)
        "sources" -> SourcesScreen(board, model.numbers.collectAsState().value, actions, inset)
        "reads" -> ReadsScreen(board, model, actions, inset)
        "checks" -> ChecksScreen(model.checks.collectAsState().value, actions, inset)
        "gaps" -> GapsScreen(model, actions, inset)
        "battery" -> BatteryScreen(board, model, actions, inset)
        "storage" -> StorageScreen(model, inset)
        "backup" -> BackupPage(model, actions, inset)
        "lock" -> LockPage(model, actions, inset)
        "files" -> FilesPage(model, actions, inset)
        "rights" -> RightsPage(model, inset)
        "ask" -> AskPage(id, model, actions, inset)
        "ahead" -> AheadPage(page, model, actions, inset)
        "people" -> PeoplePage(model, actions, inset)
        "everybody" -> EverybodyPage(model, actions, inset)
        "finding" -> FindingScreen(id, model, actions, inset)
        "event" -> EventScreen(What.valueOf(id.substringBefore(':')), id.substringAfter(':').toLong(), model, actions, inset)
        "week" -> WeekScreen(id.toLong(), model, actions, inset)
        "review" -> ReviewScreen(id.toLong(), model, actions, inset)
        "listening" -> ListeningPage(board, model, actions, inset)
        "gives" -> GivesPage(model, actions, inset)
        "months" -> MonthsPage(model, actions, inset)
        "changes" -> ChangesPage(model, actions, inset)
        "tool" -> ToolPage(id, model, actions, inset)
        "uses" -> UsesPage(id, model, actions, inset)
        else -> ReportPage(model, actions, inset)
    }
}

/** What tomorrow or the next week holds (S13). */
@Composable
private fun AheadPage(page: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    val week = page == Page.WEEK
    val story = fresh(page, 60_000) {
        if (week) model.aheads.week() else model.aheads.tomorrow()
    }
    LaunchedEffect(story?.seen) { story?.let { model.aheads.note(it, card = false) } }
    ListPage(inset) {
        if (story == null) return@ListPage
        item {
            val dates = story.dates
            val about = if (week) model.story.dates(dates.first, dates.last) else model.story.date(dates.first, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE)
            Heading(story.title, about)
        }
        fun part(name: String, rows: List<AheadRow>) {
            if (rows.isEmpty()) return
            item { Title(name) }
            itemsIndexed(rows, key = { i, _ -> "$name $i" }) { _, row -> Into(row.title, null, row.value) { actions.open(row.page) } }
        }
        part("Planned", story.plans)
        part("Expected", story.expected)
        part("Your usual range", story.usual)
        if (story.usual.isNotEmpty() || story.expected.isNotEmpty()) item { Quiet("About 8 of 10 days lie within these ranges.", Modifier.padding(horizontal = EDGE)) }
        if (story.expected.isNotEmpty()) story.record?.let { item { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) } }
        if (story.moved.isNotEmpty()) {
            item { Title("What this rests on") }
            items(story.moved, key = { "moved ${it.id}" }) { FoundLine(model.words.sentence(it.x, it.y, it.lag, it.sign), it.id, it.state, it.sure, null, actions) }
            item { Quiet(LinkWords.NOT_WHY, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
        }
        part("How often so far", story.often)
        if (story.plans.isEmpty() && story.expected.isEmpty() && story.usual.isEmpty() && story.often.isEmpty()) {
            item { Quiet("Nothing is known of it yet. Your calendar appears here at once, and your usual ranges after 14 days.", Modifier.padding(horizontal = EDGE)) }
        }
    }
}

/** The log of reads. */
@Composable
fun ReadsScreen(board: Board, model: MainModel, actions: Actions, inset: PaddingValues) {
    var limit by rememberSaveable { mutableIntStateOf(150) }
    var today by rememberSaveable { mutableStateOf(false) }
    val numbers by model.numbers.collectAsState()
    val looks = fresh(limit) { model.log.looks(null, limit) }
    ListPage(inset) {
        item { Heading("What was read", "Every time Aniki looked somewhere, and what came of it. What the phone reports by itself is counted by the hour. Tap one to see what it brought.") }
        if (board.recording) item { FilledTonalButton(onClick = actions.roundNow, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) { Text("Read everything now") } }
        item { Fold("Came in today", if (numbers.today.isEmpty()) "Nothing yet" else null, today) { today = !today } }
        if (today) cameIn(numbers.today, actions)
        if (looks == null) return@ListPage
        if (looks.isEmpty()) item { Quiet("Nothing read yet.", Modifier.padding(horizontal = EDGE)) }
        itemsIndexed(looks, key = { _, it -> it.newest.id }) { i, it ->
            val day = day(it.from)
            if (i == 0 || day(looks[i - 1].from) != day) Title(day)
            LookLine(it, actions.nameOf(it.newest.source), actions)
        }
        if (looks.sumOf { it.reads.size } >= limit) item { TextButton(onClick = { limit += 300 }, Modifier.padding(horizontal = 8.dp)) { Text("Show earlier ones") } }
    }
}

/** One look, or several that were made together and unfold on a tap. */
@Composable
private fun LookLine(looked: Looked, title: String, actions: Actions) {
    var open by rememberSaveable(looked.newest.id) { mutableStateOf(false) }
    val many = looked.reads.size > 1
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { if (many) open = !open else actions.open(Page.look(looked.newest.id)) }.padding(horizontal = EDGE, vertical = 7.dp), verticalArrangement = Arrangement.Center) {
        Row {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Quiet(if (looked.door?.looked != false || looked.to - looked.from < 60_000) Log.clock(looked.from) else "${short(looked.from)} to ${short(looked.to)}")
        }
        Quiet((if (many) "${looked.reads.size} parts, " else looked.newest.about?.let { "${it.replace('_', ' ')}: " } ?: "") + came(looked.seen, looked.kept, looked.trouble))
        if (open) {
            for (read in looked.reads) {
                Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { actions.open(Page.look(read.id)) }.padding(start = 16.dp, top = 8.dp, bottom = 2.dp), verticalArrangement = Arrangement.Center) {
                    Text(read.about?.replace('_', ' ') ?: "", style = MaterialTheme.typography.bodyMedium)
                    Quiet(came(read.seen, read.kept, read.trouble))
                }
            }
        }
    }
}

private fun came(seen: Long, kept: Long, trouble: String?): String = when {
    trouble != null -> "Didn't work: $trouble"
    seen == 0L && kept == 0L -> "nothing there"
    kept == 0L -> "nothing new"
    kept == 1L -> "one new entry"
    else -> "${count(kept)} new entries"
}

private fun count(n: Long) = String.format("%,d", n)

/** Everything about one source: whether it is on, what it reads through, what it read last and what that brought. */
@Composable
private fun SourcePage(standing: Standing, model: MainModel, actions: Actions, inset: PaddingValues) {
    val source = standing.source
    val looks = fresh(source.id) { model.log.looks(source.id, 60) }
    val newest = fresh(source.id) { model.log.newest(source.id) }
    val rests = fresh(source.id, 60_000) { model.finder.restsOn(source.doors.flatMap { it.brings }) }.orEmpty()
    val uses = fresh(source.id, 60_000) { model.uses(source.doors.flatMap { it.brings }) }.orEmpty()
    var unfolded by rememberSaveable(source.id) { mutableStateOf(false) }
    val credits = fresh(source.id, 3_600_000) { if (source.id == Doors.WEATHER.source) model.credits() else emptyList() }.orEmpty()
    val files = source.id == Doors.FILES.source
    val kinds = fresh(files) { if (files) model.adding.kinds() else emptyList() }.orEmpty()
    ListPage(inset) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(source.title, style = MaterialTheme.typography.headlineMedium)
                    Quiet(source.about, Modifier.padding(top = 4.dp))
                    StateLine(standing)
                }
                Turn(source.id, source.title, actions)
            }
        }
        if (files) addedOf(kinds, actions)
        item { Title("Where it reads") }
        items(source.doors, key = { "door ${it.id}" }) { DoorLine(it) }
        items(source.needs + source.helps, key = { "need ${it.id}" }) { NeedLine(it, model, actions) }
        items(credits, key = { "credit $it" }) { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 3.dp)) }
        if (source.parts.isNotEmpty()) item { Title("What is left out") }
        for (part in source.parts) {
            item(key = "part ${part.name}") {
                val left = model.left(part)
                Line(
                    when {
                        left == 0 -> "Nothing"
                        part == Part.PERSON -> if (left == 1) "One name or number" else "$left names and numbers"
                        else -> "$left ${part.title.lowercase()}"
                    },
                    part.about,
                ) {
                    FilledTonalButton(onClick = { actions.open(Page.leave(part)) }) { Text("Choose") }
                }
            }
        }
        if (rests.isNotEmpty() || uses.isNotEmpty()) item { Title("What rests on it") }
        items(rests, key = { "rests ${it.title}" }) { HitLine(it, actions) }
        val many = uses.size > MANY_KINDS
        if (many) item { Fold("What becomes of each kind of reading", "${uses.size} kinds", unfolded) { unfolded = !unfolded } }
        if (!many || unfolded) items(uses) { StreamUseLine(it, actions) }
        item { Title("What it read last") }
        if (looks != null && looks.isEmpty()) item { Quiet("Nothing yet.", Modifier.padding(horizontal = EDGE)) }
        items(looks.orEmpty().take(12), key = { "look ${it.newest.id}" }) { LookLine(it, date(it.from), actions) }
        item { Title("What that brought") }
        if (newest != null && newest.isEmpty()) item { Quiet("Nothing yet.", Modifier.padding(horizontal = EDGE)) }
        items(newest.orEmpty(), key = { "entry ${it.stored.id}" }) { ToldLine(it, actions) }
        if (!newest.isNullOrEmpty()) item { EraseLine("Everything that this source has brought", Page.source(source.id), actions) }
    }
}

/** Leads on to erasing, which asks once more. */
@Composable
internal fun EraseLine(what: String, page: String, actions: Actions) = Column {
    Title("Erase")
    Line(what, "For good. You see how much it is before anything happens.") { TextButton(onClick = { actions.open(Page.erase(page)) }) { Text("Erase…") } }
}

@Composable
private fun DoorLine(door: Door) = Column(Modifier.padding(horizontal = EDGE, vertical = 6.dp)) {
    Text(door.title, style = MaterialTheme.typography.titleMedium)
    Quiet(if (door.rights.isEmpty()) "Android needs no permission for this." else "With Android's permission ${door.rights.joinToString(", ")}")
}

/** Something the source needs, and the way to the setting in Android that gives or takes it. */
@Composable
private fun NeedLine(need: Need, model: MainModel, actions: Actions) {
    val met = fresh(need.id, 2_000) { model.isMet(need) } ?: return
    Line(need.title, if (met) "Allowed" else "Not allowed. ${need.why}") {
        if (met) TextButton(onClick = { actions.change(need) }) { Text("Change") } else need.action?.let { FilledTonalButton(onClick = { actions.allow(need) }) { Text(it) } }
    }
}

@Composable
internal fun ToldLine(told: Told, actions: Actions) = Column(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { actions.open(Page.entry(told.stored.id)) }.padding(horizontal = EDGE, vertical = 7.dp),
) {
    Row {
        Text(told.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Quiet("${date(told.stored.entry.t0)}, ${Log.clock(told.stored.entry.t0)}")
    }
    Text(told.lines.take(40).joinToString("\n"), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
}

/** One line of the log, and what it brought. */
@Composable
private fun LookPage(id: Long, model: MainModel, actions: Actions, inset: PaddingValues) {
    val read = fresh(id) { model.log.look(id) }
    val brought = fresh(id) { model.log.look(id)?.let { model.log.brought(it) }.orEmpty() }
    ListPage(inset) {
        if (read == null) return@ListPage
        item { Heading(Looked(listOf(read)).door?.title ?: read.door, came(read.seen, read.kept, read.trouble)) }
        item { Facts(about(read), "Source" to actions.nameOf(read.source)) { actions.open(Page.source(read.source)) } }
        item { Title("What it brought") }
        if (brought != null && brought.isEmpty()) item { Quiet("Nothing that wasn't there before.", Modifier.padding(horizontal = EDGE)) }
        items(brought.orEmpty(), key = { it.stored.id }) { ToldLine(it, actions) }
        if (brought != null && brought.size >= 100) item { Quiet("These are the newest hundred.", Modifier.padding(horizontal = EDGE, vertical = 8.dp)) }
    }
}

private fun about(read: Read): List<Pair<String, String>> = listOfNotNull(
    "When" to "${day(read.from)}, ${Log.clock(read.from)}" + if (read.to - read.from >= 1_000) " to ${Log.clock(read.to)}" else "",
    read.about?.let { "Part" to it.replace('_', ' ') },
    "Permission" to (read.rights ?: "none needed"),
    "Number" to "${read.id}",
)

/** One entry word for word, and where it came from. */
@Composable
private fun EntryPage(id: Long, model: MainModel, actions: Actions, inset: PaddingValues) {
    val told = fresh(id, 60_000) { model.log.entry(id) }
    var raw by rememberSaveable(id) { mutableStateOf(false) }
    ListPage(inset) {
        if (told == null) return@ListPage
        val e = told.stored.entry
        item { Heading(told.title, "${day(e.t0)}, ${Log.clock(e.t0)}" + if (e.t1 - e.t0 >= 1_000) " to ${if (day(e.t1) == day(e.t0)) "" else "${day(e.t1)}, "}${Log.clock(e.t1)}" else "") }
        val lines = if (raw) told.raw else told.lines
        if (told.words != null && !raw) item { SelectionContainer(Modifier.padding(horizontal = EDGE).padding(bottom = 10.dp)) { Text(told.words, style = MaterialTheme.typography.bodyLarge) } }
        if (lines.isNotEmpty()) item {
            SelectionContainer(Modifier.padding(horizontal = EDGE)) {
                Text(lines.take(LINES).joinToString("\n"), style = MaterialTheme.typography.bodyMedium, fontFamily = if (raw) FontFamily.Monospace else null)
            }
        }
        if (lines.size > LINES) item { Quiet("And ${count((lines.size - LINES).toLong())} more lines.", Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
        if (told.raw != told.lines) item { TextButton(onClick = { raw = !raw }, Modifier.padding(horizontal = 8.dp)) { Text(if (raw) "In plain words" else "As it is stored") } }
        item { AtLine(e.t0, actions) }
        item { Title("Where it came from") }
        val read = told.read
        item {
            Facts(
                listOfNotNull(
                    read?.let { "Read from" to (Looked(listOf(it)).door?.title ?: it.door) },
                    read?.let { "Permission" to (it.rights ?: "none needed") },
                    "Written by" to (told.writer ?: if (read == null) "Aniki, about itself" else "this phone"),
                    "Stored" to "${day(told.stored.seen)}, ${Log.clock(told.stored.seen)}",
                    "Kept as" to "entry ${count(told.stored.id)} of ${e.stream}",
                    "In a backup" to if (told.backedUp) "yes" else "not yet",
                ),
                read?.let { "Read" to "${day(it.from)}, ${Log.clock(it.from)}" },
            ) { read?.let { actions.open(Page.look(it.id)) } }
        }
    }
}

/** Several entries that belong together. */
@Composable
private fun EntriesPage(page: String, first: Long?, last: Long?, model: MainModel, actions: Actions, inset: PaddingValues, load: suspend () -> List<Told>) {
    val some = fresh(page, 60_000) { load() }
    ListPage(inset) {
        if (some == null) return@ListPage
        val from = first ?: some.firstOrNull()?.stored?.entry?.t0
        val to = last ?: some.lastOrNull()?.stored?.entry?.t0
        val kinds = some.map { it.kind }.distinct()
        item { Heading(if (kinds.isEmpty()) "Nothing there" else Plain.some(kinds, 2), if (from == null || to == null) "" else "${day(from)}, ${short(from)}" + if (short(from) == short(to)) "" else " to ${short(to)}") }
        items(some, key = { it.stored.id }) { ToldLine(it, actions) }
        if (some.size >= 300) item { Quiet("These are the first 300.", Modifier.padding(horizontal = EDGE, vertical = 8.dp)) }
        if (from != null) item { AtLine(from, actions) }
    }
}

/** Leads on to everything else of the same moment. */
@Composable
private fun AtLine(t: Long, actions: Actions) = TextButton(onClick = { actions.open(Page.moment(t)) }, Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) { Text("What else was going on then") }

/** One moment, across every kind of thing. */
@Composable
private fun AtPage(first: Long, model: MainModel, actions: Actions, inset: PaddingValues) {
    var at by rememberSaveable(first) { mutableStateOf(first) }
    val story = fresh(at, 60_000) { model.story.at(at) }
    ListPage(inset) {
        item {
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(onClick = { at -= QUARTER }) { Text("15 minutes before") }
                TextButton(onClick = { at += QUARTER }) { Text("15 minutes after") }
            }
        }
        if (story == null) {
            item { Quiet("Nothing is known of this moment.", Modifier.padding(horizontal = EDGE)) }
            return@ListPage
        }
        item { Heading(story.title, "Everything that Aniki has for this moment.") }
        if (story.on.isEmpty()) item { Quiet("Nothing was going on that lasted.", Modifier.padding(horizontal = EDGE)) }
        items(story.on) { MomentLine(it, actions) }
        if (story.near.isNotEmpty()) item { Title("Within a quarter of an hour") }
        items(story.near) { MomentLine(it, actions) }
        if (story.readings.isNotEmpty()) item { Title("Readings") }
        item { Facts(story.readings, "Day" to "All of that day") { actions.open(Page.day(story.day)) } }
    }
}

/** A stretch of time with a name, how sure it is, and the entries it rests on. */
@Composable
private fun EpisodePage(kind: Kind, from: Long, what: String?, model: MainModel, actions: Actions, inset: PaddingValues) {
    var turn by remember { mutableIntStateOf(0) }
    val both = besides(listOf(kind, from, what, turn), model) { model.story(it).episode(kind, from, what) }
    // What only the other version has can still be looked at, by way of a link from there.
    val story = both?.let { it.here ?: it.there }
    ListPage(inset) {
        if (story == null) return@ListPage
        item { Heading(story.title, if (both.here == null) "Only the version from the devices alone has this." else "Aniki worked this out. It isn't a reading.") }
        if (both.apart && both.here != null && both.there == null) item { Apart(Page.both(Page.episode(kind, from, what)), actions) }
        item { Facts(if (both.here == null) story.facts else story.facts.beside(both.there?.facts), story.subject?.let { it.title to it.about }) { story.subject?.let { actions.open(it.page) } } }
        item { Title("What it rests on") }
        if (story.entries.isEmpty()) item { Quiet("Only on what didn't happen: no sign of anything else in this time.", Modifier.padding(horizontal = EDGE)) }
        items(story.entries) { ToldLine(it, actions) }
        if (story.more > 0) item { Quiet("And ${count(story.more.toLong())} more entries.", Modifier.padding(horizontal = EDGE, vertical = 8.dp)) }
        item { AtLine(from, actions) }
        val wrong = story.wrong || both.there?.wrong == true
        item { Title("Is it right?") }
        item {
            Column(Modifier.padding(horizontal = EDGE)) {
                Quiet(if (wrong) "You called this wrong. It stays in the timeline with that note." else "Nobody asks you. But if it is wrong, saying so shows how often that happens.")
                FilledTonalButton(onClick = { model.judge(kind, from, what, !wrong) { turn++ } }, Modifier.padding(vertical = 8.dp)) { Text(if (wrong) "It was right after all" else "This is wrong") }
            }
        }
    }
}

/** Everything about a place. */
@Composable
private fun PlacePage(site: Int, model: MainModel, actions: Actions, inset: PaddingValues) {
    var turn by remember { mutableIntStateOf(0) }
    val both = besides(listOf(site, turn), model) { model.story(it).place(site) }
    val story = both?.here
    var name by rememberSaveable(site, story?.given) { mutableStateOf(story?.given.orEmpty()) }
    ListPage(inset) {
        if (story == null) return@ListPage
        item { Heading(story.title, "A place where the phone came to rest.") }
        if (both.apart && both.there == null) item { Apart(Page.both(Page.place(site)), actions) }
        item { Facts(story.facts.beside(both.there?.facts), null) {} }
        item {
            Row(Modifier.padding(horizontal = EDGE, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(name, { name = it }, label = { Text("A name of yours") }, singleLine = true, modifier = Modifier.weight(1f))
                TextButton(onClick = { model.call(site, name) { turn++ } }, enabled = name.trim() != story.given, modifier = Modifier.padding(start = 8.dp)) { Text("Keep") }
            }
        }
        item { Title("The last stays") }
        items(story.stays.take(12)) { MomentLine(it, actions) }
        hitsOf(story.others.besideHits(both.there?.others), actions)
        if (story.stays.size > 12) item { Title("Earlier stays") }
        items(story.stays.drop(12)) { MomentLine(it, actions) }
        item { Title("From now on") }
        item {
            Line("Record where this is", if (story.choice.out) "Left out: no position, Wi-Fi name or mobile cell is kept there. What is here stays." else "Switched off, no position, Wi-Fi name or mobile cell is kept there any more. What is here stays.") {
                Switch(
                    checked = !story.choice.out,
                    onCheckedChange = {
                        model.leave(Part.PLACE, story.choice.key, !it)
                        turn++
                    },
                    modifier = Modifier.semantics { contentDescription = "Record where ${story.title} is" },
                )
            }
        }
        item { EraseLine("Where this place is", Page.place(site), actions) }
    }
}

/** All about a person, a group, an app or a device. */
@Composable
private fun TiePage(tie: Tie, name: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    var turn by remember { mutableIntStateOf(0) }
    val both = besides(listOf(tie, name, turn), model) { model.finder(it).tie(tie, name) }
    val story = both?.let { it.here ?: it.there }
    ListPage(inset) {
        if (story == null) return@ListPage
        item { Heading(story.title, if (both.here == null) "Only the version from the devices alone knows of this." else story.about) }
        if (both.apart && both.here != null && both.there == null) item { Apart(Page.both(Page.tie(tie, name)), actions) }
        item { Facts(if (both.here == null) story.facts else story.facts.beside(both.there?.facts), null) {} }
        items(story.columns) {
            ColumnsOf(it, when (tie) {
                Tie.PERSON, Tie.GROUP -> LifePart.PEOPLE
                Tie.APP -> LifePart.PHONE
                Tie.DEVICE -> null
            })
        }
        if (story.keys.isNotEmpty()) item {
            Line("Record from now on", if (story.left) "Left out: nothing new is kept. What is here stays." else "Switched off, nothing new is kept. What is here stays.") {
                Switch(
                    checked = !story.left,
                    onCheckedChange = {
                        model.leave(story.part, story.keys, !it)
                        turn++
                    },
                    modifier = Modifier.semantics { contentDescription = "Record ${story.title} from now on" },
                )
            }
        }
        item { Title("Day by day") }
        items(listOf(Hits("", story.days)).besideHits(both.there?.let { listOf(Hits("", it.days)) }).single().some) { HitLine(it, actions) }
        if (tie == Tie.PERSON || tie == Tie.GROUP) item { EraseLine("Everything with ${story.title}", Page.tie(tie, name), actions) }
    }
}

/** Erases something for good: first how much it is, then the question, then what still holds it (L6). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ErasePage(what: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    val day = what.takeIf { it.startsWith("day:") }?.substringAfter(':')?.toLong()
    var hours by remember { mutableStateOf<Hours?>(null) }
    var span by remember { mutableStateOf(0f..1f) }
    var doomed by remember { mutableStateOf<Doomed?>(null) }
    var counted by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf<Gone?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Quarters of an hour are fine enough, and easier to hit.
    fun at(share: Float, all: Hours): Long = if (share >= 1f) all.to else all.from + ((all.to - all.from) * share.toDouble() / QUARTER).roundToLong() * QUARTER
    LaunchedEffect(what, span) {
        if (gone != null) return@LaunchedEffect
        counted = false
        if (day != null && hours == null) hours = model.erasing.hours(day)
        delay(300)
        doomed = hours.let { if (it == null) model.erasing.doomed(what) else model.erasing.doomed(what, at(span.start, it), at(span.endInclusive, it)) }
        counted = true
    }
    ListPage(inset) {
        item { Heading("Erase for good", "It goes from the ledger and from everything that was worked out. Only a note stays that something was erased, and of a stretch of time or a whole source also that nothing is known of it any more.") }
        val now = doomed
        val all = hours
        if (gone == null && all != null) item {
            RangeSlider(value = span, onValueChange = { span = it }, enabled = !busy, modifier = Modifier.padding(horizontal = EDGE).semantics { contentDescription = "From when to when" })
        }
        if (gone == null) item {
            Column(Modifier.padding(horizontal = EDGE)) {
                Text(now?.title ?: if (counted) "There is nothing by that name." else "Counting…", style = MaterialTheme.typography.titleLarge)
                if (now != null) {
                    Quiet(now.about, Modifier.padding(vertical = 6.dp))
                    Text(if (!counted) "Counting…" else if (now.entries == 0) "Nothing of it is in the ledger." else "${count(now.entries.toLong())} entries", style = MaterialTheme.typography.bodyLarge)
                    if (counted && now.forecasts) Quiet("Forecasts made since then go too, and their scores with them.", Modifier.padding(top = 6.dp))
                    Button(onClick = { asking = true }, enabled = counted && now.entries > 0 && !busy, modifier = Modifier.padding(vertical = 10.dp)) { Text(if (busy) "Erasing…" else "Erase it") }
                }
            }
        }
        gone?.let { g ->
            item {
                Column(Modifier.padding(horizontal = EDGE)) {
                    Text("${count(g.entries.toLong())} entries are gone.", style = MaterialTheme.typography.titleLarge)
                    Quiet("The timeline is worked out anew from what is left, which takes a minute or two.", Modifier.padding(vertical = 6.dp))
                    if (g.files.isEmpty() && g.aside == 0) Text("No backup on this phone holds them.", style = MaterialTheme.typography.bodyLarge)
                    if (g.files.isNotEmpty()) Text("${g.files.size} backup files still hold them, and so does any copy you made of those, on a computer or elsewhere:", style = MaterialTheme.typography.bodyLarge)
                    for (file in g.files) Quiet(file)
                    if (g.aside > 0) Quiet("An older copy of the ledger that Aniki had set aside may hold them as well.", Modifier.padding(top = 6.dp))
                    if (g.files.isNotEmpty() || g.aside > 0) Button(
                        onClick = {
                            busy = true
                            said = "Writing the new one…"
                            scope.launch {
                                val well = runCatching { model.erasing.renew(g) }
                                busy = false
                                if (well.isSuccess) gone = Gone(g.entries, emptyList(), 0)
                                said = well.exceptionOrNull()?.let { "It didn't work: ${it.message ?: it.javaClass.simpleName}" } ?: "They are gone too, and there is one new backup with all that is left."
                            }
                        },
                        enabled = !busy, modifier = Modifier.padding(vertical = 10.dp),
                    ) { Text("Write a new backup, and delete the older ones") }
                    TextButton(onClick = actions.home) { Text("Done") }
                }
            }
        }
        said?.let { item { Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = EDGE, vertical = 6.dp)) } }
    }
    val chosen = doomed
    if (asking && chosen != null) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Erase ${count(chosen.entries.toLong())} entries?") },
            text = { Text("${chosen.title}. Nobody can bring them back, and neither can Aniki.") },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    busy = true
                    said = null
                    scope.launch {
                        val well = runCatching { model.erasing.erase(chosen) }
                        busy = false
                        gone = well.getOrNull()
                        said = well.exceptionOrNull()?.let { "It didn't work, and nothing was erased: ${it.message ?: it.javaClass.simpleName}" }
                    }
                }) { Text("Erase for good") }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep them") } },
        )
    }
}

private const val QUARTER = 15 * 60_000L

/** All sleeps, all flights, all calls. */
@Composable
private fun KindPage(kind: Kind, what: String?, model: MainModel, actions: Actions, inset: PaddingValues) {
    val both = besides(listOf(kind, what), model) { model.finder(it).kind(kind, what) }
    val story = both?.here
    ListPage(inset) {
        if (story == null) return@ListPage
        item { Heading(story.title, "Worked out from what was recorded, the last ones first.") }
        if (both.apart && both.there == null) item { Apart(Page.both(Page.kind(kind, what)), actions) }
        item { Facts(story.facts.beside(both.there?.facts), null) {} }
        item { Title("One by one") }
        items(story.moments) { MomentLine(it, actions) }
    }
}

/** A moment that the owner marked. A word can come with it at once, or later, or never. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarkPage(at: Long, model: MainModel, actions: Actions, inset: PaddingValues) {
    var turn by remember { mutableIntStateOf(0) }
    val story = fresh(listOf(at, turn), 60_000) { model.story.mark(at) }
    var word by rememberSaveable(at, story?.word) { mutableStateOf(story?.word.orEmpty()) }
    ListPage(inset) {
        if (story == null) return@ListPage
        item { Heading("Marked", story.time) }
        item {
            Row(Modifier.padding(horizontal = EDGE, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(word, { word = it }, label = { Text("A word, if you like") }, singleLine = true, modifier = Modifier.weight(1f))
                TextButton(onClick = { model.callMark(at, word) { turn++ } }, enabled = word.trim() != story.word, modifier = Modifier.padding(start = 8.dp)) { Text("Keep") }
            }
        }
        if (story.words.isNotEmpty()) item {
            FlowRow(Modifier.padding(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (one in story.words) FilterChip(selected = one == story.word, onClick = { model.callMark(at, if (one == story.word) "" else one) { turn++ } }, label = { Text(one) })
            }
        }
        item { Quiet("With a few dozen of the same word, Aniki can begin to compare the days that have it with the others.", Modifier.padding(horizontal = EDGE, vertical = 10.dp)) }
        if (story.word.isNotEmpty() && story.alike > 0) item { HitLine(Hit(Page.marked(story.word), "All with this word", "${story.alike + 1} so far"), actions) }
        item { TextButton(onClick = { model.removeMark(at) { actions.back() } }, Modifier.padding(horizontal = 8.dp)) { Text("Take this mark away") } }
    }
}

@Composable
private fun MarkedPage(word: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    val story = fresh(word, 60_000) { model.finder.marked(word) }
    ListPage(inset) {
        if (story == null) return@ListPage
        item { Heading(story.title, "Moments you marked.") }
        item { Facts(story.facts, null) {} }
        item { Title("One by one") }
        items(story.moments) { MomentLine(it, actions) }
    }
}

@Composable
private fun DayPage(number: Long, model: MainModel, actions: Actions, inset: PaddingValues) {
    var at by rememberSaveable(number) { mutableStateOf(number) }
    val story = fresh(at, 60_000) { model.story.day(at) }
    val both = LocalBoth.current
    val alone = fresh(at to both, 60_000) { if (both) model.story(Side.ALONE).day(at) else null }
    ListPage(inset) {
        if (story == null) return@ListPage
        if (!both) return@ListPage dayOf(story, { at = it }, actions)
        item { Heading(story.title, story.differs?.let { "The two versions differ here in: $it." } ?: "Both versions are the same on this day.") }
        for ((side, one, other) in listOf(Triple(Side.WITH, story, alone), Triple(Side.ALONE, alone, story))) {
            item { Title(side.title) }
            if (one != null) lanesOf(one, actions)
            val there = other?.moments.orEmpty().map { Triple(it.page, it.title, it.about) }.toSet()
            items(one?.moments.orEmpty().filter { Triple(it.page, it.title, it.about) !in there }) { MomentLine(it, actions) }
        }
    }
}

/** Finds any moment by who, where, what or when (S4). */
@Composable
private fun FindPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    var words by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Hits>?>(null) }
    LaunchedEffect(words) {
        if (found != null) delay(150)
        found = model.finder.find(words)
    }
    ListPage(inset) {
        item { Heading("Find", "A person, a place, an app, a device, a plan, a kind of time such as sleep or flight, or a date.") }
        item {
            OutlinedTextField(
                words, { words = it }, label = { Text("Name or date") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = EDGE).padding(bottom = 6.dp),
            )
        }
        val there = found ?: return@ListPage
        val say = when {
            there.isEmpty() -> if (words.isBlank()) "There is nothing to find yet." else "Nothing here is called that."
            words.isBlank() -> "Until you type, this is what came up most in the last two months."
            else -> null
        }
        if (say != null) item { Quiet(say, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
        hitsOf(there, actions)
    }
}

/** Names with their values. [more] is a last pair that leads on to another page. */
@Composable
internal fun Facts(facts: List<Pair<String, String>>, more: Pair<String, String>?, follow: () -> Unit) = Column(Modifier.padding(horizontal = EDGE)) {
    for ((name, value) in facts) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Quiet(name, Modifier.weight(0.4f).padding(end = 10.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
        }
    }
    if (more != null) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = follow).padding(vertical = 8.dp)) {
            Quiet(more.first, Modifier.weight(0.4f).padding(end = 10.dp))
            Text(more.second, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(0.6f))
        }
    }
}

/** Apps, calendars, devices or Wi-Fi names, each with a switch. */
@Composable
private fun LeavePage(part: Part, model: MainModel, actions: Actions, inset: PaddingValues) {
    var choices by remember { mutableStateOf<List<Choice>?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(part, turn) {
        try {
            // Whoever was just taken in again stays on the list, also when nothing of theirs was seen lately.
            choices = model.choices(part, choices.orEmpty())
        } catch (e: Exception) {
            // Another switch in the meantime is no trouble.
            if (e is CancellationException) throw e
            trouble = e.message ?: e.javaClass.simpleName
        }
    }
    ListPage(inset) {
        item { Heading(part.title, part.about) }
        trouble?.let { item { Notice("The list can't be read: $it") } }
        val there = choices ?: return@ListPage
        val none = when {
            part != Part.CALENDAR -> "Nothing here yet. What has been seen once can be left out from then on."
            else -> "The names of the calendars aren't read while the calendar is off or Aniki is paused. After you switch it on, there is time to choose before the next read."
        }
        if (there.isEmpty()) item { Quiet(none, Modifier.padding(horizontal = EDGE)) }
        items(there, key = { it.key }) { choice ->
            var on by remember(choice.key, choice.out) { mutableStateOf(!choice.out) }
            Line(choice.title, choice.about.orEmpty()) {
                Switch(
                    checked = on,
                    onCheckedChange = {
                        on = it
                        model.leave(part, choice.key, !it)
                        // Others on the list can be the same person.
                        if (part == Part.PERSON) turn++
                    },
                    modifier = Modifier.semantics { contentDescription = choice.title },
                )
            }
        }
    }
}

/** The report as it would leave the phone. Nothing is sent before it was here to be read. */
@Composable
private fun ReportPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { text = withContext(Dispatchers.IO) { model.report() } }
    ListPage(inset) {
        item { Heading("The test report", "This is all of it. It describes the phone and names the apps that write to Health Connect. Places, contacts, readings and other apps stay out of it.") }
        val report = text ?: return@ListPage
        item { Button(onClick = { actions.share(report) }, Modifier.padding(horizontal = EDGE, vertical = 8.dp)) { Text("Share it") } }
        items(report.lines()) { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = EDGE)) }
    }
}

/** Where the owner chooses what opens the backups. */
@Composable
private fun PassphrasePage(model: MainModel, actions: Actions, inset: PaddingValues) {
    // Only remembered here: what is typed must not end up where Android keeps the state of a screen.
    var words by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    if (shown) NoPictures()
    ListPage(inset) {
        item {
            Heading(
                "A passphrase for the backups",
                "It locks every file from now on. Nobody can open them without it, and nobody can find it out for you. Write it down, and keep it somewhere else than on this phone.",
            )
        }
        item {
            Column(Modifier.padding(horizontal = EDGE)) {
                Secret("Passphrase", words, shown) { words = it }
                Row {
                    TextButton(onClick = {
                        words = Words.some()
                        again = ""
                        shown = true
                    }) { Text("Make one up") }
                    TextButton(onClick = { shown = !shown }) { Text(if (shown) "Hide it" else "Show it") }
                }
                Secret("Once more", again, shown = false) { again = it }
                Quiet(
                    when {
                        busy -> "Locking takes a few seconds."
                        words.trim().length < Words.SHORTEST -> "At least ${Words.SHORTEST} signs. Several words are easier to keep than a few odd signs."
                        words.trim() != again.trim() -> "Type it once more, from what you wrote down."
                        else -> "The two are the same."
                    },
                    Modifier.padding(vertical = 6.dp),
                )
                Button(
                    onClick = {
                        busy = true
                        model.lock(words.trim()) { well ->
                            busy = false
                            if (well) actions.locked()
                        }
                    },
                    enabled = !busy && words.trim().length >= Words.SHORTEST && words.trim() == again.trim(),
                ) { Text("Lock the backups") }
            }
        }
    }
}

/** A backup that can't be opened is none, so it can be tried. */
@Composable
private fun TryPage(model: MainModel, inset: PaddingValues) {
    var words by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    ListPage(inset) {
        item { Heading("Try the passphrase", "Aniki opens the newest file in the folder with it, the way a new phone would have to.") }
        item {
            Column(Modifier.padding(horizontal = EDGE)) {
                Secret("Passphrase", words, shown = false) { words = it }
                Button(
                    onClick = {
                        busy = true
                        found = null
                        model.tryOut(words.trim()) {
                            busy = false
                            found = it
                        }
                    },
                    enabled = !busy && words.isNotBlank(),
                    modifier = Modifier.padding(vertical = 8.dp),
                ) { Text("Open the newest file") }
                (if (busy) "It takes a few seconds." else found)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
}

/** Puts a ledger together again from its backup files. */
@Composable
private fun BackPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    val sets = fresh("others", 10_000) { model.others().orEmpty() }
    var chosen by remember { mutableStateOf<String?>(null) }
    var words by remember { mutableStateOf("") }
    var said by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    ListPage(inset) {
        item {
            Heading(
                "Bring back a ledger",
                "From the backup files of another phone, or of an earlier install. Copy them into the backup folder first, with the key file that belongs to them. What this phone has recorded itself stays, behind the rest.",
            )
        }
        if (sets == null) return@ListPage
        if (sets.isEmpty()) item { Quiet("There are no files of another ledger in the backup folder.", Modifier.padding(horizontal = EDGE)) }
        val one = sets.firstOrNull { it.mark == chosen } ?: sets.firstOrNull()
        items(sets) { set ->
            Line("${set.files.size} files, ${set.from} to ${set.to}", set.mark) {
                if (set == one) Quiet("this one") else TextButton(onClick = { chosen = set.mark }, enabled = !busy) { Text("Take this one") }
            }
        }
        if (one != null) item {
            Column(Modifier.padding(horizontal = EDGE)) {
                if (!ready) {
                    Secret("Its passphrase", words, shown = false) { words = it }
                    Button(
                        onClick = {
                            busy = true
                            said = "This can take some minutes. Nothing is recorded meanwhile."
                            model.bringBack(one, words.trim(), { said = it }) { what, well ->
                                busy = false
                                ready = well
                                said = what
                            }
                        },
                        enabled = !busy && words.isNotBlank(),
                        modifier = Modifier.padding(vertical = 8.dp),
                    ) { Text("Put it together") }
                }
                said?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                if (ready) Button(onClick = actions.again, Modifier.padding(vertical = 8.dp)) { Text("Start Aniki again with it") }
            }
        }
    }
}

/** A line for something that nobody else should read. The keyboard is told not to learn it. */
@Composable
private fun Secret(label: String, value: String, shown: Boolean, change: (String) -> Unit) = OutlinedTextField(
    value = value,
    onValueChange = change,
    label = { Text(label) },
    visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
)

/** While this is on the screen, Android takes no picture of it, for the list of recent apps either. */
@Composable
private fun NoPictures() {
    val window = (LocalContext.current as? Activity)?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

@Composable
internal fun StateLine(standing: Standing) = Text(
    when (standing.state) {
        State.WORKING -> listOfNotNull(standing.source.way.title, standing.source.word, standing.detail?.let { "It will try again, because last time: $it" }).joinToString(". ")
        State.WAITING -> "Waiting: ${standing.need?.title?.replaceFirstChar(Char::lowercase)}"
        State.MISSING -> standing.detail ?: "Not on this phone"
        State.OFF -> "Off, and not read"
        State.FAILING -> "Trouble, will try again: ${standing.detail}"
        State.IDLE -> standing.detail ?: "Paused"
    },
    style = MaterialTheme.typography.labelLarge,
    color = when (standing.state) {
        State.WORKING -> MaterialTheme.colorScheme.primary
        State.FAILING -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    },
    modifier = Modifier.padding(top = 2.dp),
)

/** The switch of a source. */
@Composable
internal fun Turn(id: String, title: String, actions: Actions) {
    var on by remember(id) { mutableStateOf(actions.isOn(id)) }
    Switch(
        checked = on,
        onCheckedChange = {
            on = it
            actions.turn(id, it)
        },
        modifier = Modifier.semantics { contentDescription = title },
    )
}

private const val LINES = 400

/** With more than this many kinds of reading, what becomes of them lies behind a fold. */
private const val MANY_KINDS = 6

private fun day(t: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t))
private fun short(t: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t))
