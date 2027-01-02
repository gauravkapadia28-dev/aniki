package app.aniki.engine

import app.aniki.core.Json
import app.aniki.engine.six.Pieces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S9: what stands on the page of a number. */
class FactsTest {
    private val day = 24 * 3_600_000L
    private val ids = List(10) { "n$it" }

    private fun measure(id: String) = mapOf("id" to id, "title" to id, "unit" to "1", "high" to "much of it", "low" to "little of it", "ways" to listOf(mapOf("id" to "watch", "title" to "the watch", "from" to "steps", "take" to "sum", "seen" to listOf("phone"))))

    private fun register(measures: List<String> = ids, vararg of: String) = Register.of(
        mapOf("mind" to Json.write(mapOf("measures" to measures.map(::measure), "methods" to emptyList<Any>()))), emptySet(),
        six = mapOf("t.json" to Json.write(mapOf("chapter" to "tools", "tools" to listOf(mapOf("id" to "looks", "title" to "Looks", "idea" to "1.1", "of" to of.toList()))))),
    )

    private fun fact(id: String, version: Int = 1, what: (List<Figure>, Known) -> String?) = object : NumberFact {
        override val id = id
        override val version = version
        override fun of(figures: List<Figure>, known: Known) = what(figures, known)
    }

    /** After [n] days, with a value on every day but for those that are [blank]. */
    private fun Kept.after(n: Int, blank: (String, Int) -> Boolean = { _, _ -> false }) {
        val days = List(n) { Day(20_000L + it, (20_000L + it) * day, (20_001L + it) * day, true) }
        val figures = ids.flatMap { id -> List(n) { Figure(id, 20_000L + it, if (blank(id, it)) null else it.toDouble(), "watch", 1.0, emptyMap()) } }
        chapters = Side.entries.associateWith { listOf(Chapter(1, 20_000 * day, (20_000L + n) * day, true, days = days, figures = figures)) }
    }

    private fun night(kept: Kept, vararg facts: NumberFact, register: Register = register(), may: () -> Boolean = { true }) = Night(register, kept, emptyMap(), facts = facts.toList()).work(may)
    private fun Kept.line(fact: String, measure: String, side: Side = Side.WITH) = last("$fact@fact", side)?.says?.let { Facts.on(measure, it) }

    @Test
    fun eachSaysOneSentenceOnANumberWithFourWeeksOfDays() {
        val kept = Kept(emptyList()).also { it.after(40) { id, d -> id == "n1" && d >= 27 || id == "n2" && d >= 28 } }
        val left = night(
            kept, fact("days") { some, _ -> "${some.size} days, and the last was ${some.last().value!!.toInt()}." }, fact("broken") { _, _ -> error("no") },
            fact("deep") { _, _ -> throw StackOverflowError() }, fact("quiet") { some, _ -> if (some.first().measure == "n3") "Only here." else null },
        )
        assertEquals(0, left)
        for (side in Side.entries) {
            assertEquals("40 days, and the last was 39.", kept.line("days", "n0", side))
            assertNull("27 days are too few", kept.line("days", "n1", side))
            assertEquals("28 days, and the last was 27.", kept.line("days", "n2", side))
            assertEquals(listOf("n3"), ids.filter { kept.line("quiet", it, side) != null })
            assertTrue(ids.all { kept.line("broken", it, side) == null && kept.line("deep", it, side) == null })
        }
    }

    @Test
    fun eachIsAskedOnceAWeek() {
        val kept = Kept(emptyList())
        val asked = ArrayList<Pair<String, Int>>()
        for (n in 40..75) {
            kept.after(n)
            night(kept, fact("a") { some, _ -> asked += some.first().measure to n; "on $n" })
            val last = ids.associateWith { id -> asked.last { it.first == id }.second }
            for (id in ids) assertEquals("on ${last[id]}", kept.line("a", id))
        }
        val nights = asked.distinct()
        assertEquals("once on each side", 2 * nights.size, asked.size)
        for (id in ids) {
            val own = nights.filter { it.first == id }.map { it.second }
            assertEquals(40, own.first())
            assertTrue("$own", own[1] - own[0] in 1..7 && own.drop(1).zipWithNext().all { (a, b) -> b - a == 7 })
        }
        assertTrue("not all on one night", nights.filter { it.second > 46 }.groupBy { it.second }.values.all { it.size < ids.size })
        // One that would say something else now doesn't wait, and neither does one after a clock that was ahead.
        night(kept, fact("a", version = 2) { _, _ -> "new" })
        assertTrue(ids.all { kept.line("a", it) == "new" })
        kept.after(50)
        night(kept, fact("a", version = 2) { _, _ -> "back" })
        assertTrue(ids.all { kept.line("a", it) == "back" })
        // One that is gone from the app says nothing any more.
        night(kept)
        assertNull(kept.last("a@fact", Side.WITH))
    }

    /** What was asked before the time was up is kept, and the rest goes first the next night. */
    @Test
    fun aNightThatIsCutShortGoesOnTheNext() {
        val kept = Kept(emptyList()).also { it.after(40) }
        var left = 4
        val asked = ArrayList<String>()
        val a = fact("a") { some, _ -> left--; asked += some.first().measure; "here" }
        assertTrue(night(kept, a) { left > 0 } > 0)
        assertEquals(listOf("n0", "n1", "n2", "n3"), asked)
        assertEquals("here", kept.line("a", "n3", Side.entries.first()))
        kept.after(41)
        left = 6
        night(kept, a) { left > 0 }
        assertEquals(ids.drop(4), asked.drop(4))
    }

    /** One that took the night with it goes behind the others the next time. */
    @Test
    fun oneThatNeverEndsStandsInNobodysWay() {
        val kept = Kept(emptyList()).also { it.after(40) }
        val hangs = fact("a") { _, _ -> throw InterruptedException() }
        runCatching { night(kept, hangs, fact("b") { _, _ -> "here" }) }
        assertNull(kept.line("b", "n0"))
        for (i in 1..2) runCatching { night(kept, hangs, fact("b") { _, _ -> "here" }) }
        assertEquals("here", kept.line("b", "n0"))
    }

    /** What a fact reads beside the number has to stand in the entry of its tool. */
    @Test
    fun itReadsOnlyWhatItsToolNames() {
        val looks = fact("looks") { _, known -> "${known.rows("looks").size} days with looks" }
        for ((of, says) in listOf(emptyList<String>() to null, listOf("rows:looks") to "0 days with looks")) {
            val register = register(ids, *of.toTypedArray())
            assertEquals(emptyList<Refused>(), register.refused)
            val kept = Kept(emptyList()).also { it.after(40) }
            night(kept, looks, register = register)
            assertEquals(says, kept.line("looks", "n0"))
        }
    }

    @Test
    fun eachHasItsToolInTheRegister() {
        val tools = Register.own.tools.map { it.id }
        assertEquals(emptyList<String>(), (Pieces.facts.map { it.id } + Pieces.besides.map { it.id }).filter { it !in tools })
        assertEquals(Pieces.facts.size, Pieces.facts.map { it.id }.distinct().size)
    }
}
