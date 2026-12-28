package app.aniki.engine.register

import app.aniki.core.Json
import app.aniki.engine.Figure
import app.aniki.engine.Heart
import app.aniki.engine.Invented
import app.aniki.engine.Invented.Said
import app.aniki.engine.Kept
import app.aniki.engine.Known
import app.aniki.engine.NotYet
import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.engine.Statement
import app.aniki.engine.Statements
import app.aniki.engine.Work
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt

private const val HOUR = 3_600_000L

/** The chapter `heart.json`, on people whose lives are known and on nights out of thin air. */
class HeartTest {
    private val methods = Register.own.methods.filter { it.chapter == "heart" }
    private val nobody = Kept(emptyList()).known(Side.WITH)

    private fun method(id: String) = Register.own.method(id)!!
    private fun figures(measure: String, values: List<Double?>, way: String = "watch", first: Long = 20_000) =
        values.mapIndexed { i, v -> Figure(measure, first + i, v, way.takeIf { v != null }, if (v == null) 0.0 else 1.0, emptyMap()) }

    private fun says(id: String, vararg values: List<Double?>, known: Known = nobody): Map<String, Any?> {
        val m = method(id)
        return Heart.computes.getValue(m.compute).of(Work(m, values.mapIndexed { i, v -> figures(m.reads[i].first(), v).filter { it.valid } }, known))
    }

    /** Nights around [middle], of which each keeps [memory] of the one before. */
    private fun nights(r: Random, n: Int, middle: Double, spread: Double, memory: Double = 0.4): List<Double> {
        var x = r.nextGaussian()
        return List(n) { (middle + spread * x).also { x = memory * x + sqrt(1 - memory * memory) * r.nextGaussian() } }
    }

    // On whole lives

    /** What a watch and a cuff would have written beside the rest. */
    private fun body(one: Invented): Array<Said> {
        val r = Random(3)
        fun at(t: Long, stream: String, vararg fields: Pair<String, Any?>) = Said(stream, t, t, "app" to "com.example.watch", *fields)
        return one.sleeps.filter { it.length > 3 * HOUR && it.to < one.end }.flatMap { s ->
            val t = s.from + 2 * HOUR
            listOf(
                at(t, "health.heart_rate_variability", "rmssd_ms" to 45 + 6 * r.nextGaussian()), at(t, "health.respiratory_rate", "per_minute" to 14 + 0.5 * r.nextGaussian()),
                at(t, "health.oxygen_saturation", "percent" to 95.0), at(t + HOUR, "health.oxygen_saturation", "percent" to 90.0),
                at(s.to + HOUR / 2, "health.blood_pressure", "systolic_mmhg" to 121.0, "diastolic_mmhg" to 87.0), at(s.to + HOUR / 2, "health.resting_heart_rate", "bpm" to 55),
                Said("samsung.shealth.stress", s.to + HOUR, s.to + 2 * HOUR, "columns" to mapOf("score" to "31.0")),
            )
        }.toTypedArray()
    }

    @Test
    fun allRunAndAgreeWithTheLife() {
        listOf(Invented.Habit.OFFICE, Invented.Habit.SHIFTS).parallelStream().forEach { habit ->
            val one = Invented(881, 112, habit)
            val kept = Kept.of(one, one.with(*body(one)))
            for (m in methods) for (side in Side.entries) kept.result(m.id, side).let { r ->
                val waits = m.id == "pulse_year"
                assertEquals("$habit, ${m.id}: ${r.trouble}", if (waits) Standing.WAITS else Standing.RUNS, r.standing)
                assertFalse("$habit, ${m.id}: ${r.says["in_words"]}", "{" in "${r.says["in_words"]}")
            }
            fun number(id: String, name: String) = (kept.result(id).says[name] as Number).toDouble()
            // Asleep 54 and awake 76, which is a fall by 29 in 100.
            assertEquals("$habit", 29.0, number("pulse_falls", "usual_fall"), 3.0)
            assertEquals("On most nights your pulse falls by more than a tenth", kept.result("pulse_falls").says["says"])
            assertEquals("$habit", 54.0, number("pulse_lately", "yours"), 2.0)
            assertEquals("$habit", 45.0, number("variation_lately", "yours"), 6.0)
            assertEquals("$habit", 14.0, number("breathing_against_others", "yours"), 0.4)
            assertEquals("$habit", 0.5, number("breathing_steady", "yours"), 0.2)
            assertEquals("$habit", 90.0, number("lowest_oxygen_against_others", "yours"), 1e-9)
            assertEquals("below" to null, kept.result("upper_pressure_week").says.let { it["side"] to it["lasts"] })
            assertEquals("P3: it says that it is high and how long it lay so", "above" to true, kept.result("lower_pressure_week").says.let { it["side"] to ("lay above 85" in "${it["lasts"]}") })
        }
    }

    /** With a source taken out a method waits or takes the next one. With nothing at all, every one is blank. */
    @Test
    fun aSourceIsTakenOut() {
        val one = Invented(882, 40)
        val phone = Kept.of(one, one.without("health.*"))
        val none = Kept.of(one, one.without("health.*", "phone.*"))
        for (m in methods) for (side in Side.entries) for (kept in listOf(phone, none)) assertTrue(m.id, kept.result(m.id, side).let { it.standing == Standing.LACKS && it.says.isEmpty() })
        val book = one.with(*body(one).filter { it.stream == "health.resting_heart_rate" }.toTypedArray())
        // The watch wrote its own figure, but no single heartbeats.
        val figure = Kept.of(one, object : app.aniki.engine.Book by book {
            override fun read(stream: String, from: Long, to: Long) = if (stream == "health.heart_rate") emptyList() else book.read(stream, from, to)
        })
        assertEquals(setOf("resting_pulse"), figure.result("pulse_lately").used.keys)
    }

    /** Samsung's export has a row for each night, under names of its own. */
    @Test
    fun theExportStandsIn() {
        val one = Invented(883, 40)
        val rows = one.read("health.sleep", one.start, one.end).map { Said("samsung.health.respiratory_rate", it.t0, it.t1, "columns" to mapOf("average" to "16.0")) }
        // The variation stands in a file beside its row, with a time of its own for each value.
        val beside = one.read("health.sleep", one.start, one.end).map { p ->
            Said("samsung.health.hrv", p.t0, p.t1, "detail" to mapOf("binning_data" to Json.write(listOf(40.0, 42.0, 50.0).mapIndexed { i, v -> mapOf("start_time" to p.t0 + (i + 1) * HOUR / 2, "rmssd" to v) })))
        }
        val kept = Kept.of(one, one.with(*(rows + beside).toTypedArray()))
        assertEquals(42.0, kept.result("variation_lately").says["yours"] as Double, 1e-6)
        assertEquals(setOf("export"), kept.result("strain_lately").used.getValue("night_variability").keys)
        assertEquals(16.0, kept.result("breathing_against_others").says["yours"] as Double, 1e-9)
        assertEquals(setOf("export"), kept.result("breathing_against_others").used.getValue("night_breathing").keys)
        assertTrue("nights are found", kept.result("breathing_against_others").says["days"] as Int > 28)
    }

    // On nights out of thin air

    /** A week like all the others is seldom called another one, and one that is two spreads away nearly always. */
    @Test
    fun aWeekIsCalledAnotherOnlyIfItIs() {
        val r = Random(884)
        fun share(off: Double, side: String) = (0 until 2_000).count { says("pulse_lately", nights(r, 67, 55.0, 3.0).mapIndexed { i, v -> if (i >= 60) v + off else v })["side"] == side } / 2_000.0
        val calm = share(0.0, "within")
        val (up, down) = share(6.0, "above") to share(-6.0, "below")
        println("a week like the others %.3f, two spreads up %.3f, two down %.3f".format(calm, up, down))
        assertTrue("$calm", calm > 0.88)
        assertTrue("$up $down", up > 0.9 && down > 0.9)
        assertTrue("too few nights this week", runCatching { says("pulse_lately", List(67) { if (it in 60..64) null else 55.0 + it % 3 }) }.exceptionOrNull() is NotYet)
    }

    @Test
    fun bothTogetherAreReadByTheTable() {
        val r = Random(885)
        fun side(variation: Double, pulse: Double) =
            says("strain_lately", nights(r, 67, 45.0, 4.0, 0.0).mapIndexed { i, v -> if (i >= 60) v * variation else v }, nights(r, 67, 55.0, 2.0, 0.0).mapIndexed { i, v -> if (i >= 60) v + pulse else v })["side"]
        assertEquals(listOf("up_down", "down_up", "up_up", "down_down", "within"), listOf(side(1.5, -8.0), side(0.6, 8.0), side(1.5, 8.0), side(0.6, -8.0), side(0.6, 0.0)))
    }

    /** Quer's rule: more than two spreads above the last twenty, three in a row. */
    @Test
    fun spellsAreFoundAndMeasured() {
        fun calm(i: Int) = 55.0 + listOf(-2, 1, 1, -1, 1)[i % 5]
        val ill = List(200) { i -> calm(i) + if (i in 60..65) 12 else if (i in 150..153) 9 else 0 }
        val found = says("pulse_spells", ill)
        assertEquals(listOf(20_060L to 6L, 20_150L to 4L), (found["spells"] as List<*>).map { it as List<*> }.map { it[0] to it[2] })
        assertEquals(5.0, found["usually_took"] as Double, 1e-9)
        assertTrue("before a year it isn't laid beside others: ${found["in_words"]}", found["side"] == "early" && "2 times" in "${found["in_words"]}")
        assertEquals("two nights are no spell", "none", says("pulse_spells", List(200) { calm(it) + if (it in 60..61) 12 else 0 })["side"])
        val level = says("pulse_spells", List(200) { calm(it) + if (it >= 100) 12 else 0 })
        assertEquals("what stays is a new level and no spell that ended", listOf(20_100L to null), (level["spells"] as List<*>).map { it as List<*> }.map { it[0] to it[2] })
        val long = says("pulse_spells", List(750) { i -> calm(i) + if (i % 220 in 100..104) 12 else 0 })
        assertEquals("within", long["side"])
        assertTrue("nothing to compare a spell with after a long gap", says("pulse_spells", List(260) { if (it in 60..150) null else calm(it) + if (it in 151..156) 12 else 0 })["side"] == "none")
        // Without anything behind them, such spells have to be rare.
        val r = Random(886)
        val chance = List(300) { (says("pulse_spells", nights(r, 385, 55.0, 3.0))["yours"] as Double) }.average()
        println("by chance alone %.2f spells in two years".format(chance))
        assertTrue("$chance", chance < 2)
    }

    @Test
    fun steadinessIsLaidBesideOthers() {
        val r = Random(887)
        fun side(spread: Double) = says("breathing_steady", nights(r, 60, 14.0, spread, 0.0))["side"]
        assertEquals(listOf("below", "within", "above"), listOf(side(0.15), side(0.5), side(1.5)))
    }

    /** E9: what says "80% sure" has to be right 80 times in 100, within five. */
    @Test
    fun theFallIsRightAsOftenAsItSays() {
        val r = Random(888)
        val all = List(6_000) {
            val day = nights(r, 118, 75.0, 4.0)
            // For each of them most nights lie near to a tenth, or it would be too easy.
            val fall = nights(r, 118, 10 + 2.5 * r.nextGaussian(), 5.0)
            val night = day.indices.map { i -> if (i == 0) null else day[i - 1] * (1 - fall[i] / 100) }
            val n = 40 + r.nextInt(50)
            val said = says("pulse_falls", night.take(n), day.take(n))
            val yes = said["says"] == method("pulse_falls").with["yes"]
            val came = (n until n + Statements.AHEAD).count { fall[it] > 10 }
            (said["sure"] as Double) to if (came * 2 == Statements.AHEAD) 0.5 else if (came * 2 > Statements.AHEAD == yes) 1.0 else 0.0
        }
        val eighty = all.filter { it.first in 0.75..0.85 }
        println("the fall: says %.3f, is %.3f, %d times".format(eighty.map { it.first }.average(), eighty.map { it.second }.average(), eighty.size))
        assertTrue("${eighty.size}", eighty.size > 300)
        assertEquals(eighty.map { it.first }.average(), eighty.map { it.second }.average(), 0.05)
    }

    /** The night of a date follows the waking day of the date before, also when a source is taken out. */
    @Test
    fun theFallBelongsToTheDayBefore() {
        val day = List(60) { if (it % 2 == 0) 80.0 else 60.0 }
        val night = List(60) { i -> day.getOrNull(i - 1)?.times(0.8) }
        val known = object : Known by nobody {
            override val sources = listOf("health")
            override fun without(source: String, measure: String) = figures(measure, List(60) { null })
        }
        val said = says("pulse_falls", night, day, known = known)
        assertEquals(20.0, said["usual_fall"] as Double, 1e-9)
        val statement = Statement.of(Result("pulse_falls", 1, Side.WITH, Standing.RUNS, said))!!
        assertEquals(59, statement.days)
        assertEquals("nothing is left without the watch", listOf("health" to null), statement.without.map { it.source to it.sure })
    }

    @Test
    fun thePhasesSayWhatTheyAreAbout() {
        val r = Random(889)
        val said = says("pulse_phases", List(240) { i -> 55 + (if (i / 40 % 2 == 0) 0 else 8) + 1.5 * r.nextGaussian() })
        assertEquals("Your pulse at night: there are phases that last", said["says"])
        assertTrue("${said["sure"]}", said["sure"] as Double > 0.9 && "${said["rival"]}".startsWith("Your pulse at night: "))
        assertTrue(abs((said["lasts"] as List<*>).map { it as Double }.average() - 40) < 25)
    }

    /** P3. The name of a journal is no statement, so where a number was published isn't looked at. */
    @Test
    fun noIllnessIsNamed() {
        val text = methods.joinToString(" ") { m -> listOf(m.title, m.question, m.with, m.expects, m.origin, m.yardstick?.people, m.yardstick?.stands).joinToString(" ") }.lowercase()
        for (word in listOf("disease", "illness", "hypertension", "apnea", "apnoea", "covid", "infection", "fever", "flu ", "fibrillation", "arrhythmia", "depress", "anxi")) assertFalse(word, word in text)
    }
}
