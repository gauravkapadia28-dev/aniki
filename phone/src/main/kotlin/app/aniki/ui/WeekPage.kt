package app.aniki.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.engine.Known
import app.aniki.engine.Measure
import app.aniki.engine.Usual
import app.aniki.engine.find.Found
import app.aniki.engine.find.Stand
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/** What a week from Monday to Sunday brought (S23). [quiet] says so when nothing was new, changed or unusual. */
class WeekStory(val title: String, val fresh: List<Hit>, val changed: List<Hit>, val unusual: List<Hit>, val quiet: String?) {
    /** Whether a link is among them. */
    val links: Boolean get() = (fresh + changed).any { it.page.startsWith(Page.finding("")) }

    companion object {
        /** The number of the week in which a [date] lies, and the first and the last date of one. */
        fun number(date: Long) = Math.floorDiv(date + 3, 7L)
        fun dates(week: Long) = week * 7 - 3..week * 7 + 3

        /** The weeks that are over and have a figure, the newest first. */
        fun weeks(known: Known, measures: List<Measure>, today: Long): List<Long> =
            measures.flatMapTo(HashSet()) { m -> known.figures(m.id).filter { it.valid }.map { number(it.day) } }.filter { dates(it).last < today }.sortedDescending()

        /** [left] are the names that were set aside. */
        fun of(week: Long, known: Known, found: Found?, left: Set<String>, measures: List<Measure>, words: LinkWords): WeekStory {
            val dates = dates(week)
            val links = found?.links.orEmpty().filter { !it.held && FindingsStory.nameOf(it.id) !in left }
            fun moved(to: Stand, about: String) = links.filter { link -> link.moves.any { it.second == to && it.first in dates } }.map { Hit(Page.finding(it.id), words.sentence(it.x, it.y, it.lag, it.sign), about) }
            val fresh = moved(Stand.STANDS, "") + found?.events.orEmpty().filter { it.firstAfter in dates }.map { Hit(Page.event(it.kind.name, it.lastBefore), words.title(it), "") }
            val changed = moved(Stand.FADED, "Faded")

            val figures = measures.associateWith { m -> known.figures(m.id).filter { it.valid } }
            val before = figures.mapValues { (_, some) -> some.filter { it.day < dates.first } }
            val among = before.values.count { Usual.of(it) != null }.coerceAtLeast(1)
            val unusual = figures.flatMap { (m, some) ->
                some.filter { it.day in dates }.mapNotNull { f ->
                    val usual = Usual.of(before.getValue(m), f) ?: return@mapNotNull null
                    if (!usual.lies(f.value!!, among).far) null else abs(usual.far(f.value!!) ?: 0.0) to Hit(Page.figure(m.id, f.day), "${weekday(f.day)}: ${m.title}, ${words.written(f.value!!, m.unit)}", "")
                }
            }.sortedByDescending { it.first }.take(6).map { it.second }
            return WeekStory(
                title(week, words), fresh, changed, unusual,
                when {
                    figures.values.none { some -> some.any { it.day in dates } } -> "Nothing was recorded in this week."
                    fresh.isEmpty() && changed.isEmpty() && unusual.isEmpty() -> "A week like most others."
                    else -> null
                },
            )
        }

        fun title(week: Long, words: LinkWords) = dates(week).let { "${words.day(it.first)} to ${words.day(it.last)}" }

        private fun weekday(date: Long) = LocalDate.ofEpochDay(date).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    }
}

@Composable
internal fun WeekScreen(week: Long, model: MainModel, actions: Actions, inset: PaddingValues) {
    val story = fresh(Page.week(week), 60_000) { model.week(week) }
    val spread = fresh("spread ${Page.week(week)}", 60_000) { model.story.spread(WeekStory.dates(week).last, 7) }
    ListPage(inset) {
        if (story == null) return@ListPage
        item { Heading(story.title, "From Monday to Sunday") }
        spread?.let {
            item { WeekRows(it) { day -> actions.open(Page.day(day)) } }
            item { SpreadHours(it) }
        }
        story.quiet?.let { item { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 10.dp)) } }
        part("New", story.fresh, actions)
        part("Changed", story.changed, actions)
        if (story.links) item { Quiet(LinkWords.NOT_WHY, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
        part("Unusual", story.unusual, actions)
    }
}
