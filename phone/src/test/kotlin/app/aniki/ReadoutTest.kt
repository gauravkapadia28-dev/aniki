package app.aniki

import app.aniki.engine.Span
import app.aniki.ui.Bar
import app.aniki.ui.DayStory
import app.aniki.ui.Lane
import app.aniki.ui.Tone
import app.aniki.ui.readAt
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a finger along the day reads out (S17). The day is invented, and its times are minutes. */
class ReadoutTest {
    private val min = 60_000L

    private fun lane(title: String, vararg bars: Triple<Int, Int, String>) = Lane(title, bars.map { (from, to, label) -> Bar(null, from * min, to * min, label, Tone.INK, 1.0) }, "")

    private fun day(lanes: List<Lane> = emptyList(), heart: List<Pair<Int, Int>> = emptyList(), missed: List<Pair<Int, Int>> = emptyList()) = DayStory(
        1, Span(0, 1000 * min), "", "", "", "", null, lanes, heart.map { (t, beats) -> t * min to beats }, emptyList(), emptyList(), emptyList(),
        missed.map { (from, to) -> Span(from * min, to * min) }, "", false, emptyList(), emptyList(), null, null, null, clock = { "minute ${it / min}" },
    )

    private val full = day(
        listOf(
            lane("Sleep", Triple(20, 400, "Asleep")),
            lane("Places", Triple(20, 500, "Home"), Triple(540, 700, "Work")),
            lane("Moving", Triple(500, 540, "On the way")),
            lane("People", Triple(510, 530, "A call with Alex")),
            lane("Phone", Triple(505, 535, "")),
            lane("Marks", Triple(600, 600, "")),
        ),
        heart = listOf(100 to 52, 515 to 96), missed = listOf(750 to 800),
    )

    private fun DayStory.at(minute: Int) = readAt(minute * min).rows

    @Test
    fun inASleep() {
        assertEquals("minute 98", full.readAt(98 * min).time)
        assertEquals(listOf("Sleep" to "Asleep", "Places" to "Home", "Heart" to "52"), full.at(98))
        assertEquals("a pulse from five minutes away doesn't count", listOf("Sleep" to "Asleep", "Places" to "Home"), full.at(105))
    }

    @Test
    fun onTheWayDuringACall() =
        assertEquals(listOf("Moving" to "On the way", "People" to "A call with Alex", "Phone" to "In use", "Heart" to "96"), full.at(515))

    @Test
    fun aMarkCountsForFiveMinutes() {
        assertEquals(listOf("Places" to "Work", "Marks" to "A mark"), full.at(605))
        assertEquals(listOf("Places" to "Work"), full.at(606))
    }

    @Test
    fun inAGapNothingElseIsSaid() = assertEquals(listOf("Not recorded" to ""), full.at(770))

    @Test
    fun beforeTheFirstBarAndOnAnEmptyDay() {
        val nothing = listOf("Nothing is known of this moment" to "")
        assertEquals(nothing, full.at(10))
        assertEquals(nothing, day().at(500))
    }

    @Test
    fun ofTwoThatOverlapTheOneThatBeganLast() =
        assertEquals(listOf("People" to "A meeting"), day(listOf(lane("People", Triple(100, 200, "A call"), Triple(150, 250, "A meeting")))).at(180))

    @Test
    fun outsideTheDayItStaysAtItsEnds() {
        assertEquals("minute 0", full.readAt(-5 * min).time)
        assertEquals("minute 1000", full.readAt(5000 * min).time)
    }
}
