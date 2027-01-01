package app.aniki.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aniki.core.Check
import app.aniki.core.Checks
import app.aniki.core.Pace
import app.aniki.core.Verdict
import app.aniki.record.Board
import app.aniki.record.Group
import app.aniki.record.MarkTile
import app.aniki.record.Need
import app.aniki.record.PauseTile
import app.aniki.record.Standing
import app.aniki.record.State
import java.time.LocalDate
import java.time.ZoneId

/** What the screens can ask for. */
class Actions(
    val allow: (Need) -> Unit,
    val pause: () -> Unit,
    val go: () -> Unit,
    val roundNow: () -> Unit,
    val turn: (String, Boolean) -> Unit,
    val isOn: (String) -> Boolean,
    /** Opens the page in Android where something is allowed or taken back. */
    val change: (Need) -> Unit,
    /** Opens one of the pages named by [Page]. */
    val open: (String) -> Unit,
    /** Shows the timeline on today. */
    val timeline: () -> Unit,
    /** Closes the page on top. */
    val back: () -> Unit,
    /** Closes all pages. */
    val home: () -> Unit,
    /** The backup folder has just been copied to a computer. */
    val copied: () -> Unit,
    /** Passes on the report that was shown. */
    val share: (String) -> Unit,
    val pickFolder: () -> Unit,
    /** Asks for a file of the owner's to add. */
    val pickFile: () -> Unit,
    val wholeCopy: () -> Unit,
    /** The backups have their passphrase now. */
    val locked: () -> Unit,
    /** Deletes the backup files from before there was one. */
    val removeOpen: () -> Unit,
    /** Ends the app and starts it again, for a ledger that was brought back. */
    val again: () -> Unit,
    /** Whether the screens ask for the phone's lock after a minute away. */
    val guard: (Boolean) -> Unit,
    /** Offers a switch for the quick settings, or null where this Android has no question for that. */
    val tile: ((Class<*>) -> Unit)?,
    /** What a source is called, by its id. */
    val nameOf: (String) -> String,
)

internal val EDGE = 20.dp

/** The recorder's tab: how it goes, and a line for each page that has more. */
@Composable
fun RecorderScreen(board: Board, model: MainModel, actions: Actions, inset: PaddingValues) {
    val numbers by model.numbers.collectAsState()
    val checks by model.checks.collectAsState()
    val guarded by model.guarded.collectAsState()
    val last = fresh("last") { model.log.looks(null, 1).firstOrNull() }
    val latest by rememberUpdatedState(board)
    val causes = fresh(board.recording to board.since, 15_000) { model.noticed.story(latest).causes }.orEmpty()
    val kinds = fresh("kinds", 30_000) { model.adding.kinds().size }
    val today = LocalDate.now()
    val rows = settings(
        board, numbers, checks, causes, kinds?.let { it + if (numbers.export == null) 0 else 1 }, guarded, last?.let { if (hours(today).contains(it.to)) time(it.to) else moment(it.to) },
        gapsLine(numbers.coverage, hours(today), hours(today.minusDays(1))), ::ago,
    )
    ListPage(inset) {
        item { Status(board, actions) }
        items(board.troubles, key = { "trouble $it" }) { Notice(it) }
        numbers.backupTrouble?.let { item { Notice("The backup didn't work: $it") } }
        if (numbers.backupFolder && !numbers.backupLocked) {
            item {
                Line("Backups are waiting", "From this version on they are locked, and for that they need a passphrase from you.") {
                    FilledTonalButton(onClick = { actions.open(Page.PASSPHRASE) }) { Text("Choose") }
                }
            }
        }
        items(rows, key = { "row ${it.page}" }) { Into(it.title, it.about) { actions.open(it.page) } }
        item { AskLine(actions) }
    }
}

/** From midnight to the last millisecond of a [date]. */
private fun hours(date: LocalDate): LongRange = ZoneId.systemDefault().let { date.atStartOfDay(it).toInstant().toEpochMilli() until date.plusDays(1).atStartOfDay(it).toInstant().toEpochMilli() }

@Composable
private fun Status(board: Board, actions: Actions) = Column(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Dot(if (board.recording) Color(0xFF2E9E5B) else MaterialTheme.colorScheme.outline)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                if (board.recording) "Recording" else "Paused, nothing is read",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            board.since?.let { Quiet("Without a break since ${moment(it)}") }
        }
        if (board.recording) FilledTonalButton(onClick = actions.pause) { Text("Pause") } else Button(onClick = actions.go) { Text("Record") }
    }
    Slowed(board, actions)
}

/** How the recorder holds back today to spare the battery. */
@Composable
internal fun Slowed(board: Board, actions: Actions) {
    if (!board.recording) return
    when (board.pace) {
        Pace.FULL -> null
        Pace.SPARING -> "Slowed down to spare the battery: no positions and no walks for now. The rest goes on."
        Pace.BARE -> "The battery is almost empty. Only what arrives by itself is recorded."
    }?.let { Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp)) }
    for ((id, day) in board.held) {
        Text(
            "${actions.nameOf(id)} is held back until ${weekday(day)}, because it took too much of the battery.",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
internal fun Export(numbers: Numbers) {
    val export = numbers.export
    Column(Modifier.padding(horizontal = EDGE)) {
        if (export == null) {
            Quiet("None read yet. An export holds your nights in more detail than Samsung shares with other apps.")
        } else {
            Text("The newest is from ${moment(export.made)}, ${ago(export.made)}", style = MaterialTheme.typography.bodyLarge)
            if (export.from != null && export.to != null) Quiet("It covers ${date(export.from)} to ${date(export.to)}.")
        }
    }
}

@Composable
fun SourcesScreen(board: Board, numbers: Numbers, actions: Actions, inset: PaddingValues) = ListPage(inset) {
    item { Heading("Sources", "Where things come from. One that is off isn't read. Tap one for what it reads, what it brought and what to leave out.") }
    if (numbers.needs.isNotEmpty()) {
        item { Title("To record more") }
        // Some needs have the name of a source.
        items(numbers.needs, key = { "need ${it.id}" }) { need ->
            Line(need.title, need.why) { FilledTonalButton(onClick = { actions.allow(need) }) { Text(need.action.orEmpty()) } }
        }
    }
    for (group in Group.entries) {
        val here = board.sources.filter { it.source.group == group }
        if (here.isEmpty()) continue
        item(key = group.name) { Title(group.title) }
        items(here, key = { it.source.id }) { SourceLine(it, actions) }
    }
    item { Title("Switches outside Aniki") }
    item {
        val tile = actions.tile
        Line("In the quick settings", "A tile called Aniki pauses everything and lets it go on.") { if (tile != null) FilledTonalButton(onClick = { tile(PauseTile::class.java) }) { Text("Add") } }
    }
    item {
        val tile = actions.tile
        Line("Mark a moment", "Another tile. One tap marks the moment, and a word can be added then or later.") { if (tile != null) FilledTonalButton(onClick = { tile(MarkTile::class.java) }) { Text("Add") } }
    }
    item { Line("On the home screen", "Aniki has a widget: the day as a strip of colours, and one sentence. It names nobody and no place, and with Aniki's lock on it only says \"Open Aniki\". You add it where your home screen adds widgets.") {} }
    item { Line("In Android's settings", "Whatever is taken back there stays off, and Aniki doesn't ask for it again.") {} }
    item { Line("On the computer", "Over the cable: \"install.sh off places\" switches one source off, \"install.sh sources\" lists them. On Windows it is install.ps1.") {} }
}

/** A tap opens the page of the source; the button or the switch works from here as well. */
@Composable
private fun SourceLine(standing: Standing, actions: Actions) = Row(
    Modifier.fillMaxWidth().clickable { actions.open(Page.source(standing.source.id)) }.padding(horizontal = EDGE, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(standing.source.title, style = MaterialTheme.typography.titleMedium)
        Quiet(standing.source.about)
        StateLine(standing)
    }
    val need = standing.need
    val action = need?.action
    when {
        standing.state == State.MISSING -> Unit
        standing.state == State.WAITING -> if (need != null && action != null) FilledTonalButton(onClick = { actions.allow(need) }) { Text(action) }
        else -> Turn(standing.source.id, standing.source.title, actions)
    }
}

@Composable
fun ChecksScreen(checks: List<Check>, actions: Actions, inset: PaddingValues) = ListPage(inset) {
    item { Heading("Checks and tests", "How well Aniki records on this phone, and what it costs.") }
    if (checks.isEmpty()) item { Quiet("Working it out…", Modifier.padding(horizontal = EDGE)) }
    val (passed, all) = counted(checks)
    if (all > 0 && passed == all) item { Text(if (all == 1) "The one check passed." else "All $all checks passed.", Modifier.padding(horizontal = EDGE, vertical = 6.dp), style = MaterialTheme.typography.titleLarge) }
    items(checks, key = { it.question }) { CheckCard(it) }
    item {
        Column(Modifier.padding(horizontal = EDGE, vertical = 12.dp)) {
            Button(onClick = { actions.open(Page.REPORT) }) { Text("The test report") }
            Quiet("You see all of it before you share it.", Modifier.padding(top = 6.dp))
        }
    }
}

internal fun LazyListScope.backups(numbers: Numbers, actions: Actions) {
    item {
        Column(Modifier.padding(horizontal = EDGE)) {
            Text(
                when {
                    numbers.backupTrouble != null -> "The last try didn't work: ${numbers.backupTrouble}." + (numbers.backupAt?.let { " The backup before it was ${ago(it)}." } ?: "")
                    numbers.backupAt != null -> "Last backup ${ago(numbers.backupAt)}. A new file is added once a day, while the phone charges."
                    numbers.backupFolder && !numbers.backupLocked -> "Backups wait for a passphrase from you."
                    numbers.backupFolder -> "A folder is set; the first backup is still to come."
                    numbers.backupLocked -> "The only copy is on this phone. Pick a folder, and a file is added to it once a day while the phone charges."
                    else -> "The only copy is on this phone. Choose a passphrase and a folder, and a locked file is added to it once a day while the phone charges."
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            Quiet(
                "Everything together takes ${Checks.size(numbers.bytes.toDouble())}." + if (numbers.backupLocked) " The files open with your passphrase and the key file that lies beside them." else "",
                Modifier.padding(top = 2.dp),
            )
            if (numbers.backupLocked) {
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(onClick = actions.pickFolder) { Text(if (numbers.backupFolder) "Change folder" else "Pick a folder") }
                    TextButton(onClick = actions.wholeCopy) { Text("Save a full copy") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (numbers.backupAt != null) TextButton(onClick = { actions.open(Page.TRY) }) { Text("Try the passphrase") }
                    TextButton(onClick = { actions.open(Page.PASSPHRASE) }) { Text("Change it") }
                }
                if (numbers.backupFolder) TextButton(onClick = { actions.open(Page.BACK) }) { Text("Bring back a ledger") }
            } else {
                Button(onClick = { actions.open(Page.PASSPHRASE) }, Modifier.padding(top = 10.dp)) { Text("Choose a passphrase") }
            }
        }
    }
    if (numbers.backupAt != null) {
        item { Title("A copy on your computer") }
        item {
            Line(
                if (numbers.copiedAt == null) "None yet" else "From ${moment(numbers.copiedAt)}, ${ago(numbers.copiedAt)}",
                "The backups are on this phone only, until you copy their folder to a computer: with a cable, by ordinary file transfer.",
            ) { if (numbers.copiedAt != numbers.backupAt) FilledTonalButton(onClick = actions.copied) { Text("Copied now") } }
        }
    }
}

internal fun LazyListScope.whoMayLook(guarded: Boolean, actions: Actions) {
    item { Title("Who may look") }
    item {
        Line("Ask for your fingerprint or PIN", "After a minute away. It is the phone's own lock, and Aniki only hears whether it opened. A phone without a lock isn't asked.") {
            Switch(checked = guarded, onCheckedChange = actions.guard, modifier = Modifier.semantics { contentDescription = "Ask for your fingerprint or PIN" })
        }
    }
}

/** Backup files from before there was a passphrase. */
internal fun LazyListScope.olderFiles(numbers: Numbers, actions: Actions) {
    if (numbers.openFiles > 0) {
        item {
            Line(
                if (numbers.openFiles == 1) "One older file isn't locked" else "${numbers.openFiles} older files aren't locked",
                "They are from before there was a passphrase. The locked files hold everything that is in them.",
            ) { FilledTonalButton(onClick = actions.removeOpen) { Text("Delete") } }
        }
    }
}

@Composable
internal fun CheckCard(check: Check, open: Boolean = false) {
    var shown by rememberSaveable(check.question) { mutableStateOf(open) }
    Card(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 6.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(check.question, style = MaterialTheme.typography.titleMedium)
            Text(check.finding, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp))
            val verdict = when (check.verdict) {
                Verdict.PASSED -> "Passed"
                Verdict.FAILED -> "Not good enough"
                Verdict.WAITING -> "Needs more time"
                Verdict.INFO -> null
            }
            if (verdict != null) {
                Text(
                    verdict,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (check.verdict == Verdict.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (check.details.isNotEmpty()) {
                Text(
                    if (shown) "Hide details" else "Details",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable { shown = !shown }.wrapContentSize(Alignment.CenterStart),
                )
                if (shown) check.details.forEach { Quiet(it, Modifier.padding(vertical = 2.dp)) }
            }
        }
    }
}

/** All that can be seen before the phone has recognised its owner. */
@Composable
fun LockedScreen(ask: () -> Unit) = Surface(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Aniki is locked", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Button(onClick = ask, Modifier.padding(top = 16.dp)) { Text("Open it") }
    }
}

// Pieces

@Composable
internal fun ListPage(inset: PaddingValues, content: LazyListScope.() -> Unit) =
    LazyColumn(Modifier.fillMaxSize().padding(inset).consumeWindowInsets(inset).imePadding(), contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp), content = content)

@Composable
internal fun Heading(title: String, about: String) = Column(Modifier.padding(horizontal = EDGE, vertical = 8.dp)) {
    Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
    Quiet(about, Modifier.padding(top = 4.dp))
}

@Composable
internal fun Title(text: String) = Column(Modifier.padding(top = 18.dp)) {
    HorizontalDivider(Modifier.padding(bottom = 14.dp))
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = EDGE).padding(bottom = 6.dp).semantics { heading() },
    )
}

@Composable
internal fun Line(title: String, about: String, action: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Quiet(about)
        }
        action()
    }

/** How many readings came in today, stream by stream, for a list that is folded out. */
internal fun LazyListScope.cameIn(today: List<Tally>, actions: Actions) {
    item {
        Quiet(
            if (today.isEmpty()) "Nothing yet. Readings appear here a few minutes after they are taken." else "How many readings came in, and when the last one did. Tap one to see them.",
            Modifier.padding(horizontal = EDGE).padding(bottom = 6.dp),
        )
    }
    items(today, key = { "today ${it.stream}" }) { Amount(it, actions) }
}

@Composable
private fun Amount(tally: Tally, actions: Actions) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { Log.sourceOf(tally.stream)?.let { actions.open(Page.source(it)) } }.padding(horizontal = EDGE, vertical = 5.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(tally.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    Text(String.format("%,d", tally.samples), style = MaterialTheme.typography.bodyLarge)
    Text(
        time(tally.last),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.End,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.widthIn(min = 76.dp).padding(start = 12.dp).align(Alignment.CenterVertically),
    )
}

@Composable
internal fun Notice(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.error,
    modifier = Modifier.padding(horizontal = EDGE, vertical = 8.dp),
)

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun Dot(color: Color, size: Dp = 14.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

@Composable
internal fun moment(t: Long): String = DateUtils.formatDateTime(
    LocalContext.current, t,
    DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL,
)

@Composable
internal fun date(t: Long): String = DateUtils.formatDateTime(LocalContext.current, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)

/** [day] counts from 1970, so it is a day in UTC. */
@Composable
private fun weekday(day: Long): String =
    DateUtils.formatDateRange(LocalContext.current, java.util.Formatter(), day * DateUtils.DAY_IN_MILLIS, day * DateUtils.DAY_IN_MILLIS, DateUtils.FORMAT_SHOW_WEEKDAY, "UTC").toString()

@Composable
internal fun time(t: Long): String = DateUtils.formatDateTime(LocalContext.current, t, DateUtils.FORMAT_SHOW_TIME)

internal fun ago(t: Long): String {
    val now = System.currentTimeMillis()
    if (now - t in 0 until DateUtils.MINUTE_IN_MILLIS) return "just now"
    return DateUtils.getRelativeTimeSpanString(t, now, DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() }
}
