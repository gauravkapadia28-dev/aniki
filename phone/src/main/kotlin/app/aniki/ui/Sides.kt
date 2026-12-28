package app.aniki.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.engine.Register
import app.aniki.engine.Side

/** Whether the screens show what the other version has as well. They do so only behind [VersionsPage] and behind a mark (V6). */
val LocalBoth = staticCompositionLocalOf { false }

/** What the screens call the two versions. */
val Side.title get() = if (this == Side.ALONE) "Devices alone" else "With your entries"

/** What the version on the screen has, and what the other one has. [there] is null where only this one is shown, and [apart] when they differ. */
class Beside<T>(val here: T?, val there: T?, val apart: Boolean)

/** Asks both versions, if there are two. Without a place for both, the other one only tells whether it differs, or stands in when this one has nothing. */
@Composable
internal fun <T> besides(key: Any?, model: MainModel, every: Long = 60_000, load: suspend (Side) -> T?): Beside<T>? {
    val both = LocalBoth.current
    return fresh(key to both, every) {
        val here = load(Side.WITH)
        val there = if (model.parted.value) load(Side.ALONE) else null
        Beside(here, there.takeIf { both || here == null }, model.parted.value && said(here) != said(there))
    }
}

/** What there is to compare in something that a screen shows. */
private fun said(it: Any?): Any? = when (it) {
    is EpisodeStory -> listOf(it.title, it.facts, it.wrong)
    is PlaceStory -> it.facts + said(it.others)
    is TieStory -> it.facts to it.days.map(::said)
    is KindStory -> it.facts
    is NowStory -> it.says to it.lines.map(::said)
    is MethodStory -> listOf(it.words ?: it.state, it.says)
    is MeasureStory -> it.days.map(::said)
    is FigureStory -> it.facts
    is Reply -> it.title to it.about
    is Hits -> it.title to it.some.map(::said)
    is Hit -> it.page to it.about
    is List<*> -> it.map(::said)
    else -> it
}

/** The small mark on a screen where the two versions differ. It leads to both of them. */
@Composable
internal fun Apart(page: String, actions: Actions) {
    // Where both are shown already, the other one has nothing to show.
    if (LocalBoth.current) Quiet("${Side.ALONE.title}: nothing of this is known.", Modifier.padding(horizontal = EDGE, vertical = 6.dp))
    else TextButton(onClick = { actions.open(page) }, Modifier.padding(horizontal = 8.dp)) { Text("≠ Your entries change something here") }
}

/** The one place where the two versions stand beside each other (V6): what they conclude, and on which days they differ. */
@Composable
internal fun VersionsPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    val days = fresh("versions", 60_000) { model.story.apart() }
    val with = fresh("versions with", 60_000) { model.worked(Side.WITH).sentences() }
    val alone = fresh("versions alone", 60_000) { model.worked(Side.ALONE).sentences() }
    ListPage(inset) {
        item {
            Heading(
                "With and without your entries",
                "Everything is worked out twice: once with all that you entered yourself, in Guna or here, and once from the devices alone. Everywhere else you see the version with your entries. Here you see both.",
            )
        }
        if (!model.parted.value) {
            item { Quiet("You haven't entered anything yet, so there is only one version.", Modifier.padding(horizontal = EDGE)) }
            return@ListPage
        }
        item { Title("What they conclude differently") }
        if (with == null || alone == null || days == null) return@ListPage
        val apart = Register.own.on(Side.ALONE).methods.filter { with[it.id] != alone[it.id] }
        if (apart.isEmpty()) item { Quiet("Nothing so far. Both say the same.", Modifier.padding(horizontal = EDGE)) }
        items(apart) { m -> HitLine(Hit(Page.both(Page.method(m.id)), m.title, "${Side.WITH.title}: ${with[m.id] ?: "nothing yet"}\n${Side.ALONE.title}: ${alone[m.id] ?: "nothing yet"}"), actions) }
        item { Title("Days that differ") }
        if (days.isEmpty()) item { Quiet("None in the last ${Story.COMPARED} days.", Modifier.padding(horizontal = EDGE)) }
        items(days) { HitLine(it, actions) }
        item { Title("Ask both") }
        item { AskBar(model, actions) }
    }
}

/** Writes below each value what the other version has instead (V6). */
internal fun List<Pair<String, String>>.beside(others: List<Pair<String, String>>?): List<Pair<String, String>> {
    val there = others?.toMap() ?: return this
    val other = Side.ALONE.title
    return map { (name, value) -> name to if (there[name] == value) value else "$value\n$other: ${there[name] ?: "nothing"}" } +
        others.filter { (name, _) -> none { it.first == name } }.map { (name, value) -> name to "Nothing\n$other: $value" }
}

/** The same for what was found, or belongs to a day or a place. */
internal fun List<Hits>.besideHits(others: List<Hits>?): List<Hits> {
    val there = others?.flatMap { it.some }?.associateBy { it.page } ?: return this
    return map { hits -> Hits(hits.title, hits.some.map { h -> there[h.page]?.takeIf { it.about != h.about }?.let { Hit(h.page, h.title, "${h.about}\n${Side.ALONE.title}: ${it.about}") } ?: h }) }
}
