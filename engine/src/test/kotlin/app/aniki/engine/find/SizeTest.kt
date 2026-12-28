package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SizeTest {
    private val first = 20003L

    private fun days(values: DoubleArray): List<Triple<Long, Double, String>> =
        values.indices.filter { !values[it].isNaN() }.map { Triple(first + it, values[it], "phone") }

    private fun cleaned(values: DoubleArray): DoubleArray = clean(days(values), first, values.size).values

    @Test
    fun togetherHasItsKnownNumbers() {
        val raw = Small.invented(5)
        val m0 = cleaned(raw.getValue("m0"))
        val m1 = cleaned(raw.getValue("m1"))
        val size = together(m0, m1, 1)!!
        assertEquals(0.4498535769727323, size.r, 1e-9)
        assertEquals(0.3961129365360803, size.low, 1e-9)
        assertEquals(0.5005227534791896, size.high, 1e-9)
        assertEquals(386, size.days)
    }

    @Test
    fun thirdsHasItsKnownNumbers() {
        val raw = Small.invented(5)
        val m0 = cleaned(raw.getValue("m0"))
        val m1 = cleaned(raw.getValue("m1"))
        val third = thirds(m0, m1, raw.getValue("m1"), 1)!!
        assertEquals(91.0, third.few, 1e-9)
        assertEquals(133.5, third.many, 1e-9)
    }

    @Test
    fun rivalOfTheInventedPairIsChance() {
        val raw = Small.invented(5)
        val series = raw.mapValues { cleaned(it.value) }
        val found = rival(series, "m0", "m1", 1)
        assertEquals(Other.CHANCE, found.kind)
        assertNull(found.other)
    }

    @Test
    fun togetherAndRivalFindAThirdMeasureBehindBoth() {
        val d = Draws(12)
        val m0 = DoubleArray(300) { d.bell() }
        val m1 = DoubleArray(300) { d.bell() }
        val m2 = DoubleArray(300) { d.bell() }
        val m3 = DoubleArray(300) { d.bell() }
        for (t in 0 until 300) {
            m0[t] = 0.8 * m3[t] + 0.6 * m0[t]
            m1[t] = 0.8 * m3[t] + 0.6 * m1[t]
        }
        val series = linkedMapOf("m0" to m0, "m1" to m1, "m2" to m2, "m3" to m3)
        val size = together(m0, m1, 0)!!
        assertEquals(0.6645867169023979, size.r, 1e-9)
        assertEquals(0.6209921469768214, size.low, 1e-9)
        assertEquals(0.7040823053449551, size.high, 1e-9)
        assertEquals(300, size.days)
        val found = rival(series, "m0", "m1", 0)
        assertEquals(Other.THIRD, found.kind)
        assertEquals("m3", found.other)
    }

    @Test
    fun tooFewDaysGiveNoSizeAndNoThirds() {
        val a = DoubleArray(30) { if (it < 21) Double.NaN else it.toDouble() }
        val b = DoubleArray(30) { if (it < 21) Double.NaN else it.toDouble() }
        assertNull(together(a, b, 1))
        assertNull(thirds(a, b, b, 1))
        val series = mapOf("m0" to a, "m1" to b)
        assertEquals(Other.CHANCE, rival(series, "m0", "m1", 1).kind)
    }
}
