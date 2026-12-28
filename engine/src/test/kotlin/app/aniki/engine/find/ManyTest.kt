package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManyTest {
    private val first = 20003L

    private fun cleaned(): Map<String, DoubleArray> =
        Small.invented(5).mapValues { (_, values) ->
            val days = values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], "phone") }
            clean(days, first, 500).values
        }

    private fun moved(c: Course): List<Pair<Int, Stand>> = c.moves.map { it.at to it.to }

    @Test
    fun evidenceHasItsKnownNumbers() {
        assertEquals(1.0, evidence(0.2, 0.2), 1e-9)
        assertEquals(75.99999999999993, evidence(0.95, 0.2), 1e-9)
        assertEquals(395.99999999999966, evidence(0.99, 0.2), 1e-9)
        assertEquals(1.0, evidence(0.5, 0.5), 1e-9)
    }

    @Test
    fun theLeastEvidenceHasItsKnownNumbers() {
        assertEquals(250.0, mayStand(listOf(5000.0, 90.0, 80.0, 1.0, 1.0), 0.02)!!, 1e-9)
        assertEquals(75.0, mayStand(listOf(4000.0, 200.0, 3.0), 0.02)!!, 1e-9)
        assertNull(mayStand(listOf(90.0, 1.0), 0.02))
        assertNull(mayStand(emptyList(), 0.02))
    }

    @Test
    fun oneTrailUnderTheSharedLimitHasItsKnownNumbers() {
        val raw = cleaned()
        val m0 = raw.getValue("m0")
        val m1 = raw.getValue("m1")

        val none = Trail(m0, m1, 1, 1, 0)
        followAll(listOf(none), 500, 0)
        assertEquals(listOf(51 to Stand.STANDS), moved(none.course))
        assertEquals(0.9957623447926767, none.course.belief.sure(), 1e-9)

        val four = Trail(m0, m1, 1, 1, 0)
        followAll(listOf(four), 500, 4)
        assertEquals(listOf(74 to Stand.STANDS), moved(four.course))
        assertEquals(0.9957623447926767, four.course.belief.sure(), 1e-9)

        val nineteen = Trail(m0, m1, 1, 1, 0)
        followAll(listOf(nineteen), 500, 19)
        assertEquals(listOf(96 to Stand.STANDS), moved(nineteen.course))
        assertEquals(0.9957623447926767, nineteen.course.belief.sure(), 1e-9)
    }

    @Test
    fun fourTrailsShareTheLimitAndHaveTheirKnownNumbers() {
        val raw = cleaned()
        val m0 = raw.getValue("m0")
        val m1 = raw.getValue("m1")
        val m3 = raw.getValue("m3")
        val m4 = raw.getValue("m4")
        val m5 = raw.getValue("m5")

        val firstTrail = Trail(m0, m1, 1, 1, 0)
        val secondTrail = Trail(m3, m1, 1, 1, 0)
        val thirdTrail = Trail(m4, m5, 0, -1, 200)
        val lastTrail = Trail(m0, m1, 1, 1, 74)
        followAll(listOf(firstTrail, secondTrail, thirdTrail, lastTrail), 500, 0)

        assertEquals(listOf(51 to Stand.STANDS), moved(firstTrail.course))
        assertTrue(secondTrail.course.moves.isEmpty())
        assertTrue(thirdTrail.course.moves.isEmpty())
        assertEquals(listOf(141 to Stand.STANDS), moved(lastTrail.course))

        assertEquals(386, firstTrail.course.days)
        assertEquals(393, secondTrail.course.days)
        assertEquals(248, thirdTrail.course.days)
        assertEquals(344, lastTrail.course.days)

        assertEquals(0.014556574104877266, secondTrail.course.belief.sure(), 1e-9)
        assertEquals(0.001428596331905379, thirdTrail.course.belief.sure(), 1e-9)
    }

    @Test
    fun aTrailWithPhasesUnderTheLimitHasItsKnownNumbers() {
        val raw = cleaned()
        val m0 = raw.getValue("m0")
        val m1 = raw.getValue("m1")
        val turned = DoubleArray(m1.size) { if (it / 100 % 2 == 0) -m1[it] else m1[it] }
        val kinds = IntArray(m1.size) { if (it / 100 % 2 == 0) 0 else 1 }

        val one = Trail(m0, turned, 1, 1, 0, kinds)
        followAll(listOf(one), 500, 4)
        assertEquals(listOf(303 to Stand.STANDS, 400 to Stand.FADED), moved(one.course))
    }

    @Test
    fun twoDrawsReturningToAPhaseHaveTheirKnownNumbers() {
        val r: (Int) -> Double = { t -> if (t / 180 % 2 == 1) 0.35 else 0.0 }
        val (x, y) = Small.two(1, 1440, r)
        val kinds = IntArray(1440) { it / 180 % 2 }

        val one = Trail(x, y, 1, 1, 0, kinds)
        followAll(listOf(one), 1440, 19)
        assertEquals(
            listOf(
                340 to Stand.STANDS,
                360 to Stand.FADED,
                540 to Stand.STANDS,
                720 to Stand.FADED,
                900 to Stand.STANDS,
                1080 to Stand.FADED,
                1260 to Stand.STANDS,
            ),
            moved(one.course),
        )
        assertEquals(0.990046019503423, one.course.belief.sure(), 1e-9)
    }
}
