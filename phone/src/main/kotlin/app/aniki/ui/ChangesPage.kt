package app.aniki.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.engine.Contest
import app.aniki.engine.Forecasts
import app.aniki.engine.Question
import app.aniki.engine.Register
import app.aniki.engine.Rival
import app.aniki.engine.Side
import app.aniki.engine.find.Found
import app.aniki.engine.find.OUTLOOK
import app.aniki.engine.find.Stand
import app.aniki.engine.find.TONIGHT
import app.aniki.made.SetBack

/** One thing that changed on a [date], and why. [page] is null where there is nothing more to see. */
class Changed(val date: Long, val title: String, val says: String, val page: String?)

/**
 * What the page *What changed, and why* says (E36). [leads] are the methods that took over from others, the newest first,
 * [back] the findings that went back on trial, and [tried] how many ways to foretell days there were so far.
 */
class ChangesStory(val leads: List<Changed>, val back: List<Changed>, val tried: Int) {
    val some get() = leads.isNotEmpty() || back.isNotEmpty()

    companion object {
        /** [left] are the findings that the owner set aside, and [value] puts a number into words by its unit. */
        fun of(contests: Map<Side, Map<Question, Contest.Outcome>>, back: SetBack?, found: Found?, left: Set<String>, register: Register, words: LinkWords, value: (Double, String) -> String): ChangesStory {
            val told = contests.flatMap { (side, all) -> all.flatMap { (asked, outcome) -> outcome.changes.map { side to Changed(it.date, about(asked, register, value), says(it, asked.view, register), register.method(it.to.method)?.let { m -> Page.method(m.id) }) } } }
            // What happened in both versions is told once.
            val leads = told.groupBy { (_, one) -> Triple(one.date, one.title, one.says) }.values.map { same ->
                val (side, one) = same.first()
                if (same.distinctBy { it.first }.size > 1) one else Changed(one.date, one.title, "${one.says} ${side.title}.", one.page?.let { if (side == Side.ALONE) Page.both(it) else it })
            }.sortedByDescending { it.date }
            val trial = found?.links.orEmpty().filter { it.state == Stand.TRIAL }.associate { it.id to words.sentence(it.x, it.y, it.lag, it.sign) } +
                found?.cases.orEmpty().filter { it.state == Stand.TRIAL }.associate { it.id to words.sentence(it) }
            return ChangesStory(
                leads,
                back?.ids.orEmpty().filter { FindingsStory.nameOf(it) !in left }.mapNotNull { id -> trial[id]?.let { Changed(back!!.date, it, "On trial again, because more questions are asked now.", Page.finding(id)) } },
                contests.values.flatMap { all -> all.values.flatMap { it.rivals.keys } }.distinct().size,
            )
        }

        /** The number that is foretold, and for when. */
        private fun about(asked: Question, register: Register, value: (Double, String) -> String): String {
            val measure = register.measure(asked.measure)
            fun limit(x: Double) = value(x, measure?.unit.orEmpty())
            return (measure?.title ?: asked.measure) + when (asked.view) {
                Forecasts.WEEK -> ", over a week"
                Forecasts.TODAY -> ", for the rest of a day"
                else -> ""
            } + asked.below?.let { ", how likely below ${limit(it)}" }.orEmpty() + asked.above?.let { ", how likely above ${limit(it)}" }.orEmpty()
        }

        private fun says(change: Contest.Change, view: String, register: Register): String {
            val (from, to) = change.from to change.to
            fun title(one: Rival) = register.method(one.method)?.title?.let { "\"$it\"" }
            fun name(one: Rival) = title(one) ?: when (one.method) {
                OUTLOOK -> "what your findings say"
                TONIGHT -> "how the day has gone so far"
                in Forecasts.USUALS -> if (view == Forecasts.WEEK) "your usual week" else "your usual day"
                else -> "an earlier method"
            }
            fun full(one: Rival) = if (one.choice == Forecasts.ALL) name(one) else "${name(one)} by ${days(one.choice)}"
            val over = when {
                change.days == 0 -> return "${full(from)} had foretold nothing for four weeks, so ${full(to)} stands in for it.".replaceFirstChar { it.uppercase() }
                from.method != to.method || title(to) == null -> "${full(to)} took over from ${full(from)}."
                from.version != to.version -> "${name(to)} is worked out in ${if (to.version > from.version) "a newer" else "an earlier"} way."
                else -> "${name(to)} now goes by ${days(to.choice)} instead of ${days(from.choice)}."
            }
            // A week is foretold once in seven days.
            val closer = "It came closer over ${change.days} ${if (view == Forecasts.WEEK) "weeks" else "days"}."
            // The attempts are everybody but the one that led, so the winner is among them.
            val tried = when (val others = change.attempts - 1) {
                in Int.MIN_VALUE..0 -> "Nothing else was tried."
                1 -> "One other was tried."
                else -> "$others others were tried."
            }
            return "$over $closer $tried".replaceFirstChar { it.uppercase() }
        }

        private fun days(choice: String) = when (choice) {
            Forecasts.PHASE -> "this phase"
            Forecasts.LIKE -> "days like now"
            Forecasts.STRETCH -> "the last few months"
            Forecasts.LAST28 -> "the last 28 days"
            else -> "all days"
        }
    }
}

@Composable
internal fun ChangesPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    ChangesPageOf(fresh(Page.CHANGES, 60_000) { model.changes() } ?: return, model.words, actions, inset)
}

@Composable
internal fun ChangesPageOf(story: ChangesStory, words: LinkWords, actions: Actions, inset: PaddingValues) = ListPage(inset) {
    item { Heading("What changed, and why", "Several ways foretell the same. The one that came closest so far is the one you see.") }
    if (!story.some) item { Quiet("Nothing has changed so far.", Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
    if (story.leads.isNotEmpty()) item { Title("Another way took over") }
    items(story.leads) { ChangedLine(it, words, actions) }
    if (story.back.isNotEmpty()) item { Title("Findings on trial again") }
    items(story.back) { ChangedLine(it, words, actions) }
    if (story.tried > 0) item { Quiet("Aniki has tried ${story.tried} ways to foretell your days so far.", Modifier.padding(horizontal = EDGE, vertical = 12.dp)) }
}

@Composable
private fun ChangedLine(one: Changed, words: LinkWords, actions: Actions) {
    val title = "${words.day(one.date)}: ${one.title}"
    if (one.page == null) Still(title, one.says) else HitLine(Hit(one.page, title, one.says), actions)
}
