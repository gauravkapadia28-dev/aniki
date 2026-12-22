package app.aniki.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.unit.dp
import app.aniki.core.Check
import app.aniki.core.Checks
import app.aniki.core.Verdict
import app.aniki.record.Board
import app.aniki.record.Group
import app.aniki.record.Need
import app.aniki.record.Standing
import app.aniki.record.State

/** What the screens can ask for. */
class Actions(
    val allow: (Need) -> Unit,
    val pause: () -> Unit,
    val go: () -> Unit,
    val roundNow: () -> Unit,
    val turn: (String, Boolean) -> Unit,
    val isOn: (String) -> Boolean,
    val share: () -> Unit,
    val pickFolder: () -> Unit,
    val wholeCopy: () -> Unit,
)

private val EDGE = 20.dp

@Composable
fun RecorderScreen(board: Board, numbers: Numbers, actions: Actions, inset: PaddingValues) = Page(inset) {
    item { Status(board, numbers, actions) }
    items(board.troubles, key = { it }) { Notice(it) }
    if (numbers.needs.isNotEmpty()) {
        item { Title("To record more") }
        items(numbers.needs, key = { it.id }) { need ->
            Line(need.title, need.why) { FilledTonalButton(onClick = { actions.allow(need) }) { Text("Allow") } }
        }
    }
    item { Title("Watch") }
    item { Watch(numbers) }
    items(numbers.watch, key = { "watch " + it.title }) { Amount(it) }
    item { Title("Phone, today") }
    item {
        Quiet(
            if (numbers.phone.isEmpty()) "Nothing yet. Readings appear here a few minutes after they are taken." else "How many readings came in, and when the last one did.",
            Modifier.padding(horizontal = EDGE).padding(bottom = 6.dp),
        )
    }
    items(numbers.phone, key = { "phone " + it.title }) { Amount(it) }
}

@Composable
private fun Status(board: Board, numbers: Numbers, actions: Actions) = Column(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 8.dp)) {
    val coverage = numbers.coverage
    Row(verticalAlignment = Alignment.CenterVertically) {
        Dot(if (board.recording) Color(0xFF2E9E5B) else MaterialTheme.colorScheme.outline)
        Spacer(Modifier.width(12.dp))
        Text(
            if (board.recording) "Recording" else "Paused",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() },
        )
    }
    Spacer(Modifier.height(6.dp))
    val since = board.since
    if (since != null) Text("Without a break since ${moment(since)}", style = MaterialTheme.typography.bodyLarge)
    if (coverage != null && coverage.to - coverage.from > 60 * 60_000L) {
        val longest = coverage.longest
        Quiet(
            "${Checks.percent(coverage.share)} of the last ${Checks.span(coverage.to - coverage.from)} covered" +
                (longest?.let { ", longest gap ${Checks.span(it.length)}" } ?: ""),
            Modifier.padding(top = 2.dp),
        )
    }
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (board.recording) {
            OutlinedButton(onClick = actions.pause) { Text("Pause") }
            TextButton(onClick = actions.roundNow) { Text("Read everything now") }
        } else {
            Button(onClick = actions.go) { Text("Record") }
        }
    }
}

@Composable
private fun Watch(numbers: Numbers) {
    val link = numbers.link
    if (link == null) {
        Quiet("Nothing received yet. Open Aniki on the watch once.", Modifier.padding(horizontal = EDGE))
    } else {
        Column(Modifier.padding(horizontal = EDGE)) {
            Text("${link.watch} handed over ${link.records} records ${ago(link.at)}", style = MaterialTheme.typography.bodyLarge)
            link.trouble?.let { Quiet("The last try broke off: $it") }
            numbers.kit?.let { Quiet("No single heartbeats: $it") }
        }
    }
}

@Composable
fun SourcesScreen(board: Board, actions: Actions, inset: PaddingValues) = Page(inset) {
    item { Heading("Sources", "Each one works on its own. What is missing or not allowed is left out; the rest goes on.") }
    for (group in Group.entries) {
        val here = board.sources.filter { it.source.group == group }
        if (here.isEmpty()) continue
        item(key = group.name) { Title(group.title) }
        items(here, key = { it.source.id }) { SourceLine(it, actions) }
    }
}

@Composable
private fun SourceLine(standing: Standing, actions: Actions) {
    var on by rememberSaveable(standing.source.id) { mutableStateOf(actions.isOn(standing.source.id)) }
    val state = when (standing.state) {
        State.WORKING -> "Working"
        State.WAITING -> "Waiting: ${standing.need?.title?.lowercase()}"
        State.MISSING -> standing.detail ?: "Not on this phone"
        State.OFF -> "Off"
        State.FAILING -> "Trouble, will try again: ${standing.detail}"
        State.IDLE -> standing.detail ?: "Paused"
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(standing.source.title, style = MaterialTheme.typography.titleMedium)
            Quiet(standing.source.about)
            Text(
                state,
                style = MaterialTheme.typography.labelLarge,
                color = when (standing.state) {
                    State.WORKING -> MaterialTheme.colorScheme.primary
                    State.FAILING -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        val need = standing.need
        when {
            standing.state == State.MISSING -> Unit
            standing.state == State.WAITING && need != null -> FilledTonalButton(onClick = { actions.allow(need) }) { Text("Allow") }
            else -> Switch(
                checked = on,
                onCheckedChange = {
                    on = it
                    actions.turn(standing.source.id, it)
                },
                modifier = Modifier.semantics { contentDescription = standing.source.title },
            )
        }
    }
}

@Composable
fun ChecksScreen(checks: List<Check>, numbers: Numbers, actions: Actions, inset: PaddingValues) = Page(inset) {
    item { Heading("Checks", "What this test build has to find out about your phone and watch.") }
    if (checks.isEmpty()) item { Quiet("Working it out…", Modifier.padding(horizontal = EDGE)) }
    items(checks, key = { it.question }) { CheckCard(it) }
    item {
        Column(Modifier.padding(horizontal = EDGE, vertical = 12.dp)) {
            Button(onClick = actions.share) { Text("Share the report") }
            Quiet("It describes the devices and names the apps that write to Health Connect. Places, contacts, readings and other apps stay out of it.", Modifier.padding(top = 6.dp))
        }
    }
    item { Title("Backup") }
    item {
        Column(Modifier.padding(horizontal = EDGE)) {
            Text(
                when {
                    numbers.backupAt != null -> "Last backup ${ago(numbers.backupAt)}. A new file is added every night."
                    numbers.backupFolder -> "A folder is set; the first backup is still to come."
                    else -> "The only copy is on this phone. Pick a folder and a file is added to it every night."
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            Quiet("The ledger takes ${Checks.size(numbers.bytes.toDouble())}. Backups are not encrypted.", Modifier.padding(top = 2.dp))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(onClick = actions.pickFolder) { Text(if (numbers.backupFolder) "Change folder" else "Pick a folder") }
                TextButton(onClick = actions.wholeCopy) { Text("Save a full copy") }
            }
        }
    }
}

@Composable
private fun CheckCard(check: Check) {
    var open by rememberSaveable(check.question) { mutableStateOf(false) }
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
                    if (open) "Hide details" else "Details",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { open = !open }.padding(top = 10.dp, bottom = 4.dp),
                )
                if (open) check.details.forEach { Quiet(it, Modifier.padding(vertical = 2.dp)) }
            }
        }
    }
}

// Pieces

@Composable
private fun Page(inset: PaddingValues, content: LazyListScope.() -> Unit) =
    LazyColumn(Modifier.fillMaxSize().padding(inset), contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp), content = content)

@Composable
private fun Heading(title: String, about: String) = Column(Modifier.padding(horizontal = EDGE, vertical = 8.dp)) {
    Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
    Quiet(about, Modifier.padding(top = 4.dp))
}

@Composable
private fun Title(text: String) = Column(Modifier.padding(top = 18.dp)) {
    HorizontalDivider(Modifier.padding(bottom = 14.dp))
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = EDGE).padding(bottom = 6.dp).semantics { heading() },
    )
}

@Composable
private fun Line(title: String, about: String, action: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Quiet(about)
        }
        action()
    }

@Composable
private fun Amount(tally: Tally) = Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 5.dp)) {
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
private fun Notice(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.error,
    modifier = Modifier.padding(horizontal = EDGE, vertical = 8.dp),
)

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Dot(color: Color) = Box(Modifier.size(14.dp).clip(CircleShape).background(color))

@Composable
private fun moment(t: Long): String = DateUtils.formatDateTime(
    LocalContext.current, t,
    DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL,
)

@Composable
private fun time(t: Long): String = DateUtils.formatDateTime(LocalContext.current, t, DateUtils.FORMAT_SHOW_TIME)

private fun ago(t: Long): String = DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() }
