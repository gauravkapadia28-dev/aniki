package app.aniki.engine.register

import app.aniki.engine.Figure
import app.aniki.engine.Invented
import app.aniki.engine.Invented.Said
import app.aniki.engine.Kept
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Signs
import app.aniki.engine.Standing
import app.aniki.engine.Work
import app.aniki.engine.figures
import app.aniki.engine.median
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** The chapter `illness.json` on people whose pulse rises on days that are known. */
class IllnessTest {
    private val methods = Register.own.methods.filter { it.chapter == "illness" }

    /** Somebody whose heart goes [beats] faster from noon of day [from] to noon of day [to]. The watch is always worn. */
    private fun strained(seed: Long, days: Int, from: Int, to: Int, beats: Double = 9.0, habit: Invented.Habit = Invented.Habit.OFFICE): Invented {
        val start = Invented(seed, 1, phone = false).start
        return Invented(seed, days, habit, watch = 1.0, strain = { t -> if (t >= start + from * DAY + 12 * HOUR && t < start + to * DAY + 12 * HOUR) beats else 0.0 })
    }

    /** What a watch would have written of the oxygen: less in the nights that end on [low]. */
    private fun oxygen(one: Invented, low: IntRange) = one.sleeps.filter { it.length > 3 * HOUR }.mapIndexed { i, s ->
        val day = ((s.to - one.start) / DAY).toInt()
        Said("health.oxygen_saturation", s.from + 2 * HOUR, s.from + 2 * HOUR, "app" to "com.example.watch", "percent" to (if (day in low) 90.0 else 95.0 + i % 5 * 0.3))
    }.toTypedArray()

    @Test
    fun itSeesARaisedPulseWhileItLasts() {
        for (habit in listOf(Invented.Habit.OFFICE, Invented.Habit.STUDENT)) {
            // Raised in the nights that end on days 41 to 43, and those are the last.
            val kept = Kept.of(strained(881, 44, 40, 50, habit = habit))
            val says = kept.result("pulse_raised").says
            assertEquals("$habit: $says", 3, says["nights_in_a_row"])
            assertEquals("$habit", 9.0, says["above_usual"] as Double, 2.5)
            assertTrue("$habit", "has been raised since" in "${says["in_words"]}")
            assertNull("three nights are no reason yet", says["lasts"])
        }
        val long = Kept.of(strained(882, 50, 40, 60)).result("pulse_raised").says
        assertTrue("$long", "It was that high in" in "${long["lasts"]}")
        val well = Kept.of(strained(883, 44, 100, 101)).result("pulse_raised").says
        assertEquals("$well", listOf(0, 0), listOf(well["nights_in_a_row"], well["raised_nights"]))
    }

    /** Two short spells with quiet nights between them are no long one, and a quieter night doesn't end what lasts. */
    @Test
    fun onlyNightsThatWereHighCountTowardsWhatLasts() {
        val method = methods.first { it.id == "pulse_raised" }
        fun says(vararg last: Double) = Signs.computes.getValue("raised").of(Work(method, listOf(figures(List(30) { 55.0 + it % 2 } + last.toList())), Kept(emptyList()).known(Side.WITH)))
        val apart = says(62.0, 62.0, 55.0, 55.0, 55.0, 55.0, 55.0, 62.0, 62.0)
        assertEquals("$apart", 2, apart["nights_in_a_row"])
        assertNull("$apart", apart["lasts"])
        val lasting = says(62.0, 62.0, 62.0, 62.0, 55.0, 62.0, 62.0, 62.0)
        assertEquals("$lasting", 3, lasting["nights_in_a_row"])
        assertTrue("$lasting", "7 of the last 8 nights" in "${lasting["lasts"]}")
        assertTrue("$lasting", "about 12 of 100 days" in "${lasting["in_words"]}")
    }

    /** What is found begins and ends when it did, and the days it took to be back are right to a day or two. */
    @Test
    fun itTellsHowLongItTook() {
        val says = Kept.of(strained(884, 80, 45, 55)).result("back_to_usual").says
        assertEquals("$says", 10.0, (says["days_night_pulse"] as Number).toDouble(), 2.0)
        assertTrue("$says", (says["days_steps"] as Number).toInt() < 10)
        assertTrue("not yet" in "${Kept.of(strained(885, 50, 45, 60)).result("back_to_usual").says["in_words"]}")
        assertFalse("days_night_pulse" in Kept.of(strained(886, 40, 100, 101)).result("back_to_usual").says)
    }

    /** The same on pulses that wander as they do in real people. */
    @Test
    fun theDaysItTookAreRightOnTheWhole() {
        val method = methods.first { it.id == "back_to_usual" }
        val took = (1L..200).mapNotNull { seed ->
            val r = Random(7_000 + seed)
            var drift = 0.0
            val pulse = figures(List(150) { drift = 0.5 * drift + r.nextGaussian() * 2; 56 + drift + if (it in 110..119) 10 else 0 }).map { Figure("night_pulse", it.day, it.value, it.way, 1.0, emptyMap()) }
            (Signs.computes.getValue("back").of(Work(method, listOf(pulse), Kept(emptyList()).known(Side.WITH)))["days_night_pulse"] as Int?)?.toDouble()
        }
        assertTrue("${took.size}", took.size > 190)
        assertEquals(10.0, took.median(), 1.0)
        assertTrue("$took", took.count { it in 8.0..13.0 } > took.size * 0.8)
    }

    @Test
    fun severalSignsCountMoreThanOne() {
        val one = strained(887, 50, 47, 60)
        val both = Kept.of(one, one.with(*oxygen(one, 48..60))).result("signs_together").says
        assertEquals("$both", listOf(2, 2), listOf(both["signs_seen"], both["signs_far_out"]))
        val single = Kept.of(one, one.with(*oxygen(one, IntRange.EMPTY))).result("signs_together").says
        assertEquals("$single", 1, single["signs_far_out"])
        assertEquals("one sign alone has no others to go with", Standing.LACKS, Kept.of(one).result("signs_together").standing)

        // The warmth of the skin comes as differences from a level of the watch's own, and breathing once a night.
        val warm = one.sleeps.filter { it.length > 3 * HOUR }.flatMapIndexed { i, s ->
            val more = if ((s.to - one.start) / DAY in 48..60) 1 else 0
            listOf(
                Said("health.skin_temperature", s.from, s.to, "app" to "com.example.watch", "baseline_c" to 34.0, "samples" to (0..5).map { listOf(it * HOUR, i % 5 * 0.1 - 0.2 + more) }),
                Said("health.respiratory_rate", s.from + 2 * HOUR, s.from + 2 * HOUR, "app" to "com.example.watch", "per_minute" to 15 + i % 4 * 0.2 + more * 3),
            )
        }.toTypedArray()
        val three = Kept.of(one, one.with(*warm)).result("signs_together").says
        assertEquals("$three", listOf(3, 3), listOf(three["signs_seen"], three["signs_far_out"]))
        assertTrue("$three", "the warmth of your skin" in "${three["in_words"]}")
    }

    /** A week counts only when short nights don't explain it. */
    @Test
    fun weeksWithAHigherPulse() {
        val says = Kept.of(strained(888, 128, 100, 126)).result("weeks_above_usual").says
        assertTrue("$says", "short nights don't explain it" in "${says["in_words"]}")
        assertTrue("$says", (says["such_weeks"] as Number).toInt() in 2..6)

        fun work(sleep: Double): Map<String, Any?> {
            val r = Random(5)
            // Day 20,003 is a Monday.
            val pulse = figures(List(140) { 55 + r.nextGaussian() + if (it >= 133) 4 else 0 }, first = 20_003).map { Figure("night_pulse", it.day, it.value, it.way, 1.0, emptyMap()) }
            val slept = figures(List(140) { 7.5 + r.nextGaussian() / 2 + if (it >= 133) sleep else 0.0 }, first = 20_003).map { Figure("sleep_hours", it.day, it.value, it.way, 1.0, emptyMap()) }
            return Signs.computes.getValue("weeks").of(Work(methods.first { it.id == "weeks_above_usual" }, listOf(pulse, slept), Kept(emptyList()).known(Side.WITH)))
        }
        assertTrue("${work(0.0)}", "don't explain it" in "${work(0.0)["in_words"]}")
        assertTrue("${work(-2.0)}", "can do that by itself" in "${work(-2.0)["in_words"]}")
    }

    /** Nights that wander as they do in real people seldom raise an alarm, and a rise of ten beats nearly always does. */
    @Test
    fun falseAlarmsAreRare() {
        var alarms = 0
        var nights = 0
        var found = 0
        for (seed in 1L..200) {
            val r = Random(9_000 + seed)
            var drift = 0.0
            val pulse = List(150) { drift = 0.5 * drift + r.nextGaussian() * 2; 56 + drift }
            val well = Signs.nights(figures(pulse), 4.0)
            alarms += well.count { it.raised }
            nights += well.size
            if (Signs.nights(figures(pulse.mapIndexed { i, v -> if (i in 100..105) v + 10 else v }), 4.0).subList(100, 106).any { it.raised }) found++
        }
        // In the study, 12.3 of 100 other days came with a warning.
        assertTrue("$alarms of $nights", alarms / nights.toDouble() < 0.123)
        assertTrue("$found of 200", found >= 190)
    }

    /** A gap is unknown (E20): one missing night is bridged, as in the study, and two are not. */
    @Test
    fun aGapIsNoQuietNight() {
        val calm = List<Double?>(20) { 55.0 + it % 2 }
        fun raised(vararg after: Double?) = Signs.nights(figures(calm + after).filter { it.valid }, 4.0).last().raised
        assertTrue(raised(62.0, 62.0))
        assertFalse(raised(55.0, 62.0))
        assertTrue(raised(62.0, null, 62.0))
        assertFalse(raised(62.0, null, null, 62.0))
        assertFalse("a few nights are too few to say what is usual", Signs.nights(figures(listOf(55.0, 55.0, 62.0, 62.0)), 4.0).any { it.raised })
    }

    /** A new level that stays, as from training or a new watch, becomes usual. */
    @Test
    fun aNewLevelBecomesUsual() {
        val nights = Signs.nights(figures(List(200) { if (it < 100) 55.0 else 62.0 }), 4.0)
        assertTrue(nights[110].raised)
        assertFalse(nights[150].raised)
        assertEquals(1, Signs.spells(nights).size)
    }

    @Test
    fun aSourceIsTakenOut() {
        val one = strained(889, 110, 60, 66)
        val kept = Kept.of(one, one.without("health.*"))
        for (m in methods) for (side in Side.entries) assertTrue(m.id, kept.result(m.id, side).let { it.standing == Standing.LACKS && it.says.isEmpty() })
        val whole = Kept.of(one, one.with(*oxygen(one, IntRange.EMPTY)))
        // Every sign that an entry names is a measure, or it would be passed over without a word.
        for (m in methods) for (sign in (m.with["signs"] as? Map<*, *>).orEmpty().keys) assertTrue("$sign", Register.own.measure("$sign") != null)
        for (m in methods) assertEquals("${m.id}: ${whole.result(m.id).trouble}", Standing.RUNS, whole.result(m.id).standing)
        assertEquals(Standing.WAITS, Kept.of(Invented(890, 8)).result("pulse_raised").standing)
    }

    /** P3: no chapter names an illness, not even in the name of a study or a journal. */
    @Test
    fun noIllnessIsNamed() {
        val words = listOf(
            "covid", "corona", "sars", "influenza", "flu\\b", "fever", "infect", "a cold\\b", "virus", "pneumon", "diseas", "syndrome", "hypertens", "stroke", "ischemi", "obes", "diabet", "cancer",
            "ap(o)?nea", "arrhythm", "fibrillat", "depress", "anxiet", "bipolar", "schizo", "insomnia", "dementia", "asthma",
        )
        for (chapter in Register.own.methods.map { it.chapter }.toSet()) {
            val file = Register::class.java.getResource("/register/$chapter.json")!!.readText()
            for (word in words) assertFalse("$chapter: $word", Regex(word, RegexOption.IGNORE_CASE).containsMatchIn(file))
        }
    }
}
