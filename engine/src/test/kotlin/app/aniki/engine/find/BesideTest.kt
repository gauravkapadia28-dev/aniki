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

    private fun tool(id: String, after: Double = 0.6, version: Int = 1, what: (Subject, Around) -> Note?) = object : Beside {
        override val version = version
        override val id = id
        override val after = after
        override fun of(subject: Subject, around: Around) = what(subject, around)
    }

    private fun find(vararg tools: Beside, before: Found? = null, table: Table = whole, go: () -> Unit = {}) = Findings.of(
        table, Side.ALONE, null, listOf(question, Question("m3", "m4", 0, 1, "invented")), emptyList(), emptyList(), null, go, listOf(CaseAsked(case, "habit", 1, scores)), before, tools.toList(), { mapOf(first to DayKind.FREE) },
    )
    private fun Found.link() = links.single { it.id == "m0>m1>1" }
    private fun Found.lines() = link().aside.told.mapNotNull { it.note?.line }

    @Test
    fun aToolShowsItsLineInTheOrderOfItsName() {
        val found = find(tool("b") { it, _ -> Note("${it.x} and ${it.y}") }, tool("a") { it, _ -> Note("sure to ${(it.sure * 100).toInt()}%") }, tool("quiet") { _, _ -> null })
        assertEquals(listOf("sure to 99%", "m0 and m1"), found.lines())
        assertEquals(listOf("a", "b", "quiet"), found.link().aside.told.map { it.tool })
        assertEquals(Stand.STANDS, found.link().state)
        assertEquals(found.link().believed, found.link().sure, 0.0)
        assertEquals("a question about cases is asked as well", "null and m2", found.cases.single().aside.told.single { it.tool == "b" }.note!!.line)
        assertEquals("one that is hardly sure is left alone", emptyList<Told>(), found.links.single { it.id == "m3>m4>0" }.aside.told)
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
    }

    /** If the time is up while the tools are asked, what was found is kept, and the rest is asked the next time. */
    @Test
    fun aToolThatTakesTooLongCostsNoFinding() {
        var up = false
        val asked = ArrayList<String>()
        val quick = tool("a") { _, _ -> asked += "a"; Note("quick") }
        val slow = tool("b") { _, around -> asked += "b"; up = true; around.go(); Note("slow") }
        val found = find(quick, slow, go = { if (up) throw TimeUp() })
        assertEquals(find(quick).links.map { it.id to it.state }, found.links.map { it.id to it.state })
        assertEquals(listOf("quick"), found.lines())
        up = false
        asked.clear()
        val next = find(quick, tool("b") { _, _ -> Note("slow") }, before = found)
        assertEquals(listOf("quick", "slow"), next.lines())
        assertEquals("the one of the question about cases alone", listOf("a"), asked)
    }

    /** One that always takes too long comes last from then on, and the others go on as usual. */
    @Test
    fun aToolThatAlwaysTakesTooLongStopsNoOther() {
        var found: Found? = null
        for (finished in 470..490) {
            var up = false
            val slow = tool("a") { _, around -> up = true; around.go(); null }
            found = find(slow, tool("b") { _, _ -> Note("on $finished") }, before = found, table = table(finished), go = { if (up) throw TimeUp() })
            if (finished > 472) assertTrue("$finished", finished - found.lines().single().substringAfter(' ').toInt() <= 8 && found.cases.single().aside.told.any { it.tool == "b" })
        }
    }

    /** A limit doesn't go because a tool broke once. */
    @Test
    fun oneThatBreaksSaysWhatItSaidBefore() {
        val before = find(tool("a") { _, _ -> Note("no", most = 0.6) })
        val after = find(tool("a", version = 2) { _, _ -> error("no") }, before = before)
        assertEquals(listOf(listOf("no"), Stand.TRIAL), listOf(after.lines(), after.link().state))
    }

    @Test
    fun eachIsAskedOnceAWeek() {
        val nights = ArrayList<Pair<String, Int>>()
        var found: Found? = null
        for (finished in 470..500) {
            // As the phone keeps it: written and read again.
            found = Found.of(find(tool("a") { it, _ -> nights += it.id to finished; Note("on $finished") }, before = found, table = table(finished)).json())
            assertEquals("on ${nights.last { it.first == "m0>m1>1" }.second}", found.lines().single())
        }
        for (id in listOf("m0>m1>1", "habit")) {
            val own = nights.filter { it.first == id }.map { it.second }
            assertEquals(470, own.first())
            assertTrue("$own", own.zipWithNext().let { some -> some.first().run { second - first } <= 7 && some.drop(1).all { (a, b) -> b - a == 7 } })
        }
        // One that wasn't there the last time doesn't wait for the others, and one that was put right is asked again.
        assertEquals(listOf("new"), find(tool("new") { _, _ -> Note("new") }, before = found).lines())
        assertEquals(listOf("better"), find(tool("a", version = 2) { _, _ -> Note("better") }, before = found).lines())
        assertEquals("one that is gone says nothing any more", 0, find(before = found).link().aside.told.size)
    }

    /** One link night after night, sure by itself for 20 nights and then less and less, with a tool that says [note] on a night. */
    private fun nights(after: Double, before: Found? = null, scores: List<Double>, note: (Int) -> Note?): List<Found> {
        val out = ArrayList<Found>()
        for (n in scores.indices) {
            val table = Table(first, first + 400 + n, whole.raw.mapValues { it.value.copyOf(401 + n) }, whole.clean.mapValues { it.value.copyOf(401 + n) }, emptyMap(), emptyMap(), whole.families, whole.closed)
            val some = scores.take(n + 1).withIndex().associate { (i, score) -> 399 + i to Scored(score) }
            out += Findings.of(table, Side.ALONE, null, emptyList(), emptyList(), emptyList(), null, cases = listOf(CaseAsked(case, "habit", 1, some)), before = out.lastOrNull() ?: before, besides = listOf(tool("a", after, version = n) { _, _ -> note(n) }))
        }
        return out
    }

    private val day = { n: Int -> first + 399 + n }

    /** A limit doesn't go because a finding is less sure, and what never stood can't fade. */
    @Test
    fun aLimitLastsWhileTheFindingWouldStand() {
        val scores = List(12) { 1.5 } + List(40) { -0.6 }
        for (after in listOf(0.6, 0.95)) {
            val plain = nights(after, scores = scores) { null }.map { it.cases.single() }
            assertEquals(listOf(Stand.STANDS, Stand.FADED), plain.last().moves.map { it.second })
            assertTrue("it stands for a while with less than 95%", plain.any { it.state == Stand.STANDS && it.believed < 0.9 })
            val limited = nights(after, scores = scores) { Note("no", most = 0.6) }.map { it.cases.single() }
            assertTrue("$after", limited.all { it.state == Stand.TRIAL && it.moves.isEmpty() && it.sure <= if (it.aside.told.isEmpty()) 0.95 else 0.6 })
        }
    }

    /** What was shown stays told: one that stood can fade under a limit, and one that faded and would stand again is on trial. */
    @Test
    fun whatWasShownIsNotTakenBack() {
        val scores = List(12) { 1.5 } + List(40) { -0.6 } + List(20) { 1.5 }
        val plain = nights(0.6, scores = scores) { null }.map { it.cases.single() }
        val (stood, faded, again) = plain.last().moves.also { assertEquals(listOf(Stand.STANDS, Stand.FADED, Stand.STANDS), it.map { (_, to) -> to }) }
        fun n(move: Pair<Long, Stand>) = (move.first - first - 399).toInt()
        val early = n(stood) + 3
        val limited = nights(0.1, scores = scores) { if (it >= early) Note("no", most = 0.6) else null }.map { it.cases.single() }
        assertEquals(listOf(stood, day(early) to Stand.TRIAL, faded, again.first to Stand.TRIAL), limited.last().moves)
        assertEquals(Stand.FADED, limited[n(again) - 1].state)
        // The limit comes only once it has faded.
        val late = nights(0.1, scores = scores) { if (it >= n(faded) + 5) Note("no", most = 0.6) else null }.last().cases.single()
        assertEquals(listOf(stood, faded, again.first to Stand.TRIAL), late.moves)
    }

    /** With the clock set back no date lies ahead. */
    @Test
    fun noDateLiesAhead() {
        val scores = List(30) { 1.5 }
        for (to in listOf(24, 99)) {
            val before = nights(0.6, scores = scores) { if (it in 15..to) Note("no", half = true) else null }.last()
            for (note in listOf(null, Note("no", half = true))) {
                val back = nights(0.6, before, scores.take(1)) { note }.single().cases.single()
                assertTrue(back.aside.limits.all { it.from <= day(0) && (it.to ?: 0) <= day(0) } && back.moves.all { it.first <= day(0) })
            }
            val half = nights(0.6, before, scores.take(20)) { Note("no", half = true) }.last().cases.single()
            assertTrue("$to", half.moves.all { it.first <= day(19) } && half.state == Stand.TRIAL && half.aside.limits.count { it.to == null } == 1)
        }
    }

    /** It stands from the day on which the limit went, and is on trial again from the day on which one came. */
    @Test
    fun aLimitThatComesOrGoesHasItsDate() {
        val scores = List(30) { 1.5 }
        val plain = nights(0.6, scores = scores) { null }.last().cases.single()
        val (stood) = plain.moves.single()
        val lifted = nights(0.6, scores = scores) { if (it < 20) Note("no", most = 0.6) else null }.last().cases.single()
        assertEquals(listOf(day(20) to Stand.STANDS), lifted.moves)
        val late = nights(0.6, scores = scores) { if (it in 15..24) Note("no", half = true) else null }.map { it.cases.single() }
        assertEquals(listOf(stood to Stand.STANDS, day(15) to Stand.TRIAL), late[20].moves)
        assertEquals(Stand.TRIAL, late[20].state)
        assertEquals(listOf(stood to Stand.STANDS, day(15) to Stand.TRIAL, day(25) to Stand.STANDS), late.last().moves)
        assertEquals(Stand.STANDS, late.last().state)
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
        for (told in listOf(read.link().aside.told, read.cases.single().aside.told)) assertEquals(listOf(listOf("a", first + 499, "A \"line\"", 0.7, true), listOf("b", first + 499, null, null, null)), told.map { listOf(it.tool, it.on, it.note?.line, it.note?.most, it.note?.half) })
        assertEquals("what was written before there were any", 0, Found.of(found.json().replace(Regex("\"told\":\\[[^\\]]*\\]"), "\"old\":0")).link().aside.told.size)
    }
}
