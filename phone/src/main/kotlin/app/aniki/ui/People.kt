package app.aniki.ui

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
