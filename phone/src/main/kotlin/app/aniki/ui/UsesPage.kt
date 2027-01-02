package app.aniki.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.core.Streams
import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Side
import app.aniki.engine.Use
import app.aniki.engine.Uses
import app.aniki.engine.find.Found

/** A kind of reading, and what becomes of it in a few words. [page] has the rest, and is null where nothing uses it. */
class StreamUse(val title: String, val about: String, val page: String?)

/** A line, with more [about] it where there is any. [page] is null while there is nothing more to see of it. */
class UseLine(val title: String, val about: String?, val page: String?)

/** All that rests on one kind of reading, sort by sort. */
class UsesStory(val title: String, val about: String, val groups: List<Pair<String, List<UseLine>>>)

/** Says what becomes of each kind of reading (E37, T8). [standing] puts how a method stands into words, and [found] is what the last night found. */
class UseWords(private val register: Register, private val results: Map<String, Result>, private val found: Found?, private val standing: (Result?) -> String) {
    private val uses = Uses(register, results)

    /** Those that somebody reads. Of Health Connect's the list of streams has no names. */
    private val read by lazy { register.worked.flatMapTo(sortedSetOf()) { m -> m.ways.flatMap { it.reads } } }

    /** The streams of a source that [brings] these, where a name can end in a star. [there] are those that the ledger has. */
    fun streams(brings: List<String>, there: Collection<String>): List<StreamUse> {
        val all = brings.flatMap { one -> if (one.endsWith(".*")) (Streams.all.map { it.name } + read + there).filter { it.startsWith(one.dropLast(1)) } else listOf(one) }.distinct()
        return all.map { stream ->
            val n = uses.of(stream).size
            StreamUse(Streams.describe(stream).title, if (n > 0) "Used by $n" else idle(stream), if (n > 0) Page.uses(stream) else null)
        }
    }

    fun story(stream: String): UsesStory {
        val some = uses.of(stream)
        return UsesStory(
            Streams.describe(stream).title, if (some.isEmpty()) idle(stream) else "Used by ${some.size}. Each reads it, or rests on something that does.",
            some.groupBy { SORTS.getValue(it.sort) }.map { (title, those) -> title to those.map(::line) },
        )
    }

    private fun idle(stream: String): String = Uses.reason(stream)?.let { "${it.replaceFirstChar(Char::uppercase)}." } ?: "Recorded, and used by nothing yet."

    private fun line(use: Use): UseLine = when (use.sort) {
        Use.Sort.NUMBER -> UseLine(use.title, "A number for each day", Page.measure(use.id))
        Use.Sort.METHOD -> UseLine(use.title, standing(results[use.id]), Page.method(use.id))
        Use.Sort.QUESTION -> asked(use, found?.links.orEmpty().firstOrNull { it.id == use.id && !it.held }?.id)
        Use.Sort.CASE -> asked(use, found?.cases.orEmpty().filter { it.id.substringBefore('>') == use.id }.maxByOrNull { it.sure }?.id)
        Use.Sort.TOOL -> UseLine(use.title, register.tools.firstOrNull { it.id == use.id }?.question ?: "It looks closer at what was found", Page.tool(use.id))
    }

    private fun asked(use: Use, id: String?) = UseLine(use.title, if (id == null) "Not asked yet. That takes some weeks of days." else "Asked every night", id?.let(Page::finding))

    private companion object {
        val SORTS = mapOf(
            Use.Sort.NUMBER to "Numbers", Use.Sort.METHOD to "Worked out from them", Use.Sort.QUESTION to "Questions about your days", Use.Sort.CASE to "Questions about your days", Use.Sort.TOOL to "Closer looks",
        )
    }
}

/** What becomes of one kind of reading, on the page of its source. */
@Composable
internal fun StreamUseLine(use: StreamUse, actions: Actions) = use.page?.let { Into(use.title, use.about) { actions.open(it) } } ?: Still(use.title, use.about)

@Composable
internal fun UsesPage(stream: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    UsesPageOf(fresh(stream, 60_000) { model.worked(Side.WITH).uses().story(stream) } ?: return, actions, inset)
}

@Composable
internal fun UsesPageOf(story: UsesStory, actions: Actions, inset: PaddingValues) = ListPage(inset) {
    item { Heading(story.title, story.about) }
    for ((title, lines) in story.groups) {
        item { Title(title) }
        items(lines) { UseLineOf(it, actions) }
    }
}

@Composable
internal fun UseLineOf(line: UseLine, actions: Actions) = if (line.page == null) Still(line.title, line.about) else HitLine(Hit(line.page, line.title, line.about.orEmpty()), actions)

/** A tool that looks closer at what was found, and what it goes by. */
@Composable
internal fun ToolPage(id: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    val story = model.worked(Side.WITH).tool(id) ?: return
    ListPage(inset) {
        item { Heading(story.title, story.question) }
        if (story.rests.isNotEmpty()) item { Title("What it goes by") }
        items(story.rests) { UseLineOf(it, actions) }
    }
}

/** A line that leads nowhere. */
@Composable
internal fun Still(title: String, about: String?) = Column(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 10.dp), verticalArrangement = Arrangement.Center) {
    Text(title, style = MaterialTheme.typography.bodyLarge)
    about?.let { Quiet(it) }
}
