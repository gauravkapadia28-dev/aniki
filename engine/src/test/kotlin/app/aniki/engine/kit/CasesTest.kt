package app.aniki.engine.kit

import app.aniki.engine.find.Stand
import app.aniki.engine.find.Trail
import app.aniki.engine.find.followAll
import org.junit.Assert.assertEquals
import org.junit.Test

class CasesTest {
    private fun assertScored(expected: List<Pair<Int, Double>>, actual: List<Pair<Int, Double>>) {
        assertEquals(expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals(expected[i].first, actual[i].first)
            assertEquals(expected[i].second, actual[i].second, 1e-9)
        }
    }

    private fun several(v: DoubleArray): List<Trail> {
        val first = CaseTrail((0 until 300 step 7).associateWith { 1.0 }, 1)
        val second = Trail(v, DoubleArray(v.size) { 0.4 * v[it] }, 0, 1, 0)
        followAll(listOf(first, second), 300, 20)
        return listOf(first, second)
    }

    @Test
    fun matchedDaysHasItsKnownNumbers() {
        val y = noise(4, 60)
        val yes = List(60) { it % 9 == 0 }
        val kind = IntArray(60) { if (it % 7 >= 5) 1 else 0 }
        val out = matchedDays(y, yes, kind, 59)
        assertScored(
            listOf(
                0 to -0.28817822386767106,
                9 to 1.4496840620185,
                18 to -0.632959791133677,
            ),
            out.take(3).map { it.position to it.score },
        )
    }

    @Test
    fun afterDaysHasItsKnownNumbers() {
        val out = afterDays(noise(4, 60), listOf(5, 6, 30), 1, 3)
        assertScored(
            listOf(
                6 to 0.7303062848668675,
                30 to 0.38004259062401846,
            ),
            out.map { it.position to it.score },
        )
    }

    @Test
    fun beforeStartsHasItsKnownNumbers() {
        val out = beforeStarts(noise(5, 120), listOf(60, 100), List(120) { false }, 7, 1)
        assertScored(
            listOf(
                60 to -0.6147975544889219,
                100 to 1.593557518923431,
            ),
            out.map { it.position to it.score },
        )
    }

    @Test
    fun severalHasItsKnownNumbers() {
        val out = several(noise(3, 300))
        val moves = out.take(2).map { q -> q.course.moves.map { it.at to it.to } }
        assertEquals(
            listOf(
                listOf(98 to Stand.STANDS),
                listOf(87 to Stand.STANDS),
            ),
            moves,
        )
    }
}
