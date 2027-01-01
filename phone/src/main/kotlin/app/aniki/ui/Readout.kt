package app.aniki.ui

import kotlin.math.abs

/** What one moment of a day holds, lane by lane. */
class Readout(val time: String, val rows: List<Pair<String, String>>)

private const val NEAR = 5 * 60_000L

/** Reads the day at [t], or at its beginning or its end if [t] lies outside. */
fun DayStory.readAt(t: Long): Readout {
    val at = t.coerceIn(span.from, span.to)
    if (missed.any { at in it.from..it.to }) return Readout(clock(at), listOf("Not recorded" to ""))
    val rows = lanes.mapNotNull { lane ->
        val value = if (lane.title == Lane.MARKS) "A mark".takeIf { lane.bars.any { abs(it.from - at) <= NEAR } }
        else lane.bars.filter { at in it.from..it.to }.maxByOrNull { it.from }?.let { it.label.ifEmpty { "In use" } }
        value?.let { lane.title to it }
    }
    val beats = heart.minByOrNull { abs(it.first - at) }?.takeIf { abs(it.first - at) < NEAR }?.let { "Heart" to "${it.second}" }
    return Readout(clock(at), (rows + listOfNotNull(beats)).ifEmpty { listOf("Nothing is known of this moment" to "") })
}
