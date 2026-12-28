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
    fun fromTheFourteenthDayOnAndOverAllDays() {
        val rare = List<Double?>(26) { if (it % 2 == 0) 5.0 else null }
        assertNull(Usual.of(figures(rare)))
        assertEquals("a blank day is no zero", 5.0, Usual.of(figures(rare + 5.0))!!.middle, 0.0)
        val long = Usual.of(figures(List(100) { 1.0 } + List(60) { 9.0 }))!!
        assertEquals(listOf(1.0, 160, 20_000L), listOf(long.middle, long.days, long.from))
        assertNull("all days alike have no spread to measure by", Usual.of(figures(List(60) { 9.0 }))!!.far(3.0))
    }

    @Test
    fun daysThatWereRecordedInAnotherWayAreLeftOut() {
        val phone = figures(List(20) { 5.0 }, "phone")
        val watch = figures(List(20) { 7.0 }, "watch", 20_020)
        assertEquals(5.0, Usual.of(phone + watch, phone.first())!!.middle, 0.0)
        assertEquals(7.0, Usual.of(phone + watch, watch.first())!!.middle, 0.0)
        assertNull(Usual.of(phone + watch.take(13), watch.first()))
    }

    /** What is kept up day by day comes to the same as what is worked out anew, to the last digit. */
    @Test
    fun keptUpDayByDayItIsTheSame() {
        for (seed in 0L until 100) {
            val r = Random(seed)
            val all = List(1 + r.nextInt(120)) { i -> Figure("invented", i.toLong(), if (seed % 3 == 0L) r.nextInt(4).toDouble() else r.nextGaussian(), if (r.nextInt(5) == 0) "phone" else "watch", 1.0, emptyMap(), if (r.nextInt(7) == 0) setOf(Mark.THIN) else emptySet()) }
            val growing = Growing()
            for (f in all) {
                val usual = Usual.of(all.filter { it.day < f.day }, f)
                assertEquals("$seed ${f.day}", usual != null, growing.enough(f))
                if (usual != null) assertEquals("$seed ${f.day}", usual.far(f.value!!)?.toBits(), growing.far(f)?.toBits())
                growing.add(f)
            }
        }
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

    /** E5 and S5: far out is what is far for this measure, rare in it, and looked at among so many others. */
    @Test
    fun whereAFigureLies() {
        val r = Random(2)
        val usual = Usual.of(figures(List(60) { 7 + r.nextGaussian() }))!!
        assertEquals(listOf(Lies.FAR_BELOW, Lies.BELOW, Lies.WITHIN, Lies.ABOVE, Lies.FAR_ABOVE), listOf(2.0, 5.2, 7.0, 8.8, 12.0).map { usual.lies(it) })
        assertTrue(usual.low in 5.0..6.3 && usual.high in 7.7..9.0)
        assertEquals("one of many has to lie farther out", listOf(Lies.FAR_ABOVE, Lies.ABOVE), listOf(1, 1_000).map { usual.lies(9.9, it) })
        val some = List(15) { 7 + r.nextGaussian() }
        assertEquals("and so has one that is held against few days", Lies.ABOVE, Usual.of(figures(some))!!.let { it.lies(it.middle + 2.8 * it.spread) })
        val wild = Usual.of(figures(List(60) { if (it % 10 == 0) 30.0 else 7 + r.nextGaussian() }))!!
        assertEquals("a wild day is nothing new here", Lies.ABOVE, wild.lies(29.0))
        val none = Usual.of(figures(List(60) { if (it % 3 == 0) it.toDouble() else 0.0 }))!!
        assertTrue("alike on most days, and still a spread", none.spread > 0 && none.low == 0.0 && none.lies(0.0) == Lies.WITHIN)
        val same = Usual.of(figures(List(20) { 5.0 }))!!
        assertEquals("without a spread nothing is far", listOf(Lies.WITHIN, Lies.ABOVE), listOf(5.0, 6.0).map { same.lies(it) })
    }

    private val sleep = Register.own.measure("sleep_hours")!!
    private val steps = Register.own.measure("steps")!!
    private fun around(middle: Double, n: Int) = Random(3).let { r -> List(n) { middle * (1 + r.nextGaussian() / 10) } }
    private fun newest(measure: Measure, all: List<Figure>, today: Long) = Newest.of(listOf(measure), today) { _, from, to -> all.filter { it.day in from..to } }.singleOrNull()

    @Test
    fun theNewestFigureIsHeldAgainstTheDaysBefore() {
        val nights = figures(around(7.0, 30))
        val odd = newest(sleep, nights + figures(listOf(2.0), first = 20_030), 20_030)!!
        assertEquals(listOf(Lies.FAR_BELOW, 30, 20_030L, false), listOf(odd.lies, odd.usual!!.days, odd.figure.day, odd.lasts))
        assertEquals("yesterday, as long as today can't be told", 20_029L, newest(sleep, nights + figures(listOf(null), first = 20_030), 20_030)!!.figure.day)
        assertNull("but nothing older", newest(sleep, nights, 20_031))
        val early = newest(sleep, nights.take(11), 20_010)!!
        assertEquals("ten days before it, so four are missing", listOf(null, 4), listOf(early.usual, early.missing))
        assertEquals("what lies years back counts as well", 30, newest(sleep, nights + figures(listOf(7.0), first = 20_600), 20_600)!!.usual!!.days)
    }

    @Test
    fun aDayThatIsNotOverIsUnusualOnlyWhenItHasTooMuch() {
        fun open(value: Double) = newest(steps, figures(around(6_000.0, 30)) + Figure("invented", 20_030, value, "watch", 0.4, emptyMap(), setOf(Mark.OPEN, Mark.THIN)), 20_030)!!
        assertEquals(20_029L to false, open(300.0).let { it.figure.day to it.soFar })
        assertEquals(20_030L to true, open(25_000.0).let { it.figure.day to it.soFar })
        assertEquals(Lies.FAR_ABOVE, open(25_000.0).lies)
    }

    /** P3 asks for advice when something lasts. A fever may not become usual by lasting, and one odd day is no fever. */
    @Test
    fun whatLastsIsTold() {
        val calm = figures(around(60.0, 40))
        fun after(vararg then: Double) = newest(sleep, calm + figures(then.toList(), first = 20_040), 20_039L + then.size)!!
        assertEquals(listOf(false, false, true, true), listOf(after(90.0), after(90.0, 88.0), after(90.0, 88.0, 87.0), after(90.0, 88.0, 87.0, 89.0, 86.0, 85.0)).map { it.lasts })
        assertEquals(Lies.FAR_ABOVE, after(90.0, 88.0, 87.0, 89.0, 86.0, 85.0).lies)
        assertTrue("it has to be the last ones", !after(90.0, 88.0, 60.0).lasts && !after(90.0, 20.0, 90.0).lasts)
    }

    /** The limits were found on the seeds 640 to 651. Of ordinary days, about one in twenty may be called unusual. */
    @Test
    fun onOrdinaryDaysLittleIsUnusual() {
        for (sources in listOf(emptyList(), listOf("health.*"))) {
            var days = 0
            var alarms = 0
            var within = 0
            var all = 0
            for ((seed, habit) in (680L until 688L).zip(List(2) { Invented.Habit.entries.filter { it != Invented.Habit.STUDENT } }.flatten())) {
                val one = Invented(seed, 100, habit)
                val chronicle = Chronicle(one.without(*sources.toTypedArray()), one.start)
                val known = Kept((Chronicle.number(one.start)..Chronicle.number(one.end - 1)).map { chronicle.write(it, one.end) }).known(Side.WITH)
                val figures = Register.own.measures.associate { it.id to known.figures(it.id) }
                for (day in known.days.drop(20).dropLast(1)) {
                    val now = Newest.of(Register.own.measures, day.number) { id, from, to -> figures.getValue(id).filter { it.day in from..to } }.filter { it.usual != null && it.figure.day == day.number }
                    if (now.isEmpty()) continue
                    days++
                    if (now.any { it.lies.far }) alarms++
                    all += now.size
                    within += now.count { it.lies == Lies.WITHIN }
                }
            }
            assertTrue("without $sources: $alarms of $days", days > 500 && alarms <= days / 10)
            assertTrue("without $sources: $within of $all", within / all.toDouble() in 0.7..0.9)
        }
    }

    /** And a night of two hours stands out for each of them. */
    @Test
    fun onAnOddDayItSaysInWhat() {
        for (seed in 670L until 674L) {
            val one = Invented(seed, 60)
            val known = Kept.of(one).known(Side.WITH)
            val figures = Register.own.measures.associate { it.id to known.figures(it.id) }
            val last = figures.getValue("sleep_hours").last { it.valid }
            val odd = figures + ("sleep_hours" to figures.getValue("sleep_hours").map { if (it === last) Figure(it.measure, it.day, 1.5, it.way, it.share, it.seen, it.marks) else it })
            val now = Newest.of(Register.own.measures, last.day) { id, from, to -> odd.getValue(id).filter { it.day in from..to } }
            assertEquals("$seed", Lies.FAR_BELOW, now.single { it.measure.id == "sleep_hours" }.lies)
        }
    }
}
