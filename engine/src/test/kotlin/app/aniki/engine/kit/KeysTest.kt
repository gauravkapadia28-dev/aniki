package app.aniki.engine.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp

class KeysTest {
    private fun typed(seed: Int, n: Int): List<DoubleArray> {
        var t = 0
        val out = mutableListOf<DoubleArray>()
        for (v in noise(seed, n)) {
            t += (220 * exp(0.4 * v)).toInt()
            out.add(doubleArrayOf(t.toDouble(), 1.0, 0.0))
        }
        return out
    }

    private fun written(seed: Int, days: Int): List<DoubleArray> {
        val e = noise(seed, days * 6)
        val d = noise(seed + 1, days)
        val out = mutableListOf<DoubleArray>()
        for (t in 0 until days) {
            for ((i, h) in listOf(9, 12, 14, 17, 20, 23).withIndex()) {
                out.add(
                    doubleArrayOf(
                        t.toDouble(), h.toDouble(),
                        5.4 + 0.2 * cos(2 * PI * (h - 4) / 24) + 0.15 * d[t] + 0.1 * e[6 * t + i],
                    ),
                )
            }
        }
        return out
    }

    @Test
    fun pace() {
        val out = pace(typed(1, 200))!!
        assertEquals(221.0, out.median, 1e-9)
        assertEquals(448.29999999999995, out.ninetyFive, 1e-9)
        assertEquals(0.25339366515837103, out.unevenness, 1e-9)
    }

    @Test
    fun paceWithFewLetters() {
        assertNull(pace(typed(1, 20)))
    }

    @Test
    fun stretches() {
        val changes = listOf(
            doubleArrayOf(0.0, 1.0, 0.0),
            doubleArrayOf(400.0, 1.0, 0.0),
            doubleArrayOf(6000.0, 0.0, 1.0),
            doubleArrayOf(6100.0, 1.0, 0.0),
        )
        assertEquals(listOf(2, 2), stretches(changes, 5000.0).map { it.size })
    }

    @Test
    fun takenBack() {
        val changes = listOf(
            doubleArrayOf(0.0, 1.0, 0.0),
            doubleArrayOf(300.0, 1.0, 0.0),
            doubleArrayOf(600.0, 0.0, 1.0),
            doubleArrayOf(900.0, 7.0, 3.0),
            doubleArrayOf(1200.0, 0.0, 60.0),
        )
        val out = takenBack(changes)
        assertEquals(2, out.added)
        assertEquals(1, out.back)
        assertEquals(1, out.swaps)
    }

    @Test
    fun byTheHour() {
        val out = byTheHour(written(3, 28))
        assertEquals(5.422571756891111, out.mean, 1e-9)
        val curve = doubleArrayOf(
            0.11597508931666058, 0.18620384606314438, 0.018283112734240093, 0.013619870002605625,
        )
        assertEquals(curve.size, out.curve.size)
        for (i in curve.indices) assertEquals(curve[i], out.curve[i], 1e-9)
        assertEquals(0.023982175785927318, out.shift.getValue(0), 1e-9)
    }
}
