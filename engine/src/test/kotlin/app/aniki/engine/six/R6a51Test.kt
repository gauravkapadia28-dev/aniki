package app.aniki.engine.six

import app.aniki.core.Json
import app.aniki.engine.Chances
import app.aniki.engine.Chapter
import app.aniki.engine.Computation
import app.aniki.engine.Computations
import app.aniki.engine.Day
import app.aniki.engine.Figure
import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.Kept
import app.aniki.engine.Known
import app.aniki.engine.Next
import app.aniki.engine.Night
import app.aniki.engine.NightForecasts
import app.aniki.engine.Question
import app.aniki.engine.Register
import app.aniki.engine.Results
import app.aniki.engine.Side
import app.aniki.engine.Until
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Stand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class R6a51Test {
    private val first = 20_003L
    private val day = 24 * 3_600_000L

    private fun row(p: Double, method: String = "short_nights", choice: String = "all") =
        Forecast(mapOf("method" to method, "version" to Register.own.method(method)!!.version, "choice" to choice, "measure" to "sleep_hours", "yes" to p, "below" to 7.0, "base" to 0.5))

    /** What became of [said] on as many days, each of which came true by chance with [true]. */
    private fun chances(said: List<Double>, seed: Long = 3, second: Boolean = true, comes: (Double) -> Double): Chances {
        val r = Random(seed)
        val hours = said.map { if (r.nextDouble() < comes(it)) 6.0 else 8.0 }
        val entries = said.mapIndexed { i, p -> NightForecasts.of(Side.WITH, "day", first + i, first + i, listOfNotNull(row(p), row(0.9, choice = "all~").takeIf { second })) }
        return Chances().also { all -> Forecasts.score(entries, Register.own, { _, _ -> hours.mapIndexed { i, v -> Figure("sleep_hours", first + i, v, "watch", 1.0, emptyMap()) } }, { _, _ -> true }).forEach(all::add) }
    }

    private val name = Chances.name(Side.WITH, "day", "short_nights", Register.own.method("short_nights")!!.version, "all")

    /** 95.5: what was called 90% came true in half of the cases. */
    @Test
    fun aMethodThatSaysTooMuchHasASecondVersion() {
        val r = Random(1)
        val said = List(400) { if (r.nextBoolean()) 0.9 else 0.1 }
        val steps = Chances.read(Chances.write(chances(said, second = false) { if (it > 0.5) 0.5 else 0.3 }.steps()))
        assertEquals("the second version isn't corrected again", setOf(name), chances(said) { 0.5 }.steps().keys)
        assertTrue(steps.getValue(name).joins)
        assertTrue("${steps[name]!!.honest.off}", steps[name]!!.honest.off in 0.2..0.4)
        val more = Chances.rows(Side.WITH, "day", listOf(row(0.9), row(0.5), row(0.9, choice = "like")), steps)
        assertEquals("one with too few days has none", listOf("all~", "all~"), more.map { it.choice })
        assertEquals(0.5, more[0].yes!!, 0.08)
        assertEquals("straight between the two", 0.4, more[1].yes!!, 0.08)
        assertEquals(row(0.9).fields.keys, more[0].fields.keys)
        // It is scored, and competes with the first.
        val entry = NightForecasts.of(Side.WITH, "day", first, first, listOf(row(0.9)) + more[0])
        val outcome = Forecasts.contests(listOf(entry), Register.own, { _, _ -> listOf(Figure("sleep_hours", first, 6.0, "watch", 1.0, emptyMap())) }, { _, _ -> true }).outcomes.getValue(Question(Side.WITH, "day", "sleep_hours", 7.0))
        assertEquals(listOf("all" to 1, "all~" to 1), outcome.rivals.map { it.key.choice to it.value.days })
    }

    @Test
    fun oneThatIsHonestHasNone() {
        for (seed in 1..5L) {
            val r = Random(100 + seed)
            val steps = chances(List(400) { 0.05 + 0.1 * r.nextInt(10) }, seed, second = false) { it }.steps()
            assertTrue("${steps[name]!!.honest.off}", steps[name]!!.honest.off < Chances.OFF)
            assertEquals(0, Chances.rows(Side.WITH, "day", listOf(row(0.9)), steps).size)
        }
        assertEquals("59 are too few", 0, chances(List(59) { 0.9 }) { 0.1 }.steps().size)
        assertEquals(1, chances(List(60) { 0.9 }) { 0.1 }.steps().size)
    }

    /** With so few forecasts the steps lie far off by luck alone. */
    @Test
    fun luckGivesHardlyAnyASecondVersion() {
        for (n in listOf(60, 120)) {
            val joined = (1..60L).count { seed ->
                val r = Random(1_000 + seed)
                chances(List(n) { 0.05 + 0.1 * r.nextInt(10) }, seed, second = false) { it }.steps().getValue(name).joins
            }
            assertTrue("$n: $joined of 60", joined <= 7)
        }
    }

    /** One that has begun goes on when the method gets better, so that a lead isn't lost to silence. */
    @Test
    fun aSecondVersionThatHasBegunGoesOn() {
        val r = Random(4)
        val said = List(400) { 0.05 + 0.1 * r.nextInt(10) }
        assertEquals(listOf(true, false), listOf(true, false).map { chances(said, second = it) { p -> p }.steps().getValue(name).joins })
    }

    /** By hand: of ten that were called 90% five came, and of ten that were called 20% one. */
    @Test
    fun theStepsAreThoseWorkedOutByHand() {
        val hours = List(60) { if (it < 30) (if (it % 2 == 0) 6.0 else 8.0) else if (it % 10 == 0) 6.0 else 8.0 }
        val entries = List(60) { NightForecasts.of(Side.WITH, "day", first + it, first + it, listOf(row(if (it < 30) 0.9 else 0.2))) }
        val all = Chances()
        Forecasts.score(entries, Register.own, { _, _ -> hours.mapIndexed { i, v -> Figure("sleep_hours", first + i, v, "watch", 1.0, emptyMap()) } }, { _, _ -> true }).forEach(all::add)
        val steps = all.steps().getValue(name)
        assertEquals(listOf(0.2 to 0.1, 0.9 to 0.5), steps.honest.steps.map { it.t to it.value })
        assertEquals((0.1 + 0.4) / 2, steps.honest.off, 1e-9)
    }

    /** 90.26: how many questions each chapter asked. */
    @Test
    fun theTriesAreCountedByChapter() {
        fun link(x: String, y: String) = FoundLink(x, y, 1, 1, Origin.ADVANCE, false, false, null, Stand.TRIAL, 0.01, 0.01, 30, emptyList(), null, null, null, emptyList())
        val found = Found(0, 1, listOf(link("steps", "deep_sleep"), link("steps", "rem_sleep"), link("steps", "day_pulse")), emptyList(), null, 9)
        assertEquals(mapOf("sleep" to 2, "heart" to 1), found.tries(Register.own))
        assertTrue(Register.own.measures.all { it.chapter in Register.CHAPTERS })
    }

    // 94.15

    /** What the night of a date foretells when [known] is all there is, seen from that date. */
    private fun foretold(register: Register, computes: Map<String, Computation>, known: Known, last: Long): List<String> {
        val kept = Kept(Side.entries.associateWith { listOf(Chapter(1, first * day, (last + 1) * day, true, days = known.days.filter { it.number <= last })) })
        val results = object : Results by kept {
            override fun known(side: Side) = known
        }
        val night = Night(register, results, computes, tools = emptyMap())
        assertEquals(0, night.work())
        return night.forecasts(Side.WITH, "day", { kept.named(Side.WITH, it) }, known::figures).map { "${it.method} ${Json.write(it.fields)}" }
    }

    private fun known(register: Register, days: Int): Known {
        val some = register.measures.associate { m -> m.id to Random(m.id.hashCode().toLong()).let { r -> List(400) { 7 + r.nextGaussian() } }.take(days).mapIndexed { i, v -> Figure(m.id, first + i, v, m.ways.first().id, 1.0, emptyMap()) } }
        return object : Known {
            override val days = List(days) { Day(first + it, (first + it) * day, (first + it + 1) * day, true) }
            override val zones = app.aniki.engine.Zones(java.util.TreeMap(mapOf(0L to 0)))
            override fun figures(measure: String) = some[measure].orEmpty()
            override fun episodes(kind: app.aniki.engine.Kind) = emptyList<app.aniki.engine.Episode>()
            override fun stays(role: app.aniki.engine.Role) = emptyList<app.aniki.engine.Episode>()
        }
    }

    /** What is foretold for a date is the same whether a hundred more days are known or not, for every method there is. */
    @Test
    fun noMethodKnowsMoreThanTheDaysBefore() {
        val own = Register.own
        val last = first + 299
        val names = own.methods.flatMap { it.reads.flatten() + it.of } + own.measures.map { it.id } + own.measures.flatMap { m -> m.ways.flatMap { it.of } } + "ties"
        val later = Until(known(own, 400), last, names.toSet(), own)
        val before = foretold(own, Computations.all, known(own, 300), last)
        assertTrue("${before.size}", before.map { it.substringBefore(' ') }.distinct().size > 20)
        assertEquals(before, foretold(own, Computations.all, later, last))
    }

    /** One that looks at a day to come is found out. */
    @Test
    fun oneThatPeeksIsRefused() {
        fun measure(id: String) = mapOf("id" to id, "title" to id, "unit" to "1", "high" to "much of it", "low" to "little of it", "ways" to listOf(mapOf("id" to "watch", "title" to "the watch", "from" to "steps", "take" to "sum", "seen" to listOf("phone"))))
        fun method(id: String) = mapOf("id" to id, "title" to id, "question" to "?", "reads" to listOf("numbers"), "compute" to id, "view" to "day", "days" to 28, "expects" to "something", "origin" to "a test", "foretells" to listOf("numbers"))
        val register = Register.of(mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("numbers")), "methods" to listOf(method("honest"), method("peeks"))))), setOf("honest", "peeks"))
        fun night(days: Int): Map<String, List<String>> {
            val all = known(register, days)
            fun next(middle: Double) = mapOf(Next.KEY to listOf(Next.range("numbers", middle - 1, middle + 1)))
            val computes = mapOf("honest" to Computation { w -> next(w.first.takeLast(28).map { it.value!! }.average()) }, "peeks" to Computation { next(all.figures("numbers").last().value!!) })
            return foretold(register, computes, Until(all, first + 299, setOf("numbers"), register), first + 299).groupBy { it.substringBefore(' ') }
        }
        val (one, more) = night(300) to night(400)
        assertEquals(1, one.getValue("honest").size)
        assertEquals(one["honest"], more["honest"])
        assertNotEquals(one["peeks"], more["peeks"])
    }
}
