package app.aniki.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.core.Check
import app.aniki.core.Checks
import app.aniki.core.Coverage
import app.aniki.core.Streams
import app.aniki.core.Verdict
import app.aniki.record.Board
import app.aniki.record.State

private const val BATTERY_CHECK = "What does Aniki take from the battery?"
private const val STORAGE_CHECK = "How much storage does a day take?"

/** What the recorder missed in the last seven days. */
@Composable
fun GapsScreen(model: MainModel, actions: Actions, inset: PaddingValues) {
    val numbers by model.numbers.collectAsState()
    val coverage = numbers.coverage
    val gaps = coverage?.gaps.orEmpty().sortedByDescending { it.from }
    ListPage(inset) {
        item { Heading("Gaps", "When Aniki didn't record, in the last 7 days.") }
        when {
            coverage == null -> item { Quiet("Nothing recorded yet.", Modifier.padding(horizontal = EDGE)) }
            gaps.isEmpty() -> item { Quiet("None in the last 7 days.", Modifier.padding(horizontal = EDGE)) }
        }
        items(gaps, key = { "gap ${it.from}" }) { gap ->
            Column(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { actions.open(Page.moment(gap.from)) }.padding(horizontal = EDGE, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(date(gap.from), style = MaterialTheme.typography.titleMedium)
                Text("${time(gap.from)} to ${time(gap.to)}, ${Checks.span(gap.length)}", style = MaterialTheme.typography.bodyLarge)
                Quiet(Happenings.why(gap.why))
            }
        }
    }
}

/** What the battery costs, and what is held back to spare it. */
@Composable
fun BatteryScreen(board: Board, model: MainModel, actions: Actions, inset: PaddingValues) {
    val checks by model.checks.collectAsState()
    val check = checks.firstOrNull { it.question == BATTERY_CHECK }
    ListPage(inset) {
        item { Heading("Battery", "What Aniki takes from the battery, and what it leaves for later.") }
        if (checks.isEmpty()) item { Quiet("Working it out…", Modifier.padding(horizontal = EDGE)) }
        check?.let { item { CheckCard(it, open = true) } }
        item { Column(Modifier.padding(horizontal = EDGE)) { Slowed(board, actions) } }
    }
}

/** How much room the ledger takes, and which streams take most of it. */
@Composable
fun StorageScreen(model: MainModel, inset: PaddingValues) {
    val numbers by model.numbers.collectAsState()
    val checks by model.checks.collectAsState()
    val totals = fresh("storage", 30_000) { model.totals() }
    val check = checks.firstOrNull { it.question == STORAGE_CHECK }
    val largest = totals.orEmpty().sortedByDescending { it.bytes }.take(10)
    ListPage(inset) {
        item { Heading("Storage", "How much room the ledger takes on this phone.") }
        item { Text(Checks.size(numbers.bytes.toDouble()), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = EDGE, vertical = 4.dp)) }
        if (checks.isEmpty()) item { Quiet("Working it out…", Modifier.padding(horizontal = EDGE)) }
        check?.let { item { CheckCard(it, open = true) } }
        item { Title("The streams that take the most room") }
        if (totals != null && largest.isEmpty()) item { Quiet("Nothing recorded yet.", Modifier.padding(horizontal = EDGE)) }
        items(largest, key = { "stream ${it.stream}" }) { total ->
            Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 6.dp)) {
                Text(Streams.describe(total.stream).title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text(Checks.size(total.bytes.toDouble()), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** The backups, the copy on the computer and the files from before they were locked. */
@Composable
fun BackupPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    val numbers by model.numbers.collectAsState()
    ListPage(inset) {
        item { Heading("Backup", "A copy for when this phone is lost.") }
        backups(numbers, actions)
        olderFiles(numbers, actions)
    }
}

/** Who may look into the app. */
@Composable
fun LockPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    val guarded by model.guarded.collectAsState()
    ListPage(inset) {
        item { Heading("Lock", "A lock against others.") }
        whoMayLook(guarded, actions)
    }
}

/** What was brought in from files, and the way to add another one. */
@Composable
fun FilesPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    val numbers by model.numbers.collectAsState()
    val kinds = fresh("files") { model.adding.kinds() }
    ListPage(inset) {
        item { Heading("Files you added", "What came from files.") }
        item { Title("Samsung Health's export") }
        item { Export(numbers) }
        addedOf(kinds.orEmpty(), actions)
        if (kinds != null && kinds.isEmpty()) item { Quiet("None. Aniki does without them.", Modifier.padding(horizontal = EDGE)) }
    }
}

/** One line of the recorder's tab, and the page it opens. */
class Setting(val title: String, val about: String, val page: String)

/**
 * What stands on the recorder's tab about each of its pages. [last] is when something was read last, [gaps] the line about them,
 * [kinds] how many kinds of files were added, or null while nobody has looked, and [ago] says how long ago something was.
 */
internal fun settings(board: Board, numbers: Numbers, checks: List<Check>, causes: List<Cause>, kinds: Int?, guarded: Boolean, last: String?, gaps: String, ago: (Long) -> String): List<Setting> {
    val (passed, all) = counted(checks)
    return listOf(
        Setting("Sources", listOfNotNull("${board.sources.count { it.state == State.WORKING }} of ${board.sources.size} are on", held(causes)).joinToString(". "), Page.SOURCES),
        Setting("What was read", last?.let { "Last at $it" } ?: "Nothing read yet", Page.READS),
        Setting("Gaps", gaps, Page.GAPS),
        Setting("Battery", numbers.cost?.let { "About ${Checks.one(it)}% of a full battery a day" } ?: "Needs a whole day first", Page.BATTERY),
        Setting("Storage", storageLine(numbers.bytes, checks.firstOrNull { it.question == STORAGE_CHECK }), Page.STORAGE),
        Setting("Backup", if (numbers.backupTrouble != null) "The last try didn't work" else numbers.backupAt?.let { "Last one ${ago(it)}" } ?: "None yet", Page.BACKUP),
        Setting("Lock", if (guarded) "Asks for your fingerprint or PIN" else "Off", Page.LOCK),
        Setting("Files you added", when (kinds) { null -> "Looking…"; 0 -> "None"; 1 -> "1 kind"; else -> "$kinds kinds" }, Page.FILES),
        Setting("Checks and tests", if (checks.isEmpty()) "Test report" else "$passed of $all checks passed. Test report", Page.CHECKS),
        Setting("Every right, one by one", "What Aniki's apps may do, and what they leave alone", Page.RIGHTS),
    )
}

/** How many checks have passed, and of how many. Those that only tell something can't pass. */
internal fun counted(checks: List<Check>): Pair<Int, Int> = checks.filter { it.verdict != Verdict.INFO }.let { some -> some.count { it.verdict == Verdict.PASSED } to some.size }

/** The gaps of today and yesterday in one line. The ranges run from midnight to the last millisecond of the day. */
internal fun gapsLine(coverage: Coverage?, today: LongRange, yesterday: LongRange): String {
    if (coverage == null) return "Nothing recorded yet"
    fun inside(range: LongRange): Long = coverage.gaps.sumOf { gap ->
        maxOf(0L, minOf(gap.to, range.last + 1) - maxOf(gap.from, range.first))
    }
    val t = inside(today)
    val y = inside(yesterday)
    return "${if (t == 0L) "none" else Checks.span(t)} today, ${if (y == 0L) "none" else Checks.span(y)} yesterday".replaceFirstChar { it.uppercase() }
}

/** The size of the ledger and, once there is a whole day, how much one day takes. */
internal fun storageLine(bytes: Long, check: Check?): String {
    val size = Checks.size(bytes.toDouble())
    return if (check == null || check.verdict == Verdict.WAITING) size else "$size, ${check.finding}"
}
