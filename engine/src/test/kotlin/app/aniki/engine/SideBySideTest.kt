package app.aniki.engine

import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/** E35: how sure the answers to one question are, and which of them stand side by side. */
class SideBySideTest {
    private val first = 20_003L
    private val days = 50
    private val next = first + days

    private val register = Register.of(
        mapOf(
            "mind" to Json.write(
                mapOf(
                    "measures" to listOf(mapOf("id" to "numbers", "title" to "numbers", "unit" to "1", "high" to "much of it", "low" to "little of it", "ways" to listOf(mapOf("id" to "watch", "title" to "the watch", "from" to "steps", "take" to "sum", "seen" to listOf("phone"))))),
                    "methods" to listOf("a", "b", "c", "d", "e").map { mapOf("id" to it, "title" to it, "question" to "?", "reads" to listOf("numbers"), "compute" to if (it == "a") "usual" else "other", "with" to if (it == "e") mapOf("on" to "weekdays") else emptyMap(), "view" to "day", "days" to 5, "expects" to "something", "origin" to "a test") },
                ),
            ),
        ),
        setOf("usual", "other"),
    )

    /** Of each seven or so days each value has its share, mixed. */
    private fun mixed(vararg some: Pair<Double, Int>): List<Double> = some.flatMap { (v, n) -> List(n) { (it + 0.5) / n to v } }.sortedBy { it.first }.map { it.second }

    private fun range(method: String, low: Double, high: Double, vararg more: Pair<String, Any?>) =
        Forecast(mapOf("method" to method, "version" to 1, "choice" to "all", "measure" to "numbers", "low" to low, "high" to high, "base" to listOf(0.0, 200.0)) + mapOf(*more))

    private fun yes(method: String, p: Double) = Forecast(mapOf("method" to method, "version" to 1, "choice" to "all", "measure" to "numbers", "yes" to p, "below" to 50.0, "base" to 0.5))

    /** Each row was written for every day and the next one, or for those that [wrote] says. */
    private fun answers(values: List<Double>, vararg rows: Forecast, below: Double? = null, on: Long = next, wrote: (String, Long) -> Boolean = { _, _ -> true }): List<Pair<String, Int>> {
        assertEquals(emptyList<Refused>(), register.refused)
        val entries = (first..next).map { d -> NightForecasts.of(Side.WITH, "day", d, d, rows.filter { wrote(it.method!!, d) }) }
        val figures = values.mapIndexed { i, v -> Figure("numbers", first + i, v, "watch", 1.0, emptyMap()) }
        return SideBySide.of(Question(Side.WITH, "day", "numbers", below), on, entries, register, { _, _ -> figures }, { _, d -> d < next }).map { it.rival.method to it.sure }
    }

    @Test
    fun aLeaderThatIsSureEnoughStandsAlone() {
        // It held on 37 of 50 days, and the other one on 28.
        val values = mixed(59.0 to 15, 50.0 to 22, 80.0 to 13)
        assertEquals(listOf("a" to 75), answers(values, range("a", 40.0, 60.0), range("b", 58.0, 100.0)))
        // Of all the days it is one and the same that leads, and another that comes within ten points is told.
        assertEquals(listOf("a" to 75, "b" to 68), answers(mixed(59.0 to 20, 50.0 to 17, 80.0 to 13), range("a", 40.0, 60.0), range("b", 58.0, 110.0)))
    }

    @Test
    fun aLeaderThatIsNotSureHasAnotherBesideIt() {
        val values = mixed(50.0 to 31, 80.0 to 19)
        assertEquals(listOf("a" to 65, "b" to 45), answers(values, range("a", 40.0, 60.0), range("b", 70.0, 90.0)))
        assertEquals("three that say nearly the same are one", listOf("a" to 65), answers(values, range("a", 42.0, 62.0), range("b", 41.0, 61.0), range("c", 39.0, 60.0), range("d", 40.0, 60.0)))
        // Never more than three. The nearest to the leader comes first.
        assertEquals(listOf("a", "c", "b"), answers(values, range("a", 40.0, 60.0), range("b", 100.0, 130.0), range("c", 70.0, 90.0), range("d", 140.0, 190.0), range("e", 200.0, 260.0)).map { it.first })
    }

    @Test
    fun aChanceIsSureByWhatItSays() {
        val values = mixed(40.0 to 30, 60.0 to 20)
        assertEquals(listOf("a" to 65, "b" to 60), answers(values, yes("a", 0.65), yes("b", 0.4), below = 50.0))
        assertEquals("the same side of half", listOf("a" to 65), answers(values, yes("a", 0.65), yes("b", 0.55), below = 50.0))
        assertEquals(listOf("a" to 75), answers(values, yes("a", 0.75), yes("b", 0.4), below = 50.0))
        assertEquals("a range is another question", emptyList<Pair<String, Int>>(), answers(values, yes("a", 0.65)))
    }

    @Test
    fun whoeverWasScoredTooSeldomOrWroteNothingIsLeftOut() {
        val values = mixed(50.0 to 31, 80.0 to 19)
        val rows = arrayOf(range("a", 40.0, 60.0), range("b", 70.0, 90.0))
        fun from(day: Long) = answers(values, *rows, wrote = { who, d -> who == "a" || d >= day }).size
        assertEquals(listOf(2, 1), listOf(from(next - 28), from(next - 27)))
        assertEquals(1, answers(values, *rows, wrote = { who, d -> who == "a" || d != next }).size)
        assertEquals("the next one stands in for the leader", listOf("b" to 45), answers(values, *rows, wrote = { who, d -> who == "b" || d != next }))
        assertEquals(0, answers(values, *rows, wrote = { _, d -> d != next }).size)
    }

    /** A number that is always the same on most days. */
    @Test
    fun rangesWithoutAnyWidthAreNoChances() {
        val values = mixed(1.0 to 31, 2.0 to 19)
        assertEquals(listOf("a" to 65, "b" to 45), answers(values, range("a", 1.0, 1.0), range("b", 2.0, 2.0)))
        assertEquals("one lies in the other", listOf("a" to 65), answers(values, range("a", 1.0, 1.0), range("b", 0.0, 1.5)))
    }

    /** The next day is a Tuesday, and the one that speaks of working days alone is heard on it, but not on the Saturday before. */
    @Test
    fun whoDoesNotSpeakOfADayHasNoAnswerToIt() {
        val values = mixed(50.0 to 31, 80.0 to 19)
        assertEquals(1, Math.floorMod(next + 3, 7L))
        for ((day, heard) in listOf(next to listOf("a", "e"), next - 3 to listOf("a"))) assertEquals(heard, answers(values, range("a", 40.0, 60.0), range("e", 70.0, 90.0), on = day).map { it.first })
    }

    /** The second version of a method's chances isn't another answer, and the first stands in for it. */
    @Test
    fun aMethodAnswersOnce() {
        val values = mixed(40.0 to 27, 60.0 to 23)
        fun row(choice: String, p: Double) = Forecast(yes("b", p).fields + ("choice" to choice))
        val rows = arrayOf(row("phase", 0.93), row("phase~", 0.55), row("all", 0.15))
        assertEquals(listOf("b" to 55, "b" to 85), answers(values, *rows, below = 50.0))
        val entries = (first..next).map { d -> NightForecasts.of(Side.WITH, "day", d, d, rows.filter { d < next || it.choice != "phase~" }) }
        val figures = values.mapIndexed { i, v -> Figure("numbers", first + i, v, "watch", 1.0, emptyMap()) }
        assertEquals(listOf("phase", "all"), SideBySide.of(Question(Side.WITH, "day", "numbers", 50.0), next, entries, register, { _, _ -> figures }, { _, d -> d < next }).map { it.rival.choice })
    }

    /** What is played ahead carries the usual day with it, which may lead. */
    @Test
    fun theUsualDayCanBeAnAnswer() {
        val values = mixed(50.0 to 31, 80.0 to 19)
        assertEquals(listOf("usual" to 65, "outlook" to 45), answers(values, range("outlook", 70.0, 90.0, "base" to listOf(40.0, 60.0))))
    }
}
