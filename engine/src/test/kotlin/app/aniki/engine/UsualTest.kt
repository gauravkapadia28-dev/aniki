package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** E5 with values that can be checked by hand. */
class UsualTest {
    @Test
    fun aMiddleAndASpread() {
        val usual = Usual.of(figures(List(15) { it.toDouble() }))!!
        assertEquals(7.0, usual.middle, 0.0)
        assertEquals(4 * 1.4826, usual.spread, 1e-9)
        assertEquals(1 / 1.4826, usual.far(11.0)!!, 1e-9)
    }

    @Test
    fun fromTheFourteenthDayOnAndOverSixty() {
        val rare = List<Double?>(26) { if (it % 2 == 0) 5.0 else null }
        assertNull(Usual.of(figures(rare)))
        assertEquals("a blank day is no zero", 5.0, Usual.of(figures(rare + 5.0))!!.middle, 0.0)
        val long = Usual.of(figures(List(100) { 1.0 } + List(60) { 9.0 }))!!
        assertEquals(listOf(9.0, 60, 20_100L), listOf(long.middle, long.days, long.from))
        assertNull("all days alike have no spread to measure by", long.far(3.0))
    }

    @Test
    fun daysThatWereRecordedInAnotherWayAreLeftOut() {
        val phone = figures(List(20) { 5.0 }, "phone")
        val watch = figures(List(20) { 7.0 }, "watch", 20_020)
        assertEquals(5.0, Usual.of(phone + watch, phone.first())!!.middle, 0.0)
        assertEquals(7.0, Usual.of(phone + watch, watch.first())!!.middle, 0.0)
        assertNull(Usual.of(phone + watch.take(13), watch.first()))
    }

    @Test
    fun aFewWildDaysHardlyMoveIt() {
        val r = Random(1)
        val calm = List(60) { 7 + r.nextGaussian() }
        val wild = calm.mapIndexed { i, v -> if (i % 12 == 0) 24.0 else v }
        val (a, b) = Usual.of(figures(calm))!! to Usual.of(figures(wild))!!
        assertTrue("${a.spread} ${b.spread}", a.spread in 0.7..1.3 && b.spread in 0.7..1.4 && Math.abs(a.middle - b.middle) < 0.4)
    }

    /** On an ordinary day little is unusual, on an odd one it is. */
    @Test
    fun anOddNightStandsOut() {
        val one = Invented(621, 80)
        val nights = Kept.of(one).known(Side.WITH).figures("sleep_hours").filter { it.valid }
        val far = nights.drop(30).mapNotNull { n -> Usual.of(nights.filter { it.day < n.day }, n)?.far(n.value!!) }
        assertTrue("${far.size}", far.size > 30)
        assertTrue("${far.count { Math.abs(it) > 3 }} of ${far.size}", far.count { Math.abs(it) > 3 } <= far.size / 10)
        assertTrue(Usual.of(nights)!!.far(2.5)!! < -3)
    }
}
