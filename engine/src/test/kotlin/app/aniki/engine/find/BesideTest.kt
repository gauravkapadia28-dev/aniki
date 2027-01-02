package app.aniki.engine.find

import app.aniki.engine.Case
import app.aniki.engine.DayKind
import app.aniki.engine.Shape
import app.aniki.engine.Side
import app.aniki.engine.Small
import app.aniki.engine.TimeUp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** S9 and E25: what the tools say beside a finding, and how far they may take it back. */
class BesideTest {
    private val first = 20_003L

    /** The invented days of which one link stands, as they are after so many of them. */
    private fun table(finished: Int = 500): Table {
        val some = Small.invented(5).mapValues { (_, values) -> values.copyOf(finished) }
        val cleaned = some.mapValues { (_, values) -> clean(values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], "phone") }, first, finished).values }
        fun open(m: Map<String, DoubleArray>) = m.mapValues { (_, v) -> v.copyOf(v.size + 1).also { it[v.size] = Double.NaN } }
        return Table(first, first + finished, open(some), open(cleaned), emptyMap(), emptyMap(), some.keys.associateWith { it }, some.keys)
    }

    private val whole = table()
    private val question = Question("m0", "m1", 1, 1, "invented")
    private val case = Case("habit", "A habit", Shape.MATCHED, "mark", "m2", 0, null, null, 1, "a habit", emptyList(), null, "made up", false)
    private val scores = (0 until 30).associate { 10 * it to Scored(1.5) }

    private fun tool(id: String, after: Double = 0.6, what: (Subject, Around) -> Note?) = object : Beside {
        override val id = id
        override val after = after
        override fun of(subject: Subject, around: Around) = what(subject, around)
    }

    private fun find(vararg tools: Beside, before: Found? = null, table: Table = whole, go: () -> Unit = {}) = Findings.of(
        table, Side.ALONE, null, listOf(question, Question("m3", "m4", 0, 1, "invented")), emptyList(), emptyList(), null, go, listOf(CaseAsked(case, "habit", 1, scores)), before, tools.toList(), { mapOf(first to DayKind.FREE) },
    )
    private fun Found.link() = links.single { it.id == "m0>m1>1" }
    private fun Found.lines() = link().told.mapNotNull { it.note?.line }

    @Test
    fun aToolShowsItsLineInTheOrderOfItsName() {
        val found = find(tool("b") { it, _ -> Note("${it.x} and ${it.y}") }, tool("a") { it, _ -> Note("sure to ${(it.sure * 100).toInt()}%") }, tool("quiet") { _, _ -> null })
        assertEquals(listOf("sure to 99%", "m0 and m1"), found.lines())
        assertEquals(listOf("a", "b", "quiet"), found.link().told.map { it.tool })
        assertEquals(Stand.STANDS, found.link().state)
        assertEquals(found.link().believed, found.link().sure, 0.0)
        assertEquals("a question about cases is asked as well", "null and m2", found.cases.single().told.single { it.tool == "b" }.note!!.line)
        assertEquals("one that is hardly sure is left alone", emptyList<Told>(), found.links.single { it.id == "m3>m4>0" }.told)
    }

    /** Of several limits the lowest counts, and half is taken once. The belief stays as it was. */
    @Test
    fun aLimitKeepsAFindingFromStanding() {
        val plain = find()
        val most = find(tool("a") { _, _ -> Note("one", most = 0.6) }, tool("b") { _, _ -> Note("two", most = 0.8) })
        for ((with, without) in listOf(most.link() to plain.link())) {
            assertEquals(listOf(Stand.STANDS, Stand.TRIAL), listOf(without.state, with.state))
            assertEquals(0.6, with.sure, 0.0)
            assertEquals(without.believed, with.believed, 0.0)
            assertTrue(with.believed > 0.95 && with.moves.isEmpty() && without.moves.size == 1)
        }
        assertEquals(Stand.STANDS to Stand.TRIAL, plain.cases.single().state to most.cases.single().state)
        assertEquals(0.6, most.cases.single().sure, 0.0)
        val half = find(tool("a") { _, _ -> Note("one", half = true) }, tool("b") { _, _ -> Note("two", half = true) }).link()
        assertEquals(half.believed / 2, half.sure, 1e-12)
        assertEquals(Stand.TRIAL, half.state)
        // What leaves it at 96% or more keeps nothing from standing.
        assertEquals(Stand.STANDS, find(tool("a") { _, _ -> Note("one", most = 0.96) }).link().state)
    }

    @Test
    fun oneThatBreaksHarmsNothing() {
        val found = find(tool("a") { _, _ -> error("no") }, tool("b") { _, _ -> Note("here") }, tool("c") { _, _ -> throw OutOfMemoryError() })
        assertEquals(listOf("here"), found.lines())
        assertEquals(Stand.STANDS, found.link().state)
        assertEquals(find().links.map { it.id to it.believed }, found.links.map { it.id to it.believed })
        // But what ends the night isn't taken for a mistake.
        assertThrows(TimeUp::class.java) { find(tool("a") { _, around -> around.go(); null }, go = { if (Throwable().stackTrace.any { it.className.contains("BesideTest\$tool") }) throw TimeUp() }) }
    }

    @Test
    fun eachIsAskedOnceAWeek() {
        var asked = 0
        val tool = tool("a") { _, _ -> Note("${++asked}") }
        var found: Found? = null
        val said = (480..495).map { finished ->
            // As the phone keeps it: written and read again.
            found = Found.of(find(tool, before = found, table = table(finished)).json())
            found!!.lines().single().toInt()
        }
        // Two findings are asked about each time.
        assertEquals(List(7) { 0 } + List(7) { 1 } + List(2) { 2 }, said.map { (it - 1) / 2 })
        assertEquals(6, asked)
        // One that wasn't there the last time doesn't wait for the others.
        assertEquals(2, find(tool, tool("new") { _, _ -> Note("new") }, before = found, table = table(495)).link().told.size)
        assertEquals("one that is gone says nothing any more", 0, find(before = found, table = table(495)).link().told.size)
    }

    @Test
    fun aToolSeesTheDaysThatCountAndTheSameDrawsEachTime() {
        val drawn = ArrayList<Double>()
        val seen = ArrayList<Subject>()
        repeat(2) {
            find(tool("a") { subject, around ->
                seen += subject
                drawn += around.draws.next()
                val (x, y) = listOf("m0", subject.y).map(around.clean::getValue)
                assertEquals(500, x.size)
                assertEquals(DayKind.FREE, around.kinds[first])
                if (subject.x != null) for (day in subject.days) (day - first).toInt().let { t -> assertTrue(!x[t - 1].isNaN() && !y[t].isNaN() && !around.raw.getValue("m1")[t].isNaN()) }
                null
            })
        }
        assertEquals(drawn.take(2), drawn.drop(2))
        assertTrue(drawn[0] != drawn[1])
        val (link, cases) = seen.take(2)
        assertEquals(find().link().days, link.days.size)
        assertEquals(listOf(case, null, scores.keys.map { first + it }), listOf(cases.case, cases.x, cases.days))
        assertNull(link.case)
    }

    @Test
    fun whatWasSaidIsKept() {
        val found = find(tool("a") { _, _ -> Note("A \"line\"", 0.7, true) }, tool("b") { _, _ -> null })
        val read = Found.of(found.json())
        assertEquals(found.json(), read.json())
        for (told in listOf(read.link().told, read.cases.single().told)) assertEquals(listOf(listOf("a", first + 499, "A \"line\"", 0.7, true), listOf("b", first + 499, null, null, null)), told.map { listOf(it.tool, it.on, it.note?.line, it.note?.most, it.note?.half) })
        assertEquals("what was written before there were any", 0, Found.of(found.json().replace(Regex("\"told\":\\[[^\\]]*\\]"), "\"old\":0")).link().told.size)
    }
}
