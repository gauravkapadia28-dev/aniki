package app.aniki.engine.find

import app.aniki.engine.Case
import app.aniki.engine.DayKind
import app.aniki.engine.Known
import app.aniki.engine.Planted
import app.aniki.engine.Shape
import app.aniki.engine.Side
import app.aniki.engine.six.Marking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** Questions about cases share the limit of the links (E13). */
class PoolTest {
    private val first = 19_000L
    private val people = 40

    private fun clean(y: DoubleArray) = clean(y.indices.filter { !y[it].isNaN() }.map { Triple(first + it, y[it], "phone") }, first, y.size).values

    private class Person(val table: Table, val known: Known, val links: List<Question>, val cases: List<Case>, val markings: Map<String, Marking>) {
        fun found(more: List<Case> = emptyList()) =
            Findings.of(table, Side.ALONE, null, links, emptyList(), emptyList(), null, cases = CaseBook.of(table, known, cases + more, markings))
    }

    /** Thirty links between twelve numbers, and thirty questions about ten habits, some of which come every other day. [r] binds one link. */
    private fun person(seed: Long, r: Double = 0.0, size: Int = 730): Person {
        val planted = Planted(seed, size)
        val raw = List(12) { planted.sticky() }.toMutableList()
        val loud = sqrt(1 / (1 - 0.3 * 0.3))
        raw[1] = planted.after(DoubleArray(size) { raw[0][it] / loud }, planted.noise().map { it * sqrt(1 - r * r) }.toDoubleArray(), 1, r)
        val names = raw.indices.map { "m$it" }
        val gaps = raw.map { planted.gaps(it, 0.08) }
        val habits = (0 until 10).associate { "h$it" to planted.habit(listOf(2, 2, 3, 3, 4, 5, 6, 8, 10, 14)[it]) }
        fun open(y: DoubleArray) = y.copyOf(size + 1).also { it[size] = Double.NaN }
        val table = Table(first, first + size, names.zip(gaps.map(::open)).toMap(), names.zip(gaps.map { open(clean(it)) }).toMap(), emptyMap(), emptyMap(), names.associateWith { it }, names.toSet())
        val known = object : Known by planted.known(emptyMap(), first) {
            override val kinds = (0..size).associate { first + it to if (Bell.weekday(first + it) < 5) DayKind.WORK else DayKind.FREE }
        }
        val links = (0 until 30).map { Question("m${it % 12}", "m${(it + 1 + it / 12) % 12}", if (it < 12) 1 else 0, if (it % 2 == 0) 1 else -1, "made up") }
        val cases = (0 until 30).map {
            val shape = if (it < 20) Shape.MATCHED else if (it < 25) Shape.AFTER else Shape.BEFORE
            val (begin, end) = when (shape) { Shape.MATCHED -> null to null; Shape.AFTER -> 1 to 2; Shape.BEFORE -> 3 to 1 }
            Case("c$it", "c$it", shape, "h${it % 10}", "m${it % 12}", if (shape == Shape.MATCHED) it / 10 else 0, begin, end, if (it % 2 == 0) 1 else -1, "a habit", emptyList(), null, "made up", false)
        }
        return Person(table, known, links, cases, habits.mapValues { (_, yes) -> Marking { _ -> yes.indices.associate { first + it to yes[it]!! } } })
    }

    private fun Found.stood() = links.filter { l -> l.moves.any { it.second == Stand.STANDS } }.map { it.id } + cases.filter { c -> c.moves.any { it.second == Stand.STANDS } }.map { it.id }

    @Test
    fun withNothingHiddenHardlyAnybodyHasAFinding() {
        val some = (1L..people).map { person(it).found().also { f -> assertEquals(60, f.asked) }.stood() }
        println("with nothing hidden: $some")
        assertTrue("$some", some.count { it.isNotEmpty() } <= 2)
    }

    @Test
    fun aHiddenLinkIsFoundAmongThem() {
        val some = (1L..people).map { person(1000 + it, 0.4).found().stood() }
        println("with one hidden: $some")
        assertTrue("$some", some.count { "m0>m1>1" in it } >= 34)
    }

    @Test
    fun aCaseWithoutItsMeasureIsAskedAllTheSame() {
        val one = person(1)
        val case = Case("more", "more", Shape.AFTER, "h9", "height", 0, 1, 2, 1, "a habit", emptyList(), null, "made up", false)
        assertEquals(one.found().asked + 1, one.found(listOf(case)).asked)
        assertEquals(one.found().cases.size, one.found(listOf(case)).cases.size)
    }

    /** What is sure enough by itself has to be surer among many. Once it stood, it follows the rules of a link. */
    @Test
    fun manyQuestionsHoldTheFirstAnswerBack() {
        val one = person(1)
        fun of(asked: Int, scores: Map<Int, Double>) = Findings.of(
            one.table, Side.ALONE, null, emptyList(), emptyList(), emptyList(), null,
            cases = (0 until asked).map { CaseAsked(one.cases[0], "c$it", 1, if (it == 0) scores.mapValues { (_, score) -> Scored(score) } else null) },
        )
        val some = (0 until 9).associate { 10 * it to 1.5 }
        val (alone, among) = listOf(of(1, some), of(60, some))
        assertEquals(listOf(1, 60), listOf(alone.asked, among.asked))
        assertTrue("${alone.cases.single().sure}", alone.cases.single().let { it.state == Stand.STANDS && it.sure == among.cases.single().sure })
        assertEquals(emptyList<Pair<Long, Stand>>(), among.cases.single().moves)
        val more = (0 until 16).associate { 10 * it to 1.5 } + (16 until 40).associate { 10 * it to -1.5 } + (40 until 60).associate { 10 * it to 1.5 }
        assertEquals(listOf(Stand.STANDS, Stand.FADED, Stand.STANDS), of(60, more).cases.single().moves.map { it.second })
    }

    /** Links hold cases back, and cases hold links back. */
    @Test
    fun linksAndCasesHoldEachOtherBack() {
        val one = person(3, 0.25)
        val some = (0 until 9).associate { 10 * it to Scored(1.5) }
        fun of(links: List<Question>, cases: Int) = Findings.of(
            one.table, Side.ALONE, null, links, emptyList(), emptyList(), null,
            cases = (0 until cases).map { CaseAsked(one.cases[0], "c$it", 1, if (it == 0) some else emptyMap()) },
        )
        assertEquals(listOf("c0"), of(emptyList(), 1).stood())
        assertEquals(emptyList<String>(), of(one.links.filter { it.x != "m0" }, 1).stood())
        val link = one.links.first()
        fun since(cases: Int) = of(listOf(link), cases).links.single().moves.firstOrNull()?.first ?: Long.MAX_VALUE
        assertTrue("${since(0)} and ${since(200)}", since(0) < since(200))
    }
}
