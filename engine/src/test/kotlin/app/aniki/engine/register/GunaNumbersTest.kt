package app.aniki.engine.register

import app.aniki.engine.Book
import app.aniki.engine.Chronicle
import app.aniki.engine.Invented
import app.aniki.engine.Invented.Said
import app.aniki.engine.Kept
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Standing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR
private const val MIN = 60_000L

/** V8: the rows of Guna for all chapters, each with a number for the day and its usual range. */
class GunaNumbersTest {
    /** One row of V8: the measure, the stream, the entries that a day holds and what its number is. */
    private class Row(val measure: String, val stream: String, val entries: (Int) -> List<Map<String, Any?>>, val expected: (Int) -> Double) {
        val method get() = Register.own.method(measure + "_usual")!!
    }

    private val rows = listOf(
        Row("told_meals", "guna.food", { i -> List(1 + i % 3) { mapOf("items" to listOf("bread")) } }, { i -> (1 + i % 3).toDouble() }),
        Row(
            "told_caffeine", "guna.substance",
            { i -> List(1 + i % 2) { mapOf("substance" to "caffeine") } + List(1 + i % 3) { mapOf("substance" to "alcohol") } },
            { i -> (1 + i % 2).toDouble() },
        ),
        Row(
            "told_alcohol", "guna.substance",
            { i -> List(1 + i % 2) { mapOf("substance" to "caffeine") } + List(1 + i % 3) { mapOf("substance" to "alcohol") } },
            { i -> (1 + i % 3).toDouble() },
        ),
        Row("told_exercise", "guna.exercise", { i -> listOf(mapOf("minutes" to 10 + i), mapOf("minutes" to 5)) }, { i -> 15.0 + i }),
        Row("told_stool_form", "guna.bowel", { i -> listOf(mapOf("bristol" to 2 + i % 5), mapOf("bristol" to 4 + i % 3)) }, { i -> (2 + i % 5 + 4 + i % 3) / 2.0 }),
        Row("told_heaviness", "guna.body_signs", { i -> listOf(mapOf("heaviness" to i % 4), mapOf("heaviness" to (i + 2) % 4)) }, { i -> ((i % 4) + ((i + 2) % 4)) / 2.0 }),
        Row("told_bloating", "guna.body_signs", { i -> listOf(mapOf("bloating" to 1 + i % 3), mapOf("bloating" to 2)) }, { i -> (3 + i % 3) / 2.0 }),
        Row("told_weakness", "guna.low_signs", { i -> listOf(mapOf("weakness" to i % 4), mapOf("weakness" to 3)) }, { i -> (3 + i % 4) / 2.0 }),
        Row("told_fog", "guna.low_signs", { i -> listOf(mapOf("fog" to 1), mapOf("fog" to i % 4)) }, { i -> (1 + i % 4) / 2.0 }),
        Row(
            "told_doses", "guna.medicine_dose",
            { i -> List(1 + i % 2) { mapOf("taken" to true, "amount" to 1) } + listOf(mapOf("taken" to false, "amount" to 1), mapOf("amount" to 1)) },
            { i -> (2 + i % 2).toDouble() },
        ),
        Row("told_sexual_activity", "guna.sexual_activity", { i -> List(1 + i % 2) { emptyMap<String, Any?>() } }, { i -> (1 + i % 2).toDouble() }),
        Row("told_libido", "guna.libido", { i -> listOf(mapOf("level" to 2), mapOf("level" to 2 + i % 3)) }, { i -> 2.0 + (i % 3) / 2.0 }),
        Row("told_sleep_quality", "guna.sleep", { i -> listOf(mapOf("quality" to 2 + i % 2), mapOf("quality" to 3)) }, { i -> (5 + i % 2) / 2.0 }),
        Row(
            "told_mood", "guna.mood_moment",
            { i -> listOf(mapOf("mood" to i % 7 - 3, "energy" to 1), mapOf("mood" to (i + 3) % 7 - 3, "energy" to 2)) },
            { i -> ((i % 7 - 3) + ((i + 3) % 7 - 3)) / 2.0 },
        ),
        Row(
            "told_energy", "guna.mood_moment",
            { i -> listOf(mapOf("energy" to (i + 1) % 7 - 3, "mood" to 1), mapOf("energy" to (i + 4) % 7 - 3, "mood" to 2)) },
            { i -> (((i + 1) % 7 - 3) + ((i + 4) % 7 - 3)) / 2.0 },
        ),
        Row(
            "told_phase", "guna.phase_rating",
            { i -> listOf(mapOf("phase" to i % 9 - 4), mapOf("phase" to 4 - i % 9)) },
            { i -> (4 - i % 9).toDouble() },
        ),
        Row(
            "told_racing", "guna.mind",
            { i -> listOf(mapOf("racing" to i % 4, "irritation" to 3), mapOf("racing" to (i + 1) % 4, "irritation" to 0)) },
            { i -> (i % 4 + (i + 1) % 4) / 2.0 },
        ),
        Row(
            "told_irritation", "guna.mind",
            { i -> listOf(mapOf("irritation" to (i + 1) % 4, "racing" to 3), mapOf("irritation" to 2, "racing" to 0)) },
            { i -> ((i + 1) % 4 + 2) / 2.0 },
        ),
        Row(
            "told_heavy_light", "guna.cravings",
            { i -> listOf(mapOf("heavy_light" to i % 5 - 2), mapOf("heavy_light" to (i + 1) % 5 - 2)) },
            { i -> ((i % 5 - 2) + ((i + 1) % 5 - 2)) / 2.0 },
        ),
        Row(
            "told_measures", "guna.measure_log",
            { i -> List(1 + i % 3) { mapOf("status" to "done") } + listOf(mapOf("status" to "skipped"), mapOf("status" to "planned")) },
            { i -> (1 + i % 3).toDouble() },
        ),
        Row("told_laughing", "guna.laughing", { i -> List(1 + i % 2) { emptyMap<String, Any?>() } }, { i -> (1 + i % 2).toDouble() }),
        Row("told_company", "guna.company", { i -> listOf(mapOf("minutes" to 10 + i), mapOf("minutes" to 5)) }, { i -> 15.0 + i }),
        Row("told_daylight", "guna.daylight", { i -> listOf(mapOf("minutes_outdoors" to 20 + i), mapOf("minutes_outdoors" to 10)) }, { i -> 30.0 + i }),
        Row("told_fresh_air", "guna.fresh_air", { i -> listOf(mapOf("minutes" to 5 + i % 5), mapOf("minutes" to 7)) }, { i -> 12.0 + i % 5 }),
        Row(
            "told_ac", "guna.ac_fan",
            { i -> listOf(mapOf("device" to "ac", "setting_c" to 20), mapOf("device" to "ac", "setting_c" to 20 + i % 3), mapOf("device" to "fan", "setting_c" to 99)) },
            { i -> 20.0 + (i % 3) / 2.0 },
        ),
    )

    private val kinds = listOf(
        "food", "substance", "exercise", "bowel", "body_signs", "low_signs", "medicine_dose", "sexual_activity", "libido",
        "sleep", "mood_moment", "phase_rating", "mind", "cravings", "measure_log", "laughing", "company", "daylight",
        "fresh_air", "ac_fan",
    )

    /** Kinds that feed nothing; docs/build-4.md gives their reasons. */
    private val leftOut = setOf("food_after", "effect_check", "season_mark", "stay", "hunch", "hunch_outcome", "note")

    private val one = Invented(941, 30)
    private val base = Math.floorDiv(one.start + one.zone(one.start) * MIN, DAY)

    /** Twenty days, one after the other, each with the entries that [row] holds. */
    private fun said(row: Row): List<Said> = (0 until 20).flatMap { i ->
        val t = one.start + (1 + i) * DAY + 12 * HOUR
        row.entries(i).mapIndexed { j, payload -> Said(row.stream, t, t, "precision" to "exact", "payload" to payload, key = "${row.measure}-$i-$j@1") }
    }

    private fun figures(book: Book, measure: String): Map<Long, Double?> {
        val chronicle = Chronicle(book, one.start, listOf(Register.own.measure(measure)!!))
        return (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).flatMap { chronicle.write(it, one.end).figures }.associate { it.day to it.value }
    }

    @Test
    fun everyKindIsReadOrLeftOut() {
        val streams = Register.own.measures.flatMap { m -> m.ways.mapNotNull { it.stream } }.filter { it.startsWith("guna.") }.toSet()
        for (kind in kinds) assertTrue("$kind is read by a measure", "guna.$kind" in streams)
        for (kind in leftOut) {
            assertFalse("$kind is read by a measure", "guna.$kind" in streams)
            assertTrue("$kind is no kind of the proposal", kind !in kinds)
        }
        assertEquals(kinds.map { "guna.$it" }.toSet(), streams)
    }

    @Test
    fun everyRowHasItsNumberAndABlankDay() {
        for (row in rows) {
            val values = figures(one.with(*said(row).toTypedArray()), row.measure)
            for (i in 0 until 20) assertEquals("${row.measure}, day $i", row.expected(i), values.getValue(base + 1 + i)!!, 1e-9)
            assertNull("${row.measure}: a day without an entry is blank", values[base + 21])
            assertNull("${row.measure}: and so is the day before", values[base])
        }
    }

    @Test
    fun theVersionAloneHasNothingOfWhatWasEntered() {
        val kept = Kept.of(one, one.with(*rows.flatMap(::said).toTypedArray()))
        for (row in rows) {
            val method = row.method
            val alone = kept.result(method.id, Side.ALONE)
            assertEquals("${row.measure}: ${alone.trouble}", Standing.LACKS, alone.standing)
            assertTrue("${row.measure}: ${alone.says}", alone.says.isEmpty())
            assertEquals("${row.measure}: ${kept.result(method.id, Side.WITH).trouble}", Standing.RUNS, kept.result(method.id, Side.WITH).standing)
        }
    }
}
