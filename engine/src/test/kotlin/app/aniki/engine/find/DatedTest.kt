package app.aniki.engine.find

import app.aniki.engine.Day
import app.aniki.engine.Episode
import app.aniki.engine.Figure
import app.aniki.engine.Kind
import app.aniki.engine.Known
import app.aniki.engine.Role
import app.aniki.engine.Zones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val FIRST = 20_000L
private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** E16: the days before and after something with a date. */
class DatedTest {
    private val size = 160

    /** Twelve usual values over and over, in another order for each [turn]. From [from] on they lie [by] higher. */
    private fun values(turn: Int, from: Int = size, by: Double = 0.0, n: Int = size) =
        DoubleArray(n) { 100.0 + (it * (5 + 2 * (turn % 2)) + turn) % 12 + if (it >= from) by else 0.0 }

    private fun moved(turn: Int, n: Int = size) = values(turn, 80, 40.0, n)

    private fun table(vararg raw: Pair<String, DoubleArray>, ways: Map<String, (Int) -> String> = emptyMap()): Table {
        val n = raw.first().second.size
        val recorded = raw.associate { (id, values) ->
            id to Array(n) { if (values[it].isNaN()) null else ways[id]?.invoke(it) ?: "watch" }
        }
        return Table(FIRST, FIRST + n - 1, raw.toMap(), raw.toMap(), recorded, emptyMap(), emptyMap())
    }

    private fun known(home: List<Episode> = emptyList(), work: List<Episode> = emptyList(), n: Int = size) = object : Known {
        override val days = (0 until n).map { Day(FIRST + it, (FIRST + it) * DAY, (FIRST + it + 1) * DAY, true) }
        override val zones = Zones(java.util.TreeMap())
        override fun figures(measure: String) = emptyList<Figure>()
        override fun episodes(kind: Kind) = emptyList<Episode>()
        override fun stays(role: Role) = if (role == Role.HOME) home else work
    }

    /** One stay at [place] that touches the positions from [from] to [to]. */
    private fun stay(place: Int, from: Int, to: Int = from, hours: Int = 22) =
        Episode(Kind.STAY, (FIRST + from) * DAY + HOUR, (FIRST + to) * DAY + HOUR + hours * HOUR, 1.0, "$place")

    private fun nightly(place: Int, positions: IntRange) = positions.map { stay(place, it) }

    /** At home 14 hours on each date but those [away], with no figure on the dates of [gaps]. */
    private fun homeHours(away: Set<Int>, gaps: Set<Int> = emptySet()) =
        DoubleArray(size) { if (it in gaps) Double.NaN else if (it in away) 0.0 else 14.0 }

    private fun dates(events: List<Event>) = events.map { Triple(it.kind, (it.lastBefore - FIRST).toInt(), (it.firstAfter - FIRST).toInt()) }

    @Test
    fun aTripOfThreeDatesIsOneEventAndOneDateIsNone() {
        val away = setOf(80, 81, 82)
        val table = table("home_hours" to homeHours(away), "steps" to values(1, 83, 40.0))
        val events = Dated.of(known(), table, emptyList())
        assertEquals(listOf(Triple(What.TRIP, 79, 83)), dates(events))
        assertEquals(listOf("steps"), events[0].changed.map { it.measure })
        assertTrue(events[0].explained.isEmpty())

        val one = table("home_hours" to homeHours(setOf(80)), "steps" to values(1, 81, 40.0))
        assertTrue(Dated.of(known(), one, emptyList()).isEmpty())
    }

    @Test
    fun aGapSplitsATrip() {
        val away = setOf(70, 71, 73, 74)
        val split = table("home_hours" to homeHours(away, setOf(72)), "steps" to values(1))
        assertEquals(listOf(Triple(What.TRIP, 69, 72), Triple(What.TRIP, 72, 75)), dates(Dated.of(known(), split, emptyList())))

        // With the gap between two single dates, neither side of it is long enough.
        val none = table("home_hours" to homeHours(setOf(70, 72), setOf(71)), "steps" to values(1))
        assertTrue(Dated.of(known(), none, emptyList()).isEmpty())
    }

    @Test
    fun theDaysAwayAreInNeitherSide() {
        // Far off while away and as usual afterwards.
        val steps = values(1)
        for (t in 70 until 90) steps[t] += 500.0
        val table = table("home_hours" to homeHours((70 until 90).toSet()), "steps" to steps)
        val events = Dated.of(known(), table, emptyList())
        assertEquals(listOf(Triple(What.TRIP, 69, 90)), dates(events))
        assertTrue(events[0].changed.isEmpty())
    }

    @Test
    fun aNewHomeAndANewPlaceOfWorkHaveTheirDates() {
        val table = table("steps" to moved(1))
        // A short stay at the old place on the days after the move counts for less than the long one.
        val stays = nightly(1, 0..79) + nightly(2, 80 until size) + (80 until size).map { stay(1, it, hours = 2) }
        assertEquals(listOf(Triple(What.HOME, 79, 80)), dates(Dated.of(known(home = stays), table, emptyList())))
        assertEquals(listOf(Triple(What.WORK, 79, 80)), dates(Dated.of(known(work = stays), table, emptyList())))
    }

    @Test
    fun datesWithoutAStayArePassedOver() {
        val table = table("steps" to moved(1))
        val stays = nightly(1, 0..75) + nightly(2, 80 until size)
        assertEquals(listOf(Triple(What.HOME, 75, 80)), dates(Dated.of(known(home = stays), table, emptyList())))
    }

    @Test
    fun aStayBelongsToEveryDateThatItTouches() {
        val table = table("steps" to moved(1))
        val stays = listOf(stay(1, 0, 79), stay(2, 80, size - 1))
        assertEquals(listOf(Triple(What.HOME, 79, 80)), dates(Dated.of(known(home = stays), table, emptyList())))
    }

    @Test
    fun aVisitShorterThanFourteenDatesIsNoMove() {
        val table = table("steps" to values(1))
        val stays = nightly(1, 0..59) + nightly(2, 60..72) + nightly(1, 73 until size)
        assertTrue(Dated.of(known(home = stays), table, emptyList()).isEmpty())

        val longer = nightly(1, 0..59) + nightly(2, 60..73) + nightly(1, 74 until size)
        assertEquals(listOf(Triple(What.HOME, 59, 60), Triple(What.HOME, 73, 74)), dates(Dated.of(known(home = longer), table, emptyList())))
    }

    private val move = nightly(1, 0..79) + nightly(2, 80 until size)

    @Test
    fun anUpdateOnTheDayOfAMoveIsNamedBesideEveryDifference() {
        val table = table("steps" to moved(1), "screen_hours" to moved(2), "sleep_hours" to values(3))
        val event = Dated.of(known(home = move), table, listOf(Change(FIRST + 80, "an update of the phone"))).single()
        assertEquals(setOf("steps", "screen_hours"), event.changed.map { it.measure }.toSet())
        assertEquals(mapOf("steps" to "an update of the phone", "screen_hours" to "an update of the phone"), event.explained)
    }

    @Test
    fun aChangeCountsUpToSevenDatesFromTheEvent() {
        val table = table("steps" to moved(1))
        fun explained(vararg at: Int) = Dated.of(known(home = move), table, at.map { Change(FIRST + it, "change $it") }).single().explained["steps"]
        assertEquals(null, explained(71, 88))
        assertEquals("change 72, change 87", explained(87, 72))
    }

    @Test
    fun aSecondSourceIsNamedBesideItsMeasureOnly() {
        val table = table(
            "steps" to moved(1), "screen_hours" to moved(2),
            ways = mapOf("steps" to { t -> if (t in 84..86) "band" else "watch" }),
        )
        val event = Dated.of(known(home = move), table, emptyList()).single()
        assertEquals(2, event.changed.size)
        assertEquals(mapOf("steps" to "another source for this number"), event.explained)

        // Long before the event it explains nothing.
        val early = table(
            "steps" to moved(1),
            ways = mapOf("steps" to { t -> if (t < 10) "band" else "watch" }),
        )
        assertTrue(Dated.of(known(home = move), early, emptyList()).single().explained.isEmpty())
    }

    @Test
    fun aNewWatchIsNoDifference() {
        val table = table(
            "steps" to moved(1), "screen_hours" to values(2),
            ways = mapOf("steps" to { t -> if (t < 80) "watch" else "band" }),
        )
        val event = Dated.of(known(home = move), table, emptyList()).single()
        assertTrue(event.changed.isEmpty())

        // With nothing else to compare there is no event.
        val alone = table("steps" to moved(1), ways = mapOf("steps" to { t -> if (t < 80) "watch" else "band" }))
        assertTrue(Dated.of(known(home = move), alone, emptyList()).isEmpty())
    }

    @Test
    fun nothingIsSaidBeforeTheTwentyFirstDayAfterAnEvent() {
        fun events(n: Int) = Dated.of(known(home = nightly(1, 0..79) + nightly(2, 80 until n), n = n), table("steps" to moved(1, n)), emptyList())
        // Positions 80 to 99 are over, and the day at 100 is still going on.
        assertTrue(events(101).isEmpty())
        assertEquals(listOf("steps"), events(102).single().changed.map { it.measure })
    }
}
