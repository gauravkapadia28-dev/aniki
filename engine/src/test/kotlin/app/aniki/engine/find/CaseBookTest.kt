package app.aniki.engine.find

import app.aniki.engine.Case
import app.aniki.engine.Day
import app.aniki.engine.DayKind
import app.aniki.engine.Episode
import app.aniki.engine.Figure
import app.aniki.engine.Kind
import app.aniki.engine.KindOfDay
import app.aniki.engine.Known
import app.aniki.engine.Planted
import app.aniki.engine.Register
import app.aniki.engine.Role
import app.aniki.engine.Shape
import app.aniki.engine.Side
import app.aniki.engine.kit.CaseBelief
import app.aniki.engine.kit.matchedDays
import app.aniki.engine.kit.matches
import app.aniki.engine.six.Marking
import app.aniki.engine.six.Pieces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CaseBookTest {
    private val first = 19_000L
    private val outcome = "steps"

    private fun case(id: String, shape: Shape, sign: Int, lag: Int = 0, begin: Int? = null, end: Int? = null, measure: String = outcome, mark: String = "habit", of: List<String> = emptyList()) =
        Case(id, id, shape, mark, measure, lag, begin, end, sign, "a habit", of, "1.1", "made up", false)

    private fun marked(yes: Array<Boolean?>) = mapOf("habit" to Marking { _ -> yes.indices.filter { yes[it] != null }.associate { first + it to yes[it]!! } })

    /** Enough measures for a table that begins on the first day, one of them with [y]. Somebody was at home on all days, so each has a kind. */
    private fun known(planted: Planted, y: DoubleArray) =
        planted.known(mapOf(outcome to y, "home_hours" to DoubleArray(planted.days) { 15.0 + it % 3 }, "screen_hours" to planted.noise(), "sleep_hours" to planted.noise(), "calls" to planted.noise()), first)

    private fun plain(cases: Map<Int, Scored>) = cases.mapValues { (_, it) -> it.score to it.weight }.toSortedMap()

    private fun table(known: Known) = Table.of(known, Register.own.measures)!!

    /** The same, as it was when only so many days were there. */
    private fun Known.until(days: Int): Known = let { all ->
        object : Known by all {
            override val days: List<Day> = all.days.take(days)
            override fun figures(measure: String): List<Figure> = all.figures(measure).filter { it.day < first + days - 1 }
        }
    }

    private fun found(known: Known, cases: List<Case>, markings: Map<String, Marking>): List<FoundCase> {
        val table = table(known)
        return Findings.of(table, Side.ALONE, null, emptyList(), emptyList(), emptyList(), null, cases = CaseBook.of(table, known, cases, markings)).cases
    }

    @Test
    fun aHabitThatMovesTheOutcomeIsFoundInItsDirection() {
        val planted = Planted(1)
        val habit = planted.habit(6)
        val known = known(planted, planted.onDays(habit, planted.noise(), 1, 0.8))
        val cases = listOf(case("both", Shape.MATCHED, 0, 1), case("one", Shape.MATCHED, 1, 1))
        val found = found(known, cases, marked(habit)).associateBy { it.id }
        assertEquals(setOf("both>up", "both>down", "one"), found.keys)
        val up = found.getValue("both>up")
        assertEquals(Stand.STANDS, up.state)
        assertEquals(1, up.sign)
        assertTrue("${up.middle}", up.middle!! in 0.4..1.2)
        assertEquals(up.moves, found.getValue("one").moves)
        found.getValue("both>down").let { assertTrue("${it.moves}", it.moves.isEmpty() && it.sure < 0.05 && it.cases == up.cases) }
    }

    @Test
    fun whatComesAfterAnEventAndBeforeAStartIsFound() {
        val planted = Planted(2, 900)
        val event = Array<Boolean?>(900) { it % 23 == 11 }
        val noise = planted.noise()
        // Three days after each event, and the five days before it that end two days ahead.
        val after = DoubleArray(900) { if (it % 23 in 11..13) noise[it] + 0.8 else noise[it] }
        val before = DoubleArray(900) { if (it % 23 in 5..9) noise[it] + 1.0 else noise[it] }
        fun one(y: DoubleArray, case: Case) = found(known(planted, y), listOf(case), marked(event))
        for ((y, case) in listOf(after to case("after", Shape.AFTER, 0, begin = 0, end = 2), before to case("before", Shape.BEFORE, 0, begin = 6, end = 2))) {
            val (up, down) = one(y, case).sortedByDescending { it.sign }
            assertEquals(case.id, Stand.STANDS, up.state)
            assertTrue(case.id, down.moves.isEmpty())
            assertTrue("${case.id}: ${one(noise, case).map { it.moves.size }}", one(noise, case).all { it.moves.isEmpty() })
        }
    }

    @Test
    fun nothingIsFoundWhereNothingIsHidden() {
        for (seed in 1L..5L) {
            val planted = Planted(100 + seed)
            val habit = planted.habit(6)
            val cases = listOf(case("matched", Shape.MATCHED, 0), case("after", Shape.AFTER, 0, begin = 1, end = 2), case("before", Shape.BEFORE, 0, begin = 4, end = 1))
            val found = found(known(planted, planted.noise()), cases, marked(habit))
            assertEquals(6, found.size)
            assertEquals("$seed", emptyList<String>(), found.filter { it.moves.isNotEmpty() }.map { it.id })
        }
    }

    @Test
    fun laterDaysChangeNothing() {
        val planted = Planted(3)
        val rare = Array<Boolean?>(400) { (it * 7919) % 31 == 5 }
        val habit = planted.habit(6)
        val known = known(planted, planted.gaps(planted.onDays(habit, planted.sticky(), 1, 0.8), 0.1))
        val cases = listOf(case("matched", Shape.MATCHED, 0, 1), case("after", Shape.AFTER, 1, begin = 0, end = 2, mark = "rare"), case("before", Shape.BEFORE, -1, begin = 5, end = 1, mark = "rare"))
        // What is marked later isn't known yet either.
        fun markings(days: Int) = mapOf("habit" to habit, "rare" to rare).mapValues { (_, yes) -> marked(yes.copyOf(days).map { it }.toTypedArray()).getValue("habit") }
        val whole = CaseBook.of(table(known), known, cases, markings(400)).associate { it.id to it.cases!! }
        for (days in listOf(301, 300, 299, 250)) {
            val short = known.until(days)
            val some = CaseBook.of(table(short), short, cases, markings(days))
            for (one in some) {
                assertTrue(one.id, one.cases!!.size > 3)
                assertEquals("${one.id} with $days days", plain(whole.getValue(one.id).filterKeys { it < days - 1 }), plain(one.cases!!))
            }
        }
        val finished = first + 299 - 1
        val (early, late) = listOf(known.until(300), known).map { k -> found(k, cases, markings(k.days.size)).associateBy { it.id } }
        for ((id, one) in early) assertEquals(id, late.getValue(id).moves.filter { it.first <= finished }, one.moves)
    }

    /** They are worked out in another way than in the kit, because that would take too long with many days, and weigh less where cases share their days. */
    @Test
    fun matchedDaysAreThoseOfTheKit() {
        val planted = Planted(4, 260)
        val habit = planted.habit(3).also { for (t in 40 until 60) it[t] = null }
        val known = known(planted, planted.gaps(planted.noise(), 0.1))
        val table = table(known)
        val y = table.clean.getValue(outcome)
        val kinds = known.kinds
        for (lag in 0..2) {
            val scores = CaseBook.of(table, known, listOf(case("one", Shape.MATCHED, 1, lag)), marked(habit)).single().cases!!
            val moved = DoubleArray(259) { if (it + lag < 259) y[it + lag] else Double.NaN }
            val yes = List(259) { habit[it] }
            val kind = IntArray(259) { kinds.getValue(first + it).ordinal }
            val kit = (0 until 259 - lag).filter { yes[it] == true }.mapNotNull { t -> matchedDays(moved, yes, kind, t).lastOrNull()?.takeIf { it.position == t } }
            assertEquals(kit.map { it.position + lag }, scores.keys.sorted())
            assertTrue(kit.size > 20)
            val beside = IntArray(259)
            for (one in kit) {
                val own = matches(one.position, yes, kind, moved, one.position + 1)
                val shared = own.sumOf { beside[it] }
                assertEquals(one.score, scores.getValue(one.position + lag).score, 1e-9)
                assertEquals(1 / (1 + 2 * 0.298 / 4 / 1.298 * shared), scores.getValue(one.position + lag).weight, 1e-9)
                for (u in own) beside[u] += 1
            }
        }
    }

    @Test
    fun ofCasesThatOverlapTheFirstCounts() {
        val planted = Planted(5, 200)
        val known = known(planted, planted.noise())
        val table = table(known)
        val yes = Array<Boolean?>(200) { it in listOf(60, 62, 63, 100, 103, 150) }
        fun of(case: Case) = CaseBook.of(table, known, listOf(case), marked(yes)).single().cases!!.keys.sorted()
        // Each score stands on the day on which its days are over: two days after an event, and the day of a start itself.
        assertEquals(listOf(62, 65, 102, 105, 152), of(case("after", Shape.AFTER, 1, begin = 0, end = 2)))
        assertEquals(listOf(60, 100, 150), of(case("before", Shape.BEFORE, 1, begin = 5, end = 1)))
    }

    @Test
    fun aCaseWithoutAScoreDoesNotKeepTheNextFromCounting() {
        val planted = Planted(5, 200)
        val noise = planted.noise().also { it[100] = Double.NaN; it[101] = Double.NaN }
        val known = known(planted, noise)
        val table = table(known)
        fun of(case: Case, vararg on: Int) = CaseBook.of(table, known, listOf(case), marked(Array(200) { it in on })).single().cases!!.keys.sorted()
        assertEquals(listOf(103), of(case("after", Shape.AFTER, 1, begin = 0, end = 2), 99, 101))
        // The start a week before another one is among the days that this one would be held against.
        assertEquals(listOf(85, 95), of(case("before", Shape.BEFORE, 1, begin = 5, end = 1), 85, 92, 95))
    }

    /** What isn't said of a day may be the middle of a spell. */
    @Test
    fun aDayOfWhichNothingIsSaidIsNotLaidBesideAStart() {
        val planted = Planted(5, 200)
        val known = known(planted, planted.noise())
        fun of(gap: Int?) = CaseBook.of(table(known), known, listOf(case("before", Shape.BEFORE, 1, begin = 3, end = 1)), marked(Array(200) { if (it == gap) null else it == 100 })).single().cases!!.keys
        assertEquals(setOf(100), of(null))
        assertEquals(setOf(100), of(87))
        assertEquals(emptySet<Int>(), of(86))
    }

    /** A place of work that was first seen on day 200 says nothing about the days before. */
    @Test
    fun aPlaceOfWorkThatCameLaterChangesNothingBefore() {
        val planted = Planted(10)
        val habit = planted.habit(3)
        val before = known(planted, planted.noise())
        val work = (200 until 399).filter { Bell.weekday(first + it) < 2 }.map { Episode(Kind.STAY, before.zones.time(first + it, 10.0), before.zones.time(first + it, 15.0), 1.0) }
        val later = object : Known by before {
            override fun stays(role: Role) = if (role == Role.WORK) work else emptyList()
        }
        fun of(known: Known) = CaseBook.of(table(known), known, listOf(case("one", Shape.MATCHED, 1)), marked(habit)).single().cases!!.let(::plain)
        assertEquals(of(before).filterKeys { it < 200 }, of(later).filterKeys { it < 200 })
        assertTrue(of(before) != of(later))
    }

    /** It comes to stand on the day of the case that makes it sure, and fades on that of one that takes it away. */
    @Test
    fun aMoveIsOnTheDayOfItsCase() {
        val planted = Planted(11)
        val known = known(planted, planted.noise())
        val scores = (0 until 20).associate { 10 * it + 3 to if (it < 8) 1.5 else -1.5 }
        val asked = CaseAsked(case("one", Shape.MATCHED, 1), "one", 1, scores.mapValues { Scored(it.value) })
        val one = Findings.of(table(known), Side.ALONE, null, emptyList(), emptyList(), emptyList(), null, cases = listOf(asked)).cases.single()
        val belief = CaseBelief()
        val moves = ArrayList<Pair<Long, Stand>>()
        for ((at, score) in scores) {
            belief.case(score, 1)
            if (moves.isEmpty() && belief.sure() >= STANDS) moves += first + at to Stand.STANDS
            if (moves.size == 1 && belief.sure() < FADES) moves += first + at to Stand.FADED
        }
        assertEquals(2, moves.size)
        assertEquals(moves, one.moves)
        assertEquals(listOf(Stand.FADED, 20, -1.5), listOf(one.state, one.cases, one.middle))
        assertEquals(belief.sure(), one.sure, 1e-12)
    }

    /** The last day isn't over, and an event whose days aren't over waits. */
    @Test
    fun aCaseWaitsUntilItsDaysAreOver() {
        val planted = Planted(6, 200)
        val known = known(planted, planted.noise())
        val table = table(known)
        fun last(day: Int, case: Case) = CaseBook.of(table, known, listOf(case), marked(Array(200) { it % 50 == 20 && it < 150 || it == day })).single().cases!!.keys.max()
        assertEquals(198, last(197, case("one", Shape.MATCHED, 1, 1)))
        assertTrue(last(198, case("one", Shape.MATCHED, 1, 1)) < 150)
        assertEquals(198, last(196, case("one", Shape.AFTER, 1, begin = 1, end = 2)))
        assertTrue(last(197, case("one", Shape.AFTER, 1, begin = 1, end = 2)) < 150)
        assertEquals(198, last(198, case("one", Shape.BEFORE, 1, begin = 3, end = 0)))
        assertTrue(last(199, case("one", Shape.BEFORE, 1, begin = 3, end = 0)) < 150)
    }

    @Test
    fun whatIsMissingOrBreaksLeavesTheOthersAlone() {
        val planted = Planted(7)
        val habit = planted.habit(6)
        val known = known(planted, planted.noise())
        val markings = marked(habit) + mapOf("broken" to Marking { _ -> error("no") }, "reads" to Marking { it.rows("looks"); emptyMap() })
        val cases = listOf(
            case("good", Shape.MATCHED, 1), case("no_measure", Shape.MATCHED, 0, measure = "height"), case("no_mark", Shape.MATCHED, 1, mark = "nobody"),
            case("broken", Shape.MATCHED, 1, mark = "broken"), case("unnamed", Shape.MATCHED, 1, mark = "reads"), case("named", Shape.MATCHED, 1, mark = "reads", of = listOf("rows:looks")),
        )
        val some = CaseBook.of(table(known), known, cases, markings).associate { it.id to it.cases }
        assertEquals(setOf("good", "no_measure>up", "no_measure>down", "no_mark", "broken", "unnamed", "named"), some.keys)
        assertTrue(some.getValue("good")!!.size > 30)
        for (id in listOf("no_measure>up", "no_measure>down", "no_mark", "broken", "unnamed")) assertNull(id, some.getValue(id))
        assertEquals(0, some.getValue("named")!!.size)
        val found = found(known, cases, markings)
        assertEquals(listOf("good", "named"), found.map { it.id }.sorted())
        found.single { it.id == "named" }.let { assertEquals(listOf(Stand.TRIAL, 0, null), listOf(it.state, it.cases, it.middle)) }
    }

    /** With nothing allowed there is no kind of day at a weekend. A day of which nobody knows what it was is like none. */
    @Test
    fun aDayWithoutAKindIsLeftOut() {
        val planted = Planted(8)
        val habit = planted.habit(3)
        val known = planted.known((1..5).zip(listOf(outcome, "calls", "notifications", "sleep_hours", "pickups")).associate { (_, id) -> id to planted.noise() }, first)
        assertNull(known.kinds[first + 4 + Math.floorMod(2 - first - 4, 7L)])
        val scores = CaseBook.of(table(known), known, listOf(case("one", Shape.MATCHED, 1)), marked(habit)).single().cases!!
        assertTrue(scores.isNotEmpty() && scores.keys.all { Bell.weekday(first + it) < 5 })
    }

    @Test
    fun manyQuestionsOverYearsAreSoonAnswered() {
        val planted = Planted(9, 1826)
        val habit = planted.habit(2)
        val known = known(planted, planted.noise())
        val table = table(known)
        val cases = (1..60).map { case("c$it", Shape.entries[it % 3], 0, it % 3, 3, 3) }
        CaseBook.of(table, known, cases.take(3), marked(habit))
        val began = System.nanoTime()
        CaseBook.of(table, known, cases, marked(habit))
        val seconds = (System.nanoTime() - began) / 1e9
        println("60 questions over five years took $seconds s")
        assertTrue("$seconds s", seconds < 30)
    }

    @Test
    fun aRegistersCasesNameWhatMarksTheirDays() {
        for (case in Register.own.cases) assertNotNull(case.id, Pieces.markings[case.mark])
    }

    @Test
    fun whatIsWrittenIsReadBackTheSame() {
        val one = FoundCase("a>down", "A \"case\"", "steps", -1, Stand.FADED, 0.2, 0.1, 12, listOf(20_010L to Stand.STANDS, 20_200L to Stand.FADED), -0.75)
        val two = FoundCase("b", "B", "calls", 1, Stand.TRIAL, 0.1, 0.1, 0, emptyList(), null)
        val text = Found(20_003L, 20_500L, emptyList(), emptyList(), null, 0, listOf(one, two)).json()
        val read = Found.of(text)
        assertEquals(text, read.json())
        read.cases[0].let { assertEquals(listOf(one.id, one.title, one.outcome, -1, Stand.FADED, 0.2, 0.1, 12, one.moves, -0.75), listOf(it.id, it.title, it.outcome, it.sign, it.state, it.small, it.large, it.cases, it.moves, it.middle)) }
        assertNull(read.cases[1].middle)
        // One of an earlier version of Aniki names none.
        assertEquals(0, Found.of(text.replace(Regex(",\"cases\":.*"), "}")).cases.size)
        assertTrue(abs(read.cases[0].sure - 0.3) < 1e-9)
    }

    /** Cases that are laid beside the same days lean on the same luck. Counted in full, 11 to 17 of 100 such questions came to stand. */
    @Test
    fun aHabitOfEveryOtherDayIsNotTakenForMoreThanItIs() {
        val stood = (1L..40L).sumOf { seed ->
            val planted = Planted(5000 + seed, 1200)
            val habit = planted.habit(2)
            found(known(planted, planted.noise()), listOf(case("one", Shape.MATCHED, 0)), marked(habit)).count { it.moves.isNotEmpty() }
        }
        assertTrue("$stood of 80", stood <= 3)
        // A real one is found, its size is told as it is, and it doesn't fade while it goes on.
        val planted = Planted(12, 1800)
        for (often in listOf(planted.habit(2), Array<Boolean?>(1800) { it % 14 < 7 }, Array<Boolean?>(1800) { it % 5 != 2 })) {
            val one = found(known(planted, planted.onDays(often, planted.noise(), 0, 0.6)), listOf(case("one", Shape.MATCHED, 1)), marked(often)).single()
            assertEquals(listOf(Stand.STANDS), one.moves.map { it.second })
            assertTrue("${one.middle}", one.middle!! in 0.3..0.7)
        }
    }

    /** A place of work that is found later says nothing about a day before, also where a marking asks. */
    @Test
    fun aMarkingHearsOfADaysKindWhatWasKnownThen() {
        val planted = Planted(10)
        val before = known(planted, planted.noise())
        val work = listOf(Episode(Kind.STAY, before.zones.time(first + 300, 10.0), before.zones.time(first + 300, 15.0), 1.0))
        val known = object : Known by before {
            override fun stays(role: Role) = if (role == Role.WORK) work else emptyList()
            override val kinds get() = KindOfDay.kinds(this)
        }
        var heard = emptyMap<Long, DayKind>()
        CaseBook.of(table(known), known, listOf(case("one", Shape.MATCHED, 1)), mapOf("habit" to Marking { it.kinds.also { some -> heard = some }; emptyMap() }))
        val monday = (100L..110L).map { first + it }.first { Bell.weekday(it) == 0 }
        assertEquals(listOf(DayKind.WORK, DayKind.FREE), listOf(heard[monday], known.kinds[monday]))
    }
}
