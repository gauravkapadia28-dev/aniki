package app.aniki.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.core.Checks
import app.aniki.engine.Measure
import app.aniki.engine.Side
import app.aniki.engine.find.Event
import app.aniki.made.Review
import app.aniki.made.Reviews
import app.aniki.store.Ledger

/** What the page of one review says (S10), from the stored entry alone. What came out then stays as it was, whatever is found later. */
class ReviewStory(
    val title: String, val found: List<Hit>, val faded: List<Hit>, val back: List<Hit>, val events: List<Hit>,
    val standing: String, val missed: String, val entries: List<String>, val shuffled: String, val quiet: String?,
) {
    companion object {
        /** The review of a [date], or null. The one of the version alone is only there to be compared, so no page shows it. */
        fun on(ledger: Ledger, date: Long, measures: List<Measure>, words: LinkWords): ReviewStory? = Reviews.all(ledger, Side.WITH).firstOrNull { it.date == date }?.let { of(it, measures, words) }

        fun of(review: Review, measures: List<Measure>, words: LinkWords): ReviewStory {
            val titles = measures.associate { it.id to it.title }
            // A measure can be gone from the register since then.
            fun links(some: List<Review.Named>) = some.mapNotNull { named ->
                val (x, y, lag) = named.id.split('>').takeIf { it.size == 3 } ?: return@mapNotNull null
                if (x !in titles || y !in titles) null else Hit(Page.finding(named.id), words.sentence(x, y, lag.toIntOrNull() ?: return@mapNotNull null, named.sign), "")
            }
            val events = review.events.map { Hit(Page.event(it.kind.name, it.lastBefore), words.title(Event(it.kind, it.lastBefore, it.firstAfter, emptyList(), emptyMap())), "") }
            val (found, faded, back) = listOf(review.found, review.faded, review.back).map(::links)
            val missed = (review.missed * HOUR).toLong()
            return ReviewStory(
                "${words.day(review.from)} to ${words.day(review.date)}", found, faded, back, events,
                "${many(review.standing.size, "finding")} stood at the end.",
                if (missed < HOUR) "Nothing was missed." else "${Checks.span(missed)} of these four weeks were not recorded.",
                listOfNotNull(review.brought.size.takeIf { it > 0 }?.let { "${many(it, "finding")} ${if (it == 1) "rests" else "rest"} on what you entered." }) +
                    review.guesses.filter { it.id in titles && it.by in titles }.map { "${titles[it.id]}: guessed right on ${it.right} of ${it.judged} days from \"${titles[it.by]}\". Chance would be right on half." },
                FindingsStory.fooled(review.check),
                "Nothing changed in these four weeks.".takeIf { found.isEmpty() && faded.isEmpty() && back.isEmpty() && events.isEmpty() },
            )
        }

        private const val HOUR = 3_600_000L
    }
}

@Composable
internal fun ReviewScreen(date: Long, model: MainModel, actions: Actions, inset: PaddingValues) {
    val told = fresh(Page.review(date), 60_000) { listOf(model.review(date)) } ?: return
    ReviewPageOf(told[0], actions, inset)
}

@Composable
internal fun ReviewPageOf(review: ReviewStory?, actions: Actions, inset: PaddingValues) = ListPage(inset) {
    if (review == null) {
        item { Quiet("This review is gone.", Modifier.padding(horizontal = EDGE, vertical = 12.dp)) }
        return@ListPage
    }
    item { Heading(review.title, "What came out in these four weeks.") }
    review.quiet?.let { item { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) } }
    part("New", review.found, actions)
    part("Faded", review.faded, actions)
    part("Taken back", review.back, actions)
    if (review.back.isNotEmpty()) item { Quiet("Worked out afresh from your days, these did not come out again.", Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
    if (review.found.isNotEmpty() || review.faded.isNotEmpty() || review.back.isNotEmpty()) item { Quiet(LinkWords.NOT_WHY, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
    part("Happened", review.events, actions)
    item { Title("In all") }
    items(listOf(review.standing, review.missed) + review.entries + review.shuffled) { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 4.dp)) }
}

/** A heading with a line for each of [some], or nothing at all. */
internal fun LazyListScope.part(title: String, some: List<Hit>, actions: Actions) {
    if (some.isEmpty()) return
    item { Title(title) }
    items(some, key = { "$title ${it.page}" }) { Into(it.title, it.about.ifEmpty { null }) { actions.open(it.page) } }
}
