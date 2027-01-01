package app.aniki

import app.aniki.ui.Bar
import app.aniki.ui.DayBand
import app.aniki.ui.Tone

/** What the widget on the home screen shows (S24): one [line], when it was drawn, and the day as a [band], which is null while Aniki is locked. */
class WidgetSays(val line: String, val at: String, val band: DayBand?)

/**
 * Chooses the line from what *Now* worked out last. [new] is the newest sentence under "New", and [unusual] the first about
 * today. A home screen can be seen by others, so no sentence with one of the [names] of persons, places and plans gets
 * there, nor one that is too long, and with Aniki's own lock on nothing of the day does.
 */
fun widgetSays(new: String?, unusual: String?, names: Set<String>, band: DayBand, at: String, locked: Boolean, recording: Boolean): WidgetSays {
    if (locked) return WidgetSays("Open Aniki", at, null)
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
