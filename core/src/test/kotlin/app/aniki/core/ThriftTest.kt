package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What keeps the recorder light on the battery. */
class ThriftTest {
    private val minute = 60_000L

    @Test
    fun aLowBatterySlowsItDownAndDoesNotFlicker() {
        assertEquals(Pace.FULL, Pace.of(20.0, charging = false, saver = false))
        assertEquals(Pace.SPARING, Pace.of(19.0, charging = false, saver = false))
        assertEquals("not back at once", Pace.SPARING, Pace.of(21.0, charging = false, saver = false, before = Pace.SPARING))
        assertEquals(Pace.FULL, Pace.of(22.0, charging = false, saver = false, before = Pace.SPARING))
        assertEquals(Pace.BARE, Pace.of(9.0, charging = false, saver = false, before = Pace.SPARING))
        assertEquals(Pace.BARE, Pace.of(11.0, charging = false, saver = true, before = Pace.BARE))
        assertEquals(Pace.SPARING, Pace.of(12.0, charging = false, saver = true, before = Pace.BARE))
        assertEquals("on the charger nothing is spared", Pace.FULL, Pace.of(3.0, charging = true, saver = true, before = Pace.BARE))
        assertEquals(Pace.SPARING, Pace.of(80.0, charging = false, saver = true))
        assertEquals("a phone that doesn't say is taken as full", Pace.FULL, Pace.of(null, charging = false, saver = false))
    }

    /** A point so many metres north of a made-up spot at sea. */
    private fun at(t: Long, north: Double, accuracy: Double = 20.0) = Fix(t, 30.0 + north / 111_195.0, -40.0, accuracy)

    @Test
    fun distancesAreRight() {
        assertEquals(1_000.0, at(0, 0.0).metresTo(at(0, 1_000.0)), 1.0)
        assertEquals(96_300.0, Fix(0, 30.0, -40.0, 0.0).metresTo(Fix(0, 30.0, -39.0, 0.0)), 100.0)
        assertEquals(0.0, at(0, 5.0).metresTo(at(9, 5.0)), 0.0)
        assertTrue(at(0, 0.0).near(at(0, 130.0)))
        assertFalse(at(0, 0.0).near(at(0, 150.0)))
        assertTrue("a vague position proves nothing", at(0, 0.0).near(at(0, 2_000.0, accuracy = 2_000.0)))
    }

    @Test
    fun aJourneyIsFollowedAndRestCostsNothing() {
        val moves = Moves(0)
        assertTrue("it begins by asking", moves.asking)
        assertFalse(moves.fix(at(0, 0.0)))
        assertFalse(moves.fix(at(4 * minute, 10.0)))
        assertTrue("eight minutes in one spot are a stay", moves.fix(at(8 * minute, 5.0)))
        assertFalse(moves.asking)

        assertTrue(moves.sign(60 * minute))
        assertFalse("no news", moves.sign(61 * minute))
        var t = 60 * minute
        for (metres in listOf(30.0, 400.0, 2_400.0, 4_800.0, 7_000.0)) {
            assertFalse(moves.fix(at(t, metres)))
            t += Moves.EVERY
        }
        assertFalse(moves.fix(at(t, 7_020.0)))
        assertTrue("it has arrived", moves.fix(at(t + Moves.EVERY, 7_010.0)))
        assertFalse(moves.asking)
    }

    @Test
    fun anotherAppsPositionGivesTheMoveAway() {
        val moves = Moves(0).apply { fix(at(0, 0.0)); fix(at(8 * minute, 0.0)) }
        assertFalse(moves.asking)
        assertFalse("still there", moves.fix(at(30 * minute, 60.0)))
        assertTrue(moves.fix(at(40 * minute, 900.0)))
        assertTrue(moves.asking)
        assertFalse(moves.fix(at(44 * minute, 910.0)))
        assertTrue("and rests there", moves.fix(at(48 * minute, 905.0)))
    }

    @Test
    fun aFixedWifiEndsTheAskingWithOnePosition() {
        val moves = Moves(0)
        moves.fix(at(0, 0.0))
        moves.joined(3 * minute)
        assertFalse("one from before says nothing", moves.fix(at(2 * minute, 500.0)))
        assertTrue(moves.fix(at(4 * minute, 900.0)))
        assertFalse(moves.asking)
        moves.sign(20 * minute)
        assertFalse("a new sign asks anew", moves.fix(at(21 * minute, 900.0)))
    }

    @Test
    fun aVaguePositionIsNoProofOfAStay() {
        val walk = Moves(0)
        // The first is only good to a kilometre, and the whole walk lies within that.
        assertFalse(walk.fix(at(0, 0.0, accuracy = 1_000.0)))
        assertFalse(walk.fix(at(4 * minute, 330.0)))
        assertFalse(walk.fix(at(8 * minute, 660.0)))
        assertFalse(walk.fix(at(12 * minute, 900.0)))
        assertFalse("nor does a vague one end it", walk.fix(at(20 * minute, 700.0, accuracy = 1_000.0)))
        assertTrue(walk.fix(at(24 * minute, 905.0)))
        val indoors = Moves(0)
        for (i in 0..4) assertFalse(indoors.fix(at(i * Moves.EVERY, 100.0 * i, accuracy = 900.0)))
        assertTrue("where nothing better comes, it has to do", indoors.fix(at(20 * minute, 50.0, accuracy = 900.0)))
    }

    @Test
    fun withoutAnyPositionItGivesUp() {
        val moves = Moves(0)
        assertFalse(moves.wait(10 * minute))
        assertTrue(moves.wait(20 * minute))
        assertFalse(moves.asking)
        assertFalse("nothing to give up", moves.wait(60 * minute))
        moves.sign(70 * minute)
        moves.fix(at(75 * minute, 0.0))
        assertFalse("counted from the last one that came", moves.wait(90 * minute))
        assertTrue(moves.wait(95 * minute))
    }

    @Test
    fun aClockThatIsSetBackDoesNotKeepItAsking() {
        val day = 24 * 60 * minute
        val moves = Moves(3 * day)
        moves.fix(at(3 * day + 4 * minute, 0.0))
        // The date was three days ahead, and is set right on the way.
        assertFalse(moves.wait(5 * minute))
        assertFalse(moves.fix(at(8 * minute, 0.0)))
        assertFalse(moves.fix(at(12 * minute, 0.0)))
        assertTrue("it rests after the usual time, not three days later", moves.fix(at(16 * minute, 0.0)))
        val lost = Moves(3 * day)
        assertFalse(lost.wait(5 * minute))
        assertTrue("and gives up after the usual time", lost.wait(25 * minute))
    }

    @Test
    fun aWalkIsKnownFromTheStepCounter() {
        fun after(vararg pace: Pair<Int, Int>, tail: Long = 0): Boolean { // seconds and steps a minute
            val strides = Strides()
            var t = 0L
            var steps = 5_000.0
            for ((seconds, cadence) in pace) repeat(seconds) {
                t += 1_000
                steps += cadence / 60.0
                strides.add(t, Math.floor(steps))
            }
            return strides.walking(t + tail)
        }
        assertTrue(after(120 to 105))
        assertFalse("too short", after(60 to 105))
        assertFalse("pottering about", after(300 to 40))
        assertFalse("it was over", after(200 to 105, tail = 60_000))
        assertTrue("only the last stretch counts", after(600 to 0, 170 to 110))
        assertFalse(Strides().walking(0))
        val restarted = Strides()
        for (i in 0..100) restarted.add(i * 1_000L, 9_000.0 + i * 2)
        restarted.add(101_000, 3.0)
        assertFalse("the phone started again and counts from nothing", restarted.walking(101_000))
    }

    @Test
    fun chargesAddUp() {
        val t = Taken().apply { busyNs = 36_000_000_000; awakeMs = 72_000; fixes = 10; satelliteFixes = 5; drawn = 3_600.0 }
        assertEquals(2.0 + 2.0 + 1.0 + 1.5 + 2.0, t.charge, 1e-9)
        assertEquals(0.0, Taken().charge, 0.0)
    }

    @Test
    fun theDearestSourceGivesWayAndComesBack() {
        fun day(n: Long, places: Double, walk: Double = 0.2, hours: Double = 24.0) = DayCost(n, hours, mapOf("places" to places, "walk" to walk, "rounds" to 0.3))
        val can = setOf("places", "walk")
        assertEquals("within the limit", emptyMap<String, Long>(), Budget.held(listOf(day(1, 1.0), day(2, 1.4)), 3, can))
        assertEquals("one day is no habit", emptyMap<String, Long>(), Budget.held(listOf(day(1, 1.0), day(2, 3.0)), 3, can))
        assertEquals("nor are two with a day between", emptyMap<String, Long>(), Budget.held(listOf(day(1, 3.0), day(3, 3.0)), 4, can))
        assertEquals("nor half a day", emptyMap<String, Long>(), Budget.held(listOf(day(1, 3.0, hours = 6.0), day(2, 3.0)), 3, can))
        val two = listOf(day(1, 3.0), day(2, 2.5))
        assertEquals(mapOf("places" to 6L), Budget.held(two, 3, can))
        assertEquals(mapOf("places" to 6L), Budget.held(two + day(3, 0.1), 5, can))
        assertEquals("it gets another try", emptyMap<String, Long>(), Budget.held(two, 6, can))
        assertEquals("the next dearest follows", setOf("places", "walk"), Budget.held(two + day(3, 0.0, 2.6) + day(4, 0.0, 2.6), 5, can).keys)
        assertEquals("what can't give way doesn't", emptyMap<String, Long>(), Budget.held(two, 3, emptySet()))
    }
}
