package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Test

class BeliefTest {
    private val first = 20003L

    private fun cleaned(): Map<String, DoubleArray> =
        Small.invented(5).mapValues { (_, values) ->
            val days = values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], "phone") }
            clean(days, first, 500).values
        }

    private fun moved(c: Course): List<Pair<Int, Stand>> = c.moves.map { it.at to it.to }

    @Test
    fun aLinkBeginsAtTwentyPercent() {
        val b = Belief()
        assertEquals(0.8, b.none, 1e-9)
        assertEquals(0.1, b.small, 1e-9)
        assertEquals(0.1, b.large, 1e-9)
        assertEquals(0.2, b.sure(), 1e-9)
    }

    @Test
    fun oneLinkByItselfHasItsKnownNumbers() {
        val raw = cleaned()
        val m0 = raw.getValue("m0")
        val m1 = raw.getValue("m1")

        val fromStart = follow(m0, m1, 1, 1, 0)
        assertEquals(listOf(51 to Stand.STANDS), moved(fromStart))
        assertEquals(386, fromStart.days)
        assertEquals(0.9957623447926767, fromStart.belief.sure(), 1e-9)

        val later = follow(m0, m1, 1, 1, 74)
        assertEquals(listOf(141 to Stand.STANDS), moved(later))
        assertEquals(344, later.days)
        assertEquals(0.9957623404195857, later.belief.sure(), 1e-9)
    }

    @Test
    fun aLinkThatEndsAndBeginsAgainHasItsKnownNumbers() {
        val raw = cleaned()
        val m0 = raw.getValue("m0")
        val m1 = raw.getValue("m1")
        val turned = DoubleArray(m1.size) { if (it / 100 % 2 == 0) -m1[it] else m1[it] }
        val kinds = IntArray(m1.size) { if (it / 100 % 2 == 0) 0 else 1 }

        val withKinds = follow(m0, turned, 1, 1, 0, kinds)
        assertEquals(
            listOf(198 to Stand.STANDS, 200 to Stand.FADED, 300 to Stand.STANDS, 400 to Stand.FADED),
            moved(withKinds),
        )
        assertEquals(386, withKinds.days)
        assertEquals(0.0006575473100570643, withKinds.belief.sure(), 1e-9)

        val withoutKinds = follow(m0, turned, 1, 1, 0)
        assertEquals(listOf(198 to Stand.STANDS, 210 to Stand.FADED), moved(withoutKinds))
        assertEquals(386, withoutKinds.days)
        assertEquals(0.0006646167616573746, withoutKinds.belief.sure(), 1e-9)
    }
}
