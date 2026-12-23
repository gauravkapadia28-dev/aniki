package app.aniki.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.record.sources.Opened
import app.aniki.record.sources.Outcome
import app.aniki.record.sources.Reading
import kotlinx.coroutines.launch

/** A file that the owner picked or shared: what is in it, how it is to be read, and then its way into the ledger. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddPage(uri: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    var opened by remember(uri) { mutableStateOf<Result<Opened>?>(null) }
    var glance by remember(uri) { mutableStateOf<Glance?>(null) }
    var name by rememberSaveable(uri) { mutableStateOf("") }
    var time by rememberSaveable(uri) { mutableIntStateOf(-1) }
    var end by rememberSaveable(uri) { mutableIntStateOf(-1) }
    var self by rememberSaveable(uri) { mutableStateOf<String?>(null) }
    var said by rememberSaveable(uri) { mutableStateOf<String?>(null) }
    var busy by remember(uri) { mutableStateOf(false) }
    var done by rememberSaveable(uri) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun how() = Reading(name.trim(), time, end.takeIf { it >= 0 && it != time })
    LaunchedEffect(uri) {
        val it = model.adding.open(uri)
        it.getOrNull()?.let { file ->
            if (file.table != null && time < 0) model.adding.guess(file).let { how ->
                name = how.name
                time = how.time
                end = how.end ?: -1
            }
            if (file.chat != null && self == null) self = model.adding.self(file)
        }
        opened = it
    }
    val file = opened?.getOrNull()
    LaunchedEffect(file, time, end) { if (file != null) glance = model.adding.glance(file, how()) }

    ListPage(inset) {
        item { Heading("Add a file", file?.name ?: if (opened == null) "Reading it…" else "It can't be added") }
        opened?.exceptionOrNull()?.let { e -> item { Notice("${(e.message ?: e.javaClass.simpleName).replaceFirstChar { it.uppercase() }}.") } }
        val seen = glance
        if (file == null || seen == null) return@ListPage
        val chat = file.chat
        if (chat != null) {
            item { Facts(listOfNotNull("A conversation" to "${String.format("%,d", seen.rows)} messages", file.title?.let { "Called" to it }, "From" to seen.from, "To" to seen.to), null) {} }
            if (!done) chips("Which of them are you?", chat.people.take(PEOPLE), { it == self }) { self = it }
        } else {
            val table = file.table!!
            val times = file.times.keys.toList()
            item { Facts(listOf("A table" to "${String.format("%,d", seen.rows)} rows with a time" + if (seen.left > 0) ", and ${seen.left} without" else "", "From" to seen.from, "To" to seen.to), null) {} }
            if (!done) {
                item {
                    OutlinedTextField(name, { name = it }, label = { Text("What is it? A word is enough") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 8.dp))
                }
                chips("The time is in", times.map(table.header::get), { it == table.header.getOrNull(time) }) { time = table.header.indexOf(it) }
                if (times.size > 1) chips("And the end in", times.filter { it != time }.map(table.header::get), { it == table.header.getOrNull(end) }) { end = if (table.header.indexOf(it) == end) -1 else table.header.indexOf(it) }
            }
        }
        item { Title(if (chat != null) "How it begins" else "The first rows, as Aniki reads them") }
        items(seen.first) { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 3.dp)) }
        item {
            Column(Modifier.padding(horizontal = EDGE, vertical = 12.dp)) {
                said?.let { Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 10.dp)) }
                if (done) Button(onClick = actions.back) { Text("Done") } else {
                    Button(
                        onClick = {
                            busy = true
                            said = null
                            scope.launch {
                                model.adding.store(file, how(), self).fold(
                                    {
                                        said = words(it)
                                        done = true
                                    },
                                    { said = "It didn't work: ${it.message ?: it.javaClass.simpleName}" },
                                )
                                busy = false
                            }
                        },
                        enabled = !busy && seen.rows > 0 && if (chat != null) self != null else name.isNotBlank(),
                    ) { Text(if (busy) "Adding…" else "Add it") }
                    Quiet("The file stays as it is. Adding it again later brings in only what is new.", Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

private const val PEOPLE = 30

private fun words(o: Outcome): String = listOfNotNull(
    if (o.new == 0) "Nothing new was in it." else "${String.format("%,d", o.new)} are in the ledger now.",
    if (o.known > 0) "${String.format("%,d", o.known)} were there already." else null,
    if (o.left > 0) "${String.format("%,d", o.left)} were left out, because they have no time or are from somebody you left out." else null,
).joinToString(" ")

/** A question with its answers beside each other. */
@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.chips(title: String, all: List<String>, chosen: (String) -> Boolean, choose: (String) -> Unit) = item {
    Column(Modifier.padding(horizontal = EDGE, vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (one in all) FilterChip(selected = chosen(one), onClick = { choose(one) }, label = { Text(one) })
        }
    }
}

/** On the page of the source: the way to add another one, and what was added so far. */
internal fun LazyListScope.addedOf(kinds: List<Hit>, actions: Actions) {
    item { Title("What you have added") }
    item { Line("Another file", "Or share it with Aniki from the app that has it.") { FilledTonalButton(onClick = actions.pickFile) { Text("Choose") } } }
    items(kinds, key = { it.page }) { HitLine(it, actions) }
}

/** One kind of file that was added. */
@Composable
internal fun TablePage(stream: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    val kind = fresh(stream, 60_000) { model.adding.kind(stream) }
    ListPage(inset) {
        if (kind == null) return@ListPage
        item { Heading(kind.title, "From files that you added.") }
        item { Facts(kind.facts, null) {} }
        item { Title("The last ones") }
        items(kind.last, key = { it.stored.id }) { ToldLine(it, actions) }
        item { EraseLine("All of this kind", Page.table(stream), actions) }
    }
}
