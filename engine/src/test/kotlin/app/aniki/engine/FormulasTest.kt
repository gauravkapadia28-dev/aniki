package app.aniki.engine

import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** E8: what a published number makes of somebody's own. */
class FormulasTest {
    private fun of(method: String, vararg inputs: List<Figure>): Map<String, Any?> =
        Register.own.method(method)!!.let { m -> Formulas.computes.getValue(m.compute).of(Work(m, inputs.toList(), Kept(emptyList()).known(Side.WITH))) }
    private fun sleep(vararg some: Double) = of("sleep_against_others", figures(some.toList()))

    @Test
    fun aNumberBesideASpan() {
        sleep(*DoubleArray(9) { 6.0 }, *DoubleArray(5) { 9.0 }).run { assertEquals(listOf(6.0, 7.0, 8.0, "below", 9, 5), listOf(get("yours"), get("low"), get("high"), get("side"), get("days_below"), get("days_above"))) }
        assertEquals("within", sleep(*DoubleArray(14) { 7.5 })["side"])
        assertEquals("old days count like new ones", "below", sleep(*DoubleArray(100) { 5.0 }, *DoubleArray(60) { 9.0 })["side"])
        assertTrue(sleep(*DoubleArray(14) { 6.04 })["in_words"].toString().startsWith("You sleep 6 hours, less"))
    }

    /** E20: days that were recorded in another way are left out, and the result rests on the others alone. */
    @Test
    fun onlyDaysThatWereRecordedAlike() {
        val some = figures(List(10) { 4.0 }, way = "phone") + figures(List(20) { 7.5 }, first = 20_010)
        val work = Work(Register.own.method("sleep_against_others")!!, listOf(some), Kept(emptyList()).known(Side.WITH))
        assertEquals(20 to 0, Formulas.computes.getValue("against").of(work).let { it["days"] to it["days_below"] })
        assertEquals(20_010L, work.rests.values.single().first().day)
        assertEquals(1, assertThrows(NotYet::class.java) { of("sleep_against_others", figures(List(13) { 4.0 }, way = "phone") + figures(List(13) { 7.5 }, first = 20_013)) }.days)
    }

    @Test
    fun amongOthers() {
        assertEquals(listOf(0.5, 0.8413, 0.0228, 0.9987), listOf(0.0, 1.0, -2.0, 3.0).map { Math.round(Formulas.bell(it) * 1e4) / 1e4 })
        fun pulse(x: Double) = of("pulse_against_others", figures(List(14) { x }))
        assertEquals(listOf(50, 16, 84, 1), listOf(65.5, 57.8, 73.2, 41.0).map { pulse(it)["lower_in_100"] })
        assertEquals(listOf("below", "within", "above"), listOf(50.0, 60.0, 80.0).map { pulse(it)["side"] })
    }

    /** The points of the study come out as they went in, and nothing is made up beyond them. */
    @Test
    fun onACurve() {
        fun steps(x: Double) = of("steps_against_others", figures(List(14) { x }))
        for ((x, y) in listOf(3553.0 to 100.0, 5801.0 to 60.0, 6821.5 to 57.5, 10_901.0 to 47.0, 30_000.0 to 47.0, 500.0 to 100.0)) assertEquals(y, steps(x)["in_100"] as Double, 1e-9)
        assertEquals(listOf("below", "within", "above"), listOf(500.0, 6000.0, 30_000.0).map { steps(it)["side"] })
    }

    /** What sees less than the people of the study were seen says so. */
    @Test
    fun aPhoneThatIsNotAlwaysCarriedSaysSo() {
        fun mind(way: String) = of("steps_against_others", figures(List(14) { 6000.0 }, way))["mind_that"]
        assertNull(mind("watch"))
        assertTrue("at least" in "${mind("phone")}")
    }

    @Test
    fun theAgeOfAFitness() {
        fun age(x: Double) = of("fitness_age", figures(List(3) { x })).let { it["men"] to it["women"] }
        assertEquals("54" to "younger than 24.8", age(32.6).let { it.first to age(38.0).second })
        assertEquals("35", age(30.2).second)
        assertEquals("older than 72.7" to "older than 73.1", age(15.0))
        assertEquals("younger than 24.6" to "younger than 24.8", age(60.0))
    }

    @Test
    fun weightForHeight() {
        fun mass(kg: Double, vararg m: Double) = of("weight_against_others", figures(listOf(kg)), figures(m.toList()).map { Figure("height", it.day, it.value, it.way, it.share, it.seen) })
        assertEquals(22.5, mass(90.0, 1.2, 2.0, 0.0)["yours"] as Double, 1e-9)
        assertEquals("above", mass(90.0, 1.8)["side"])
        assertThrows("nobody entered a height", NotYet::class.java) { mass(90.0, 0.0) }
    }

    /** P3: what lies far outside lasts as a sentence, and the rest without. */
    @Test
    fun farOutsideItLasts() {
        for ((method, fine, far) in listOf(
            Triple("pulse_against_others", listOf(45.0, 85.0), listOf(35.0 to "below 40", 100.0 to "above 90")),
            Triple("oxygen_against_others", listOf(92.0, 99.0), listOf(88.0 to "below 91")),
        )) {
            for (x in fine) assertNull("$method $x", of(method, figures(List(14) { x }))["lasts"])
            for ((x, words) in far) assertEquals("$method $x", "Over the last 7 days with a reading it lay $words.", of(method, figures(List(14) { x }))["lasts"])
        }
        // One weighing can be mistyped, and what counts as high at home is nothing rare.
        fun weighed(days: Int) = of("weight_against_others", figures(List(days) { 50.0 }), figures(listOf(1.8)))["lasts"]
        assertNull(weighed(1))
        assertEquals("Over the last 3 days with a reading it lay below 18.5.", weighed(3))
        fun pressure(x: Double) = of("upper_pressure_week", figures(List(3) { x }))["lasts"]?.toString()
        assertNull(pressure(120.0))
        assertEquals("Over the last 3 days with a reading it lay below 90.", pressure(85.0))
        assertEquals("Over the last 3 days with a reading it lay above 135.", pressure(140.0))
    }

    /** The comparison takes all days. What lasts is about the last ones. */
    @Test
    fun whatLastsIsAboutTheLastDays() {
        fun pulse(then: Double, now: Double) = of("pulse_against_others", figures(List(1_000) { then } + List(7) { now }))
        pulse(60.0, 100.0).run {
            assertEquals("within", get("side"))
            assertEquals("Over the last 7 days with a reading it lay above 90.", get("lasts"))
        }
        pulse(100.0, 60.0).run {
            assertEquals("above", get("side"))
            assertNull(get("lasts"))
        }
        fun weighed(then: Double, now: Double) = of("weight_against_others", figures(List(1_000) { then } + List(7) { now }), figures(listOf(1.8)))["lasts"]
        assertEquals("Over the last 7 days with a reading it lay below 18.5.", weighed(70.0, 50.0))
        assertNull(weighed(50.0, 70.0))
    }

    /** The study took the pulse at rest, so the figure for that comes first, and the pulse asleep says what it is. */
    @Test
    fun thePulseAsleepSaysThatItIsSlower() {
        assertEquals(listOf("resting_pulse", "night_pulse"), Register.own.method("pulse_against_others")!!.reads.single())
        assertTrue("sleep" in "${of("pulse_against_others", figures(List(14) { 55.0 }, "watch"))["mind_that"]}")
        assertNull(of("pulse_against_others", figures(List(14) { 55.0 }, "health"))["mind_that"])
    }

    /** An entry that can't be worked out says so instead of giving a number. */
    @Test
    fun anEntryWithoutItsNumbersOrWordsBreaks() {
        val whole = mapOf(
            "id" to "one", "title" to "One", "question" to "?", "reads" to listOf("numbers"), "compute" to "against", "view" to "week", "days" to 1, "expects" to "something", "origin" to "a test", "with" to mapOf("words" to mapOf("within" to "{yours} of {low}")),
            "yardstick" to mapOf("source" to "Nobody", "people" to "nobody", "year" to 1999, "stands" to "nowhere", "numbers" to mapOf("low" to 1, "high" to 3)),
        )
        val measure = mapOf("id" to "numbers", "title" to "Numbers", "unit" to "1", "high" to "much of it", "low" to "little of it", "ways" to listOf(mapOf("id" to "watch", "title" to "the watch", "from" to "steps", "take" to "sum", "seen" to listOf("phone"))))
        fun run(entry: Map<String, Any?>) = Formulas.computes.getValue("against").of(Work(Register.of(mapOf("averages" to Json.write(mapOf("measures" to listOf(measure), "methods" to listOf(entry))))).methods.single(), listOf(figures(listOf(2.0))), Kept(emptyList()).known(Side.WITH)))
        assertEquals("2 of 1", run(whole)["in_words"])
        for (part in listOf("yardstick", "with")) assertThrows(part, IllegalArgumentException::class.java) { run(whole - part) }
    }
}
