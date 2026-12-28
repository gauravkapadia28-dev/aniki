package app.aniki.engine.register

import app.aniki.engine.Computations
import app.aniki.engine.Day
import app.aniki.engine.Episode
import app.aniki.engine.Figure
import app.aniki.engine.Invented
import app.aniki.engine.Invented.Said
import app.aniki.engine.Kept
import app.aniki.engine.Kind
import app.aniki.engine.Known
import app.aniki.engine.NotYet
import app.aniki.engine.Register
import app.aniki.engine.Role
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.engine.Statement
import app.aniki.engine.Work
import app.aniki.engine.Zones
import app.aniki.engine.figures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import java.util.TreeMap

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR
private const val FIRST = 20_000L

/** The chapter `mind.json` on people whose habits are known. */
class MindTest {
    private val methods = Register.own.methods.filter { it.chapter == "mind" }

    /** Those that read what was entered in Guna, and so have nothing to say without it. */
    private val fromGuna = methods.filter { m -> m.reads.flatten().any { name -> Register.own.measure(name)?.ways?.all { it.entered } == true } }
    private val device = methods - fromGuna.toSet()

    /** Works on made up figures, one a day, and on made up episodes. */
    private fun says(id: String, values: List<Double?>, episodes: List<Episode> = emptyList(), way: String = "watch"): Map<String, Any?> {
        val method = checkNotNull(Register.own.method(id))
        val known = object : Known {
            override val days = values.indices.map { Day(FIRST + it, (FIRST + it) * DAY, (FIRST + it + 1) * DAY, true) }
            override val zones = Zones(TreeMap(mapOf(0L to 0)))
            override fun figures(measure: String) = emptyList<Figure>()
            override fun episodes(kind: Kind) = episodes.filter { it.kind == kind }
            override fun stays(role: Role) = emptyList<Episode>()
        }
        val some = figures(values, way, FIRST).filter { it.valid }
        return Computations.all.getValue(method.compute).of(Work(method, method.reads.map { some }, known))
    }

    private fun yes(id: String) = Register.own.method(id)!!.with["yes"]
    private fun no(id: String) = Register.own.method(id)!!.with["no"]

    /** Days in which being done depends on the day before. */
    private fun chain(r: Random, days: Int, afterDone: Double, afterMiss: Double): List<Double?> {
        var done = r.nextBoolean()
        return List(days) { (if (done) 0.5 else 0.0).also { done = r.nextDouble() < if (done) afterDone else afterMiss } }
    }

    @Test
    fun allRunAndAgreeWithTheLife() {
        for (habit in listOf(Invented.Habit.OFFICE, Invented.Habit.STUDENT)) {
            val one = Invented(881, 110, habit)
            val nights = one.sleeps.filter { it.length > 3 * HOUR }
            // Every other day at the same hour, and sometimes a day later.
            val trained = nights.filterIndexed { i, _ -> i % 5 == 0 || i % 5 == 2 }.map { it.to + 9 * HOUR }
            val kept = Kept.of(one, one.with(*trained.map { Said("health.exercise", it, it + HOUR, "app" to "com.example.watch", "type" to 70, key = "t$it") }.toTypedArray()))
            for (m in fromGuna) assertEquals("$habit, ${m.id}", Standing.LACKS, kept.result(m.id).standing)
            for (m in device) kept.result(m.id).let { r ->
                assertEquals("$habit, ${m.id}: ${r.trouble}, ${r.more}", Standing.RUNS, r.standing)
            }
            val waits = nights.mapNotNull { n -> one.sessions.filter { it.to > n.to }.minByOrNull { it.from }?.let { maxOf(0, it.from - n.to) / MIN.toDouble() } }.sorted()
            assertEquals("$habit", waits[waits.size / 2], kept.result("first_look").says["usual_minutes"] as Double, 5.0)
            assertEquals("$habit", yes("first_look"), kept.result("first_look").says["says"])
            assertEquals("$habit", 100.0 * one.sessions.count { it.length < 30_000 } / one.sessions.size, (kept.result("brief_checks").says["brief_in_100"] as Int).toDouble(), 6.0)
            assertEquals("$habit", no("brief_checks"), kept.result("brief_checks").says["says"])
            assertEquals("$habit", yes("workout_gap"), kept.result("workout_gap").says["says"])
        }
    }

    /** Without the watch nobody knows when somebody woke, but by the phone itself. That mustn't be taken for an answer. */
    @Test
    fun aSourceIsTakenOut() {
        val one = Invented(882, 70)
        val phone = Kept.of(one, one.without("health.*"))
        assertEquals(Standing.WAITS, phone.result("first_look").standing)
        for (id in listOf("workout_gap", "workout_part")) assertEquals(id, Standing.LACKS, phone.result(id).standing)
        assertEquals(Standing.RUNS, phone.result("walk_days").standing)
        val none = Kept.of(one, one.without("health.*", "phone.*"))
        for (m in methods) for (side in Side.entries) assertTrue(m.id, none.result(m.id, side).let { it.standing == Standing.LACKS && it.says.isEmpty() })
        // The statement itself says what is left of it.
        val without = Statement.of(Kept.of(one).result("first_look"))!!.without.associateBy { it.source }
        assertNotNull("${without.keys}", without["health"])
        assertEquals(null, without.getValue("health").sure)
    }

    @Test
    fun afterAMiss() {
        val r = Random(1)
        assertEquals(yes("walk_return"), says("walk_return", chain(r, 300, 0.6, 0.85))["says"])
        assertEquals(no("walk_return"), says("walk_return", chain(r, 300, 0.9, 0.15))["says"])
        // A day that nobody saw is no miss, and the day after it isn't one after a miss.
        val gappy = List(200) { listOf(0.5, null, 0.5, 0.0, 0.5)[it % 5] }
        assertEquals(40, says("walk_return", gappy)["days"])
        try {
            says("walk_return", List(100) { if (it % 10 == 0) 0.0 else 0.5 })
            throw AssertionError("ten misses aren't enough")
        } catch (e: NotYet) {
            assertEquals("the wait is in days, not in misses", 180.0, e.days.toDouble(), 25.0)
        }
    }

    @Test
    fun betweenWorkouts() {
        fun every(n: Int, days: Int) = List(days) { if (it % n == 0) 1.0 else 0.0 }
        assertEquals(yes("workout_gap"), says("workout_gap", every(3, 120))["says"])
        assertEquals(no("workout_gap"), says("workout_gap", every(5, 200))["says"])
        val before = says("workout_gap", every(3, 121))["days"] as Int
        assertEquals("a short pause doesn't count yet", before, says("workout_gap", every(3, 121) + List(3) { 0.0 })["days"])
        assertEquals("a long one counts at once", before + 1, says("workout_gap", every(3, 121) + List(4) { 0.0 })["days"])
    }

    @Test
    fun theirTimeOfDay() {
        val r = Random(2)
        fun at(hour: (Int) -> Double) = List(60) { i -> ((FIRST + i) * DAY + (hour(i) * HOUR).toLong()).let { Episode(Kind.WORKOUT, it, it + HOUR, 1.0) } }
        val days = List(60) { 1.0 }
        assertEquals("When you work out, it is mostly in the evening", says("workout_part", days, at { if (it % 4 == 0) 10.0 else 18.5 })["says"])
        assertEquals("When you work out, it is mostly in the early morning", says("workout_part", days, at { 6.0 + r.nextDouble() })["says"])
        assertEquals("after midnight is still the evening", "When you work out, it is mostly in the evening", says("workout_part", days, at { 1.0 })["says"])
        assertEquals(no("workout_part"), says("workout_part", days, at { listOf(6.0, 10.0, 14.0, 20.0)[it % 4] })["says"])
    }

    @Test
    fun briefOnes() {
        fun day(brief: Int) = (0 until 60).flatMap { d -> (0 until 10).map { n -> ((FIRST + d) * DAY + (n + 8) * HOUR).let { Episode(Kind.SESSION, it, it + if (n < brief) 10_000 else 5 * MIN, 1.0) } } }
        assertEquals(yes("brief_checks"), says("brief_checks", List(60) { 3.0 }, day(7))["says"])
        assertEquals(no("brief_checks"), says("brief_checks", List(60) { 3.0 }, day(3))["says"])
        assertEquals(70, says("brief_checks", List(60) { 3.0 }, day(7))["brief_in_100"])
    }

    /** What the days of the week or a high share alone bring about is no run. */
    @Test
    fun runsAreMoreThanChance() {
        val r = Random(3)
        fun side(values: List<Double?>) = says("walk_runs", values)["in_words"]
        val words = Register.own.method("walk_runs")!!.with["words"] as Map<*, *>
        val tries = 600
        for ((name, one) in mapOf<String, () -> List<Double?>>(
            "even" to { List(84) { if (r.nextDouble() < 0.6) 0.5 else 0.0 } },
            "the week" to { List(84) { if (r.nextDouble() < if (it % 7 < 5) 0.85 else 0.2) 0.5 else 0.0 } },
            "with gaps" to { List(84) { if (r.nextDouble() < 0.15) null else if (r.nextDouble() < 0.5) 0.5 else 0.0 } },
        )) {
            val told = List(tries) { side(one()) }
            val wrong = told.count { it == words["runs"] || it == words["turns"] } / tries.toDouble()
            println("$name: $wrong")
            assertTrue("$name: $wrong", wrong < 0.075)
            // Nor does it lean to one side, as the plain comparison does.
            assertEquals(name, told.count { it == words["runs"] } / tries.toDouble(), told.count { it == words["turns"] } / tries.toDouble(), 0.03)
        }
        val found = List(200) { side(chain(r, 84, 0.8, 0.3)) }.count { it == words["runs"] }
        println("found $found of 200")
        assertTrue("$found", found > 160)
        assertEquals(words["few"], side(List(84) { 0.5 }))
    }

    /** What says "80% sure" of the days in question is right 80 times in 100. */
    @Test
    fun itIsRightAsOftenAsItSays() {
        val r = Random(4)
        fun kept(id: String, many: Int, one: (Int) -> Pair<List<Double?>, List<Episode>>, holds: (List<Double?>, List<Episode>, Map<String, Any?>) -> Double?) {
            val all = (0 until many).mapNotNull {
                val (values, episodes) = one(it)
                val now = 60 + r.nextInt(200)
                val says = try { says(id, values.take(now), episodes) } catch (e: NotYet) { return@mapNotNull null }
                holds(values, episodes, says + ("now" to now))?.let { right -> says["sure"] as Double to right }
            }
            for (from in listOf(0.5, 0.6, 0.7, 0.8, 0.9)) all.filter { it.first >= from && it.first < from + 0.1 }.let { s -> println("$id from $from: says ${s.map { it.first }.average()}, is ${s.map { it.second }.average()}, ${s.size}") }
            val some = all.filter { it.first in 0.7..0.9 }
            assertTrue("$id ${some.size}", some.size > 200)
            assertEquals(id, some.map { it.first }.average(), some.map { it.second }.average(), 0.05)
        }
        fun verdict(yes: List<Boolean>, says: Boolean): Double? = yes.takeIf { it.isNotEmpty() }?.let { val twice = it.count { x -> x } * 2; if (twice == it.size) 0.5 else if (twice > it.size == says) 1.0 else 0.0 }

        // The chance after a miss is that of people of all kinds: with a week ahead, those in the middle never truly have a sure one.
        kept("walk_return", 1500, { chain(r, 600, 0.3 + 0.6 * r.nextDouble(), 0.1 + 0.8 * r.nextDouble()) to emptyList() }) { values, _, says ->
            val now = says["now"] as Int
            verdict((now until now + 7).filter { values[it - 1] == 0.0 }.map { values[it] == 0.5 }, says["says"] == yes("walk_return"))
        }
        kept("workout_part", 5000, {
            val weights = List(4) { 0.1 + r.nextDouble().let { x -> x * x * x } }
            val parts = List(400) { var x = r.nextDouble() * weights.sum(); weights.indexOfFirst { w -> x -= w; x < 0 }.coerceAtLeast(0) }
            List(400) { 1.0 } to parts.mapIndexed { i, p -> ((FIRST + i) * DAY + listOf(6, 10, 14, 20)[p] * HOUR).let { Episode(Kind.WORKOUT, it, it + HOUR, 1.0) } }
        }) { _, episodes, says ->
            val (past, later) = episodes.partition { it.from < (FIRST + says["now"] as Int) * DAY }
            val hours = later.map { (it.from % DAY / HOUR).toInt() }.take(7)
            val names = mapOf("early morning" to 6, "late morning" to 10, "afternoon" to 14, "evening" to 20)
            val meant = names.entries.firstOrNull { "${says["says"]}".endsWith("the ${it.key}") }?.value
            if (meant != null) verdict(hours.map { it == meant }, true) else {
                // "No" is scored as the app scores it: by the part that was the most common before, not by whichever leads the week to come.
                val usual = past.takeLast(90).groupingBy { (it.from % DAY / HOUR).toInt() }.eachCount().maxBy { it.value }.key
                verdict(hours.map { it == usual }, false)
            }
        }
    }
}
