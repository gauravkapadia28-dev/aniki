package app.aniki.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aniki.Aniki
import app.aniki.engine.Measure
import app.aniki.engine.Register
import app.aniki.made.Lone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How many of the daily numbers one source tells by itself, how many are lost without it, and what the first are called. */
class Giver(val source: String, val known: Int, val lost: Int, val titles: List<String>)

/** What each source gives away, of [all] daily numbers that were compared. Those that give away the most come first. */
class Gives(val says: String, val all: Int, val some: List<Giver>)

/** Puts the [rows] of the last finished chapter together, or gives null while there are none. [measures] are in the order in which they are named. */
fun gives(rows: List<Lone>, measures: List<Measure>, nameOf: (String) -> String): Gives? {
    if (rows.isEmpty()) return null
    val all = rows.map { it.measure }.distinct().size
    val some = rows.groupBy { it.source }.map { (source, own) ->
        val known = own.filter { it.known }.map { it.measure }.toSet()
        Giver(source, known.size, own.count { it.lost }, measures.filter { it.id in known }.map { it.title })
    }.filter { it.known + it.lost > 0 }.sortedWith(compareByDescending<Giver> { it.known }.thenByDescending { it.lost }.thenBy { it.source })
    val first = some.firstOrNull()?.takeIf { it.known > 0 }
    val titles = first?.titles.orEmpty().map(::small)
    val numbers = if (all == 1) "daily number" else "daily numbers"
    val says = when {
        first == null -> "No source alone gives away a daily number."
        titles.size < 2 -> "${nameOf(first.source)} alone gives away ${first.known} of the $all $numbers${titles.firstOrNull()?.let { ", $it" }.orEmpty()}."
        else -> "${nameOf(first.source)} alone gives away ${first.known} of the $all $numbers, among them ${titles[0]} and ${titles[1]}."
    }
    return Gives(says, all, some)
}

/** A title within a sentence. One that begins with an abbreviation stays as it is. */
private fun small(title: String) = if (title.getOrNull(1)?.isUpperCase() == true) title else title.replaceFirstChar { it.lowercase() }

@Composable
internal fun GivesPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    val (told, dates) = fresh(Page.GIVES, 60_000) {
        withContext(Dispatchers.IO) {
            val made = model.getApplication<Aniki>().made.with
            gives(made.alone(), Register.own.measures, actions.nameOf) to made.aloneSpan()
        }
    } ?: return
    val how = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
    GivenPage(told, dates?.let { model.story.date(it.first, how) to model.story.date(it.last, how) }, actions, inset)
}

/** No sentence here calls a source bad or says to switch it off (P5). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GivenPage(told: Gives?, dates: Pair<String, String>?, actions: Actions, inset: PaddingValues) = ListPage(inset) {
    item { Heading("What gives you away", "What each source tells about you, alone or missing") }
    if (told == null) {
        item { Quiet("This comes after the first 28 finished days, on a night while the phone charges.", Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
        return@ListPage
    }
    item { Text(told.says, Modifier.padding(horizontal = EDGE, vertical = 6.dp), style = MaterialTheme.typography.titleLarge) }
    if (told.some.isNotEmpty()) item {
        FlowRow(Modifier.padding(horizontal = EDGE, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Legend(MaterialTheme.colorScheme.primary, "known from it alone")
            Legend(MaterialTheme.colorScheme.outline, "lost without it")
        }
    }
    items(told.some, key = { "source ${it.source}" }) { GiverLine(it, told.all, actions) }
    if (dates != null) item { Quiet("Worked out on this phone from ${dates.first} to ${dates.second}. Nothing was sent anywhere.", Modifier.padding(horizontal = EDGE, vertical = 10.dp)) }
}

@Composable
private fun Legend(color: Color, word: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Dot(color, 8.dp)
    Quiet(word, Modifier.padding(start = 6.dp))
}

@Composable
private fun GiverLine(one: Giver, all: Int, actions: Actions) {
    val name = actions.nameOf(one.source)
    val titles = one.titles.take(3).mapIndexed { i, title -> if (i == 0) title else small(title) }.joinToString(", ")
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { actions.open(Page.source(one.source)) }
            .semantics { contentDescription = listOf(name, "${one.known} known from it alone", "${one.lost} lost without it", titles).filter { it.isNotEmpty() }.joinToString(". ") }
            .padding(horizontal = EDGE, vertical = 8.dp),
    ) {
        Text(name, style = MaterialTheme.typography.bodyLarge)
        Counted(one.known, all, MaterialTheme.colorScheme.primary)
        Counted(one.lost, all, MaterialTheme.colorScheme.outline)
        if (titles.isNotEmpty()) Quiet(titles, Modifier.padding(top = 2.dp))
    }
}

/** A bar as long as the share that [n] has of [all], with the number at its right. */
@Composable
private fun Counted(n: Int, all: Int, color: Color) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.weight(1f)) { if (n > 0) Share(n / all.toFloat(), color) }
    Quiet("$n", Modifier.padding(start = 10.dp))
}
