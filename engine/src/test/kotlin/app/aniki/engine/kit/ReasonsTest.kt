package app.aniki.engine.kit

import app.aniki.engine.find.Draws
import org.junit.Assert.assertEquals
import org.junit.Test

class ReasonsTest {
    @Test
    fun bothKinds() {
        val yes = (0 until 20).flatMap { listOf(true, false) }
        val kind = List(30) { "work" } + List(6) { "free" } + List(4) { "away" }
        val result = bothKinds(yes, kind)
        assertEquals(listOf("work"), result.good)
        assertEquals(0.75, result.share, 1e-9)
    }

    @Test
    fun likeWithLike() {
        val a = noise(1, 200)
        val b = noise(2, 200)
        val yes = a.indices.map { a[it] + b[it] > 0 }
        val before = a.indices.map { doubleArrayOf(a[it]) }
        val y = DoubleArray(200) { a[it] + 0.5 * (if (a[it] + b[it] > 0) 1.0 else 0.0) }
        val result = likeWithLike(yes, before, y)
        assertEquals(0.9537365507440403, result.byWeights, 1e-9)
        assertEquals(0.4936274488995746, result.both, 1e-9)
    }

    @Test
    fun atTheEdges() {
        val result = atTheEdges(listOf(1.0, 2.0, 3.0, 4.0, 5.0), listOf(2.0, 2.0, 3.0, 3.0, 3.0))
        assertEquals(-0.6000000000000001, result.low, 1e-9)
        assertEquals(0.0, result.middle, 1e-9)
        assertEquals(1.5999999999999996, result.high, 1e-9)
    }

    @Test
    fun whatToHold() {
        val arrows = listOf("w" to "a", "w" to "b", "a" to "m", "m" to "b", "a" to "c", "b" to "c")
        val result = whatToHold(arrows, "a", "b")
        assertEquals(listOf("w"), result.hold)
        assertEquals(listOf("c", "m"), result.never)
    }

    @Test
    fun smoothLags() {
        val n = noise(1, 100)
        val rows = (6 until 100).map { t -> DoubleArray(6) { k -> n[t - k] } }
        val y = DoubleArray(94) { n[5 + it] }
        val result = smoothLags(rows, y, 50.0)!!
        assertEquals(-0.012454652611198503, result.level, 1e-9)
        val expected = listOf(
            0.19088551236140724,
            0.48170107965191306,
            0.23819284343405656,
            0.09326575826758199,
            0.010672866521275129,
            -0.06142413135489551,
        )
        for (i in expected.indices) assertEquals(expected[i], result.weights[i], 1e-9)
    }

    @Test
    fun tenWays() {
        val a = noise(1, 40)
        val b = noise(2, 40)
        val numbers = (0 until 40).map { doubleArrayOf(a[it], b[it], a[it] + b[it]) }
        val result = tenWays(numbers, 5, 2, Draws(1))!!
        assertEquals(1.2310705255142864, result[0], 1e-9)
        assertEquals(-3.3174740381193955, result[1], 1e-9)
        assertEquals(-0.8221296226782474, result[2], 1e-9)
    }

    @Test
    fun twin() {
        val a = noise(1, 500)
        val b = noise(2, 500)
        val days = (0 until 500).map { doubleArrayOf(a[it], b[it]) }
        val result = twin(days, 470, 28 until 420)!!
        assertEquals(10, result.size)
        assertEquals(326, result[0].s)
        assertEquals(0.10314100122447514, result[0].weight, 1e-9)
        assertEquals(346, result[1].s)
        assertEquals(0.10245817811119509, result[1].weight, 1e-9)
    }

    @Test
    fun logParts() {
        val result = logParts(listOf(480.0, 480.0, 60.0, 120.0, 0.0))
        val expected = listOf(1.7955813899822104, 2.3180856067203552, 0.7314827402347919, 2.247223414414914)
        assertEquals(expected.size, result.size)
        for (i in expected.indices) assertEquals(expected[i], result[i], 1e-9)
    }

    @Test
    fun weightOfReason() {
        assertEquals(5.666666666666666, weightOfReason(10, 4, 80, 4), 1e-9)
    }

    @Test
    fun spells() {
        val first = spells(
            doubleArrayOf(0.0, 0.0, 3.0, 3.0, 1.0, 3.0, 0.0, 0.0, 0.0, 0.0, 3.0, 3.0, 0.0, 0.0, 0.0),
            2.0, -1.0, 1.0,
        )
        assertEquals(2, first.size)
        assertEquals(2, first[0].begin)
        assertEquals(6, first[0].end)
        assertEquals(10, first[1].begin)
        assertEquals(12, first[1].end)

        val second = spells(
            doubleArrayOf(0.0, 3.0, 3.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 3.0, 3.0),
            2.0, -1.0, 1.0,
        )
        assertEquals(2, second.size)
        assertEquals(1, second[0].begin)
        assertEquals(3, second[0].end)
        assertEquals(9, second[1].begin)
        assertEquals(null, second[1].end)
    }
}
