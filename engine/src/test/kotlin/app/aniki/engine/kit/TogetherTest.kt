package app.aniki.engine.kit

import app.aniki.engine.find.Draws
import org.junit.Assert.assertEquals
import org.junit.Test

class TogetherTest {
    @Test
    fun farOut() {
        val a = noise(1, 100)
        val b = noise(2, 100)
        val rows = a.indices.map { doubleArrayOf(a[it], a[it] + 0.5 * b[it]) }
        val cov = cover(rows, 0.2)
        val result = farOut(doubleArrayOf(2.0, -2.0), cov.m, cov.s)!!
        assertEquals(22.097222972181374, result.far, 1e-9)
        assertEquals(listOf(0, 1), result.pair)
    }

    @Test
    fun directions() {
        val result = directions(listOf(doubleArrayOf(4.0, 1.0, 0.5), doubleArrayOf(1.0, 3.0, 0.2),
            doubleArrayOf(0.5, 0.2, 1.0)))[0]
        assertEquals(4.694282549261636, result.size, 1e-9)
        assertEquals(0.8449833051495508, result.direction[0], 1e-9)
        assertEquals(0.5155207786090248, result.direction[1], 1e-9)
        assertEquals(0.14227276914745718, result.direction[2], 1e-9)
    }

    @Test
    fun turned() {
        val result = turned(listOf(doubleArrayOf(0.7, 0.7), doubleArrayOf(0.6, 0.6),
            doubleArrayOf(0.5, -0.5), doubleArrayOf(0.4, -0.45)))[0]
        assertEquals(0.9899237982202174, result[0], 1e-9)
        assertEquals(0.007132581388134827, result[1], 1e-9)
    }

    @Test
    fun alike() {
        assertEquals(1.5811388300841898,
            alike(doubleArrayOf(1.0, 2.0, Double.NaN), doubleArrayOf(2.0, 4.0, 5.0), 2)!!, 1e-9)
    }

    @Test
    fun joinedGroups() {
        val near = listOf(doubleArrayOf(1.0, 0.6, 0.1), doubleArrayOf(0.6, 1.0, 0.3),
            doubleArrayOf(0.1, 0.3, 1.0))
        assertEquals(listOf(listOf(0, 1), listOf(2)), joinedGroups(near, 0.4))
    }

    @Test
    fun oddMixtures() {
        val a = noise(1, 100)
        val b = noise(2, 100)
        val days = a.indices.map { doubleArrayOf(a[it], b[it]) }
        assertEquals(0.7486725124252807, oddMixtures(days, doubleArrayOf(4.0, 4.0), Draws(1)), 1e-9)
    }

    @Test
    fun themes() {
        val table = listOf(doubleArrayOf(3.0, 2.0, 0.0, 0.0), doubleArrayOf(2.0, 3.0, 0.0, 0.0),
            doubleArrayOf(0.0, 0.0, 1.0, 2.0), doubleArrayOf(0.0, 0.0, 2.0, 3.0))
        val w = themes(table, 2, Draws(1)).w
        assertEquals(1.6047609477760612, w[0][0], 1e-9)
        assertEquals(0.0, w[0][1], 1e-9)
        assertEquals(1.6047609477760612, w[1][0], 1e-9)
        assertEquals(0.0, w[1][1], 1e-9)
        assertEquals(0.0, w[2][0], 1e-9)
        assertEquals(0.9919374802653149, w[2][1], 1e-9)
        assertEquals(0.0, w[3][0], 1e-9)
        assertEquals(1.6049885577842076, w[3][1], 1e-9)
    }

    @Test
    fun pairOff() {
        val a = noise(1, 100)
        val b = noise(2, 100)
        val second = DoubleArray(100) { a[it] + 0.5 * b[it] }
        assertEquals(1.0, pairOff(a, second, 1.5, -1.5), 1e-9)
    }

    @Test
    fun movers() {
        val result = movers(doubleArrayOf(1.0, Double.NaN, 0.4),
            listOf(doubleArrayOf(0.9, 0.0), doubleArrayOf(0.8, 0.1), doubleArrayOf(0.0, 0.7)),
            doubleArrayOf(0.2, 0.3, 0.5), doubleArrayOf(0.0, 0.0))!!
        assertEquals(0.8910891089108911, result[0], 1e-9)
        assertEquals(0.2828282828282828, result[1], 1e-9)
    }
}
