package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** E23 and E24 on witnesses whose errors are known. */
class WitnessesTest {
    /** Days on which something was so or not, and what [n] witnesses said who are right [right] of the time. Those with the same stream copy each other's errors. */
    private class Trial(seed: Long, n: Int, right: Double, streams: List<String>) {
        private val r = Random(seed)
        val truth = List(4_000) { r.nextBoolean() }
        private val wrong = streams.distinct().associateWith { List(truth.size) { r.nextDouble() > right } }
        val said = List(n) { i -> truth.indices.map { d -> truth[d] != wrong.getValue(streams[i])[d] } }
        val erred = List(n) { i -> truth.indices.map { said[i][it] != truth[it] } }

        /** Each is known from the first half of the days. */
        val witnesses = List(n) { i ->
            val half = truth.indices.take(truth.size / 2)
            fun count(so: Boolean, yes: Boolean) = half.count { truth[it] == so && said[i][it] == yes }
            Witness("w$i", setOf(streams[i]), Record(count(true, true), count(true, false), count(false, true), count(false, false)))
        }

        /** Of the other half, how often it was so when it was said to be 80% sure, give or take ten. */
        fun check(groups: Set<Set<String>> = emptySet(), all: List<Witness> = witnesses) = truth.indices.drop(truth.size / 2).map { d -> Witnesses.weigh(0.5, all.withIndex().associate { (i, w) -> w to said[i][d] }, groups) to truth[d] }
            .map { (p, so) -> if (p >= 0.5) p to so else 1 - p to !so }
    }

    private fun off(all: List<Pair<Double, Boolean>>) = all.sumOf { it.first } / all.size - all.count { it.second } / all.size.toDouble()

    @Test
    fun manyThatErrApartAreSurerThanOne() {
        val apart = Trial(641, 3, 0.75, listOf("a", "b", "c")).check()
        assertEquals("as sure as it is right", 0.0, off(apart), 0.05)
        assertTrue(apart.maxOf { it.first } > 0.9)
    }

    @Test
    fun thoseThatErrTogetherCountAsOne() {
        val trial = Trial(642, 3, 0.75, listOf("a", "a", "a"))
        val same = trial.check()
        assertEquals(0.0, off(same), 0.05)
        assertTrue("never surer than one of them", same.maxOf { it.first } < 0.8)
        // They look at streams of different names, but their errors give them away.
        val hidden = trial.witnesses.map { Witness(it.id, setOf(it.id), it.record) }
        assertTrue("believed three times, it is too sure", off(trial.check(all = hidden)) > 0.1)
        val together = hidden.indices.flatMap { i -> (0 until i).filter { j -> Witnesses.errTogether(trial.erred[i], trial.erred[j]) }.map { setOf(hidden[i].id, hidden[it].id) } }.toSet()
        assertEquals(0.0, off(trial.check(together, hidden)), 0.05)
        assertFalse(Trial(643, 2, 0.75, listOf("a", "b")).let { Witnesses.errTogether(it.erred[0], it.erred[1]) })
    }

    @Test
    fun whoWasNeverTriedSaysLittle() = assertEquals(0.5, Witnesses.weigh(0.5, mapOf(Witness("new", setOf("a"), Record(0, 0, 0, 0)) to true)), 1e-9)

    /** A chain of three, each right as often as it says. Taking a link away in the middle brings the end back to what was thought before. */
    @Test
    fun doubtIsHandedOn() {
        val r = Random(644)
        val n = 40_000
        var right = 0
        repeat(n) {
            val first = r.nextDouble() < 0.9
            val second = if (first) r.nextDouble() < 0.8 else r.nextBoolean()
            if (if (second) r.nextDouble() < 0.95 else r.nextDouble() < 0.3) right++
        }
        val second = Witnesses.handOn(0.8, 0.5, listOf(Ground("first", 0.9)))
        val end = Witnesses.handOn(0.95, 0.3, listOf(Ground("second", second)))
        assertEquals(right / n.toDouble(), end, 0.01)
        assertEquals(0.3, Witnesses.handOn(0.95, 0.3, listOf(Ground("second", 0.0))), 1e-9)
    }
}
