package app.aniki

import android.text.format.DateFormat
import android.text.format.DateUtils
import app.aniki.engine.Register
import app.aniki.engine.Tie
import app.aniki.engine.find.Stand
import app.aniki.made.Verdict
import app.aniki.ui.Bar
import app.aniki.ui.DayBand
import app.aniki.ui.FindingsStory
import app.aniki.ui.LinkWords
import app.aniki.ui.Log
import app.aniki.ui.Nows
import app.aniki.ui.Story
import app.aniki.ui.Tone
import app.aniki.ui.Worked
import kotlinx.coroutines.runBlocking
import java.util.Date

/** What the widget on the home screen shows (S24): one [line], when it was drawn, and the day as a [band], which is null while Aniki is locked. */
class WidgetSays(val line: String, val at: String, val band: DayBand?)

/**
 * Chooses the line from what *Now* worked out last. [new] is the newest sentence under "New", and [unusual] the first about
 * today. A home screen can be seen by others, so no sentence with one of the [names] of persons, places and plans gets
 * there, nor one that is too long, and with Aniki's own lock on nothing of the day does.
 */
fun widgetSays(new: String?, unusual: String?, names: Set<String>, band: DayBand, at: String, locked: Boolean, recording: Boolean): WidgetSays {
    if (locked) return WidgetSays(LOCKED, at, null)
    val small = names.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    fun safe(says: String) = says.isNotBlank() && says.length <= LONGEST && says.lowercase().let { line -> small.none { it in line } }
    val line = when {
        !recording -> "Recording is paused."
        new != null && safe(new) -> new
        unusual != null && safe(unusual) -> unusual
        band.parts.isEmpty() && band.ways.isEmpty() && band.phone.isEmpty() -> "Nothing is known of today yet."
        else -> "Nothing unusual so far."
    }
    return WidgetSays(line, at, band.bare())
}

/** The band without the names of stays and plans, which its description doesn't say either. */
private fun DayBand.bare(): DayBand {
    // The phone alone is named only where nothing else is known, so that this never says less than the sentence beside it.
    val kinds = (parts.sortedBy { it.from }.mapNotNull { KINDS[it.tone] }.distinct() + listOfNotNull("on the way".takeIf { ways.isNotEmpty() })).ifEmpty { listOfNotNull("at the phone".takeIf { phone.isNotEmpty() }) }
    return DayBand(
        from, to, now, parts.map { it.bare() }, ways.map { it.bare() }, phone, plans.map { it.bare() }, unknown, before, axis,
        if (kinds.isEmpty()) "Nothing is known of today yet." else "Today so far: ${kinds.joinToString(", ")}",
    )
}

private fun Bar.bare() = Bar(null, from, to, "", tone, sure)

private val KINDS = mapOf(Tone.ASLEEP to "asleep", Tone.HOME to "at home", Tone.WORK to "at work", Tone.ELSEWHERE to "elsewhere")

private const val LONGEST = 80
internal const val LOCKED = "Open Aniki"

/** A finding is news for so many days. */
private const val NEWS = 7

/** What the widget says now, from the version with everything in it. With Aniki's lock on, nothing is even looked up. */
internal fun Aniki.widgetNow(now: Long = System.currentTimeMillis()): WidgetSays = runBlocking {
    val app = this@widgetNow
    val at = DateFormat.getTimeFormat(app).format(Date(now))
    if (gate.locks) return@runBlocking WidgetSays(LOCKED, at, null)
    val story = Story(app, Log(app))
    val worked = Worked(app, story)
    val names = story.names()
    val band = story.band(now)
    val today = names.zones.day(now)
    val words = LinkWords(Register.own, { story.date(it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL) }) { x, unit -> worked.value(x, unit) }
    // What came to stand last. The pages have older ones.
    val new = FindingsStory.of(made.with.found(), null, emptyList(), Verdict.left(ledger), emptyMap()).links.filter { it.state == Stand.STANDS }
        .mapNotNull { link -> link.moves.lastOrNull { it.second == Stand.STANDS }?.let { it.first to link } }.filter { (day, _) -> day > today - NEWS }.maxByOrNull { it.first }?.second
    // The first line of a figure says its name, its value and how it lies.
    val unusual = Nows(app, story, worked).now(today).days.firstOrNull { it.first == "Today" }?.second?.firstOrNull { it.far }?.hit?.let { "${it.title}, ${it.about.substringBefore('\n').removeSuffix(".")}." }
    val known = made.with.known().filter { it.tie == Tie.PERSON || it.tie == Tie.GROUP }.flatMap { listOf(it.name, story.called(it.tie, it.name, names)) }
    widgetSays(new?.let { words.sentence(it.x, it.y, it.lag, it.sign) }, unusual, (known + names.given.values + band.plans.map { it.label }).toSet(), band, at, false, prefs.recording)
}
