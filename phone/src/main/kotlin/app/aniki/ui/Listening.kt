package app.aniki.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.core.Checks
import app.aniki.core.Doors
import app.aniki.record.Board
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** One entry of what the phone was playing. [t] is when it was told, and [plays] whether it was playing then. */
data class Piece(val t: Long, val app: String, val plays: Boolean, val length: Double?, val at: Double?, val name: String?)

/** One piece, or several of the same name that were close together, with the time it filled and how long it played. */
data class Sounded(val app: String, val name: String?, val from: Long, val to: Long, val long: Long)

/** A piece that came back on several dates, and what is usual about those dates. */
data class Again(val name: String, val about: String, val times: Int)

/** What played in the last weeks, by hour of the day and by app, and what came back. */
data class Listening(val says: String, val hours: List<Long>, val apps: List<Pair<String, Long>>, val back: List<Again>)

/** What the page shows of it: [hours] are the columns by the hour, and [page] has every entry of the last seven dates. */
class Listened(val told: Listening, val hours: Columns?, val since: String, val page: String)

/**
 * What played, one [Sounded] for each piece or each run of the same piece. The entries of each app are read by
 * themselves. A piece that plays lasts until the next entry of that app, or, when there is none, for as long as it says
 * it is, but never past [end] and never for more than six hours.
 */
fun sounded(some: List<Piece>, end: Long): List<Sounded> {
    val out = ArrayList<Sounded>()
    for ((app, all) in some.groupBy { it.app }) {
        val rows = all.sortedBy { it.t }
        val pieces = ArrayList<Sounded>()
        for ((i, p) in rows.withIndex()) {
            if (!p.plays) continue
            val until = rows.getOrNull(i + 1)?.t ?: min(end, p.t + (if (p.length != null && p.at != null) p.length - p.at else 600.0).let { (it * 1000).toLong().coerceAtLeast(0) })
            val to = min(until, p.t + 6 * HOUR)
            pieces += Sounded(app, p.name, p.t, max(p.t, to), (to - p.t).coerceAtLeast(0))
        }
        val merged = ArrayList<Sounded>()
        for ((_, same) in pieces.groupBy { it.name }) {
            var one: Sounded? = null
            for (s in same.sortedBy { it.from }) {
                val a = one
                if (a != null && s.from - a.to < 10 * MIN) {
                    one = Sounded(a.app, a.name, a.from, max(a.to, s.to), a.long + s.long)
                } else {
                    a?.let(merged::add)
                    one = s
                }
            }
            one?.let(merged::add)
        }
        out += merged
    }
    return out.sortedBy { it.from }
}

/**
 * Puts what [sounded] gave into words for the last seven dates, the apps behind them, and the pieces that came back
 * within the last thirty-five dates. [since] is the first date with a recording, [day] gives the date of a moment,
 * [hour] its hour of the day and [clock] writes an hour.
 */
fun listening(all: List<Sounded>, now: Long, since: Long, day: (Long) -> Long, hour: (Long) -> Double, clock: (Double) -> String): Listening {
    val today = day(now)
    val late = (today - 6..today).toSet()
    val before = (today - 34..today - 7).toSet()
    val within = (today - 34..today).toSet()
    val played = all.filter { it.long > 0 }
    val recent = played.filter { day(it.from) in within }
    val latePieces = recent.filter { day(it.from) in late }
    val beforeTotal = played.filter { day(it.from) in before }.sumOf { it.long }
    val lateTotal = latePieces.sumOf { it.long }

    val hours = LongArray(24)
    for (s in latePieces) spread(s.from, s.to, s.long, hours, hour)
    val apps = latePieces.groupBy { it.app }.mapValues { (_, some) -> some.sumOf { it.long } }.entries.sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key }).take(5).map { it.key to it.value }
    val back = recent.filter { it.name != null }.groupBy { it.name!! }.map { (name, pieces) ->
        val dates = pieces.map { day(it.from) }.distinct()
        if (dates.size < 3) null else {
            val weekdays = dates.groupingBy { weekday(it) }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }).first()
            val usualDay = weekdays.value.takeIf { it >= 4 }?.let { weekdayName(weekdays.key) }
            val usualTime = commonTime(pieces, hour)
            val about = buildString {
                if (usualDay == null) append("On ${dates.size} days in 5 weeks") else append("Mostly on ${usualDay}s")
                usualTime?.let { append(", about ${clock(it)}") }
            }
            Triple(Again(name, about, pieces.size), dates.size, pieces.size)
        }
    }.filterNotNull().sortedWith(compareByDescending<Triple<Again, Int, Int>> { it.second }.thenByDescending { it.third }.thenBy { it.first.name }).take(5).map { it.first }

    val says = if (lateTotal <= 0) "Nothing played in the last 7 days." else {
        val span = Checks.span(lateTotal)
        val usual = beforeTotal / 4.0
        when {
            since > today - 34 || beforeTotal <= 0 -> "$span in 7 days."
            abs(lateTotal - usual) <= usual / 4 -> "$span in 7 days. That is about as much as usual."
            lateTotal > usual -> "$span in 7 days. That is ${Checks.span((lateTotal - usual).roundToLong())} more than in a usual week."
            else -> "$span in 7 days. That is ${Checks.span((usual - lateTotal).roundToLong())} less than in a usual week."
        }
    }
    return Listening(says, hours.toList(), apps, back)
}

/** Spreads [amount] over the hours of the day that [from] to [to] touches, in proportion to how much of it lies in each. */
private fun spread(from: Long, to: Long, amount: Long, out: LongArray, hour: (Long) -> Double) {
    if (amount <= 0) return
    if (to <= from) {
        out[Math.floorMod(floor(hour(from)).toInt(), 24)] += amount
        return
    }
    val parts = ArrayList<Pair<Int, Long>>()
    var t = from
    while (t < to) {
        val h = hour(t)
        val whole = floor(h)
        val step = ((whole + 1.0 - h) * HOUR).toLong().coerceAtLeast(1L)
        val end = min(to, t + step)
        parts += Math.floorMod(whole.toInt(), 24) to (end - t)
        t = end
    }
    val total = to - from
    var passed = 0L
    var used = 0L
    for ((i, part) in parts.withIndex()) {
        passed += part.second
        val target = if (i == parts.lastIndex) amount else (amount.toDouble() * passed / total).roundToLong()
        out[part.first] += target - used
        used = target
    }
}

/** Four in five of its beginnings lie within ninety minutes of each other, if they do; the middle one is then the hour. */
private fun commonTime(pieces: List<Sounded>, hour: (Long) -> Double): Double? {
    val times = pieces.map { hour(it.from).let { h -> h - floor(h / 24.0) * 24.0 } }.sorted()
    if (times.isEmpty()) return null
    val all = times + times.map { it + 24.0 }
    var bestStart = 0
    var bestEnd = 0
    for (i in times.indices) {
        var j = i
        while (j < i + times.size && all[j] <= all[i] + 1.5 + 1e-9) j++
        if (j - i > bestEnd - bestStart) {
            bestStart = i
            bestEnd = j
        }
    }
    if ((bestEnd - bestStart) * 5 < times.size * 4) return null
    val cluster = (bestStart until bestEnd).map { all[it] }
    return cluster[(cluster.size - 1) / 2].mod(24.0)
}

/** The weekday of a date, Monday first. */
private fun weekday(day: Long) = Math.floorMod(day + 3, 7L).toInt()

private fun weekdayName(weekday: Int) = DayOfWeek.of(weekday + 1).getDisplayName(TextStyle.FULL, Locale.ENGLISH)

private const val MIN = 60_000L
private const val HOUR = 60 * MIN

@Composable
internal fun ListeningPage(board: Board, model: MainModel, actions: Actions, inset: PaddingValues) {
    val latest by rememberUpdatedState(board)
    val (heard, lack) = fresh(Page.LISTENING, 60_000) {
        val now = System.currentTimeMillis()
        val heard = model.story.listening(now)
        heard to if (heard == null) model.noticed.story(latest, now).lacks.firstOrNull { it.page == Page.source(Doors.PLAYERS.source) } else null
    } ?: return
    ListenedPage(heard, lack, actions, inset)
}

/** [heard] is null when nothing was ever recorded, and [lack] then says why, if Aniki knows. */
@Composable
internal fun ListenedPage(heard: Listened?, lack: Lack?, actions: Actions, inset: PaddingValues) = ListPage(inset) {
    item { Heading("Listening and watching", "The last 7 days, compared with the 4 weeks before") }
    if (heard == null) {
        item { Quiet("Nothing yet.", Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
        lack?.let { item { Into(it.title.removeSuffix(".") + ".", it.why) { actions.open(it.page) } } }
        return@ListPage
    }
    val told = heard.told
    item { Text(told.says, Modifier.padding(horizontal = EDGE, vertical = 6.dp), style = MaterialTheme.typography.titleLarge) }
    heard.hours?.let { item { ColumnsOf(it) } }
    if (told.apps.isNotEmpty()) {
        item { Title("In which app") }
        val most = told.apps.maxOf { it.second }.coerceAtLeast(1)
        items(told.apps, key = { "app ${it.first}" }) { (name, long) -> ShareLine(name, null, Checks.span(long), long / most.toFloat()) }
    }
    if (told.back.isNotEmpty()) {
        item { Title("What comes back") }
        items(told.back, key = { "back ${it.name}" }) { piece ->
            Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 7.dp)) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(piece.name, style = MaterialTheme.typography.bodyLarge)
                    Quiet(piece.about)
                }
                Quiet(if (piece.times == 1) "once" else "${piece.times} times")
            }
        }
    }
    item { Into("Everything that played", heard.since) { actions.open(heard.page) } }
}
