package app.aniki.engine.kit

import app.aniki.engine.find.Draws
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RhythmTest {
    @Test
    fun waveletDay() {
        val hours = DoubleArray(240) { cos(2 * PI * (it - 15) / 24) }
        assertEquals(40.898360615883156, waveletDay(hours, 120)!!, 1e-9)
    }

    @Test
    fun waveletDayWithGaps() {
        val hours = DoubleArray(240) { Double.NaN }
        assertNull(waveletDay(hours, 120))
    }

    @Test
    fun runOf() {
        val got = runOf(doubleArrayOf(5.0, 4.0, 3.0, 2.0, 2.0, 3.0, 9.0), 3, true)!!
        assertEquals(2, got.at)
        assertEquals(2.3333333333333335, got.mean, 1e-9)
    }

    @Test
    fun scaling() {
        assertEquals(0.4705443107646728, scaling(noise(2, 400), listOf(10, 20, 40, 60))!!, 1e-9)
    }

    @Test
    fun scalingWithTooFewLengths() {
        assertNull(scaling(noise(2, 400), listOf(10, 20)))
    }

    @Test
    fun bodyClock() {
        val base = DoubleArray(48) { if (it >= 14 && it < 46) 150.0 else 0.0 }
        val lux = DoubleArray(48 * 40) { base[it % 48] }
        val hours = bodyClock(lux, 40)
        assertEquals(4.5833333333332575, hours.last().mod(24.0), 1e-9)
    }

    @Test
    fun pulseClock() {
        val v = noise(1, 180)
        val blocksOfDay = (0 until 180).map { k ->
            val t = 96 + k
            doubleArrayOf(
                t / 12.0,
                65 - 6 * cos(PI / 12 * (t / 12.0 - 4)) + 0.3 * (t % 7) + 0.1 * v[k],
                (t % 7).toDouble(),
            )
        }
        val got = pulseClock(blocksOfDay)!!
        assertEquals(4.0, got.hour, 1e-9)
        assertEquals(6.002121222853427, got.swing, 1e-9)
        assertEquals(0.30246605164916895, got.beats, 1e-9)
        assertEquals(0.0, got.k, 1e-9)
    }

    @Test
    fun fallsAsleep() {
        assertEquals(19.333333333333336, fallsAsleep(0.3, 7.0, 0.6, 9)!!, 1e-9)
    }

    @Test
    fun twoLines() {
        val v = noise(1, 20)
        val nights = v.map { doubleArrayOf(7.0, 23.0 + 0.2 * it, 8.0) }
        val got = twoLines(nights)!!
        assertEquals(0.55, got.high, 1e-9)
        assertEquals(14, got.phase)
        assertEquals(0.19948057353978874, got.miss, 1e-9)
    }

    @Test
    fun echo() {
        val effort = DoubleArray(120) { if (it % 9 == 0) 10.0 else 0.0 }
        val value = DoubleArray(120) { 50.0 - if (it % 9 < 3) 0.5 else 0.0 }
        val got = echo(effort, value, 3.0, 42.0)
        assertEquals(50.089337508190994, got.level, 1e-9)
        assertEquals(2, got.weights.size)
        assertEquals(1.415599082627161e-05, got.weights[0], 1e-9)
        assertEquals(0.06617149484215941, got.weights[1], 1e-9)
    }

    @Test
    fun swingsBack() {
        val x = DoubleArray(60) { cos(2 * PI * it / 8) * 0.98.pow(it) }
        val got = swingsBack(x)
        assertEquals(1.3859292911256347, got.c1, 1e-9)
        assertEquals(-0.9604000000000016, got.c2, 1e-9)
        assertEquals(8.000000000000004, got.days!!, 1e-9)
        assertEquals(0.9800000000000008, got.left!!, 1e-9)
    }

    @Test
    fun orderInDays() {
        val got = orderInDays(noise(1, 100))
        assertEquals(0.9715655896941833, got.order, 1e-9)
        assertEquals(listOf(2, 0, 1), got.most)
    }

    @Test
    fun rhythmFound() {
        val v = noise(1, 150)
        val x = DoubleArray(150) { 2 * cos(2 * PI * it / 9) + v[it] }
        val got = rhythmFound(x, Draws(1), 20)
        assertEquals(8.982035928143699, got.days, 1e-9)
        assertEquals(0.6435998073577187, got.power, 1e-9)
        assertEquals(0.047619047619047616, got.chance, 1e-9)
    }
}
