package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** How often the search is right and wrong, on invented people whose links are known. */
class FindingsTest {
    private val first = 20003L

    /** A count may differ by one, because the last digit of a number can differ between two computers. */
    private fun near(known: Int, count: Int) = assertTrue("$count, known is $known", abs(count - known) <= 1)

    private data class Link(val x: String, val y: String, val lag: Int, val sign: Int)

    private fun name(n: Int): String = "m%02d".format(n)

    private val trueLinks: Set<Link> =
        (0 until 10).map { i -> Link(name(4 * i), name(4 * i + 1), 1, 1) }.toSet()

    private val twentyQuestions: List<Link> = (0 until 20).map { i ->
        Link(name((2 * i + 2) % 40), name((2 * i + 5) % 40), i % 2, if (i % 3 == 0) -1 else 1)
    }

    private val mixedQuestions: List<Link> =
        (0 until 10).map { i -> Link(name(4 * i), name(4 * i + 1), 1, 1) } + twentyQuestions.take(10)

    private fun cleaned(raw: Map<String, DoubleArray>): Map<String, DoubleArray> =
        raw.mapValues { (_, values) ->
            val days = values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], "phone") }
            clean(days, first, values.size).values
        }

    private fun ownFamily(series: Map<String, DoubleArray>): Map<String, String> =
        series.keys.sorted().associateWith { it }

    private fun stoodAtSomeTime(course: Course): Boolean =
        course.moves.any { it.to == Stand.STANDS }

    private class Stood(val right: Int, val wrong: Int)

    /** Ten people with ten links each: how many of these stood at some time, and how many others did. */
    private fun hidden(r: Double): Stood {
        var right = 0
        var wrong = 0
        for (seed in 1L..10L) {
            val series = cleaned(Small.person(seed, r))
            for (one in search(series, first, ownFamily(series), emptySet())) {
                val course = follow(series.getValue(one.x), series.getValue(one.y), one.lag, one.sign, one.at + 1)
                if (!stoodAtSomeTime(course)) continue
                if (Link(one.x, one.y, one.lag, one.sign) in trueLinks) right += 1 else wrong += 1
            }
        }
        return Stood(right, wrong)
    }

    @Test
    fun tenHiddenLinksStand() {
        val out = hidden(0.3)
        near(98, out.right)
        near(1, out.wrong)
        assertTrue(out.right >= 90)
        assertTrue(out.wrong <= 2)
    }

    @Test
    fun strongLinksStand() {
        val out = hidden(0.5)
        near(100, out.right)
        near(1, out.wrong)
        assertTrue(out.right >= 99)
        assertTrue(out.wrong <= 2)
    }

    @Test
    fun nothingHiddenGivesNoFinding() {
        val out = hidden(0.0)
        assertEquals(0, out.right + out.wrong)
    }

    @Test
    fun linksThatEndFade() {
        var stood = 0
        var faded = 0
        for (seed in 1L..100L) {
            val (x, y) = Small.two(seed, 910) { if (it < 545) 0.3 else 0.0 }
            val moves = follow(x, y, 1, 1, 0).moves
            if (moves.lastOrNull { it.at < 545 }?.to != Stand.STANDS) continue
            stood += 1
            if (moves.last().to == Stand.FADED) faded += 1
        }
        near(99, stood)
        near(stood, faded)
        assertTrue(faded >= 0.9 * stood)
    }

    /** On which share of the days from 720 on a link stood: of the days that had it, and of the others. */
    private fun standing(withKinds: Boolean): Pair<Double, Double> {
        val kinds = IntArray(1440) { it / 180 % 2 }
        val stood = IntArray(2)
        for (seed in 1L..20L) {
            val (x, y) = Small.two(seed, 1440) { if (kinds[it] == 1) 0.35 else 0.0 }
            val moves = follow(x, y, 1, 1, 0, if (withKinds) kinds else null).moves
            for (t in 720 until 1440) if (moves.lastOrNull { it.at <= t }?.to == Stand.STANDS) stood[kinds[t]] += 1
        }
        return stood[1] / 7200.0 to stood[0] / 7200.0
    }

    @Test
    fun linksThatReturnFollowTheKinds() {
        val (on, off) = standing(withKinds = true)
        assertEquals(1.0, on, 0.0005)
        assertEquals(0.0004, off, 0.0005)
        assertTrue(on >= 0.95)
        assertTrue(off <= 0.05)

        val (plainOn, plainOff) = standing(withKinds = false)
        assertEquals(0.675, plainOn, 0.001)
        assertEquals(0.748, plainOff, 0.001)
    }

    @Test
    fun emptyQuestionsByThemselvesRarelyStand() {
        var stood = 0
        for (seed in 1L..200L) {
            val (x, y) = Small.two(seed, 730) { 0.0 }
            if (stoodAtSomeTime(follow(x, y, 1, 1, 0))) stood += 1
        }
        near(4, stood)
        assertTrue(stood <= 6)
    }

    private fun trailsFor(series: Map<String, DoubleArray>, asks: List<Link>) =
        asks.map { q -> Trail(series.getValue(q.x), series.getValue(q.y), q.lag, q.sign, 0) }

    @Test
    fun twentyQuestionsWithNothingHiddenDontStandUnderTheSharedLimit() {
        var peopleWithShared = 0
        var peopleWithOneByOne = 0
        for (seed in 1L..40L) {
            val series = cleaned(Small.person(seed, 0.0))
            val trails = trailsFor(series, twentyQuestions)
            followAll(trails, 730, 0)
            if (trails.any { stoodAtSomeTime(it.course) }) peopleWithShared += 1
            val oneByOne = twentyQuestions.any { q ->
                stoodAtSomeTime(follow(series.getValue(q.x), series.getValue(q.y), q.lag, q.sign, 0))
            }
            if (oneByOne) peopleWithOneByOne += 1
        }
        near(0, peopleWithShared)
        near(12, peopleWithOneByOne)
        assertTrue(peopleWithShared <= 2)
    }

    @Test
    fun twentyQuestionsWithTenTrueOnesStand() {
        var trueStood = 0
        var peopleWithFalse = 0
        for (seed in 1L..10L) {
            val series = cleaned(Small.person(seed, 0.3))
            val trails = trailsFor(series, mixedQuestions)
            followAll(trails, 730, 0)
            for (i in 0 until 10) if (stoodAtSomeTime(trails[i].course)) trueStood += 1
            if (trails.drop(10).any { stoodAtSomeTime(it.course) }) peopleWithFalse += 1
        }
        near(100, trueStood)
        near(1, peopleWithFalse)
        assertTrue(trueStood >= 90)
        assertTrue(peopleWithFalse <= 2)
    }

    @Test
    fun rangesHoldTheirShareOfDays() {
        var tomorrowHit = 0
        var tomorrowAll = 0
        var laterHit = 0
        var laterAll = 0
        for (seed in 1L..6L) {
            val raw = Small.person(seed, 0.5)
            for (now in listOf(60, 200, 400, 600)) {
                val series = LinkedHashMap<String, DoubleArray>()
                val cleaners = LinkedHashMap<String, Cleaner>()
                for (i in 0 until 8) {
                    val m = name(i)
                    val values = raw.getValue(m)
                    val days = (0..now).filter { t ->
                        !values[t].isNaN() && (t != now || i in listOf(2, 4, 7))
                    }.map { t -> Triple(first + t, values[t], "phone") }
                    val cleaned = clean(days, first, now + 1)
                    series[m] = cleaned.values
                    cleaners[m] = cleaned.cleaner!!
                }
                val pushes = HashMap<String, MutableList<Push>>()
                for ((x, y) in listOf(name(0) to name(1), name(4) to name(5))) {
                    val course = follow(series.getValue(x), series.getValue(y), 1, 1, 0)
                    if (course.state == Stand.STANDS) {
                        pushes.getOrPut(y) { mutableListOf() }.add(Push(x, 1, 1, course.belief))
                    }
                }
                val out = outlook(series, cleaners, pushes, first + now, Draws(seed))
                for (i in 0 until 8) {
                    val m = name(i)
                    val values = raw.getValue(m)
                    val runs = out.getValue(m)
                    for (d in 0..6) {
                        val actual = values[now + 1 + d]
                        if (actual.isNaN()) continue
                        val ordered = runs.map { it[d] }.sorted()
                        val low = Bell.part(ordered, 0.1)
                        val high = Bell.part(ordered, 0.9)
                        val hit = actual >= low && actual <= high
                        if (d == 0) {
                            tomorrowAll += 1
                            if (hit) tomorrowHit += 1
                        } else {
                            laterAll += 1
                            if (hit) laterHit += 1
                        }
                    }
                }
            }
        }
        near(137, tomorrowHit)
        assertEquals(172, tomorrowAll)
        near(888, laterHit)
        assertEquals(1056, laterAll)
        assertTrue(tomorrowHit.toDouble() / tomorrowAll in 0.75..0.85)
        assertTrue(laterHit.toDouble() / laterAll in 0.75..0.85)
    }
}
