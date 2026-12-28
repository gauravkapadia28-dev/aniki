package app.aniki.engine.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinesTest {
    @Test
    fun solve() {
        val x = solve(listOf(doubleArrayOf(2.0, 1.0), doubleArrayOf(1.0, 3.0)), doubleArrayOf(3.0, 5.0))!!
        assertEquals(2, x.size)
        assertEquals(0.8, x[0], 1e-9)
        assertEquals(1.4, x[1], 1e-9)
    }

    @Test
    fun solveWithoutSingleAnswer() {
        assertNull(solve(listOf(doubleArrayOf(1.0, 0.0), doubleArrayOf(2.0, 0.0)), doubleArrayOf(1.0, 2.0)))
    }

    @Test
    fun ridgeWithoutHold() {
        val fit = ridge(listOf(doubleArrayOf(1.0), doubleArrayOf(2.0), doubleArrayOf(3.0), doubleArrayOf(4.0)),
            doubleArrayOf(2.0, 4.0, 5.0, 8.0), 0.0)!!
        assertEquals(-1.4210854715202005e-15, fit.level, 1e-9)
        assertEquals(1, fit.weights.size)
        assertEquals(1.9000000000000004, fit.weights[0], 1e-9)
    }

    @Test
    fun ridgeWithHold() {
        val fit = ridge(listOf(doubleArrayOf(1.0), doubleArrayOf(2.0), doubleArrayOf(3.0), doubleArrayOf(4.0)),
            doubleArrayOf(2.0, 4.0, 5.0, 8.0), 1.0)!!
        assertEquals(0.7916666666666664, fit.level, 1e-9)
        assertEquals(1, fit.weights.size)
        assertEquals(1.5833333333333335, fit.weights[0], 1e-9)
    }

    @Test
    fun logistic() {
        val rows = listOf(-2.0, -1.0, 0.0, 1.0, 2.0, 3.0).map { doubleArrayOf(it) }
        val yes = listOf(false, false, true, false, true, true)
        val fit = logistic(rows, yes, 1.0)!!
        assertEquals(-0.383526861420901, fit.level, 1e-9)
        assertEquals(1, fit.weights.size)
        assertEquals(0.7670537228418021, fit.weights[0], 1e-9)
    }

    @Test
    fun held() {
        val a = noise(1, 120)
        val b = noise(2, 120)
        val rows = a.map { doubleArrayOf(it) }
        val y = DoubleArray(120) { a[it] + b[it] }
        val miss = { fit: Fit, row: DoubleArray, v: Double ->
            val e = line(fit, row) - v
            e * e
        }
        assertEquals(10.0, held(rows, y, ::ridge, miss, 56), 1e-9)
    }
}
