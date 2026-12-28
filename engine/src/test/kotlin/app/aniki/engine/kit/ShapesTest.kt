package app.aniki.engine.kit

import app.aniki.engine.find.Draws
import kotlin.math.exp
import org.junit.Assert.assertEquals
import org.junit.Test

class ShapesTest {
    @Test
    fun bend() {
        val got = bend(
            doubleArrayOf(0.0, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0),
            doubleArrayOf(1.0, 1.0, 1.0, 1.0, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0),
        )!!
        assertEquals(4.05, got.c, 1e-9)
        assertEquals(1.007872466049991, got.level, 1e-9)
        assertEquals(1.0116118874237352, got.slope, 1e-9)
        assertEquals(0.0019681165124975377, got.left, 1e-9)
    }

    @Test
    fun groups() {
        assertEquals(listOf(1, 0, 0, 1, 2, 2), groups(doubleArrayOf(5.0, 1.0, 3.0, 3.0, 9.0, 7.0), 3))
    }

    @Test
    fun wayBack() {
        val points = (0 until 30).map { Point(it.toDouble(), 4 * exp(-it / 9.0)) }
        val got = wayBack(points)!!
        assertEquals(4.0, got.a, 1e-9)
        assertEquals(9, got.t)
        assertEquals(0.0, got.left, 1e-9)
    }

    @Test
    fun howItGrew() {
        val points = (0 until 20).map { Point(it.toDouble(), 2 + 3 * (1 - exp(-it / 5.0))) }
        val got = howItGrew(points)!!
        assertEquals(2.0, got.a, 1e-9)
        assertEquals(3.0, got.b, 1e-9)
        assertEquals(5, got.t)
        assertEquals(0.0, got.left, 1e-9)
    }

    @Test
    fun knots() {
        val got = knots(4.0, listOf(1.0, 2.0, 3.0, 5.0, 8.0))
        val expected = doubleArrayOf(4.0, 3.857142857142857, 1.3333333333333333, 0.2)
        assertEquals(expected.size, got.size)
        for (i in expected.indices) assertEquals(expected[i], got[i], 1e-9)
    }

    @Test
    fun rankLinkBeside() {
        val a = noise(1, 50)
        val b = noise(2, 50)
        val c = noise(3, 50)
        val sum = DoubleArray(50) { a[it] + b[it] }
        assertEquals(
            0.7534457287816978,
            rankLinkBeside(a.toList(), sum.toList(), listOf(c.toList()))!!,
            1e-9,
        )
    }

    @Test
    fun stepAndSlope() {
        val v = noise(1, 112)
        val points = v.indices.map { Point(it.toDouble(), v[it] + (if (it >= 56) 2.0 else 0.0)) }
        val got = stepAndSlope(points, 56, 20003)!!
        assertEquals(2.3640710750986518, got.step, 1e-9)
        assertEquals(0.264645158396169, got.stepError, 1e-9)
        assertEquals(-0.007392555005176578, got.slope, 1e-9)
        assertEquals(0.011191497614251335, got.slopeError, 1e-9)
    }

    @Test
    fun theJump() {
        val v = noise(1, 112)
        val points = v.indices.map { Point(it.toDouble(), v[it] + (if (it >= 56) 2.0 else 0.0)) }
        assertEquals(1.5189721349751462, theJump(points, 56, 21), 1e-9)
    }

    @Test
    fun oneWayLimit() {
        val amounts = doubleArrayOf(
            *DoubleArray(20), 1.0, 2.0, 3.0, 4.0, 5.0, 6.0,
            1.0, 2.0, 3.0, 4.0, 5.0, 6.0,
            1.0, 2.0, 3.0, 4.0, 5.0, 6.0,
            1.0, 2.0, 3.0, 4.0, 5.0, 6.0,
        )
        val outcome = doubleArrayOf(
            0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0,
            0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0,
            0.0, 0.0, 0.0, 1.0, 1.0, 1.0,
            0.0, 0.0, 0.0, 1.0, 1.0, 1.0,
            0.0, 0.0, 0.0, 1.0, 1.0, 1.0,
            0.0, 0.0, 0.0, 1.0, 1.0, 1.0,
        )
        val got = oneWayLimit(amounts, outcome, Draws(1))!!
        assertEquals(4.0, got.limit!!, 1e-9)
        val expected = doubleArrayOf(0.15625, 0.15625, 0.15625, 1.0, 1.0)
        assertEquals(expected.size, got.shape.size)
        for (i in expected.indices) assertEquals(expected[i], got.shape[i], 1e-9)
    }

    @Test
    fun curveOrLine() {
        val a = noise(1, 200)
        val b = noise(2, 200)
        val y = DoubleArray(200) { maxOf(0.0, a[it]) + 0.3 * b[it] }
        val got = curveOrLine(a, y, 56)!!
        assertEquals(0.37675085500912275, got.share, 1e-9)
        assertEquals(1.307510759128269, got.curve(1.5), 1e-9)
    }

    @Test
    fun backInside() {
        assertEquals(
            5,
            backInside(doubleArrayOf(9.0, 9.0, Double.NaN, 5.0, 9.0, 5.0, Double.NaN, 6.0, 5.0), 0, 4.0, 6.0),
        )
    }

    @Test
    fun pushed() {
        val v = noise(1, 150)
        val w = noise(2, 150)
        val push = (0 until 150).map { it % 3 == 0 }
        val habit = DoubleArray(150) { v[it] - (if (it % 3 == 0) 1.5 else 0.0) }
        val outcome = DoubleArray(150) { 0.5 * v[it] - (if (it % 3 == 0) 0.75 else 0.0) + w[it] }
        val got = pushed(push, habit, outcome, Draws(1))!!
        assertEquals(-1.0283111913729113, got.step, 1e-9)
        assertEquals(33.96012855357577, got.f, 1e-9)
        assertEquals(0.5699659010192125, got.effect, 1e-9)
        assertEquals(0.2994132183509363, got.low, 1e-9)
        assertEquals(0.7841813509129246, got.high, 1e-9)
    }
}
