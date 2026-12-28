package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** S20: what each source tells by itself. The person in it doesn't exist. */
class AloneTest {
    private val one = Invented(701, 70)
    private val sources = Less.sources(Register.own.measures)
    private val clocks = Register.own.measures.filter { it.unit == "clock" }.map { it.id }.toSet()
    private val number = Chronicle.number(one.start) + 1

    private fun written(book: Book) = Chronicle(book, one.start).write(number, one.end).also { assertTrue(it.settled) }.figures
    private val whole by lazy { written(one) }
    private fun only(source: String) = LeftAlone.known(whole, written(Less.only(one, source, sources)), clocks)
    private fun without(source: String) = LeftAlone.known(whole, written(Less(one, source)), clocks)

    @Test
    fun theStepCounterAloneKnowsTheStepsAndNotTheScreen() {
        assertTrue(LeftAlone.compared(whole).containsAll(listOf("steps", "screen_hours")))
        val known = only("steps")
        assertTrue("$known", "steps" in known && "screen_hours" !in known)
    }

    @Test
    fun whatTwoSourcesTellAlikeIsKnownFromEachAndLostWithoutNeither() {
        for (source in listOf("screen", "apps")) {
            assertTrue(source, "screen_hours" in only(source))
            assertTrue(source, "screen_hours" in without(source))
        }
    }

    @Test
    fun onlyTheSourceAndTheRecorderCanBeRead() {
        val alone = Less.only(one, "steps", sources)
        fun read(stream: String) = alone.read(stream, one.start, one.end)
        assertTrue(read("phone.steps").isNotEmpty())
        assertTrue(read("phone.screen").isEmpty() && read("health.sleep").isEmpty())
        val states = read("recorder.source")
        assertTrue(states.any { it.text("source") == "steps" && it.text("state") == "working" })
        assertTrue(states.filter { it.text("source") in sources - "steps" }.let { some -> some.isNotEmpty() && some.all { it.text("state") == "off" } })
    }

    private fun some(values: List<Double?>, measure: String = "invented") =
        values.mapIndexed { i, v -> Figure(measure, 20_000L + i, v, "watch".takeIf { v != null }, if (v == null) 0.0 else 1.0, emptyMap()) }

    @Test
    fun aMeasureWithSixDatesIsNotCompared() {
        val six = some(listOf(1.0, 2.0, null, 3.0, 4.0, 5.0, 6.0)) + Figure("invented", 20_007, 7.0, "watch", 1.0, emptyMap(), setOf(Mark.OPEN))
        assertEquals(emptySet<String>(), LeftAlone.compared(six))
        assertEquals(emptySet<String>(), LeftAlone.known(six, six, emptySet()))
        assertEquals(setOf("invented"), LeftAlone.compared(some(List(7) { it.toDouble() })))
    }

    @Test
    fun halfOfTheDatesHaveToBeWithinAQuarterOfTheSpread() {
        val whole = some(listOf(0.0, 10.0, 20.0, 30.0, 40.0, 50.0, 60.0, 80.0))
        fun part(near: Int, off: Double) = some(whole.mapIndexed { i, f -> f.value!! + if (i < near) off else 21.0 })
        assertEquals(setOf("invented"), LeftAlone.known(whole, part(4, 20.0), emptySet()))
        assertEquals(emptySet<String>(), LeftAlone.known(whole, part(3, 0.0), emptySet()))
        assertEquals(emptySet<String>(), LeftAlone.known(whole, part(8, 20.5), emptySet()))
        assertEquals(emptySet<String>(), LeftAlone.known(whole, emptyList(), emptySet()))
    }

    @Test
    fun hoursOfTheClockGoTheShorterWayRound() {
        // From 22:00 to 2:00, so that an hour is near.
        val whole = some(listOf(22.0, 23.0, 0.0, 1.0, 2.0, 23.0, 1.0))
        fun moved(by: Double) = some(whole.map { (it.value!! + by).mod(24.0) })
        assertEquals(setOf("invented"), LeftAlone.known(whole, moved(1.0), setOf("invented")))
        assertEquals(setOf("invented"), LeftAlone.known(whole, moved(-25.0), setOf("invented")))
        assertEquals(emptySet<String>(), LeftAlone.known(whole, moved(1.5), setOf("invented")))
        assertEquals("as plain numbers 0 to 23 would be far apart, and 1.5 near", setOf("invented"), LeftAlone.known(whole, some(whole.map { it.value!! + 1.5 }), emptySet()))
    }
}
