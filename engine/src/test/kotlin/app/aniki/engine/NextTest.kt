package app.aniki.engine

import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** E6, E17, E25, E29, E35: what an entry says and foretells, without a change to the app. */
class NextTest {
    private val planted = Planted(1)
    private val series = mapOf("steps" to planted.noise().let { x -> DoubleArray(x.size) { 8_000 + 900 * x[it] } }, "sleep_hours" to planted.noise().let { x -> DoubleArray(x.size) { 7 + 0.5 * x[it] } })
    private val known = planted.known(series)

    /** The last day isn't over, so the newest one that counts is the one before. */
    private val last = 19_000L + planted.days - 2

    private fun measure(id: String) =
        """{"id":"$id","title":"T","unit":"number","high":"h","low":"l","ways":[{"id":"invented","title":"W","from":"series","stream":"phone.steps","field":"steps","take":"sum","seen":["value"]}]}"""

    private fun entry(id: String, compute: String, view: String, foretells: String, reads: String = "sleep_hours", more: String = "") =
        """{"id":"$id","title":"T","question":"Q?","reads":["$reads"],"compute":"$compute","view":"$view","days":14,"expects":"E","origin":"O","foretells":$foretells$more}"""

    private fun register(vararg methods: String) = Register.of(
        mapOf("sleep" to """{"measures":[${measure("steps")},${measure("sleep_hours")}],"methods":[${methods.joinToString(",")}]}"""),
        computes = computes.keys,
    ).also { assertEquals(emptyList<Refused>(), it.refused) }

    private var told: List<Foretold> = emptyList()

    private val computes: Map<String, Computation> = Usual.computes + mapOf(
        "onward" to Computation { mapOf("gap" to 1.5, Next.KEY to listOf(Next.range("steps", 7_000.0, 9_000.0), Next.above("sleep_hours", 7.0, 1.0))) },
        "both" to Computation { mapOf(Next.KEY to listOf(Next.below("steps", 7_000.0, 0.0), Next.below("steps", 7_000.0, 0.3, "week"))) },
        "rival" to Computation { work ->
            told = work.known.foretold
            mapOf(Next.KEY to told.map { Next.range(it.measure, 1.0, 2.0, it.view) })
        },
    )

    private class Store(private val known: Known) : Results {
        val results = HashMap<Pair<String, Side>, Result>()
        private val stamps = HashMap<Pair<String, Side>, String>()
        override fun known(side: Side) = known
        override fun stamp(side: Side) = "s"
        override fun stamps() = stamps
        override fun begun() = emptyMap<Pair<String, Side>, Long>()
        override fun begin(method: String, side: Side) = Unit
        override fun put(result: Result, stamp: String) {
            // As the phone keeps it: written and read again.
            results[result.method to result.side] = Result(
                result.method, result.version, result.side, result.standing, Json.fields(Json.write(result.says)), result.from, result.to, result.used, result.more, result.lacks, result.trouble,
            )
            stamps[result.method to result.side] = stamp
        }
        override fun last(method: String, side: Side) = results[method to side]
        override fun other(method: String, side: Side, choice: String, result: Result?, stamp: String) {
            stamps[Night.nameOf(method, choice) to side] = stamp
        }
        override fun keep(methods: Set<String>) = Unit
    }

    private fun night(register: Register): Pair<Night, Store> {
        val store = Store(known)
        val night = Night(register, store, computes)
        assertEquals(0, night.work())
        return night to store
    }

    private fun rows(night: Night, store: Store, view: String) = night.forecasts(Side.WITH, view, { choice ->
        store.results.filterKeys { choice == Forecasts.ALL && it.second == Side.WITH }.mapKeys { it.key.first }
    }, known::figures)

    @Test
    fun anInventedEntryWritesItsRowsAndIsScoredTheDayAfter() {
        val register = register(entry("onward", "onward", "day", """["steps","sleep_hours"]"""))
        val (night, store) = night(register)
        val rows = rows(night, store, "day")
        assertEquals(listOf("steps", "sleep_hours"), rows.map { it.measure })
        assertEquals(listOf(7_000.0, 9_000.0), listOf(rows[0].low, rows[0].high))
        assertEquals("cut to what can be said", 0.98, rows[1].yes!!, 1e-9)
        assertEquals("a usual day of the number itself, not of what is read", 2, (rows[0].fields["base"] as List<*>).size)
        assertTrue((rows[0].fields["base"] as List<*>).all { it as Double > 5_000 })
        assertTrue(rows(night, store, "week").isEmpty())

        val date = last + 1
        val written = NightForecasts.read(NightForecasts.of(Side.WITH, "day", date, date, rows).json())!!
        val came = mapOf("steps" to 9_500.0, "sleep_hours" to 8.0)
        val scored = Forecasts.score(listOf(written), register, { _, m -> listOf(Figure(m, date, came.getValue(m), "invented", 1.0, emptyMap())) }, { _, d -> d <= date })
        assertEquals("both rows of one method", 2, scored.size)
        assertEquals("the width and ten times what it missed by", 7_000.0, scored[0].score, 1e-9)
        assertEquals(0.0004, scored[1].score, 1e-9)
    }

    @Test
    fun aViewOfItsOwnPutsARowIntoTheWeek() {
        val (night, store) = night(register(entry("both", "both", "day", """["steps"]""")))
        assertEquals(listOf(0.02), rows(night, store, "day").map { it.yes })
        assertEquals(listOf(0.3), rows(night, store, "week").map { it.yes })
    }

    @Test
    fun aNumberThatTheEntryDoesNotNameBreaksTheMethod() {
        val (night, store) = night(register(entry("onward", "onward", "day", """["steps"]""")))
        val result = store.results.getValue("onward" to Side.WITH)
        assertEquals(Standing.BROKE, result.standing)
        assertEquals("it foretells a number that its entry doesn't name", result.trouble)
        assertTrue(rows(night, store, "day").isEmpty())
    }

    @Test
    fun whoLooksNoWayAheadForetellsNothing() {
        val (night, store) = night(register(entry("onward", "onward", "none", """["*"]""")))
        assertEquals(Standing.BROKE, store.results.getValue("onward" to Side.WITH).standing)
        assertTrue(rows(night, store, "day").isEmpty())
    }

    @Test
    fun aRivalIsToldWhatTheUsualOnesForetellThoughItStandsFirst() {
        val (night, store) = night(register(entry("rival", "rival", "day", """["*"]"""), entry("steps_usual", "usual", "day", "[]", "steps")))
        assertEquals(listOf(Foretold("steps", "day"), Foretold("steps", "week")), told)
        for (view in listOf("day", "week")) assertEquals(view, listOf("steps_usual", "rival"), rows(night, store, view).map { "${it.method}" }.sortedDescending())
    }

    @Test
    fun aChoiceOfDaysPassesOnWhatIsForetold() {
        val told = listOf(Foretold("steps", "day"))
        val all = object : Known by known {
            override val foretold = told
        }
        assertEquals(told, Chosen(all) { true }.foretold)
    }

    private fun wrong(sentence: String): Boolean = sentence.split(Regex("\\s+")).count { it.isNotEmpty() } > 25 ||
        Regex("\\b(because|makes|leads to|effect|should)\\b", RegexOption.IGNORE_CASE).containsMatchIn(sentence)

    @Test
    fun noSentenceOfTheRegisterIsLongOrClaimsACause() {
        assertEquals(emptyList<String>(), (Register.own.methods + Register.own.old).flatMap { listOfNotNull(it.says) + it.sentences.values }.filter(::wrong))
        assertTrue(wrong("This should not pass.") && wrong("Late nights lead to it, Leads to more.") && wrong(List(26) { "so" }.joinToString(" ")))
        assertTrue(!wrong(List(25) { "so" }.joinToString(" ")))
    }
}
