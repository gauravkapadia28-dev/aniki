package app.aniki.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aniki.engine.Tie
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One person or group, as they stand in the circle. */
class Circled(val name: String, val group: Boolean, val about: String, val weeks: List<Int?>)

/** Who is in the owner's life, how that has changed, and with whom contact has grown rarer. */
class Circle(val says: String?, val usual: Int?, val most: List<Circled>, val rarer: List<Circled>, val fresh: List<Circled>, val people: Int, val groups: Int)

fun circle(days: Map<Pair<String, Boolean>, Set<Long>>, today: Long, since: Long): Circle {
    val all = days.mapValues { (_, dates) -> dates.filter { it <= today } }
    val valid = days.mapValues { (_, dates) -> dates.filter { it in since..today } }
    val recorded = if (today < since) 0 else ((today - since + 1) / 7).toInt()
    val earlyLast = minOf(recorded, 26)
    val earlyWeeks = if (earlyLast >= 9) (9..earlyLast).toList() else emptyList()
    val earlyCount = earlyWeeks.size
    val windowStart = today - 7L * 26 + 1
    val lateStart = today - 7L * 8 + 1

    fun endOf(week: Int) = today - 7L * (week - 1)
    fun startOf(week: Int) = endOf(week) - 6
    fun inWeek(date: Long, week: Int) = date in startOf(week)..endOf(week)
    fun hasContact(dates: List<Long>, week: Int) = dates.any { inWeek(it, week) }

    fun often(n: Int, weeks: Int): String {
        val each = n.toDouble() / weeks.coerceAtLeast(1)
        return when {
            each >= 1.5 -> "on ${each.roundToInt()} days a week"
            each >= 0.75 -> "about once a week"
            each >= 0.35 -> "about every two weeks"
            each >= 0.15 -> "about once a month"
            else -> "rarely"
        }
    }

    fun withGroup(group: Boolean, words: String) = if (group) "a group, $words" else words

    val usual = if (recorded < 4) null else {
        val counts = (1..recorded).map { week ->
            valid.entries.count { (key, dates) -> !key.second && hasContact(dates, week) }
        }.sorted()
        counts[(counts.size - 1) / 2]
    }

    class Candidate(val circled: Circled, val count: Int, val gap: Double)

    val most = mutableListOf<Candidate>()
    val rarer = mutableListOf<Candidate>()
    val fresh = mutableListOf<Candidate>()

    for ((key, dates) in all) {
        val (name, group) = key
        val sinceOn = valid[key].orEmpty()
        val window = dates.filter { it >= windowStart }
        if (window.isEmpty()) continue

        val weeks = List(26) { i ->
            val week = 26 - i
            if (endOf(week) < since) null else dates.count { inWeek(it, week) }
        }
        val late = dates.count { it >= lateStart }
        val before = dates.filter { it < lateStart }
        val isNew = recorded >= 16 && before.isEmpty() && late >= 3
        val returnDate = if (late > 0) dates.filter { it >= lateStart }.minOrNull() else null
        val gap = if (before.isNotEmpty() && returnDate != null) returnDate - before.maxOrNull()!! else null
        val isBack = !isNew && gap != null && late >= 2 && gap >= 12L * 7

        val lateSince = sinceOn.count { it >= lateStart }
        val earlyDates = if (earlyCount == 0) 0 else sinceOn.count { it in startOf(earlyLast)..endOf(9) }
        val earlyWithContact = earlyWeeks.count { hasContact(sinceOn, it) }
        val expected = if (earlyCount == 0) 0.0 else earlyDates * 8.0 / earlyCount
        val apart = expected - lateSince
        val isRarer = !isNew && !isBack && recorded >= 16 && earlyWithContact >= 6 && expected >= 6.0 && apart >= 2.0 * sqrt(expected)

        when {
            isNew -> {
                val first = dates.minOrNull()!!
                val n = ((today - first) / 7 + 1).toInt()
                val words = if (n == 1) "for 1 week now" else "for $n weeks now"
                fresh += Candidate(Circled(name, group, withGroup(group, words), weeks), window.size, 0.0)
            }
            isBack -> {
                val n = (gap!! / 7).toInt()
                fresh += Candidate(Circled(name, group, withGroup(group, "back after $n weeks"), weeks), window.size, 0.0)
            }
            isRarer -> {
                val words = if (lateSince > 0) {
                    "Before, ${often(earlyDates, earlyCount)}. In the last 8 weeks, ${often(lateSince, 8)}"
                } else {
                    val last = sinceOn.maxOrNull()!!
                    val n = ((today - last) / 7).toInt()
                    "Before, ${often(earlyDates, earlyCount)}. Last $n weeks ago"
                }
                rarer += Candidate(Circled(name, group, if (group) "A group. $words" else words, weeks), window.size, apart)
            }
            else -> {
                val recordedInWindow = minOf(recorded, 26)
                val count = recordedInWindow.coerceAtLeast(1)
                val windowSince = if (recordedInWindow == 0) emptyList() else sinceOn.filter { it >= startOf(recordedInWindow) }
                val words = often(windowSince.size, count)
                most += Candidate(Circled(name, group, withGroup(group, words), weeks), window.size, 0.0)
            }
        }
    }

    val byCount = compareByDescending<Candidate> { it.count }.thenBy { it.circled.name }.thenBy { it.circled.group }
    val byGap = compareByDescending<Candidate> { it.gap }.thenByDescending { it.count }.thenBy { it.circled.name }

    val person = all.entries.filter { !it.key.second }.mapNotNull { (key, dates) ->
        val n = dates.count { it >= windowStart }
        if (n == 0) null else key.first to n
    }.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first }).firstOrNull()

    val says = when {
        person == null -> null
        usual != null -> "You are in touch with $usual ${if (usual == 1) "person" else "people"} in a usual week, and ${person.first} most often."
        else -> "${person.first} is the one you are in touch with most often so far."
    }

    return Circle(
        says, usual,
        most.sortedWith(byCount).take(5).map { it.circled },
        rarer.sortedWith(byGap).take(5).map { it.circled },
        fresh.sortedWith(byCount).take(5).map { it.circled },
        days.keys.count { !it.second },
        days.keys.count { it.second },
    )
}

@Composable
internal fun PeoplePage(model: MainModel, actions: Actions, inset: PaddingValues) {
    val told = fresh(Page.PEOPLE, 60_000) { listOf(model.story.circle()) } ?: return
    CirclePage(told[0], actions, inset)
}

/** Everybody's columns are as high as the share of their own busiest week. [circle] is null as long as nothing was worked out. */
@Composable
internal fun CirclePage(circle: Circle?, actions: Actions, inset: PaddingValues) = ListPage(inset) {
    item { Heading("People", "The last 26 weeks. Only from calls and messages with you") }
    if (circle == null || circle.people + circle.groups == 0) {
        item { Quiet("Nobody yet. Calls and messages with you appear here.", Modifier.padding(horizontal = EDGE)) }
        return@ListPage
    }
    circle.says?.let { item { Text(it, Modifier.padding(horizontal = EDGE, vertical = 6.dp), style = MaterialTheme.typography.titleLarge) } }
    val parts = listOf("Most in touch" to circle.most, "Growing rarer" to circle.rarer, "New, or back again" to circle.fresh).filter { it.second.isNotEmpty() }
    for ((title, some) in parts) {
        item(key = "part $title") { Title(title) }
        items(some, key = { "$title ${it.group} ${it.name}" }) { CircledLine(it, actions) }
    }
    if (parts.isEmpty()) item { Quiet("Nobody in the last 26 weeks.", Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
    else item {
        Row(Modifier.fillMaxWidth().padding(horizontal = EDGE), horizontalArrangement = Arrangement.SpaceBetween) {
            Quiet("26 weeks ago")
            Quiet("this week")
        }
    }
    item { Into("Everybody", everybody(circle.people, circle.groups)) { actions.open(Page.EVERYBODY) } }
}

/** All people and groups there ever was contact with. */
@Composable
internal fun EverybodyPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    val all = fresh(Page.EVERYBODY, 60_000) { model.story.everybody() } ?: return
    ListPage(inset) {
        val groups = all.count { it.page.startsWith(Page.tie(Tie.GROUP, "")) }
        item { Heading("Everybody", if (all.isEmpty()) "Nobody yet. Calls and messages with you appear here." else everybody(all.size - groups, groups)) }
        items(all, key = { it.page }) { HitLine(it, actions) }
    }
}

internal fun everybody(people: Int, groups: Int): String =
    "$people ${if (people == 1) "person" else "people"} and $groups ${if (groups == 1) "group" else "groups"}"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CircledLine(one: Circled, actions: Actions) = Column(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { actions.open(Page.tie(if (one.group) Tie.GROUP else Tie.PERSON, one.name)) }
        .semantics { contentDescription = "${one.name}, ${one.about}" }.padding(horizontal = EDGE, vertical = 7.dp),
) {
    // What doesn't fit beside the name goes below it.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(one.name, Modifier.padding(end = 10.dp), style = MaterialTheme.typography.bodyLarge)
        Quiet(one.about)
    }
    val fill = MaterialTheme.colorScheme.primary
    val none = MaterialTheme.colorScheme.outlineVariant
    val most = one.weeks.maxOf { it ?: 0 }.coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().padding(top = 3.dp).height(26.dp)) {
        val wide = size.width / one.weeks.size
        val gap = 2.dp.toPx()
        val line = 1.dp.toPx()
        for ((i, days) in one.weeks.withIndex()) {
            if (days == null) continue
            val high = if (days == 0) line else max(size.height * days / most, line)
            drawRoundRect(if (days == 0) none else fill, Offset(i * wide, size.height - high), Size(wide - gap, high), CornerRadius(if (days == 0) 0f else gap))
        }
    }
}
