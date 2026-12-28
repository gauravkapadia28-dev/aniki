package app.aniki.engine.find

import app.aniki.engine.Result
import app.aniki.engine.Side
import app.aniki.engine.Small
import app.aniki.engine.Standing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundTest {
    private val first = 20003L

    /** The first [finished] positions of [raw], cleaned, and the day after them, which is still going on. */
    private fun table(raw: Map<String, DoubleArray>, finished: Int = raw.getValue("m0").size): Table {
        val some = raw.mapValues { (_, values) -> values.copyOf(finished) }
        val cleaned = some.mapValues { (_, values) ->
            val days = values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], "phone") }
            clean(days, first, finished).values
        }
        fun open(m: Map<String, DoubleArray>) = m.mapValues { (_, v) -> v.copyOf(v.size + 1).also { it[v.size] = Double.NaN } }
        return Table(
            first, first + finished, open(some), open(cleaned), emptyMap(), emptyMap(), raw.keys.associateWith { it },
        )
    }

    private val invented by lazy { table(Small.invented(5)) }

    private fun find(
        table: Table = invented,
        questions: List<Question> = emptyList(),
        saved: List<Saved> = emptyList(),
        check: Check? = null,
        phases: Result? = null,
        events: List<Event> = emptyList(),
    ) = Findings.of(table, Side.ALONE, phases, questions, saved, events, check)

    private val question = Question("m0", "m1", 1, 1, "invented")

    private fun Found.link(id: String) = links.single { it.id == id }

    private fun FoundLink.stood() = moves.filter { it.second == Stand.STANDS }.map { (it.first - first).toInt() }

    /** A measure that the open search leaves alone can still be asked about by name. */
    @Test
    fun theSearchLeavesAMeasureAloneThatAQuestionMayName() {
        val closed = invented.run { Table(first, last, raw, clean, recorded, cleaners, families, setOf("m0")) }
        assertTrue(find(closed).links.none { it.x == "m0" || it.y == "m0" })
        assertEquals(Origin.ADVANCE, find(closed, questions = listOf(question)).link("m0>m1>1").origin)
    }

    @Test
    fun theOneStandingLinkOfTheInventedDaysIsFoundByTheSearch() {
        val found = find()
        val link = found.links.single { it.state == Stand.STANDS }
        assertEquals("m0>m1>1", link.id)
        assertEquals(Origin.SEARCH, link.origin)
        assertEquals(first + 73, link.named)
        assertEquals(listOf(141), link.stood())
        assertEquals(link, found.links.first())
        assertEquals(first, found.first)
        assertEquals(first + 499, found.finished)
        assertEquals(0, found.asked)

        val series = invented.finished()
        val x = series.getValue("m0")
        val y = series.getValue("m1")
        assertEquals(together(x, y, 1)!!.r, link.size!!.r, 1e-9)
        assertEquals(thirds(x, y, invented.raw.getValue("m1").copyOf(500), 1)!!.many, link.thirds!!.many, 1e-9)
        assertEquals(rival(series, "m0", "m1", 1).kind, link.rival!!.kind)
        val expected = conditions(series, first, "m0", "m1", 1, 141).filter { it.value.course.belief.sure() >= 0.1 }
        assertEquals(expected.keys.toList(), link.conditions.map { it.z })
        assertEquals(expected.values.map { first + it.named }, link.conditions.map { it.named })
        assertEquals(expected.values.map { it.direction == 1 }, link.conditions.map { it.above })
    }

    @Test
    fun aQuestionNamedInAdvanceStandsUnderTheSharedLimit() {
        val one = find(questions = listOf(question))
        val link = one.link("m0>m1>1")
        assertEquals(Origin.ADVANCE, link.origin)
        assertNull(link.named)
        assertEquals(listOf(51), link.stood())
        assertEquals(1, one.asked)

        val others = (0 until 19).map { Question("a$it", "b$it", 1, 1, "invented") }
        val twenty = find(questions = listOf(question) + others)
        assertEquals(listOf(96), twenty.link("m0>m1>1").stood())
        assertEquals(20, twenty.asked)
    }

    @Test
    fun yourQuestionsCountFromTheDayAfterAndAreNotAskedTwice() {
        val own = listOf(Saved("m3", "m1", 1, 1, first + 100), Saved("m0", "m1", 1, 1, first + 100), Saved("m0", "gone", 1, 1, first))
        val found = find(saved = own)
        val yours = found.link("m3>m1>1")
        assertEquals(Origin.YOURS, yours.origin)
        assertTrue(yours.yours)
        assertEquals(first + 100, yours.named)
        val series = invented.finished()
        val course = Trail(series.getValue("m3"), series.getValue("m1"), 1, 1, 101)
        followAll(listOf(course), 500, 0)
        assertEquals(course.course.days, yours.days)
        assertEquals(1, found.asked)

        val searched = found.link("m0>m1>1")
        assertEquals(Origin.SEARCH, searched.origin)
        assertTrue(searched.yours)

        val both = find(questions = listOf(question), saved = listOf(Saved("m0", "m1", 1, 1, first + 100)))
        assertEquals(Origin.ADVANCE, both.link("m0>m1>1").origin)
        assertTrue(both.link("m0>m1>1").yours)
        assertEquals(1, both.asked)
    }

    @Test
    fun whatWasWrittenIsReadBackTheSame() {
        val link = FoundLink(
            "a", "b", 2, -1, Origin.YOURS, true, true, 20100L, Stand.FADED, 0.125, 0.3, 77,
            listOf(20110L to Stand.STANDS, 20150L to Stand.FADED),
            Size(-0.4, -0.5, -0.25, 77), Thirds(3.5, 9.0), Rival(Other.THIRD, "c"),
            listOf(FoundCondition("weekend", true, Stand.STANDS, 0.97, 20120L)),
        )
        val bare = FoundLink(
            "c", "d", 0, 1, Origin.ADVANCE, false, false, null, Stand.TRIAL, 0.01, 0.02, 3,
            emptyList(), null, null, Rival(Other.CHANCE, null), emptyList(),
        )
        val event = Event(What.HOME, 20200L, 20203L, listOf(Changed("a", 0.01, -1.5, true)), mapOf("a" to "An \"update\""))
        val text = Found(20003L, 20500L, listOf(link, bare), listOf(event), Check(2900L, 4, 20300L), 7).json()
        val read = Found.of(text)

        assertEquals(text, read.json())
        assertEquals(listOf(20003L, 20500L, 7L), listOf(read.first, read.finished, read.asked.toLong()))
        val a = read.links[0]
        assertEquals(
            listOf("a", "b", 2, -1, Origin.YOURS, true, true, 20100L, Stand.FADED, 0.125, 0.3, 77),
            listOf(a.x, a.y, a.lag, a.sign, a.origin, a.yours, a.held, a.named, a.state, a.small, a.large, a.days),
        )
        assertEquals(link.moves, a.moves)
        assertEquals(listOf(-0.4, -0.5, -0.25, 77), a.size!!.let { listOf(it.r, it.low, it.high, it.days) })
        assertEquals(listOf(3.5, 9.0), a.thirds!!.let { listOf(it.few, it.many) })
        assertEquals(listOf(Other.THIRD, "c"), a.rival!!.let { listOf(it.kind, it.other) })
        assertEquals(
            listOf("weekend", true, Stand.STANDS, 0.97, 20120L),
            a.conditions.single().let { listOf(it.z, it.above, it.state, it.sure, it.named) },
        )
        assertNull(read.links[1].named)
        assertNull(read.links[1].size)
        assertNull(read.links[1].thirds)
        assertNull(read.links[1].rival!!.other)
        val e = read.events.single()
        assertEquals(listOf(What.HOME, 20200L, 20203L), listOf(e.kind, e.lastBefore, e.firstAfter))
        assertEquals(listOf("a", 0.01, -1.5, true), e.changed.single().let { listOf(it.measure, it.chance, it.shift, it.lasted) })
        assertEquals(event.explained, e.explained)
        assertEquals(listOf(2900L, 4L, 20300L), read.check!!.let { listOf(it.week, it.wrong.toLong(), it.since) })

        val none = Found.of(Found(1L, 2L, emptyList(), emptyList(), null, 0).json())
        assertNull(none.check)
    }

    @Test
    fun aCheckWithTooManyWrongHidesWhatStoodSince() {
        // The week in which the day after the 500 lies.
        val week = Math.floorDiv(first + 500 + 3, 7L)
        val four = find(check = Check(week, 4, first + 100))
        assertTrue(four.link("m0>m1>1").held)
        assertEquals(4, four.check!!.wrong)
        assertTrue(find(check = Check(week, 4, first + 141)).link("m0>m1>1").held)
        assertFalse(find(check = Check(week, 4, first + 142)).link("m0>m1>1").held)

        val three = find(check = Check(week, 3, null))
        assertFalse(three.link("m0>m1>1").held)

        // A question named in advance is never hidden.
        assertFalse(find(questions = listOf(question), check = Check(week, 4, first)).link("m0>m1>1").held)

        val next = find(check = Check(week - 1, 4, first + 100)).check!!
        assertEquals(week, next.week)
        assertTrue(next.wrong < WRONG)
        assertNull(next.since)
    }

    /** The same week over and over: in another order it is still the same, so every copy finds what is there. */
    private fun sameWeeks(size: Int): Table {
        val week = doubleArrayOf(2.0, -1.0, 0.5, -2.0, 1.0, -0.5, 0.0)
        val x = DoubleArray(size + 1) { week[it % 7] }
        val y = DoubleArray(size + 1) { week[(it + 6) % 7] }
        val values = mapOf("a" to x, "b" to y)
        return Table(first, first + size, values, values, emptyMap(), emptyMap(), mapOf("a" to "a", "b" to "b"))
    }

    @Test
    fun aNewCheckKeepsSinceWhenItWasFirstTooMany() {
        val table = sameWeeks(200)
        val week = Math.floorDiv(first + 200 + 3, 7L)
        val new = find(table).check!!
        assertEquals(week, new.week)
        assertTrue(new.wrong >= WRONG)
        assertEquals(week * 7 - 3, new.since)

        val again = find(table, check = Check(week - 1, 5, first + 90)).check!!
        assertEquals(first + 90, again.since)

        assertNull(find(sameWeeks(80)).check)
    }

    @Test
    fun anEarlyErrorIsTakenBack() {
        val truth = Small.invented(5, 700)
        val wrong = truth.getValue("m5").copyOf()
        for (t in 60..220) wrong[t] = truth.getValue("m4")[t - 1]
        val planted = truth + ("m5" to wrong)

        val early = find(table(planted, 221)).link("m4>m5>1")
        assertEquals(Stand.STANDS, early.state)
        assertEquals(listOf(119), early.stood())
        assertEquals(109, early.days)
        assertEquals(0.9991962594286962, early.sure, 1e-9)

        val right = find(table(truth, 221))
        assertEquals(setOf("m5>m4>3", "m0>m1>1"), right.links.map { it.id }.toSet())
        assertTrue(right.links.all { it.state == Stand.TRIAL })

        val later = find(table(planted)).link("m4>m5>1")
        assertEquals(Stand.FADED, later.state)
        assertEquals(listOf(first + 119 to Stand.STANDS, first + 268 to Stand.FADED), later.moves)
        assertEquals(0.011935020917091121, later.sure, 1e-9)
        assertNotNull(later.size)
    }

    @Test
    fun aTrialBelowOneInTenStaysWithoutASize() {
        val found = find(questions = listOf(Question("m2", "m3", 1, 1, "invented")))
        val link = found.link("m2>m3>1")
        assertEquals(Stand.TRIAL, link.state)
        assertTrue(link.sure < 0.1)
        assertNull(link.size)
        assertNull(link.thirds)
        assertNull(link.rival)
    }

    private fun phases(sure: Double): Result {
        val began = (0 until 13).map { listOf(first + 10 + 40 * it, 1 + it % 2) }
        val says = mapOf("says" to "There are phases that last", "sure" to sure, "began" to began)
        return Result("phases_of_life", 4, Side.ALONE, Standing.RUNS, says)
    }

    @Test
    fun phasesCountOnlyWhenSureEnough() {
        val without = find(questions = listOf(question)).json()
        assertEquals(without, find(questions = listOf(question), phases = phases(0.69)).json())
        assertNotEquals(without, find(questions = listOf(question), phases = phases(0.7)).json())

        val kinds = IntArray(500) { t -> if (t < 10) -1 else 1 + (t - 10) / 40 % 2 }
        val series = invented.finished()
        val x = series.getValue("m0")
        val y = series.getValue("m1")
        val searched = find(phases = phases(0.7)).link("m0>m1>1")
        assertEquals(follow(x, y, 1, 1, 74, kinds).belief.sure(), searched.sure, 0.0)
        val advance = find(questions = listOf(question), phases = phases(0.7)).link("m0>m1>1")
        val trail = Trail(x, y, 1, 1, 0, kinds)
        followAll(listOf(trail), 500, 0)
        assertEquals(trail.course.belief.sure(), advance.sure, 0.0)
    }

    @Test
    fun linksThatSayNearlyTheSameAreOneGroup() {
        fun link(x: String, y: String, lag: Int) = FoundLink(
            x, y, lag, 1, Origin.SEARCH, false, false, null, Stand.STANDS, 0.5, 0.5, 30,
            emptyList(), null, null, null, emptyList(),
        )
        val links = listOf(link("a1", "b", 1), link("c", "b", 1), link("a2", "b", 1), link("a1", "b", 2), link("b", "a1", 1))
        val groups = Found.groups(links, mapOf("a1" to "a", "a2" to "a"))
        assertEquals(listOf("a1>b>1", "c>b>1", "a1>b>2", "b>a1>1"), groups.map { it.first.id })
        assertEquals(listOf(listOf("a2>b>1"), emptyList(), emptyList(), emptyList()), groups.map { g -> g.also.map { it.id } })
    }

    @Test
    fun eventsAreHandedOnAsTheyCame() {
        val event = Event(What.TRIP, first + 5, first + 9, emptyList(), emptyMap())
        assertEquals(listOf(event), find(events = listOf(event)).events)
    }
}
