package app.aniki.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.engine.find.Event
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Group
import app.aniki.engine.find.Stand
import app.aniki.made.Review

/**
 * What the tab shows (S9). [found] is what the last night left, and [links] those of it that may be shown: none that is held back, and
 * none that the owner set aside. [groups] are the standing ones, and [apart] says whether other ones stand without what was entered.
 */
class FindingsStory(val found: Found?, val links: List<FoundLink>, val groups: List<Group>, val reviews: List<Review>, val apart: Boolean) {
    /** What is on trial and at least a little likely, the surest first, and how many more there are. */
    val trial: List<FoundLink> = links.filter { it.state == Stand.TRIAL && it.sure >= LIKELY }.sortedByDescending { it.sure }
    val less: Int = links.count { it.state == Stand.TRIAL } - trial.size

    val faded: List<FoundLink> = links.filter { it.state == Stand.FADED }.sortedByDescending { link -> link.moves.lastOrNull()?.first ?: 0 }

    /** What happened within a year, the newest first. */
    val events: List<Event> = found?.events.orEmpty().filter { it.firstAfter > found!!.finished - YEAR }.sortedByDescending { it.firstAfter }

    /** What stands in the place of the standing findings while there are none. */
    val none: String? = when {
        found == null -> "Not worked out yet. That happens while the phone is on the charger."
        found.finished == -1L || found.links.isEmpty() -> "Nothing yet. Aniki needs at least four weeks of days before it can ask."
        groups.isEmpty() -> "Nothing stands yet. A strong link takes about half a year, a modest one more than a year."
        else -> null
    }

    val fooled: String = fooled(found?.check?.wrong)

    companion object {
        /** [alone] is what the version without entries found, [left] the names that were set aside, and [families] the family of each measure. */
        fun of(found: Found?, alone: Found?, reviews: List<Review>, left: Set<String>, families: Map<String, String>): FindingsStory {
            fun shown(some: Found) = some.links.filter { !it.held && nameOf(it.id) !in left }
            fun standing(some: Found) = shown(some).filter { it.state == Stand.STANDS }
            return FindingsStory(
                found, found?.let(::shown).orEmpty(), found?.let { Found.groups(standing(it), families) }.orEmpty(), reviews.sortedByDescending { it.date },
                found != null && alone != null && standing(found).map { it.id }.toSet() != standing(alone).map { it.id }.toSet(),
            )
        }

        /** The name under which the owner's words about a link are kept. */
        fun nameOf(id: String) = "link:$id"

        /** How easily the search is fooled (E12), from how many of 20 shuffled copies of the days it found something in. */
        fun fooled(wrong: Int?): String = when {
            wrong == null -> "Aniki tests itself on shuffled days once there are 12 weeks."
            wrong < TOO_OFTEN -> "On shuffled copies of your days, the same search found something in $wrong of 20."
            else -> "On shuffled copies of your days, the same search found something in $wrong of 20. That is too often, so nothing new is shown until a later check passes."
        }

        /** From when to when a link stood that has faded. */
        fun stood(link: FoundLink, date: (Long) -> String): String {
            fun last(to: Stand) = link.moves.lastOrNull { it.second == to }?.first?.let(date)
            return listOfNotNull(last(Stand.STANDS)?.let { "Stood from $it" }, last(Stand.FADED)?.let { "to $it" }).joinToString(" ")
        }

        /** What else a group says: the measures in which its other links differ from the first, each once. */
        fun also(group: Group, title: (String) -> String): String? {
            val others = group.also.map { title(if (it.y == group.first.y) it.x else it.y) }.distinct()
            return if (others.isEmpty()) null else "Also: ${others.joinToString(", ")}"
        }

        private const val LIKELY = 0.10
        private const val TOO_OFTEN = 4
        private const val YEAR = 365L
    }
}

/** What goes with what, and what was different after something happened. */
@Composable
fun FindingsScreen(model: MainModel, actions: Actions, inset: PaddingValues) {
    val story = fresh("findings", 60_000) { model.findings() }
    FindingsPage(story, model.words, model::titled, model::dated, actions, inset) { AskLine(actions, "long") }
}

@Composable
internal fun FindingsPage(story: FindingsStory?, words: LinkWords, titled: (String) -> String, dated: (Long) -> String, actions: Actions, inset: PaddingValues, ask: @Composable () -> Unit) {
    // The folds that are open, by their names.
    var unfolded by rememberSaveable { mutableStateOf("") }
    ListPage(inset) {
        item { Heading("Findings", "What goes with what on your days, and what was different after something happened.") }
        if (story == null) return@ListPage
        fun fold(name: String, title: String, about: String, inside: LazyListScope.() -> Unit) {
            val names = unfolded.split(' ')
            item(key = "fold $name") { Fold(title, about, name in names) { unfolded = (if (name in names) names - name else names + name).joinToString(" ") } }
            if (name in names) inside()
        }
        fun sentence(link: FoundLink) = words.sentence(link.x, link.y, link.lag, link.sign)
        if (story.apart) item { Apart(Page.VERSIONS, actions) }
        item { ask() }
        item { Title("Standing") }
        story.none?.let { item { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) } }
        items(story.groups, key = { "stands ${it.first.id}" }) { FoundLine(sentence(it.first), it.first, FindingsStory.also(it, titled), actions) }
        if (story.events.isNotEmpty()) {
            item { Title("After something happened") }
            items(story.events, key = { "event ${it.kind} ${it.lastBefore}" }) { Into(words.title(it), words.lines(it).first()) { actions.open(Page.event(it.kind.name, it.lastBefore)) } }
        }
        val asked = story.found?.asked ?: 0
        val trials = story.trial.size + story.less
        if (trials > 0) fold("trial", "On trial", many(trials, "question")) {
            items(story.trial, key = { "trial ${it.id}" }) { Into(sentence(it), words.soFar(it, asked)) { actions.open(Page.finding(it.id)) } }
            if (story.less > 0) item { Quiet("${story.less} more below 10%", Modifier.padding(horizontal = EDGE, vertical = 8.dp)) }
        }
        if (story.faded.isNotEmpty()) fold("faded", "Faded", many(story.faded.size, "finding")) {
            items(story.faded, key = { "faded ${it.id}" }) { Into(sentence(it), FindingsStory.stood(it, dated)) { actions.open(Page.finding(it.id)) } }
        }
        if (story.reviews.isNotEmpty()) fold("back", "Looking back", many(story.reviews.size, "review")) {
            items(story.reviews, key = { "review ${it.date}" }) { Into("${dated(it.from)} to ${dated(it.date)}", null) { actions.open(Page.review(it.date)) } }
        }
        item { Quiet(story.fooled, Modifier.padding(horizontal = EDGE, vertical = 8.dp)) }
        item { Quiet(LinkWords.NOT_WHY, Modifier.padding(horizontal = EDGE, vertical = 8.dp)) }
    }
}

/** A standing link: its [sentence], how sure it is, and what else says the same. One that has become doubtful says so in place of the dots. */
@Composable
internal fun FoundLine(sentence: String, link: FoundLink, also: String?, actions: Actions) = Column(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { actions.open(Page.finding(link.id)) }.padding(horizontal = EDGE, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    Text(sentence, style = MaterialTheme.typography.bodyLarge)
    if (link.state == Stand.STANDS && link.sure < 0.6) Quiet("Losing ground") else Sure(Certainty.of(link.sure))
    also?.let { Quiet(it) }
}
