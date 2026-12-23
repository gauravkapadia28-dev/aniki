package app.aniki.engine

import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

private const val HOUR = 3_600_000.0

/** S6, E9, E24 and E25. What says "80% sure" has to be right 80 times in 100. */
class StatementsTest {
    private val r = Random(7)
    private val method = Register.own.method("short_nights")!!

    private fun nights(seed: Long, days: Int) =
        Invented(seed, days, Invented.Habit.entries[(seed % 5).toInt()], phone = false).sleeps.filter { it.length > 3 * HOUR }.sortedBy { it.from }.map { it.length / HOUR }

    /** For some limits it is said after some weeks whether most of the next 28 nights are shorter. The nights to come decide. What is drawn for one person hangs together, so there are many people and few limits. */
    private fun score(nights: List<Double>, r: Random): List<Pair<Double, Double>> = List(4) {
        val limit = nights.sorted()[(nights.size * (0.3 + 0.4 * r.nextDouble())).toInt()] + 0.001
        val yes = nights.map { it < limit }
        val n = 28 + r.nextInt(yes.size - Statements.AHEAD - 28)
        val sure = Statements.most(yes.take(n))
        val verdict = Verdict(0, sure, yes.drop(n).take(Statements.AHEAD).count { it })
        verdict.claimed to verdict.right
    }

    private fun assertKept(name: String, all: List<Pair<Double, Double>>, least: Int = 200) {
        for ((from, to) in listOf(0.5 to 0.65, 0.65 to 0.75, 0.75 to 0.85, 0.85 to 0.95, 0.95 to 1.01)) all.filter { it.first >= from && it.first < to }
            .let { some -> println("$name, %.2f to %.2f: says %.3f, is %.3f, %d times".format(from, to, some.map { it.first }.average(), some.map { it.second }.average(), some.size)) }
        val eighty = all.filter { it.first in 0.75..0.85 }
        assertTrue("$name ${eighty.size}", eighty.size > least)
        assertEquals(name, eighty.map { it.first }.average(), eighty.map { it.second }.average(), 0.05)
    }

    @Test
    fun itIsRightAsOftenAsItSays() = Random(5_000).let { r -> assertKept("steady", (10_000L..10_999L).flatMap { score(nights(it, 130), r) }) }

    /** Half way through, their life becomes another one. */
    @Test
    fun itIsRightAboutThoseWhoChange() = Random(5_300).let { r -> assertKept("changed", (20_000L..20_999L).flatMap { score(nights(it, 100) + nights(it + 1_000, 130), r) }) }

    private fun work(figures: List<Figure>, known: Known = Kept(emptyList()).known(Side.WITH), method: Method = this.method) = Work(method, listOf(figures.filter { it.valid }), known)
    private fun says(work: Work): Statement = Statements.computes.getValue("tendency").of(work).let { says ->
        // The app keeps it as text, and has to get the same out of it again.
        Statement.of(Result(work.method.id, 1, Side.WITH, Standing.RUNS, Json.fields(Json.write(says))))!!
    }
    private fun says(values: List<Double>) = says(work(figures(values)))

    @Test
    fun aStatementSaysWhatItRestsOnAndWhatWouldChangeIt() {
        val short = says(List(120) { 6 + r.nextGaussian() })
        assertEquals("Most of your nights are shorter than seven hours", short.says)
        assertTrue("${short.sure} ${short.rivalSure} ${short.change}", short.sure > 0.95 && short.rivalSure < 0.5 && short.change!! > 14 && short.days == 120)
        assertEquals("three times four weeks have followed", listOf(20_027L, 20_055L, 20_083L), short.kept.map { it.day })
        assertEquals(3.0, short.right, 0.0)
        val few = says(List(28) { 6 + r.nextGaussian() })
        assertTrue("fewer days, sooner another mind: ${few.change}", few.change!! < short.change!! && few.kept.isEmpty())
        assertTrue("nothing is certain", says(List(400) { 6.0 }).sure <= 0.99)
    }

    /** What it once said the other way counts as what it was then. */
    @Test
    fun itShowsHowItsMindChanged() {
        val turned = says(List(84) { 8.5 + 0.5 * r.nextGaussian() } + List(140) { 6 + 0.5 * r.nextGaussian() })
        assertEquals("Most of your nights are shorter than seven hours", turned.says)
        assertTrue("${turned.kept.map { it.sure }}", turned.kept.first().sure < 0.05 && turned.sure > 0.8)
        assertEquals("right before, wrong when it turned", listOf(1.0, 1.0, 0.0), turned.kept.take(3).map { it.right })
        assertEquals("and right again", 1.0, turned.kept.last().right, 0.0)
    }

    @Test
    fun theBestRivalStandsBeside() {
        fun rival(name: String, says: Statement) = assertTrue("$name: ${says.rival} ${says.rivalSure}", name in says.rival!! && says.rivalSure > 0.8)
        rival("on the day", says(List(120) { if (Math.floorMod(20_000L + it + 3, 7L) >= 5) 9.0 else 6.0 }))
        rival("changing", says(List(120) { if (it < 92) 6.0 + 0.3 * r.nextGaussian() else 7 + 0.3 * r.nextGaussian() }))
        rival("Neither", says(List(120) { 7 + r.nextGaussian() }))
        val two = figures(List(120) { 6.0 }).mapIndexed { i, f -> if (i % 3 > 0) f else Figure(f.measure, f.day, 8.0, "phone", 1.0, emptyMap()) }
        rival("in the recording", says(work(two)))
    }

    /** E20: on a day that was seen in part a sum is too small, and isn't mixed with the others. */
    @Test
    fun thinDaysAreLeftOut() {
        val mixed = figures(List(90) { if (it % 3 == 0) 2.0 else 8.0 }).mapIndexed { i, f -> if (i % 3 > 0) f else Figure(f.measure, f.day, f.value, f.way, 0.6, emptyMap(), setOf(Mark.THIN)) }
        val said = says(work(mixed))
        assertEquals(60, said.days)
        assertEquals("Most of your nights are seven hours or longer", said.says)
    }

    private fun entry(vararg with: Pair<String, Any?>): Method {
        val hours = """{ "id": "hours", "title": "Hours", "unit": "hours", "ways": [ { "id": "watch", "title": "the watch", "from": "steps", "take": "sum", "seen": ["phone"] } ] }"""
        val words = Json.write(mapOf("yes" to "yes", "no" to "no") + with)
        val there = """{ "id": "there", "title": "There", "question": "?", "reads": ["hours"], "compute": "tendency", "with": $words, "days": 28, "expects": "the same", "origin": "a test" }"""
        return Register.of(mapOf("mind" to """{ "measures": [ $hours ], "methods": [ $there ] }""")).also { assertEquals(emptyList<Refused>(), it.refused) }.methods.single()
    }

    @Test
    fun itCanBeAboutSomeDaysOnly() {
        val week = figures(List(70) { if (Math.floorMod(20_000L + it + 3, 7L) >= 5) 0.0 else 8.0 })
        assertEquals("yes" to 50, says(work(week, method = entry("above" to 4, "on" to "weekdays"))).let { it.says to it.days })
        assertEquals("no", says(work(week + figures(List(70) { if (Math.floorMod(20_070L + it + 3, 7L) >= 5) 0.0 else 8.0 }, first = 20_070), method = entry("above" to 4, "on" to "weekends"))).says)
        assertEquals("between two numbers", "yes", says(work(week, method = entry("above" to 7, "below" to 9))).says)
        assertTrue("too few of those days", runCatching { says(work(week, method = entry("above" to 4, "on" to "weekends"))) }.exceptionOrNull() is NotYet)
        for (wrong in listOf(entry("on" to "weekdays"), entry("above" to 4, "on" to "feasts"), entry("above" to 4, "no" to null))) assertTrue(runCatching { says(work(week, method = wrong)) }.exceptionOrNull() is IllegalArgumentException)
    }

    /** E24: it can't be surer than the days that it rests on. */
    @Test
    fun doubtfulDaysMakeADoubtfulStatement() {
        val days = figures(List(120) { 6.0 })
        val doubted = says(work(days.map { Figure(it.measure, it.day, it.value, it.way, it.share, it.seen, sure = 0.7) }))
        assertEquals(0.7, doubted.rests, 1e-9)
        assertTrue("${doubted.sure}", doubted.sure < 0.86 && doubted.sure < says(work(days)).sure)
    }

    /**
     * E23: the watch is put away after some months, and the phone goes on alone. It has its own errors and always tells too
     * little or too much, which it has shown while both were there. The nights to come decide.
     */
    @Test
    fun whatStandsInIsWeighedByWhatItHasShown() {
        val both = (30_000L..31_999L).toList().parallelStream().map { seed ->
            val r = Random(seed + 1)
            val truth = nights(seed, 230)
            val off = 0.6 * r.nextGaussian()
            val phone = figures(truth.map { it + off + 0.4 * r.nextGaussian() }, way = "phone")
            val until = 60 + r.nextInt(60)
            val n = until + 10 + r.nextInt(50)
            val all = figures(truth).take(until) + phone.subList(until, n)
            // A limit that knew the nights to come would give some of them away.
            val limit = truth.take(n).sorted()[(n * (0.25 + 0.5 * r.nextDouble())).toInt()] + 0.001
            val method = entry("below" to limit)
            val known = object : Known by Kept(emptyList()).known(Side.WITH) {
                override val sources = listOf("health")
                override fun without(source: String, measure: String) = phone.take(until)
            }
            val right = truth.subList(n, n + Statements.AHEAD).count { it < limit }
            fun one(work: Work) = says(work).let { if (it.says == "yes") it.sure else 1 - it.sure }.let { Verdict(0, it, right) }
            one(work(all, known, method)) to one(work(all, method = method))
        }.toList()
        assertKept("weighed", both.map { (it, _) -> it.claimed to it.right }, least = 250)
        fun score(some: List<Verdict>) = some.map { (it.sure - Statements.outcome(it.held)).let { x -> x * x } }.average()
        val (with, without) = score(both.map { it.first }) to score(both.map { it.second })
        println("weighed %.3f, taken at its word %.3f".format(with, without))
        assertTrue("$with $without", with < without - 0.02)
    }

    /** E9: the same statement with one source taken out at a time, judged by the days as all sources know them. */
    @Test
    fun itSaysWhichSourceGivesItAway() {
        val truth = List(140) { 6 + 0.5 * r.nextGaussian() }
        val all = figures(truth)
        val known = object : Known by Kept(emptyList()).known(Side.WITH) {
            override val sources = listOf("alone", "misled", "second", "unused", "not yet", "too early")
            override fun without(source: String, measure: String) = when (source) {
                "alone" -> figures(List(140) { null })
                "misled" -> figures(truth.map { it + 3 }, way = "phone")
                "second" -> figures(truth.map { it + 0.1 }, way = "phone")
                "not yet" -> emptyList()
                "too early" -> figures(List(20) { null })
                else -> all
            }
        }
        val without = says(work(all, known)).without.associateBy { it.source }
        assertEquals("what changes nothing or isn't known yet isn't named", setOf("alone", "misled", "second"), without.keys)
        assertNull(without.getValue("alone").sure)
        assertEquals(0, without.getValue("alone").scored)
        assertTrue("it would say the opposite", without.getValue("misled").run { sure!! < 0.05 && scored == 4 && right == 0.0 })
        assertTrue(without.getValue("second").run { sure!! > 0.95 && right == 4.0 })
    }

    /** The newest days are only worked out without a source once their chapter is finished. That doesn't count against it. */
    @Test
    fun theSameDaysAreCompared() {
        val truth = List(140) { if (it < 100) 6.8 + 0.5 * r.nextGaussian() else 6.0 }
        val known = object : Known by Kept(emptyList()).known(Side.WITH) {
            override val sources = listOf("second")
            override fun without(source: String, measure: String) = figures(truth.take(100).map { it - 0.0001 }, way = "phone")
        }
        val said = says(work(figures(truth), known))
        val less = said.without.single()
        assertEquals(less.whole, less.sure!!, 0.02)
        assertTrue("${less.whole} ${said.sure}", less.whole < said.sure - 0.02)
    }

    /** E9 on a whole life: the phone stands in for the watch, and is judged beside it. */
    @Test
    fun aLifeIsToldAgainWithoutTheWatch() {
        val kept = Kept.of(Invented(5_700, 150))
        for (side in Side.entries) {
            val said = Statement.of(kept.result("short_nights", side))!!
            val health = said.without.single { it.source == "health" }
            assertTrue("$side ${health.sure} ${health.whole}", health.sure != null && health.scored > 0 && health.right <= health.scored)
        }
    }

    /** With the watch taken out, what the phone alone makes of the nights has to be as right as it says, by the nights as they were. */
    @Test
    fun withoutTheWatchItIsNotTooSure() {
        val r = Random(5_600)
        assertKept("phone alone", (5_600L..5_659L).toList().parallelStream().map { seed ->
            val one = Invented(seed, 90, Invented.Habit.entries[(seed % 5).toInt()])
            val book = one.without("health.*")
            val sleep = Register.own.measure("sleep_hours")!!
            val found = Chronicle(book, one.start, listOf(sleep)).let { c -> (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).flatMap { c.write(it, one.end).figures } }.filter { it.valid }
            val nights = one.sleeps.filter { it.length > 3 * HOUR }.associate { n -> Math.floorDiv(n.to + one.zone(n.to) * 60_000L, 86_400_000L) to (n.length - one.awakenings.sumOf { it.shared(n) }) / HOUR }
            found to nights
        }.toList().flatMap { (found, nights) ->
            val sorted = nights.values.sorted()
            List(30) {
                val limit = sorted[(sorted.size * (0.2 + 0.6 * r.nextDouble())).toInt()] + 0.001
                val n = 28 + r.nextInt(20)
                val yes = found.take(n).map { it.value!! < limit }
                val to = found[n - 1].day
                val verdict = Verdict(0, Statements.most(yes), nights.filterKeys { it > to }.toSortedMap().values.take(Statements.AHEAD).count { it < limit })
                verdict.claimed to verdict.right
            }
        }, least = 100)
    }

    @Test
    fun allOfThemHaveOneScore() {
        fun one(vararg kept: Verdict) = Statement("a", "It is so", 0.9, 60, 1.0, null, 0.0, null, kept.toList(), emptyList())
        val score = Statement.score(listOf(one(Verdict(1, 0.95, 28), Verdict(2, 0.92, 3)), one(Verdict(1, 0.2, 5), Verdict(2, 0.8, 14))))
        assertEquals(listOf(0.9, 0.7), score.map { it.from })
        assertEquals(listOf(1.0, 1.87, 2.0, 1.5, 1.6, 2.0), score.flatMap { listOf(it.right, it.expected, it.times.toDouble()) }.map { Math.round(it * 100) / 100.0 })
        assertEquals("nothing followed yet", emptyList<Score>(), Statement.score(listOf(one())))
        assertNull("a number is no statement", Statement.of(Result("a", 1, Side.WITH, Standing.RUNS, mapOf("middle" to 7.0))))
    }

    /** E25 for what comes with the app: each has words for both answers, and a limit that later days can break. */
    @Test
    fun everyStatementOfTheRegisterCanBeContradicted() {
        for (m in Register.own.methods.filter { it.compute == "tendency" }) {
            val said = listOf(0.0, 1_000_000.0).map { v -> says(Work(m, listOf(figures(List(maxOf(m.days, 120)) { v })), Kept(emptyList()).known(Side.WITH))).says }
            assertTrue(m.id, "yes" in m.with && "no" in m.with && said.all { it.isNotBlank() })
        }
    }
}
