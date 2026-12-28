package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt

class RhythmsTest {
    @Test
    fun theClockGoesRound() {
        val (middle, spread) = Rhythms.clock(listOf(23.0, -1.0, 1.0, 25.0))
        assertTrue("$middle", middle < 0.01 || middle > 23.99)
        assertEquals(1.0, spread, 0.02)
        assertEquals(7.0, Rhythms.clock(List(5) { 7.0 }).first, 1e-6)
        assertEquals(0.0, Rhythms.clock(List(5) { 7.0 }).second, 1e-3)
    }

    /** Somebody on shifts wakes at all hours, somebody at home doesn't, and both are told as they are. */
    @Test
    fun itFindsWhoIsRegular() {
        for ((habit, nearest) in listOf(Invented.Habit.HOME to "regular", Invented.Habit.SHIFTS to "irregular")) for (seed in 631L..633L) {
            val one = Invented(seed, 40, habit)
            val says = Kept.of(one).result("waking_rhythm").says
            val truth = Rhythms.clock(one.sleeps.filter { it.length > 3 * 3_600_000L && it.to < one.end }.takeLast(14).map { (it.to + one.zone(it.to) * 60_000L).mod(86_400_000L) / 3_600_000.0 }).second
            println("$habit: ${says["spread"]} for $truth")
            assertEquals(truth, says["spread"] as Double, 0.35 + truth * 0.2)
            assertEquals("$habit", nearest, says["nearest"])
        }
    }

    /** Two weeks with too few nights in them are not filled up with older ones. */
    @Test
    fun aGapIsNotFilled() {
        val method = Register.own.method("waking_rhythm")!!
        val some = figures(List(20) { 7.0 } + List(10) { if (it == 9) 7.0 else null }).filter { it.valid }
        val missing = runCatching { Rhythms.computes.getValue("timing").of(Work(method, listOf(some), Kept(emptyList()).known(Side.WITH))) }.exceptionOrNull()
        assertEquals(5, (missing as NotYet).days)
    }

    private val nobody = Kept(emptyList()).known(Side.WITH)

    /** A method that asks for [compute], as an entry of the register would. */
    private fun method(compute: String, reads: String, days: Int, with: String = "{}") = """{"id":"tried_$compute","title":"T","question":"Q","reads":["$reads"],"compute":"$compute","view":"day","with":$with,"days":$days,"expects":"E","origin":"O"}"""

    private fun register(vararg methods: String): Register {
        val common = checkNotNull(javaClass.getResource("/register/common.json")).readText()
        return Register.of(mapOf("common" to common, "sleep" to """{"methods":[${methods.joinToString(",")}]}""")).also { assertEquals(emptyList<Refused>(), it.refused) }
    }

    private fun says(compute: String, days: Int, with: String, vararg values: List<Double?>): Map<String, Any?> {
        val method = checkNotNull(register(method(compute, "sleep_hours", days, with)).method("tried_$compute"))
        return Rhythms.computes.getValue(compute).of(Work(method, values.map { v -> figures(v).filter { it.valid } }, nobody))
    }

    /** Of what is called so and so sure, as much has to come true, within five in a hundred. */
    private fun holds(what: String, said: List<Pair<Double, Boolean>>) {
        for ((from, to) in listOf(0.5 to 0.7, 0.7 to 0.9, 0.9 to 1.0)) {
            val some = said.filter { it.first >= from && it.first < to }
            val sure = some.map { it.first }.average()
            val came = some.count { it.second } / some.size.toDouble()
            println("$what: ${some.size} said %.3f, came true %.3f".format(sure, came))
            assertTrue("$what has only ${some.size} between $from and $to", some.size >= 150)
            assertEquals(what, sure, came, 0.05)
        }
    }

    @Test
    fun theDayHasTheShapeThatItHad() {
        val register = register(method("day", "sleep_hours", 14, """{"kind":"sleep"}"""))
        val found = HashMap<Invented.Habit, Map<String, Any?>>()
        for ((habit, seed) in listOf(Invented.Habit.OFFICE to 641L, Invented.Habit.SHIFTS to 642L)) {
            val one = Invented(seed, 40, habit)
            val result = Kept.of(one, register = register).result("tried_day")
            assertEquals("${result.trouble}", Standing.RUNS, result.standing)
            val hours = result.says["hours"] as List<*>
            // What really was, on the dates that the four weeks are made of.
            val dates = (0 until 28).map { one.end - (it + 2) * 86_400_000L }
            for (h in 0 until 24) {
                val truth = dates.map { d -> Span(d + h * 3_600_000L, d + (h + 1) * 3_600_000L).let { hour -> one.sleeps.sumOf { it.shared(hour) } / 3_600_000.0 } }.average()
                assertEquals("$habit at $h", truth, hours[h] as Double, 0.12)
            }
            found[habit] = result.says
        }
        println(found.mapValues { it.value - "hours" })
        for (name in listOf("index", "stability", "amplitude")) assertTrue(name, found.getValue(Invented.Habit.OFFICE)[name] as Double > found.getValue(Invented.Habit.SHIFTS)[name] as Double)
    }

    /** Known answers: the same every day, and by the toss of a coin. */
    @Test
    fun theDayByHand() {
        val hour = 3_600_000L
        fun of(asleep: (Int, Int) -> Boolean): Map<String, Any?> {
            val days = (0L..30L).map { Day(it, it * 24 * hour + 7 * hour, (it + 1) * 24 * hour + 7 * hour, true) }
            val spans = (0 until 32 * 24).filter { asleep(it / 24, it % 24) }.map { Episode(Kind.CALL, it * hour, (it + 1) * hour, 1.0) }
            val known = object : Known by nobody {
                override val days = days
                override fun episodes(kind: Kind) = if (kind == Kind.CALL) spans else emptyList()
            }
            val method = checkNotNull(register(method("day", "sleep_hours", 14, """{"kind":"call"}""")).method("tried_day"))
            return Rhythms.computes.getValue("day").of(Work(method, listOf(figures(List(31) { 1.0 }, first = 0)), known))
        }
        val same = of { _, h -> h in 1..5 }
        assertEquals(100.0, same["index"] as Double, 1e-9)
        assertEquals(1.0, same["stability"] as Double, 1e-9)
        assertEquals(1.0, same["amplitude"] as Double, 1e-9)
        assertEquals(List(24) { if (it in 1..5) 1.0 else 0.0 }, same["hours"])
        val r = Random(3)
        val coin = of { _, _ -> r.nextBoolean() }
        assertEquals(0.0, coin["index"] as Double, 15.0)
        assertEquals(0.0, coin["stability"] as Double, 0.12)
        assertEquals(2.0, coin["variability"] as Double, 0.2)
        assertNull("nothing ever happened, so nothing is regular", of { _, _ -> false }["stability"])
    }

    /** Half of them have no week at all, as many people haven't. */
    @Test
    fun theWeekIsAsSureAsItShouldBe() {
        val r = Random(4_711)
        val said = (0 until 2_500).map {
            val apart = if (r.nextBoolean()) r.nextGaussian() * 0.8 else 0.0
            val pace = r.nextDouble() * 0.5
            var hold = 0.0
            val weeks = 4 + r.nextInt(9)
            val all = figures(List((weeks + 4) * 7) { i ->
                hold = pace * hold + r.nextGaussian()
                7 + hold + if (Rhythms.weekday(20_000L + i) >= 5) apart else 0.0
            }).map { it.day to it.value!! }
            val (now, next) = all.partition { it.first < 20_000 + weeks * 7 }
            val says = says("week", 28, "{}", now.map { it.second })
            fun mean(free: Boolean) = next.filter { (Rhythms.weekday(it.first) >= 5) == free }.map { it.second }.average()
            says["sure"] as Double to ((mean(true) - mean(false) > 0) == (says["apart"] as Double > 0))
        }
        holds("The week", said)
    }

    @Test
    fun theWeekOfPeople() {
        val register = register(method("week", "woke", 28, """{"clock":true}"""))
        val office = Kept.of(Invented(643, 60, Invented.Habit.OFFICE), register = register).result("tried_week").says
        println(office)
        assertTrue("${office["apart"]}", office["apart"] as Double in 1.0..2.2)
        assertTrue("${office["sure"]}", office["sure"] as Double > 0.95)
        assertTrue("${office["highest"]}", office["highest"] in setOf("Saturday", "Sunday"))
        // Around midnight nothing jumps by a day.
        val late = says("week", 28, """{"clock":true}""", List(56) { if (it % 2 == 0) 23.9 else 0.1 })
        assertEquals(0.0, late["apart"] as Double, 0.2)
    }

    @Test
    fun theYearIsAsSureAsItShouldBe() {
        val r = Random(4_716)
        val said = (0 until 1_500).map {
            val size = abs(r.nextGaussian()) * 0.25
            val top = r.nextDouble() * 365
            val pace = if (r.nextBoolean()) 0.0 else 0.6 + r.nextDouble() * 0.3
            var hold = 0.0
            val all = List(1_100) { i ->
                hold = pace * hold + r.nextGaussian()
                hold + size * cos(2 * PI * (20_000 + i - top) / 365.2425) + i * 0.0003
            }
            val says = says("year", 400, "{}", all.take(735).map { v -> v.takeIf { r.nextDouble() < 0.9 } })
            // The half of the next year around the month that was called the highest, against the other half.
            val month = java.time.Month.valueOf((says["highest"] as String).uppercase()).value
            val next = all.drop(735).mapIndexed { i, v -> java.time.LocalDate.ofEpochDay(20_735L + i) to v - i * 0.0003 }
            val along = next.sumOf { (date, v) -> v * cos(2 * PI * (date.monthValue + date.dayOfMonth / 31.0 - month - 0.5) / 12) }
            says["sure"] as Double to (along > 0)
        }
        holds("The year", said)
    }

    @Test
    fun theYearNeedsTwo() {
        assertEquals(30, (runCatching { says("year", 400, "{}", List(700) { it % 5.0 }) }.exceptionOrNull() as NotYet).days)
        val says = says("year", 400, "{}", List(800) { cos(2 * PI * (20_000 + it - 196) / 365.2425) + it / 365.2425 })
        assertEquals("July", says["highest"])
        assertEquals("January", says["lowest"])
        assertEquals(2.0, says["swing"] as Double, 0.05)
        assertEquals(1.0, says["drift"] as Double, 0.02)
    }

    /** Somebody with [kinds] of days that last [lasts] days, or with days that drift by [pace]. Returns the values and which kind each was. */
    private fun life(r: Random, days: Int, lasts: Double, apart: Double, pace: Double = 0.0): Pair<List<Double?>, List<Int>> {
        var state = r.nextInt(2)
        var hold = 0.0
        val states = ArrayList<Int>()
        return List(days) {
            if (r.nextDouble() < 1 / lasts) state = 1 - state
            states += state
            hold = pace * hold + r.nextGaussian() * kotlin.math.sqrt(1 - pace * pace)
            (hold + state * apart + if (Rhythms.weekday(20_000L + it) >= 5) 1.0 else 0.0).takeIf { r.nextDouble() < 0.93 }
        } to states
    }

    @Test
    fun phasesAreFoundAndNotMadeUp() {
        val r = Random(4_713)
        val counts = HashMap<String, Int>()
        val said = ArrayList<Pair<Double, Boolean>>()
        val now = ArrayList<Pair<Double, Boolean>>()
        val tries = 100
        for (kind in listOf("phases", "same", "drift", "kinds", "long tail")) repeat(tries) {
            val (values, states) = when (kind) {
                "phases" -> life(r, 200, 8 + r.nextInt(25).toDouble(), 2.0 + r.nextDouble())
                "same" -> life(r, 200, 1e9, 0.0)
                "drift" -> life(r, 200, 1e9, 0.0, 0.5 + r.nextDouble() * 0.45)
                // As with messages: many days with few and some with a great many, and one resembles the next.
                "long tail" -> life(r, 200, 1e9, 0.0, r.nextDouble() * 0.6).let { (some, none) -> some.map { v -> v?.let { exp(0.75 * it) } } to none }
                else -> life(r, 200, 2.0, 2.0 + r.nextDouble())
            }
            val says = says("phases", 100, "{}", values)
            val found = "phases" in says
            if (found) counts.merge(kind, 1, Int::plus)
            said += says["sure"] as Double to (("There are phases that last" == says["says"]) == (kind == "phases" && states.distinct().size > 1))
            // Which phase it is in now, on the last day that has a value.
            if (kind == "phases" && says["phases"] == 2) now += says["now_sure"] as Double to (states[values.indexOfLast { it != null }] == says["now"] as Int - 1)
        }
        println("$counts of $tries each; right ${said.count { it.second }} of ${said.size}, said ${said.map { it.first }.average()}")
        println("now: right ${now.count { it.second }} of ${now.size}, said ${now.map { it.first }.average()}")
        assertTrue("$counts", counts.getValue("phases") >= tries * 0.8)
        for (other in listOf("same", "drift", "kinds", "long tail")) assertTrue("$counts", (counts[other] ?: 0) <= tries * 0.05)
        assertEquals(now.map { it.first }.average(), now.count { it.second } / now.size.toDouble(), 0.05)
    }

    /** A week of work and a free weekend are no phases, though the nights before free days are longer and vary more. */
    @Test
    fun aWeekendIsNoPhase() {
        val told = (0 until 40).map { i ->
            val one = Invented(6_500L + i, 180, if (i % 2 == 0) Invented.Habit.OFFICE else Invented.Habit.HOME, phone = false)
            says("phases", 100, "{}", one.sleeps.filter { it.length > 3 * 3_600_000L }.map { it.length / 3_600_000.0 }.take(175))["says"]
        }
        println(told.groupingBy { it }.eachCount())
        assertTrue("$told", told.count { it == "There are phases that last" } <= 2)
    }

    /** With two measures, one of which is missing half of the time, the days still fall into the phases that there were. */
    @Test
    fun phasesOfTwoMeasures() {
        val r = Random(4_714)
        val states = List(180) { it / 30 % 2 }
        val a = states.map { 7 - it * 1.5 + r.nextGaussian() * 0.6 }
        val b = states.map { (60 + it * 8 + r.nextGaussian() * 3).takeIf { r.nextBoolean() } }
        val says = says("phases", 60, "{}", a, b)
        println(says)
        assertEquals(2, says["phases"])
        assertEquals("the shorter nights come first, and it ends in them", 1, says["now"])
        val middles = says["middles"] as List<*>
        assertEquals(5.5, (middles[0] as List<*>)[0] as Double, 0.4)
        assertEquals(60.0, (middles[1] as List<*>)[1] as Double, 2.0)
        val began = (says["began"] as List<*>).map { it as List<*> }
        val right = states.indices.count { i -> began.last { it[0] as Long <= 20_000 + i }[1] == 2 - states[i] }
        assertTrue("$right of 180 days", right >= 171)
        // The same day after day is no riddle either.
        assertEquals("Every day is like any other", says("phases", 60, "{}", List(100) { 7.0 })["says"])
    }

    /** Without the watch the phone tells the same, and without both nobody tells anything. */
    @Test
    fun aSourceIsTakenOut() {
        val one = Invented(644, 60)
        val register = register(method("day", "sleep_hours", 14, """{"kind":"sleep"}"""), method("week", "woke", 28, """{"clock":true}"""))
        val all = Kept.of(one, register = register)
        val phone = Kept.of(one, one.without("health.*"), register)
        assertEquals(all.result("tried_day").says["index"] as Double, phone.result("tried_day").says["index"] as Double, 12.0)
        assertEquals(all.result("tried_week").says["apart"] as Double, phone.result("tried_week").says["apart"] as Double, 0.5)
        val none = Kept.of(one, one.without("health.*", "phone.*"), register)
        for (id in listOf("tried_day", "tried_week")) assertEquals(Standing.LACKS, none.result(id).standing)
    }

    /** Five years are worked out in a moment (E19). */
    @Test
    fun fiveYearsAreNoTrouble() {
        val r = Random(4_715)
        val (values, _) = life(r, 1_826, 20.0, 1.0)
        val began = System.nanoTime()
        says("phases", 100, """{"over":1826}""", values, values.map { it?.plus(r.nextGaussian()) }, values.map { it?.minus(r.nextGaussian()) })
        val seconds = (System.nanoTime() - began) / 1e9
        println("phases of five years: ${(seconds * 10).roundToInt() / 10.0} s")
        assertTrue("$seconds", seconds < 20)
    }
}
