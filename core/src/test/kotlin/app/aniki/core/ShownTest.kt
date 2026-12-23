package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ShownTest {
    @Test
    fun aFieldALineAndNotAWordChanged() {
        val text = Json.obj("title" to "Lunch, with \"A\\B\"\nand {C}", "all_day" to false, "rows" to listOf(listOf(1, "x,y"), 2.5), "none" to null, "" to "empty name", "end" to 1_797_922_800_000)
        assertEquals(
            listOf("title: Lunch, with \"A\\B\"\nand {C}", "all_day: false", """rows: [[1,"x,y"],2.5]""", ": empty name", "end: 1797922800000"),
            Shown.json(text),
        )
        assertEquals(emptyList<String>(), Shown.json("{}"))
        assertEquals(listOf("not JSON"), Shown.json("not JSON"))
        assertEquals("escapes that others write", listOf("name: Ä/b"), Shown.json("""{"name":"\u00c4\/b"}"""))
    }

    @Test
    fun aSeriesWithItsTimesAndUnits() {
        val s = Series(longArrayOf(1_000, 2_000), arrayOf(doubleArrayOf(51.4779, 51.49), doubleArrayOf(0.0, Double.NaN), doubleArrayOf(20.0, 30.0)))
        assertEquals(listOf("1s  latitude 51.477900 °, longitude 0.000000 °, accuracy 20 m", "2s  latitude 51.490000 °, accuracy 30 m"), Shown.series("phone.location", s) { "${it / 1000}s" })
    }
}
