package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** E35 and E36: who leads, and how seldom luck does it. */
class ContestTest {
    private val first = 20_003L
    private val usual = Rival("usual", 1, "all")
    private fun rival(i: Int) = Rival("rival%02d".format(i), 1, "all")

    private fun rows(rival: Rival, dates: IntRange, score: (Int) -> Double) = dates.map { Contest.Row(rival, first + it, it * 100L, score(it)) }
    private fun of(vararg rows: List<Contest.Row>) = Contest.of(rows.flatMap { it }) { it == usual }

    /** Who leads on each of the days. */
    private fun led(outcome: Contest.Outcome, days: Int): List<Rival> = (0 until days).map { i -> outcome.changes.lastOrNull { it.date < first + i }?.to ?: outcome.changes.firstOrNull()?.from ?: outcome.leader }

    /** The usual one and [rivals], whose scores have the same spread and are better by [better] of it. */
    private fun person(seed: Long, rivals: Int, better: Double, days: Int = 730): List<Contest.Row> {
        val r = Random(seed)
        // Something that all of them get right or wrong, and what each adds.
        return (0 until days).flatMap { i ->
            val day = r.nextGaussian()
            fun score(by: Double) = 10 + 0.6 * day + 0.8 * r.nextGaussian() - by
            listOf(Contest.Row(usual, first + i, i * 100L, score(0.0))) + List(rivals) { Contest.Row(rival(it), first + i, i * 100L + 1 + it, score(better)) }
        }
    }

    @Test
    fun ofTwentyThatAreAsGoodHardlyAnyEverLeads() {
        val people = (0 until 40).count { checkNotNull(of(person(100L + it, 20, 0.0))).changes.isNotEmpty() }
        println("one that is no better led for $people of 40 people")
        assertTrue("$people", people <= 16)
    }

    @Test
    fun ofTwentyThatAreWorseNoneLeadsForLong() {
        val days = (0 until 40).sumOf { seed -> led(of(person(200L + seed, 20, -0.1))!!, 730).count { it != usual } }
        println("one that is worse led on $days of ${40 * 730} days")
        assertTrue("$days", days <= 40 * 730 * 0.05)
    }

    @Test
    fun oneThatIsBetterLeads() {
        val people = (0 until 40).count { of(person(300L + it, 1, 0.4))!!.leader != usual }
        println("one that is better leads for $people of 40 people")
        assertTrue("$people", people >= 38)
    }

    @Test
    fun theOrderOfTheRowsMakesNoDifference() {
        for (seed in 0L until 5) {
            // Every tenth is written twice, the second time with a better score, which doesn't count.
            val rows = person(400L + seed, 6, 0.25, 400).flatMap { row -> if (row.date % 10 == 0L) listOf(row, Contest.Row(row.rival, row.date, row.written + 50, 0.0)) else listOf(row) }
            fun told(some: List<Contest.Row>) = of(some)!!.let { o -> listOf(o.leader, o.changes.map { "$it" }, o.rivals.map { "${it.key} ${it.value.days} ${it.value.mean}" }) }
            val own = told(rows)
            assertTrue("$own", (own[1] as List<*>).isNotEmpty())
            repeat(3) { assertEquals(own, told(rows.shuffled(Random(it.toLong())))) }
        }
    }

    @Test
    fun theFirstToLeadIsTheUsualOneOrWhoeverWroteFirst() {
        val late = rows(usual, 5..9) { 1.0 }
        assertEquals(usual, of(rows(rival(1), 0..9) { 1.0 }, late)!!.leader)
        assertEquals(rival(2), of(rows(rival(1), 1..9) { 1.0 }, rows(rival(2), 0..9) { 1.0 })!!.leader)
        // What has not come yet has a row and no score.
        assertEquals(rival(1), Contest.of(listOf(Contest.Row(rival(1), first, 0))) { false }!!.leader)
        assertNull(Contest.of(emptyList()) { true })
        val phase = Rival("usual", 1, "phase")
        assertEquals("the usual one with all days", usual, Contest.of(rows(phase, 0..3) { 0.0 } + late) { it.method == "usual" }!!.leader)
    }

    @Test
    fun aChangeSaysWhatItRestsOn() {
        val better = rival(1)
        val change = of(rows(usual, 0..99) { 3.0 + 0.1 * (it % 3) }, rows(better, 10..99) { 2.0 + 0.1 * (it % 2) }, rows(rival(2), 50..99) { 9.0 })!!.changes.single()
        assertEquals(listOf(usual, better, 1), listOf(change.from, change.to, change.attempts))
        assertEquals("on Sundays", 6L, Math.floorMod(change.date + 3, 7L))
        assertTrue("$change", change.days in 28..34 && change.errors > 3)
        val all = of(rows(usual, 0..99) { 3.0 }, rows(better, 10..99) { 2.0 })!!
        assertEquals(listOf(100 to 3.0, 90 to 2.0), listOf(usual, better).map { all.rivals.getValue(it).run { days to mean } })
    }

    @Test
    fun onlyDatesOnWhichBothWereScoredAndSinceTheLastChangeCount() {
        val better = rival(1)
        // Every second date is only one's own.
        fun every(rival: Rival, rest: Int, score: Double) = rows(rival, 0..199) { score + 0.01 * (it % 5) }.filter { it.date % 2 == rest.toLong() }
        assertEquals(usual, of(every(usual, 0, 3.0), every(better, 1, 1.0))!!.leader)
        // The third is better than the first one for long before it is better than the second, which has the lead by then.
        val third = rival(2)
        val r = Random(1)
        fun noisy(rival: Rival, dates: IntRange, score: Double) = rows(rival, dates) { score + 0.1 * r.nextGaussian() }
        val changes = of(noisy(usual, 0..399, 3.0), noisy(better, 0..399, 2.0), rows(third, 0..399) { (if (it < 200) 2.3 else 1.0) + 0.1 * r.nextGaussian() })!!.changes
        assertEquals(listOf(better, third), changes.map { it.to })
        assertTrue("$changes", changes[1].date > first + 200)
    }

    @Test
    fun ofTwoThatAreLevelTheEarlierNameTakesOver() {
        assertEquals(rival(3), of(rows(usual, 0..60) { 2.0 + 0.1 * (it % 4) }, rows(rival(7), 0..60) { 1.0 }, rows(rival(3), 0..60) { 1.0 })!!.changes.first().to)
    }

    /** The best of one half that does poorly in the other isn't crowned. A week later it is asked again. */
    @Test
    fun whoeverWasLuckyInOnePartWaits() {
        // Of five, each shines for a fortnight and is poor for the rest, so whoever is ahead was ahead by one good stretch.
        val r = Random(3)
        val rivals = (1..5).map { k -> rows(rival(k), 0..69) { i -> (if (i / 14 == k - 1) -9.0 else 1.6 + 0.2 * k) + 0.3 * r.nextGaussian() } }
        val outcome = of(rows(usual, 0..69) { 3.0 + 0.3 * r.nextGaussian() }, *rivals.toTypedArray())!!
        println(outcome.changes)
        assertTrue(outcome.changes.all { it.days < Contest.TESTED })
    }
}
