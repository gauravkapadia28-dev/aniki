package app.aniki.engine.kit

import app.aniki.engine.find.Bell.weekday
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CourseTest {
    @Test
    fun fromBefore() {
        val got = fromBefore(sticky(5, 300, 0.6), 7, 10.0, 3)!!
        assertEquals(0.09880915190357888, got.next[0], 1e-9)
        assertEquals(0.12233739901580583, got.next[1], 1e-9)
        assertEquals(0.1874037978926233, got.next[2], 1e-9)
        assertEquals(1.0132476102513825, got.off[0], 1e-9)
        assertEquals(1.2372326537462086, got.off[1], 1e-9)
        assertEquals(1.291720272751062, got.off[2], 1e-9)
    }

    @Test
    fun fromBeforeNeedsEnough() {
        assertNull(fromBefore(sticky(5, 20, 0.6), 7, 10.0, 3))
    }

    @Test
    fun whereItStands() {
        assertEquals(5.294117647058823, whereItStands(listOf(1.0, 2.0, 3.0), listOf(5.0, 7.0)), 1e-9)
        assertEquals(2.0, whereItStands(listOf(1.0, 2.0, 3.0), emptyList()), 1e-9)
    }

    @Test
    fun severalAtOnce() {
        val a = noise(1, 80)
        val b = noise(2, 80)
        val c = noise(3, 80)
        val d = noise(4, 80)
        val rows = (0 until 80).map { doubleArrayOf(a[it], b[it]) }
        val targets = listOf(
            DoubleArray(80) { a[it] + c[it] },
            DoubleArray(80) { 2 * a[it] + d[it] },
        )
        val got = severalAtOnce(rows, targets, 10.0, 1)
        assertEquals(0.03728286639315943, got[0].level, 1e-9)
        assertEquals(0.8499681367848644, got[0].weights[0], 1e-9)
        assertEquals(-0.0034853210307714717, got[0].weights[1], 1e-9)
        assertEquals(0.03612257150886094, got[1].level, 1e-9)
        assertEquals(1.7477471419384651, got[1].weights[0], 1e-9)
        assertEquals(-0.00716669202837502, got[1].weights[1], 1e-9)
    }

    @Test
    fun recoveryTime() {
        assertEquals(2.0, recoveryTime(sticky(5, 300, 0.6))!!, 1e-9)
        assertNull(recoveryTime(DoubleArray(10) { 1.0 }))
    }

    @Test
    fun inTurns() {
        val values = (0 until 800).map { t ->
            3.0 + (if (weekday(t.toLong()) >= 5) 1.0 else 0.0) + 2 * cos(2 * PI * t / 365.25)
        }
        val got = inTurns(values, List(800) { 0 }, (0 until 800).toList(), (0 until 800).map { it.toLong() })
        assertEquals(1.99999999999981, got.wave[0], 1e-9)
        assertEquals(-1.8570192794793625e-13, got.wave[1], 1e-9)
    }

    @Test
    fun yearly() {
        val points = (0 until 730 step 7).map { t ->
            Point(t.toDouble(), 2 * cos(2 * PI * (t - 30) / 365.25))
        }
        val got = yearly(points)
        assertEquals(2.0, got.height, 1e-9)
        assertEquals(30.000000000000004, got.top, 1e-9)
        assertEquals(-5.013803671916279e-16, got.drift, 1e-9)
    }

    @Test
    fun addUp() {
        assertEquals(0.4097455921402222, addUp(sticky(5, 300, 0.6), 7), 1e-9)
    }

    @Test
    fun hasAUsual() {
        val got = hasAUsual(sticky(5, 300, 0.6))
        assertEquals(-5.495119890055534, got.pull, 1e-9)
        assertEquals(0.059714682383969, got.spread, 1e-9)
    }

    @Test
    fun lineThroughFew() {
        val got = lineThroughFew(
            listOf(Point(0.0, 70.0), Point(7.0, 71.0), Point(20.0, 73.0), Point(41.0, 72.0)),
            30.0,
            0.5,
        )
        assertEquals(72.07100572134662, got.mean, 1e-9)
        assertEquals(1.1293438520395462, got.error, 1e-9)
    }

    @Test
    fun wobble() {
        assertEquals(
            1.0,
            wobble(listOf(Point(1.0, 2.0), Point(3.0, 3.0), Point(4.0, 2.0), Point(5.0, 6.0))),
            1e-9,
        )
    }

    @Test
    fun daysForMean() {
        val got = daysForMean(listOf(listOf(1.0, 2.0, 3.0), listOf(3.0, 4.0, 5.0), listOf(2.0, 2.0, 5.0)), 0.2)
        assertEquals(0.21052631578947367, got.trust, 1e-9)
        assertEquals(22.5, got.days!!, 1e-9)
    }

    @Test
    fun overHowMany() {
        val got = overHowMany(sticky(5, 300, 0.6))
        assertEquals(0.8569692796800724, got[1]!!, 1e-9)
        assertEquals(1.1227205072650255, got[3]!!, 1e-9)
        assertEquals(1.36835620139688, got[7]!!, 1e-9)
        assertEquals(1.6454342311546133, got[14]!!, 1e-9)
        assertEquals(1.6557596638093854, got[28]!!, 1e-9)
    }

    @Test
    fun behindTheNoise() {
        assertEquals(0.4330127018922193, behindTheNoise(0.3, 0.6, 0.8)!!, 1e-9)
        assertNull(behindTheNoise(0.3, 0.2, 0.8))
    }

    @Test
    fun withinBetween() {
        assertEquals(
            0.5431034482758621,
            withinBetween(listOf(listOf(1.0, 2.0), listOf(4.0, 5.0), listOf(2.0, 2.0, 5.0))),
            1e-9,
        )
    }

    @Test
    fun pulledBack() {
        val got = pulledBack(
            listOf(
                Point(0.0, 1.0),
                Point(3.0, 2.0),
                Point(9.0, -1.0),
                Point(20.0, 0.0),
                Point(24.0, 1.0),
                Point(30.0, -2.0),
            ),
        )
        assertEquals(0.5143628578844829, got.k, 1e-9)
        assertEquals(1.284523257866513, got.course, 1e-9)
        assertEquals(0.4281744192888376, got.noise, 1e-9)
    }

    @Test
    fun habitStrength() {
        val done: List<Boolean?> = List(20) { true } + listOf(null, false, false)
        assertEquals(0.5751532800082988, habitStrength(done, 0.9), 1e-9)
    }

    @Test
    fun twoMonths() {
        val first = mapOf("w" to Point(0.7, 7.0), "f" to Point(0.3, 8.0))
        val second = mapOf("w" to Point(0.5, 6.5), "f" to Point(0.5, 8.2))
        val got = twoMonths(first, second)
        assertEquals(0.27000000000000046, got.other, 1e-9)
        assertEquals(-0.22000000000000025, got.same, 1e-9)
    }

    @Test
    fun oftenEnough() {
        val day = (0 until 1440 step 5).map { m -> Point(m.toDouble(), sin(m / 60.0)) }
        val got = oftenEnough(day, 120.0)
        assertEquals(0.02287975916016157, got.mean, 1e-9)
        assertEquals(0.05999874567394867, got.highest, 1e-9)
        assertEquals(0.0857683131735326, got.lowest, 1e-9)
    }
}
