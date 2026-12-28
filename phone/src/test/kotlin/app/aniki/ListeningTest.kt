package app.aniki

import app.aniki.ui.Piece
import app.aniki.ui.Sounded
import app.aniki.ui.listening
import app.aniki.ui.sounded
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.roundToInt

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** S18: what played, how long, when, and what comes back. */
class ListeningTest {
    private fun day(t: Long): Long = Math.floorDiv(t, DAY)
    private fun hour(t: Long): Double = Math.floorMod(t, DAY) / HOUR.toDouble()
    private fun clock(h: Double): String {
        val minutes = Math.floorMod((h * 60).roundToInt(), 24 * 60)
        return "%02d:%02d".format(minutes / 60, minutes % 60)
    }
    private fun at(date: Long, h: Double): Long = date * DAY + (h * HOUR).toLong()
    private fun listened(all: List<Sounded>, now: Long, since: Long = 0) = listening(all, now, since, ::day, ::hour, ::clock)
    private fun before() = (66L..93L).map { date -> Sounded("old", "old", at(date, 0.0), at(date, 0.0) + HOUR, HOUR) }

    @Test
    fun aPieceWithAnEndLastsUntilTheNextEntryOfItsApp() {
        val out = sounded(listOf(Piece(0, "a", true, null, null, "one"), Piece(5 * MIN, "a", false, null, null, null)), 20 * HOUR)
        assertEquals(listOf(Sounded("a", "one", 0, 5 * MIN, 5 * MIN)), out)
    }

    @Test
    fun aPieceWithoutANextEntryUsesItsLengthOrTenMinutesAndStopsAtTheEnd() {
        val told = sounded(listOf(Piece(HOUR, "a", true, 180.0, 30.0, "x")), 20 * HOUR).single()
        assertEquals(Sounded("a", "x", HOUR, HOUR + 150_000, 150_000), told)
        val missing = sounded(listOf(Piece(0, "a", true, 180.0, null, "x")), 20 * HOUR).single()
        assertEquals(600_000L, missing.long)
        val ending = sounded(listOf(Piece(0, "a", true, null, null, "x")), 5 * MIN).single()
        assertEquals(Sounded("a", "x", 0, 5 * MIN, 5 * MIN), ending)
    }

    @Test
    fun nothingLastsLongerThanSixHours() {
        val out = sounded(listOf(Piece(0, "a", true, 9 * 3600.0, 0.0, "long")), 24 * HOUR).single()
        assertEquals(Sounded("a", "long", 0, 6 * HOUR, 6 * HOUR), out)
    }

    @Test
    fun twoAppsAtOncePlayByThemselves() {
        val out = sounded(listOf(Piece(0, "a", true, 3600.0, 0.0, "A"), Piece(0, "b", true, 7200.0, 0.0, "B")), 20 * HOUR)
        assertEquals(listOf(Sounded("a", "A", 0, HOUR, HOUR), Sounded("b", "B", 0, 2 * HOUR, 2 * HOUR)), out)
    }

    @Test
    fun aPauseOfFiveMinutesJoinsTheSamePieceAndOneOfFifteenDoesNot() {
        fun pair(pause: Long) = listOf(
            Piece(0, "a", true, null, null, "same"), Piece(2 * MIN, "a", false, null, null, null),
            Piece(2 * MIN + pause, "a", true, null, null, "same"), Piece(4 * MIN + pause, "a", false, null, null, null),
        )
        assertEquals(listOf(Sounded("a", "same", 0, 9 * MIN, 4 * MIN)), sounded(pair(5 * MIN), 20 * HOUR))
        assertEquals(
            listOf(Sounded("a", "same", 0, 2 * MIN, 2 * MIN), Sounded("a", "same", 17 * MIN, 19 * MIN, 2 * MIN)),
            sounded(pair(15 * MIN), 20 * HOUR),
        )
    }

    @Test
    fun aPieceAcrossMidnightIsSplitOverTheHoursItTouches() {
        val now = 2 * DAY + 20 * HOUR
        val pieces = sounded(listOf(Piece(at(0, 23.5), "a", true, 7200.0, 0.0, "night")), 3 * DAY)
        val result = listened(pieces, now)
        assertEquals(30 * MIN, result.hours[23])
        assertEquals(60 * MIN, result.hours[0])
        assertEquals(30 * MIN, result.hours[1])
        assertEquals(2 * HOUR, result.hours.sum())
    }

    @Test
    fun nothingPlayedInSevenDaysIsSaidBeforeAnythingElse() {
        val result = listened(before(), 100 * DAY + 12 * HOUR, since = 99)
        assertEquals("Nothing played in the last 7 days.", result.says)
    }

    @Test
    fun tooNewOrNothingPlayedBeforeGivesAFullStopOnly() {
        val now = 100 * DAY + 12 * HOUR
        val late = listOf(Sounded("app", "new", at(100, 10.0), at(100, 10.0) + 2 * HOUR, 2 * HOUR))
        assertEquals("2 h in 7 days.", listened(late, now, since = 67).says)
        assertEquals("2 h in 7 days.", listened(late, now, since = 0).says)
    }

    @Test
    fun theSevenDaysAreComparedWithAUsualWeek() {
        val now = 100 * DAY + 12 * HOUR
        fun late(hours: Long) = listOf(Sounded("app", "new", at(100, 0.0), at(100, 0.0) + hours * HOUR, hours * HOUR))
        assertEquals("8 h in 7 days. That is about as much as usual.", listened(before() + late(8), now).says)
        assertEquals("10 h in 7 days. That is 3 h more than in a usual week.", listened(before() + late(10), now).says)
        assertEquals("4 h in 7 days. That is 3 h less than in a usual week.", listened(before() + late(4), now).says)
    }

    @Test
    fun appsComeLongestFirstAndFiveAtMost() {
        val now = 100 * DAY + 12 * HOUR
        val all = (1..7).map { i -> Sounded("app$i", "song", at(100, 1.0), at(100, 1.0) + i * MIN, i * MIN) }
        val result = listened(all, now)
        assertEquals(listOf("app7" to 7 * MIN, "app6" to 6 * MIN, "app5" to 5 * MIN, "app4" to 4 * MIN, "app3" to 3 * MIN), result.apps)
    }

    @Test
    fun aPieceThatComesBackIsToldByItsDaysWeekdayAndHour() {
        val now = 32 * DAY + 20 * HOUR
        val chorus = listOf(4L, 11L, 18L, 25L, 32L).map { date -> Sounded("player", "Chorus", at(date, 8.0), at(date, 8.0) + 2 * MIN, 2 * MIN) }
        val rare = listOf(30L, 31L).map { date -> Sounded("player", "Rare", at(date, 20.0), at(date, 20.0) + MIN, MIN) }
        val result = listened(chorus + rare, now)
        assertEquals(1, result.back.size)
        assertEquals("Mostly on Mondays, about 08:00", result.back.single().about)
        assertEquals(5, result.back.single().times)
        assertEquals(2 * MIN, result.hours[8])
        assertEquals(listOf("player" to 4 * MIN), result.apps)
    }

    @Test
    fun withoutAFourthWeekdayItCountsTheDaysAndTakesTheLowerMiddleTime() {
        val now = 32 * DAY + 20 * HOUR
        val show = listOf(20L to 5, 21L to 10, 22L to 20, 22L to 35).map { (date, minute) ->
            val from = at(date, 8.0) + minute * MIN
            Sounded("player", "Show", from, from + MIN, MIN)
        }
        val result = listened(show, now)
        assertEquals("On 3 days in 5 weeks, about 08:10", result.back.single().about)
        assertEquals(4, result.back.single().times)
    }
}
