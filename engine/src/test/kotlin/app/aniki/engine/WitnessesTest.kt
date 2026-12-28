package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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

    /** Nights on which something was so [often] or not, and witnesses with these [rights]. Those of one name in [shared] are fooled by the same thing on 15 nights in 100. */
    private class Told(seed: Long, nights: Int, private val rights: List<Double>, shared: List<String?> = rights.map { null }, often: Double = 0.4, gaps: Double = 0.0) {
        private val r = Random(seed)
        val truth = List(nights) { r.nextDouble() < often }
        val said = truth.map { so ->
            val fooled = shared.filterNotNull().distinct().associateWith { r.nextDouble() < 0.15 }
            rights.indices.map { i -> "w$i" to (if (fooled[shared[i]] == true) !so else if (r.nextDouble() < rights[i]) so else !so) }.filter { r.nextDouble() >= gaps }.toMap()
        }
        val rests = rights.indices.associate { "w$it" to setOf("s$it") }
    }

    /** Learns from the first [n] nights of each and is scored on the others. */
    private fun scored(all: List<Told>, n: Int, rests: Map<String, Set<String>>? = null, hide: String? = null): List<Pair<Double, Boolean>> = all.flatMap { one ->
        val learnt = Witnesses.learn(one.said.take(n), rests ?: one.rests) ?: return@flatMap emptyList()
        (n until one.truth.size).map { d -> learnt.sure(one.said[d] - setOfNotNull(hide)).let { p -> if (p >= 0.5) p to one.truth[d] else 1 - p to !one.truth[d] } }
    }

    private fun List<Pair<Double, Boolean>>.right() = count { it.second } / size.toDouble()

    private fun calibrated(name: String, all: List<Pair<Double, Boolean>>) {
        assertTrue("$name was never told", all.size > 1_000)
        println("%s: says %.3f, is %.3f".format(name, all.map { it.first }.average(), all.right()))
        assertEquals(name, 0.0, off(all), 0.03)
    }

    private fun calibratedAtEveryStep(name: String, all: List<Pair<Double, Boolean>>) {
        calibrated(name, all)
        for ((from, to) in listOf(0.5 to 0.65, 0.65 to 0.75, 0.75 to 0.85, 0.85 to 0.95, 0.95 to 1.0)) all.filter { it.first >= from && it.first < to }.let { some ->
            println("  %.2f to %.2f: says %.3f, is %.3f, %d times".format(from, to, some.map { it.first }.average(), some.right(), some.size))
            // With few nights some steps are more often right than they say. What may not be is the other way round.
            assertTrue("$name, $from to $to", off(some) < 0.05)
            if (from == 0.75) assertEquals("$name, 80%", 0.0, off(some), 0.05)
        }
    }

    @Test
    fun reliabilityIsLearntFromAgreementAlone() {
        val three = (0 until 40L).map { Told(700 + it, 400, listOf(0.92, 0.87, 0.82)) }
        val all = scored(three, 120)
        calibrated("three", all)
        assertTrue("together they are right more often than the best of them", all.right() > 0.93)
        val learnt = Witnesses.learn(Told(740, 3_000, listOf(0.92, 0.87, 0.82)).let { it.said }, three[0].rests)!!
        val right = learnt.witnesses.map { it.record.run { hits / (hits + misses) } }
        listOf(0.92, 0.87, 0.82).zip(right).forEach { (known, found) -> assertEquals(known, found, 0.03) }
        assertEquals(0.4, learnt.before, 0.03)
    }

    @Test
    fun aGapSpeaksNeitherWay() {
        val all = (0 until 40L).map { Told(800 + it, 400, listOf(0.92, 0.87, 0.82, 0.8), gaps = 0.3) }
        calibrated("with gaps", scored(all, 150))
        val learnt = Witnesses.learn(all[0].said, all[0].rests)!!
        assertEquals(learnt.before, learnt.sure(emptyMap()), 1e-9)
    }

    @Test
    fun withASourceTakenOutItIsLessSureAndStillRight() {
        val all = (0 until 40L).map { Told(900 + it, 400, listOf(0.92, 0.87, 0.82)) }
        val whole = scored(all, 150)
        val less = scored(all, 150, hide = "w0")
        calibrated("without the best", less)
        assertTrue(less.map { it.first }.average() < whole.map { it.first }.average())
    }

    /** Each of many people has three to five witnesses, some good and some hardly better than a guess. */
    @Test
    fun eightyInAHundredIsRightEightyTimes() {
        for ((i, nights) in listOf(Witnesses.LEAST, 60, 200).withIndex()) {
            val r = Random(646L + i)
            val people = List(300) { Told(10_000L * (i + 1) + it, nights + 100, List(3 + it % 3) { 0.65 + 0.32 * r.nextDouble() }, often = 0.2 + 0.6 * r.nextDouble()) }
            calibratedAtEveryStep("$nights nights", scored(people, nights))
        }
    }

    @Test
    fun whoErrsTogetherIsFoundWithoutTheTruth() {
        val all = (0 until 20L).map { Told(1_200 + it, 700, listOf(0.95, 0.95, 0.9, 0.85, 0.85), listOf("a", "a", null, null, null)) }
        val found = all.map { Witnesses.learn(it.said.take(400), it.rests)?.together }
        println("found together: $found")
        assertTrue("$found", found.count { it == setOf(setOf("w0", "w1")) } >= 16)
        calibrated("two of five fooled together", scored(all, 400))
    }

    @Test
    fun thoseOnTheSameStreamCountAsOneWhenTheyLearn() {
        val all = (0 until 40L).map { Told(1_300 + it, 400, listOf(0.95, 0.95, 0.9, 0.85), listOf("a", "a", null, null)) }
        calibrated("two on one stream", scored(all, 150, mapOf("w0" to setOf("s"), "w1" to setOf("s"), "w2" to setOf("t"), "w3" to setOf("u"))))
    }

    @Test
    fun whatAgreementCantTellStaysOpen() {
        val good = Told(1_400, 300, listOf(0.9, 0.9, 0.9))
        assertNull("too few nights", Witnesses.learn(good.said.take(Witnesses.LEAST - 1), good.rests))
        assertNull("fewer than were asked for", Witnesses.learn(good.said.take(13), good.rests, 14))
        assertTrue("as few as were asked for", Witnesses.learn(good.said.take(14), good.rests, 14) != null)
        assertNull("two can't show who is wrong", Witnesses.learn(good.said, good.rests - "w2"))
        assertNull("three on two streams are two", Witnesses.learn(good.said, good.rests + ("w1" to setOf("s0"))))
        val coins = (0 until 100L).count { Told(1_500 + it, 200, listOf(0.5, 0.5, 0.5)).let { t -> Witnesses.learn(t.said, t.rests) } != null }
        assertTrue("$coins of 100 that only guess were believed", coins <= 5)
        // Nobody can tell the copying pair of four from the honest one, so it says nothing, or no more than is right.
        val four = (0 until 20L).map { Told(1_600 + it, 700, listOf(0.95, 0.95, 0.9, 0.9), listOf("a", "a", null, null)) }
        val said = scored(four, 400)
        println("four with a copying pair: ${said.size / 300} of 20 answered")
        if (said.isNotEmpty()) assertTrue("${off(said)}", off(said) < 0.05)
    }

    @Test
    fun nothingIsSurerThanNinetyNine() {
        val sure = (0 until 20).associate { Witness("w$it", setOf("s$it"), Record(900, 10, 10, 900)) to true }
        assertEquals(Witnesses.MOST, Witnesses.weigh(0.5, sure), 1e-9)
        assertEquals("a certainty from before can still be moved", 1 - Witnesses.MOST, Witnesses.weigh(1.0, sure.mapValues { false }), 1e-9)
    }

    @Test
    fun aChainIsJudgedAndListsWhatItRestsOn() {
        val chain = listOf(Inference("c", 0.9, 0.0, listOf("b")), Inference("a", 0.9, 0.0), Inference("b", 0.9, 0.0, listOf("a")))
        val judged = Witnesses.judge(chain)
        assertEquals(0.729, judged.getValue("c").sure, 0.02)
        assertEquals(setOf("a", "b"), judged.getValue("c").rests.keys)
        assertEquals(0.9, judged.getValue("c").rests.getValue("a"), 1e-9)
        assertEquals("the same every night", judged.getValue("c").sure, Witnesses.judge(chain.reversed()).getValue("c").sure, 0.0)
        assertThrows(IllegalArgumentException::class.java) { Witnesses.judge(listOf(Inference("a", 0.9, 0.5, listOf("b")), Inference("b", 0.9, 0.5, listOf("a")))) }
    }

    @Test
    fun aDoubtThatComesByTwoWaysCountsOnce() {
        // Two that rest on one ground: they fall together, so the end is as sure as the ground, and not its square.
        val all = listOf(Inference("ground", 0.8, 0.0), Inference("left", 1.0, 0.0, listOf("ground")), Inference("right", 1.0, 0.0, listOf("ground")), Inference("end", 1.0, 0.0, listOf("left", "right")))
        assertEquals(0.8, Witnesses.judge(all).getValue("end").sure, 0.01)
        assertEquals("taken for independent", 0.64, Witnesses.handOn(1.0, 0.0, listOf(Ground("left", 0.8), Ground("right", 0.8))), 1e-9)
    }

    /** Random webs of inferences whose truth is played out apart from the engine. */
    @Test
    fun websOfInferencesAreRightAsOftenAsTheySay() {
        val r = Random(645)
        repeat(20) { web ->
            val all = List(10) { i -> Inference("web$web-$i", 0.6 + 0.39 * r.nextDouble(), 0.5 * r.nextDouble(), (0 until i).filter { r.nextInt(4) == 0 }.map { "web$web-$it" }) }
            val right = HashMap<String, Int>()
            repeat(20_000) {
                val so = HashMap<String, Boolean>()
                for (one in all) so[one.id] = (r.nextDouble() < if (one.rests.all(so::getValue)) one.sure else one.before).also { if (it) right.merge(one.id, 1, Int::plus) }
            }
            val judged = Witnesses.judge(all)
            for (one in all) assertEquals(one.id, (right[one.id] ?: 0) / 20_000.0, judged.getValue(one.id).sure, 0.05)
        }
    }

    /** E24: the chains of a chapter. A number about home holds where the stay does and the place is home. */
    @Test
    fun theChainsOfAChapterAreAsSureAsTheyAreRight() {
        val r = Random(647)
        val stays = List(40) { Inference("STAY $it", 0.5 + 0.49 * r.nextDouble(), 0.0) }
        val home = Inference("HOME 1", 0.85, 0.0)
        val numbers = stays.map { Inference("${it.id} HOME 1", 1.0, 0.0, listOf(it.id, home.id)) }
        val judged = Witnesses.judge(stays + home + numbers)
        val rounds = 20_000
        val right = IntArray(stays.size)
        repeat(rounds) {
            val so = r.nextDouble() < home.sure
            stays.forEachIndexed { i, s -> if (r.nextDouble() < s.sure && so) right[i]++ }
        }
        for ((i, n) in numbers.withIndex()) assertEquals(n.id, right[i] / rounds.toDouble(), judged.getValue(n.id).sure, 0.05)
        assertEquals(numbers.indices.sumOf { right[it] } / (rounds.toDouble() * numbers.size), numbers.sumOf { judged.getValue(it.id).sure } / numbers.size, 0.01)
    }

    @Test
    fun whenALinkFallsWhatRestsOnItIsJudgedAgain() {
        val all = listOf(Inference("first", 0.95, 0.5), Inference("middle", 0.9, 0.5, listOf("first")), Inference("last", 0.9, 0.3, listOf("middle")), Inference("apart", 0.9, 0.3, listOf("first")))
        val before = Witnesses.judge(all)
        val after = Witnesses.judge(all.filter { it.id != "middle" })
        assertEquals("nothing is left but what was thought before", 0.3, after.getValue("last").sure, 1e-9)
        assertEquals(mapOf("middle" to 0.0), after.getValue("last").rests)
        assertEquals("what doesn't rest on it stays", before.getValue("apart").sure, after.getValue("apart").sure, 0.0)
    }
}
