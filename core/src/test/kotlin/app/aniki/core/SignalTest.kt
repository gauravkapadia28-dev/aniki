package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class SignalTest {
    @Test
    fun eventTimeAllowsForLateBatches() {
        val clock = BootClock({ 1_000_000L }, { 500_000_000_000L }) // up for 500 s
        assertEquals(1_000_000L, clock.wall(500_000_000_000L))
        assertEquals(1_000_000L - 300_000, clock.wall(200_000_000_000L)) // five minutes old
        assertEquals("an impossible stamp falls back to now", 1_000_000L, clock.wall(9_000_000_000_000L))
    }

    @Test
    fun thinnerKeepsChangesAndSignsOfLife() {
        val thin = Thinner(step = 1.0, share = 0.1, minGapMs = 1_000, maxGapMs = 60_000)
        fun offer(t: Long, v: Double) = mutableListOf<Pair<Long, Double>>().also { kept -> thin.offer(t, v) { a, b -> kept += a to b } }
        assertEquals(listOf(0L to 100.0), offer(0, 100.0))
        assertEquals("too soon", emptyList<Pair<Long, Double>>(), offer(200, 400.0))
        assertEquals("a flicker back is forgotten", emptyList<Pair<Long, Double>>(), offer(500, 100.0))
        assertEquals(listOf(1_000L to 200.0), offer(1_000, 200.0))
        assertEquals("too small a change", emptyList<Pair<Long, Double>>(), offer(5_000, 200.5))
        assertEquals("still there after a minute", listOf(61_000L to 200.5), offer(61_000, 200.5))
        assertEquals("a tenth of a dim light counts", listOf(63_000L to 0.5), offer(63_000, 0.5))
        assertEquals(listOf(65_000L to 0.6), offer(65_000, 0.6))
        assertEquals("the clock was put back", listOf(1_000L to 0.6), offer(1_000, 0.6))
    }

    @Test
    fun thinnerKeepsAChangeThatLasted() {
        val thin = Thinner(step = 1.0, share = 0.1, minGapMs = 1_000, maxGapMs = 600_000)
        val kept = mutableListOf<Pair<Long, Double>>()
        fun offer(t: Long, v: Double) = thin.offer(t, v) { a, b -> kept += a to b }
        offer(0, 5.0) // dark
        offer(300, 800.0) // light on, then nothing for an hour because nothing changes
        offer(3_600_000, 5.0) // light off
        assertEquals(listOf(0L to 5.0, 300L to 800.0, 3_600_000L to 5.0), kept)
        offer(3_600_400, 90.0)
        thin.settle { a, b -> kept += a to b }
        thin.settle { a, b -> kept += a to b }
        assertEquals(3_600_400L to 90.0, kept.last())
        assertEquals(4, kept.size)
    }

    @Test
    fun motionTellsRestFromShaking() {
        val lines = mutableListOf<Pair<Long, DoubleArray>>()
        val bins = MotionBinner { t, v -> lines += t to v }
        for (i in 0 until 200) bins.add(i * 100L, 0.0, 0.0, 9.81)
        for (i in 200 until 300) bins.add(i * 100L, 0.0, 0.0, 9.81 + 3 * sin(i * 1.3))
        bins.close()
        assertEquals(3, lines.size)
        assertEquals(listOf(0L, 10_000L, 20_000L), lines.map { it.first })
        assertEquals(9.81, lines[0].second[2], 1e-9)
        assertEquals(0.0, lines[1].second[3], 1e-6)
        assertEquals(100.0, lines[1].second[5], 0.0)
        assertTrue(lines[2].second[3] > 1.5)
        assertTrue(lines[2].second[4] > 100)
        bins.close()
        assertEquals("nothing left to close", 3, lines.size)
    }

    @Test
    fun coverageFindsTheHoles() {
        val hour = 3_600_000L
        val lives = listOf(
            Life(0, 10 * hour, "started", "low memory"),
            Life(12 * hour, 20 * hour, "restarted", "update"),
            Life(20 * hour + 30_000, 24 * hour, "updated"),
        )
        val c = Coverage.of(lives, 0, 24 * hour)
        assertEquals(1, c.gaps.size)
        assertEquals(2 * hour, c.longest!!.length)
        assertEquals("low memory", c.longest!!.why)
        assertEquals(22.0 / 24, c.share, 1e-9)
        assertEquals(3, c.lives)

        val late = Coverage.of(lives, 11 * hour, 24 * hour)
        assertEquals("the window opens inside the hole", hour, late.longest!!.length)
        assertEquals("low memory", late.longest!!.why)

        val stopped = Coverage.of(lives.take(1), 0, 20 * hour)
        assertEquals("still down at the end", 10 * hour, stopped.longest!!.length)

        val fresh = Coverage.of(listOf(Life(5 * hour, 6 * hour)), 0, 6 * hour)
        assertEquals("time before the first start doesn't count", 1.0, fresh.share, 0.0)
        assertEquals(0.0, Coverage.of(emptyList(), 0, hour).share, 0.0)
    }

    @Test
    fun drainIgnoresTheCharger() {
        val hour = 3_600_000L
        val readings = listOf(
            Charge(0, 90.0, false, false), Charge(hour, 89.0, false, false), Charge(2 * hour, 88.0, false, false),
            Charge(3 * hour, 80.0, false, true), Charge(4 * hour, 100.0, true, false), Charge(5 * hour, 99.0, false, false),
        )
        assertEquals(1.0, Drain.of(readings, screen = false).perHour!!, 1e-9)
        assertEquals(10.0 / 3, Drain.of(readings).perHour!!, 1e-9)
        assertNull(Drain.of(readings.take(1)).perHour)
    }

    @Test
    fun ratesCountForTheMomentOfTheReading() {
        val hour = 3_600_000L
        val rates = Rates(0, screenOn = true)
        repeat(60) { rates.seen("light", it * 60_000L) }
        rates.screen(hour, false)
        rates.seen("light", hour - 1) // delivered late, taken while the screen was on
        rates.seen("pressure", hour + 5)
        rates.screen(hour + 1, false) // no change
        val report = rates.report(3 * hour).associateBy { it.sensor }
        assertEquals(61.0, report["light"]!!.on!!, 1e-6)
        assertEquals(0.0, report["light"]!!.off!!, 1e-6)
        assertEquals(0.5, report["pressure"]!!.off!!, 1e-6)
    }

    /** Rows of `watch.beats`: the time of a reading, its beats with their flags, and what it says of itself. */
    private class Rows {
        private val t = ArrayList<Long>()
        private val columns = List(4) { ArrayList<Double>() }

        fun reading(at: Long, status: Double, vararg beats: Pair<Int, Int>) = apply {
            for ((interval, flag) in if (beats.isEmpty()) listOf(null to null) else beats.asList()) {
                t += at
                columns[0] += interval?.toDouble() ?: Double.NaN
                columns[1] += flag?.toDouble() ?: Double.NaN
                columns[2] += 60.0
                columns[3] += status
            }
        }

        fun series(from: Int = 0, to: Int = t.size) = Series(t.subList(from, to).toLongArray(), Array(4) { columns[it].subList(from, to).toDoubleArray() })
    }

    private val evening = 1_797_900_000_000L

    /** Ten minutes as a sleeping watch sends them: the beats on the first reading, the seconds after it empty. */
    private fun asleep(from: Long, status: Double = 1.0, flag: (Int) -> Int = { 0 }) = Rows().apply {
        reading(from, status, *Array(600) { 1000 + (it % 7) * 5 - 15 to flag(it) })
        for (i in 1 until 600) reading(from + i * 1000L, 1.0)
    }

    @Test
    fun beatsOfAnAwakeWatchEndAtTheirReading() {
        val rows = Rows()
        for (i in 0 until 20) rows.reading(evening + i * 1000L, 1.0, 1000 to 0)
        val beats = Beats.read(listOf(rows.series()))
        assertEquals(List(20) { evening + it * 1000L }, beats.map { it.t })
        assertTrue(beats.all { it.usable })
    }

    @Test
    fun beatsOfASleepingWatchFollowTheirReading() {
        val rows = asleep(evening)
        val beats = Beats.read(listOf(rows.series()))
        assertEquals(600, beats.size)
        assertEquals(evening + 985, beats.first().t)
        assertEquals("ten minutes later, not ten minutes before", evening + 600_000.0, beats.last().t.toDouble(), 2_000.0)
        assertTrue(beats.zipWithNext().all { (a, b) -> a.t < b.t })
        // The ledger may cut the block in the middle of a reading, and a watch may send the same minutes twice.
        assertEquals(beats.map { it.t }, Beats.read(listOf(rows.series(0, 250), rows.series(250))).map { it.t })
        assertEquals(600.0, Beats.read(listOf(rows.series(), rows.series())).size.toDouble(), 3.0)
    }

    @Test
    fun onlyBelievableBeatsAreUsable() {
        fun usable(rows: Rows) = Beats.read(listOf(rows.series())).count { it.usable }
        assertEquals("the watch doubts every tenth", 540, usable(asleep(evening) { if (it % 10 == 0) -1 else 0 }))
        assertEquals("a watch that doubts them all says nothing", 600, usable(asleep(evening) { -1 }))
        assertEquals("the first reading has no rate yet, but its beats are good", 600, usable(asleep(evening, status = 0.0)))
        assertEquals("the first reading is mostly noise", 0, usable(asleep(evening, status = 0.0) { if (it % 2 == 0) -1 else 0 }))
        for (bad in listOf(-1.0, -3.0, -10.0)) assertEquals("off the wrist or in motion", 0, usable(asleep(evening, status = bad)))

        val strays = Rows()
        for (i in 0 until 40) {
            val interval = when (i) {
                10 -> 500 // an extra beat splits one interval in two
                11 -> 480
                25 -> 1980 // a missed one joins two
                30 -> 2500 // no heart at rest is this slow
                else -> 990
            }
            strays.reading(evening + i * 1000L, 1.0, interval to 0)
        }
        val judged = Beats.read(listOf(strays.series()))
        assertEquals(listOf(10, 11, 25, 30), judged.indices.filterNot { judged[it].usable })
        assertTrue("a few beats alone prove nothing", Beats.read(listOf(Rows().reading(evening, 1.0, 900 to 0, 910 to 0).series())).none { it.usable })
    }

    @Test
    fun nightCountsUsableBeats() {
        val hour = 3_600_000L
        val night = Rows()
        // Eight hours, ten minutes at a time. In the last hour the watch lies on the table.
        for (part in 0 until 48) {
            val from = evening + part * 600_000L
            val status = if (part < 42) 1.0 else -3.0
            night.reading(from, status, *Array(600) { 1000 to 0 })
            for (i in 1 until 600) night.reading(from + i * 1000L, status)
        }
        val battery = listOf(Charge(evening, 88.0, false), Charge(evening + 6 * hour, 71.0, false))
        val read = Beats.night(evening, evening + 12 * hour, listOf(night.series()), battery)
        assertEquals(48 * 600, read.beats)
        assertEquals(42 * 600, read.usable)
        assertEquals(8.0, read.hours, 0.1)
        assertEquals(88.0, read.levelAtStart!!, 0.0)
        assertEquals(71.0, read.levelAtEnd!!, 0.0)
        assertEquals("only what lies in it counts", 3 * 3600 - 1, Beats.night(evening, evening + 3 * hour, listOf(night.series()), battery).beats)
    }
}
