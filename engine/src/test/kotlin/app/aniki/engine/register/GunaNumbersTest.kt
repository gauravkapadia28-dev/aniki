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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR
private const val MIN = 60_000L

/** V8: the rows of Guna for food, body and sleep, each with a number for the day and its usual range. */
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
    )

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
