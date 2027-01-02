package app.aniki.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.Aniki
import app.aniki.core.Checks
import app.aniki.record.PhoneNeed
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** One of the stretches in which Android counts, with the time of each app. A stretch that was cut short ends where the next one began. */
class Stretch(val from: Long, val until: Long, val apps: List<Pair<String, Long>>) {
    val days = (until - from).coerceAtLeast(1) / DAY.toDouble()

    /** The time of all apps on one of its days. */
    val daily: Long = (apps.sumOf { it.second } / days).roundToLong()
}

/** What Android summed up about the screen in one stretch: how long it was on, and how often the lock was gone. Null is what it has no total of. */
class Lit(val from: Long, val until: Long, val on: Long?, val unlocked: Long?) {
    val days = (until - from).coerceAtLeast(1) / DAY.toDouble()
}

/** The bytes that went to an app and came from it over one network. */
class Moved(val app: String, val mobile: Boolean, val received: Long, val sent: Long)

/** An app with the bytes that went either way, and what stands out about them. */
class Used(val app: String, val bytes: Long, val about: String)

/** A line with its amount at the end. */
class Amount(val title: String, val about: String, val end: String)

/** What the apps held at one look, in bytes and without what they only keep for speed. It names only apps that had changed since the look before. */
class Sizes(val at: Long, val data: Map<String, Long>)

/** What the page about the months says. [grown] has the apps whose own data grew most in the last 28 days. [apps] and [data] are those of the newest stretch, which went [span], [screen] has the lines about the screen with their dates, and [back] has the years before the first column. */
class Months(val says: String, val columns: Columns, val span: String, val apps: List<Pair<String, Long>>, val data: List<Used>, val back: List<Pair<String, String>>, val screen: List<Amount> = emptyList(), val grown: List<Amount> = emptyList())

/** Puts Android's own totals into words, or gives null without a stretch of 30 days. The apps and the screen are sources of their own, so there can be one without the other. [data] is what moved in the newest one. [date] writes the date of a moment, and [short] the same without a year, for below a column. */
fun months(all: List<Stretch>, years: List<Stretch>, data: List<Moved>, screen: List<Lit> = emptyList(), sizes: List<Sizes> = emptyList(), called: (String) -> String = { it }, short: ((Long) -> String)? = null, date: (Long) -> String): Months? {
    val some = all.sortedBy { it.from }.takeLast(6)
    val lines = screen.maxByOrNull { it.from }?.let { lit(it, some.lastOrNull(), date) }.orEmpty()
    val more = grown(sizes, called)
    val newest = some.lastOrNull() ?: return if (lines.isEmpty() && more.isEmpty()) null else Months("There is no total of your apps yet.", Columns("", emptyList(), emptyList(), ""), "", emptyList(), emptyList(), emptyList(), lines, more)
    val before = some.getOrNull(some.size - 2)
    val apart = before?.let { newest.daily - it.daily }
    val beside = when {
        apart == null -> ""
        abs(apart) < 5 * MIN -> ", about as much as in the stretch before"
        else -> ", ${Checks.span(abs(apart))} ${if (apart > 0) "more" else "less"} than in the stretch before"
    }
    val most = some.maxOf { it.daily }.coerceAtLeast(1)
    val (low, high) = some.minOf { it.daily } to some.maxOf { it.daily }
    return Months(
        "${Checks.span(newest.daily)} a day in the ${stretch(newest, date)}$beside.",
        Columns(
            "Stretch by stretch", some.map { it.daily / most.toDouble() }, some.mapIndexed { i, it -> i to (short ?: date)(it.from) },
            if (some.size == 1) "${Checks.span(high)} a day" else "Between ${Checks.span(low)} and ${Checks.span(high)} a day",
        ),
        "${date(newest.from)} to ${date(newest.until - 1)}",
        newest.apps.groupBy({ it.first }, { it.second }).map { (app, long) -> app to long.sum() }.filter { it.second > 0 }.sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first }).take(5),
        data.groupBy { it.app }.map { (app, rows) -> used(app, rows) }.filter { it.bytes > 0 }.sortedWith(compareByDescending<Used> { it.bytes }.thenBy { it.app }).take(5),
        years.filter { it.from < some.first().from }.sortedByDescending { it.from }.map { stretch(it, date).replaceFirstChar(Char::uppercase) to "${Checks.span(it.daily)} a day" },
        lines, more,
    )
}

/** An app that wasn't there 28 days before the newest look isn't grown but new. Without a look from about then nothing can be said, because the growth would be that of a longer time. */
private fun grown(sizes: List<Sizes>, called: (String) -> String): List<Amount> {
    val all = sizes.sortedBy { it.at }
    val until = (all.lastOrNull() ?: return emptyList()).at - 28 * DAY
    if ((all.lastOrNull { it.at <= until } ?: return emptyList()).at < until - 14 * DAY) return emptyList()
    val (now, then) = listOf(all, all.filter { it.at <= until }).map { some -> some.fold(emptyMap<String, Long>()) { known, one -> known + one.data } }
    return now.mapNotNull { (app, size) -> then[app]?.let { Triple(app, size - it, size) } }.filter { it.second > 0 }
        .sortedWith(compareByDescending<Triple<String, Long, Long>> { it.second }.thenBy { it.first }).take(5).map { (app, more, size) -> Amount(called(app), "now ${bytes(size)}", "${bytes(more)} more") }
}

/** The two lines about the screen. Where Android's stretch for it is another one than for the apps, they say which. */
private fun lit(one: Lit, apps: Stretch?, date: (Long) -> String): List<Amount> {
    val about = if (apps != null && date(one.from) == date(apps.from) && date(one.until - 1) == date(apps.until - 1)) "" else "${date(one.from)} to ${date(one.until - 1)}"
    return listOfNotNull(
        one.on?.let { Amount("The screen was on", about, "${Checks.span((it / one.days).roundToLong())} a day") },
        one.unlocked?.let { n ->
            val daily = (n / one.days).roundToLong()
            Amount("You unlocked the phone", about, if (daily == 1L) "once a day" else if (daily == 0L && n > 0) "less than once a day" else "$daily times a day")
        },
    )
}

private fun stretch(one: Stretch, date: (Long) -> String): String = one.days.roundToInt().coerceAtLeast(1).let { "$it ${if (it == 1) "day" else "days"} from ${date(one.from)}" }

private fun used(app: String, rows: List<Moved>): Used {
    val sent = rows.sumOf { it.sent }
    val all = sent + rows.sumOf { it.received }
    val mobile = rows.filter { it.mobile }.sumOf { it.sent + it.received }
    return Used(app, all, listOfNotNull(if (sent * 2 > all) "sent ${bytes(sent)}" else null, if (mobile * 2 > all) "on mobile data" else null).joinToString(", "))
}

internal fun bytes(n: Long): String = if (n >= 1e9) "${String.format(Locale.ROOT, "%.1f", n / 1e9).removeSuffix(".0")} GB" else Checks.size(n.toDouble())

@Composable
internal fun MonthsPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    val (told, met) = fresh(Page.MONTHS, 60_000) { model.story.months() to PhoneNeed.USAGE.met(model.getApplication<Aniki>()) } ?: return
    ToldMonths(told, met, actions, inset)
}

/** [told] is null without a stretch of 30 days, and [met] says whether Android lets Aniki ask for one. */
@Composable
internal fun ToldMonths(told: Months?, met: Boolean, actions: Actions, inset: PaddingValues) = ListPage(inset) {
    item { Heading("App use over the months", "Android's own totals, as far back as this phone has them") }
    if (told == null) {
        item { Quiet(if (met) "Nothing yet. Android hands out a total when its 30 days are over." else "This needs usage access.", Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
        return@ListPage
    }
    item { Text(told.says, Modifier.padding(horizontal = EDGE, vertical = 6.dp), style = MaterialTheme.typography.titleLarge) }
    if (told.columns.all.isNotEmpty()) {
        item { ColumnsOf(told.columns, LifePart.PHONE) }
        item { Quiet("Hours a day. Android counts in stretches of 30 days, each named by its first day.", Modifier.padding(horizontal = EDGE)) }
    }
    items(told.screen, key = { "screen ${it.title}" }) { AmountLine(it.title, it.about, it.end) }
    if (told.apps.isNotEmpty()) {
        item { Title("From ${told.span}") }
        val most = told.apps.first().second.toFloat()
        items(told.apps, key = { "app ${it.first}" }) { (name, long) -> ShareLine(name, null, Checks.span(long), long / most) }
    }
    if (told.data.isNotEmpty()) {
        item { Title("Data from ${told.span}") }
        items(told.data, key = { "data ${it.app}" }) { AmountLine(it.app, it.about, bytes(it.bytes)) }
    }
    if (told.grown.isNotEmpty()) {
        item { Title("What the apps hold") }
        items(told.grown, key = { "grown ${it.title} ${it.about} ${it.end}" }) { AmountLine(it.title, it.about, it.end) }
        item { Quiet("The data that grew most in the last 28 days, without what an app only keeps for speed.", Modifier.padding(horizontal = EDGE)) }
    }
    if (told.back.isNotEmpty()) {
        item { Title("Further back") }
        items(told.back, key = { "back ${it.first}" }) { (what, daily) -> AmountLine(what, "", daily) }
    }
    item { Quiet("These totals are never mixed with what Aniki saw itself. The two can differ by a few minutes.", Modifier.padding(horizontal = EDGE, vertical = 12.dp)) }
}

private const val MIN = 60_000L
private const val DAY = 24 * 60 * MIN
