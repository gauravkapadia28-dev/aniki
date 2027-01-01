package app.aniki.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aniki.engine.Measure
import app.aniki.engine.find.Event
import app.aniki.engine.find.FADES
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Group
import app.aniki.engine.find.Leaning
import app.aniki.engine.find.STANDS
import app.aniki.engine.find.Saved
import app.aniki.engine.find.Stand
import app.aniki.engine.find.What
import app.aniki.made.Review
import app.aniki.made.Verdict

/**
 * What the tab shows (S9). [found] is what the last night left, and [links] those of it that may be shown: none that is held back, and
 * none that the owner set aside. [groups] are the standing ones, and [apart] says whether other ones stand without what was entered.
 * [saved] are the questions that the owner wants tested.
 */
class FindingsStory(val found: Found?, val links: List<FoundLink>, val groups: List<Group>, val reviews: List<Review>, val apart: Boolean, val saved: List<Saved> = emptyList()) {
    /** What is on trial and at least a little likely, the surest first, and how many more there are. */
    val trial: List<FoundLink> = links.filter { it.state == Stand.TRIAL && it.sure >= LIKELY }.sortedByDescending { it.sure }
    val less: Int = links.count { it.state == Stand.TRIAL } - trial.size

    val faded: List<FoundLink> = links.filter { it.state == Stand.FADED }.sortedByDescending { link -> link.moves.lastOrNull()?.first ?: 0 }

    /** What came of each saved question. It has no link until the night after. On the same day, which of the two is named first says nothing. */
    val yours: List<Pair<Saved, FoundLink?>> = saved.map { s -> s to found?.links?.firstOrNull { it.lag == s.lag && (it.x == s.x && it.y == s.y || s.lag == 0 && it.x == s.y && it.y == s.x) } }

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
        fun of(found: Found?, alone: Found?, reviews: List<Review>, left: Set<String>, families: Map<String, String>, saved: List<Saved> = emptyList()): FindingsStory {
            fun shown(some: Found) = some.links.filter { !it.held && nameOf(it.id) !in left }
            fun standing(some: Found) = shown(some).filter { it.state == Stand.STANDS }
            return FindingsStory(
                found, found?.let(::shown).orEmpty(), found?.let { Found.groups(standing(it), families) }.orEmpty(), reviews.sortedByDescending { it.date },
                found != null && alone != null && standing(found).map { it.id }.toSet() != standing(alone).map { it.id }.toSet(), saved,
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

        /** How a question that the owner saved is doing. */
        fun doing(link: FoundLink?, asked: Int, words: LinkWords): String = when {
            link == null -> "Its first day comes tonight"
            // What is held back isn't told as a finding.
            link.held -> "${many(link.days, "day")}, ${words.sure(link)}"
            link.state == Stand.STANDS -> "Standing"
            link.state == Stand.FADED -> "Faded"
            else -> "${many(link.days, "day")}, ${words.soFar(link, asked)}"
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
    var turn by remember { mutableIntStateOf(0) }
    val story = fresh("findings" to turn, 60_000) { model.findings() }
    // A week is over once in seven days.
    val weeks = fresh("weeks", 600_000) { model.weeks() }.orEmpty()
    // While it is read anew, what was there stays.
    val last = remember { arrayOfNulls<FindingsStory>(1) }
    if (story != null) last[0] = story
    FindingsPage(story ?: last[0], weeks, model.words, model::titled, model::dated, actions, inset, { one -> model.untest(one) { turn++ } }) { AskLine(actions, "long") }
}

@Composable
internal fun FindingsPage(story: FindingsStory?, weeks: List<Long>, words: LinkWords, titled: (String) -> String, dated: (Long) -> String, actions: Actions, inset: PaddingValues, back: (Saved) -> Unit = {}, ask: @Composable () -> Unit) {
    // The folds that are open, by their names.
    var unfolded by rememberSaveable { mutableStateOf("") }
    var allWeeks by rememberSaveable { mutableStateOf(false) }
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
        if (story.yours.isNotEmpty()) fold("yours", "Questions you saved", many(story.yours.size, "question")) {
            items(story.yours, key = { (one) -> "yours ${one.x}>${one.y}>${one.lag}" }) { (one, link) ->
                // The search may have named the same two the other way round, and then that is what is being tested.
                val text = if (link == null) words.sentence(one.x, one.y, one.lag, one.sign) else sentence(link)
                val doing = FindingsStory.doing(link, asked, words)
                Column {
                    if (link != null) Into(text, doing) { actions.open(Page.finding(link.id)) } else Column(Modifier.padding(horizontal = EDGE, vertical = 10.dp)) {
                        Text(text, style = MaterialTheme.typography.bodyLarge)
                        Quiet(doing, Modifier.padding(top = 4.dp))
                    }
                    TextButton(onClick = { back(one) }, Modifier.padding(horizontal = 8.dp)) { Text("Take it back") }
                }
            }
        }
        if (story.reviews.isNotEmpty()) fold("back", "Looking back", many(story.reviews.size, "review")) {
            items(story.reviews, key = { "review ${it.date}" }) { Into("${dated(it.from)} to ${dated(it.date)}", null) { actions.open(Page.review(it.date)) } }
        }
        if (weeks.isNotEmpty()) fold("weeks", "Week by week", many(weeks.size, "week")) {
            items(if (allWeeks) weeks else weeks.take(12), key = { "week $it" }) { Into(WeekStory.title(it, words), null) { actions.open(Page.week(it)) } }
            if (!allWeeks && weeks.size > 12) item { TextButton(onClick = { allWeeks = true }, Modifier.padding(horizontal = 8.dp)) { Text("Show all") } }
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

/**
 * What the page of one link says, put together without Android. [others] are the links of its group, [alone] what the version without
 * entries has of it, null where both say the same, and [word] what the owner said about the sentence. [hidden] when it was set aside.
 */
class FindingPage(
    val sentence: String, val state: String, val facts: List<Pair<String, String>>, val went: List<String>, val measures: List<Hit>, val others: List<Hit>, val alone: String?, val word: String?, val hidden: Boolean,
    /** How sure it stays without one source, from the last review. */
    val without: List<Leaning> = emptyList(),
) {
    companion object {
        fun of(id: String, found: Found?, alone: Found?, verdicts: Map<String, Verdict>, measures: List<Measure>, words: LinkWords, review: Review? = null): FindingPage? {
            val link = found?.links?.firstOrNull { it.id == id } ?: return null
            fun sentence(one: FoundLink) = words.sentence(one.x, one.y, one.lag, one.sign)
            val said = sentence(link)
            val name = FindingsStory.nameOf(id)
            val verdict = verdicts[name]?.takeIf { it.holds(name, said) }
            val shown = found.links.filter { !it.held && verdicts[FindingsStory.nameOf(it.id)]?.word != Verdict.LEAVE && it.state == Stand.STANDS }
            val group = Found.groups(shown, measures.associate { it.id to it.family }).map { listOf(it.first) + it.also }.firstOrNull { all -> all.any { it.id == id } }.orEmpty()
            return FindingPage(
                said, state(link, words), words.facts(link, found.asked), link.moves.mapNotNull { (date, to) -> if (to == Stand.TRIAL) null else "${words.day(date)}: it ${if (to == Stand.STANDS) "came to stand" else "faded"}" },
                listOf(link.x, link.y).distinct().map { m -> Hit(Page.measure(m), measures.firstOrNull { it.id == m }?.title ?: m, "All its days") },
                group.filter { it.id != id }.map { Hit(Page.finding(it.id), sentence(it), words.sure(it)) }, alone?.let { beside(link, it.links.firstOrNull { other -> other.id == id && !other.held }, words) }, verdict?.word, verdict?.word == Verdict.LEAVE,
                // What the review says holds for a link that stands, and for one that goes the same way as then.
                review?.without.orEmpty().filter { it.id == id && link.state == Stand.STANDS && review!!.standing.any { then -> then.id == id && then.sign == link.sign } },
            )
        }

        /** What the link is worth without a [source], in one line. */
        fun without(less: Double, source: String): String = "Without $source: " + when {
            less >= STANDS -> "it still stands"
            // Rounded down, so that none below the line looks as if it stood.
            less >= FADES -> "only ${(less * 100).toInt()}% sure"
            else -> "it can't be seen"
        }

        private fun state(link: FoundLink, words: LinkWords): String {
            val moved = link.moves.lastOrNull { it.second == link.state }?.first
            return when (link.state) {
                Stand.STANDS -> "Standing" + moved?.let { " since ${words.day(it)}" }.orEmpty()
                Stand.FADED -> "Faded" + moved?.let { " on ${words.day(it)}" }.orEmpty()
                Stand.TRIAL -> "On trial" + link.named?.let { " since ${words.day(it)}" }.orEmpty()
            }
        }

        private fun beside(here: FoundLink, there: FoundLink?, words: LinkWords): String? = when {
            there == null -> "From the devices alone it can't be seen"
            there.state == here.state && words.sure(there) == words.sure(here) -> null
            else -> "From the devices alone: ${when (there.state) { Stand.STANDS -> "standing"; Stand.FADED -> "faded"; Stand.TRIAL -> "on trial" }}, ${words.sure(there)}"
        }
    }
}

/** What the page of an event says: what changed after it, and the measures that did. */
class EventPage(val title: String, val lines: List<String>, val measures: List<Hit>) {
    companion object {
        fun of(kind: What, lastBefore: Long, found: Found?, measures: List<Measure>, words: LinkWords): EventPage? {
            val event = found?.events?.firstOrNull { it.kind == kind && it.lastBefore == lastBefore } ?: return null
            return EventPage(words.title(event), words.lines(event), event.changed.map { it.measure }.distinct().map { m -> Hit(Page.measure(m), measures.firstOrNull { it.id == m }?.title ?: m, "All its days") })
        }
    }
}

/** One link: what it says, how sure it is, how that went, and what its owner thinks of it (V9). */
@Composable
internal fun FindingScreen(id: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    var turn by remember { mutableIntStateOf(0) }
    val told = fresh(id to turn, 60_000) { listOf(model.finding(id)) } ?: return
    FindingPageOf(told[0], actions, inset) { says, word -> model.verdict(FindingsStory.nameOf(id), says, word) { turn++ } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FindingPageOf(page: FindingPage?, actions: Actions, inset: PaddingValues, judge: (String, String?) -> Unit) = ListPage(inset) {
    if (page == null) {
        item { Quiet("This finding is gone. When it was worked out afresh, it did not come out again.", Modifier.padding(horizontal = EDGE, vertical = 12.dp)) }
        return@ListPage
    }
    item { Heading(page.sentence, page.state) }
    item { Facts(page.facts, null) {} }
    page.alone?.let { item { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) } }
    if (page.went.isNotEmpty()) {
        item { Title("How it went") }
        items(page.went) { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 3.dp)) }
    }
    item { Title("What it rests on") }
    items(page.measures, key = { "measure ${it.page}" }) { HitLine(it, actions) }
    if (page.without.isNotEmpty()) {
        item { Title("Without one source") }
        items(page.without, key = { "without ${it.source}" }) { Quiet(FindingPage.without(it.less, actions.nameOf(it.source)), Modifier.padding(horizontal = EDGE, vertical = 3.dp)) }
    }
    if (page.others.isNotEmpty()) {
        item { Title("Nearly the same") }
        items(page.others, key = { "other ${it.page}" }) { HitLine(it, actions) }
    }
    item {
        FlowRow(Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
            // The last word counts, so one of these would bring back what was set aside.
            if (!page.hidden) for ((word, name) in listOf(Verdict.RIGHT to "That's right", Verdict.WRONG to "That's wrong")) {
                FilterChip(selected = page.word == word, onClick = { judge(page.sentence, if (page.word == word) null else word) }, label = { Text(name) }, modifier = Modifier.padding(horizontal = 4.dp))
            }
            TextButton(onClick = { judge(page.sentence, if (page.hidden) null else Verdict.LEAVE) }) { Text(if (page.hidden) "Show it again" else "Don't look into this") }
        }
    }
    item { Quiet(LinkWords.NOT_WHY, Modifier.padding(horizontal = EDGE, vertical = 8.dp)) }
}

@Composable
internal fun EventScreen(kind: What, lastBefore: Long, model: MainModel, actions: Actions, inset: PaddingValues) {
    val told = fresh("$kind $lastBefore", 60_000) { listOf(model.event(kind, lastBefore)) } ?: return
    val page = told[0]
    ListPage(inset) {
        if (page == null) {
            item { Quiet("This event is gone.", Modifier.padding(horizontal = EDGE, vertical = 12.dp)) }
            return@ListPage
        }
        item { Column(Modifier.padding(horizontal = EDGE, vertical = 8.dp)) { Text(page.title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() }) } }
        items(page.lines) { Text(it, Modifier.padding(horizontal = EDGE, vertical = 4.dp), style = MaterialTheme.typography.bodyLarge) }
        if (page.measures.isNotEmpty()) item { Title("What it rests on") }
        items(page.measures, key = { "measure ${it.page}" }) { HitLine(it, actions) }
        item { Quiet("Up to 28 days before are compared with up to 28 days after.", Modifier.padding(horizontal = EDGE, vertical = 10.dp)) }
    }
}
