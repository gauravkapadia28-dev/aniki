package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Test

class OutlookTest {
    companion object {
        private const val FIRST = 20003L

        private fun cleanedOf(raw: Map<String, DoubleArray>): Map<String, Cleaned> =
            raw.mapValues { (_, values) ->
                val days = values.indices.filter { !values[it].isNaN() }.map { Triple(FIRST + it, values[it], "phone") }
                clean(days, FIRST, 500)
            }

        private fun played(calls: IntArray? = null): Map<String, Array<DoubleArray>> {
            val raw = Small.invented(5)
            val before = cleanedOf(raw)
            val belief = follow(before.getValue("m0").values, before.getValue("m1").values, 1, 1, 74).belief.copy()
            val changed = raw.mapValues { it.value.copyOf() }
            changed.getValue("m1")[499] = Double.NaN
            val after = cleanedOf(changed)
            val series = after.mapValues { it.value.values.copyOf() }
            series.getValue("m0")[499] = 1.5
            val cleaners = after.mapValues { it.value.cleaner!! }
            val pushes = mapOf("m1" to listOf(Push("m0", 1, 1, belief)))
            return outlook(series, cleaners, pushes, 20502L, Draws(3)) {
                if (calls != null) calls[0] += 1
            }
        }

        private val out: Map<String, Array<DoubleArray>> by lazy { played() }
    }

    @Test
    fun backHasItsKnownNumbers() {
        assertEquals(2.4999999249999987, back(0.0, listOf(1.0, 2.0, 3.0, 4.0)), 1e-9)
        assertEquals(4.0, back(5.0, listOf(1.0, 2.0, 3.0, 4.0)), 1e-9)
    }

    @Test
    fun theFirstRunHasItsKnownNumbers() {
        val m0 = listOf(122.0, 122.0, 141.0, 107.0, 43.0, 121.79994464871356, 160.0)
        val m1 = listOf(139.0, 139.0, 314.771211824436, 91.0, 110.0, 50.73609636595015, 176.70973010793767)
        for (i in 0 until 7) {
            assertEquals(m0[i], out.getValue("m0")[0][i], 1e-9)
            assertEquals(m1[i], out.getValue("m1")[0][i], 1e-9)
        }
    }

    @Test
    fun theRangesHaveTheirKnownNumbers() {
        val m0Tomorrow = out.getValue("m0").map { it[0] }.sorted()
        assertEquals(57.69693955939476, Bell.part(m0Tomorrow, 0.1), 1e-9)
        assertEquals(97.0, Bell.part(m0Tomorrow, 0.5), 1e-9)
        assertEquals(161.09521793668983, Bell.part(m0Tomorrow, 0.9), 1e-9)

        val m1Tomorrow = out.getValue("m1").map { it[0] }.sorted()
        assertEquals(67.9, Bell.part(m1Tomorrow, 0.1), 1e-9)
        assertEquals(117.30996664344131, Bell.part(m1Tomorrow, 0.5), 1e-9)
        assertEquals(183.81023295113346, Bell.part(m1Tomorrow, 0.9), 1e-9)

        val m1Means = out.getValue("m1").map { it.sum() / 7 }.sorted()
        assertEquals(78.98459077457555, Bell.part(m1Means, 0.1), 1e-9)
        assertEquals(111.1473098959732, Bell.part(m1Means, 0.5), 1e-9)
        assertEquals(153.42994648801056, Bell.part(m1Means, 0.9), 1e-9)
    }

    @Test
    fun goIsCalledOnceInEveryTenRuns() {
        val calls = intArrayOf(0)
        played(calls)
        assertEquals(100, calls[0])
    }
}
