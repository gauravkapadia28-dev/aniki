package app.aniki.engine

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Life
import app.aniki.core.SeriesBuffer
import app.aniki.core.Streams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TreeMap

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** The course of a date, half hour by half hour: out of a ledger that is made for each case. */
class HoursTest {
    private val d = 20_000L

    /** [hour] o'clock of universal time on the date [date]. */
    private fun at(hour: Double, date: Long = d) = date * DAY + (hour * HOUR).toLong()

    private class Small(val zones: TreeMap<Long, Int>, private val lives: List<Life>) : Book {
        private val pages = ArrayList<Page>()
        fun zone(t: Long) = zones.floorEntry(t)?.value ?: zones.firstEntry().value
        fun keep(stream: String, from: Long, to: Long, vararg fields: Pair<String, Any?>) {
            pages += Page(pages.size + 1L, Entry.packed(stream, from, to, zone(from), 1, Json.obj(*fields), "${pages.size}"))
        }

        fun series(stream: String, vararg points: Pair<Long, Double>) {
            val buffer = SeriesBuffer(Streams[stream], ::zone, maxSpanMs = 12 * HOUR)
            val out = ArrayList<Entry>()
            for ((t, v) in points.sortedBy { it.first }) buffer.add(t, v)?.let { out += it }
            buffer.flush()?.let { out += it }
            for (e in out) pages += Page(pages.size + 1L, e)
        }

        override fun read(stream: String, from: Long, to: Long) = pages.filter { it.entry.stream == stream && it.t0 <= to && it.t1 >= from }.sortedBy { it.t0 }
        override fun lives() = lives
    }

    /** A recorder that was up for these times, and listened for steps all that time. */
    private fun book(vararg up: Pair<Long, Long> = arrayOf(at(0.0, d - 2) to at(0.0, d + 3)), zones: Map<Long, Int> = mapOf(0L to 0)) =
        Small(TreeMap(zones), up.map { Life(it.first, it.second, "test") }).also { book -> for ((from, _) in up) book.keep("recorder.source", from, from, "source" to "steps", "state" to "working") }

    private fun looked(vararg spans: Pair<Long, Long>) = Looks(emptyList(), spans.map { Span(it.first, it.second) }.ifEmpty { listOf(Span(at(0.0, d - 2), at(0.0, d + 3))) })

    private fun sleep(from: Long, to: Long, vararg up: Pair<Long, Long>) = Episode(Kind.SLEEP, from, to, 0.9, detail = mapOf("up" to up.map { listOf(it.first, it.second) }))
    private fun session(from: Long, to: Long) = Episode(Kind.SESSION, from, to, 0.99)

    private fun hours(book: Small, dates: LongRange, looks: Looks = looked(), sleeps: List<Episode> = emptyList(), sessions: List<Episode> = emptyList()): Map<Pair<String, Long>, DoubleArray> =
        Figures(book, Zones(book.zones), looks, sleeps, sessions, emptyMap(), emptyList(), Span(at(0.0, d - 2), at(0.0, d + 3)), Wrong.NOTHING).hours(dates).associate { (it.name to it.day) to it.values }

    @Test
    fun aNightAcrossMidnightLiesOnBothItsDates() {
        val book = book()
        val some = hours(book, d..d + 1, sleeps = listOf(sleep(at(23.25), at(7.0, d + 1), at(3.0, d + 1) to at(3.0 + 1.0 / 6, d + 1))))
        val first = some.getValue(Hours.ASLEEP to d)
        val second = some.getValue(Hours.ASLEEP to d + 1)
        assertEquals(listOf(0.0, 15.0, 30.0), first.slice(45..47))
        assertEquals(List(6) { 30.0 }, second.slice(0..5))
        assertEquals(20.0, second[6], 0.0)
        assertEquals(30.0, second[13], 0.0)
        assertEquals(0.0, second[14], 0.0)
    }

    @Test
    fun whereTheClockIsSetForwardTheSkippedHalfHoursAreGaps() {
        // At two o'clock it is three.
        val book = book(zones = mapOf(0L to 0, at(2.0) to 60))
        val some = hours(book, d..d, sessions = listOf(session(at(1.0), at(3.0))))
        val screen = some.getValue(Hours.SCREEN to d)
        assertEquals(listOf(30.0, 30.0), screen.slice(2..3))
        assertTrue(screen[4].isNaN() && screen[5].isNaN())
        assertEquals(listOf(30.0, 30.0, 0.0), listOf(screen[6], screen[7], screen[10]))
        assertTrue(some.getValue(Hours.STEPS to d)[4].isNaN())
        assertTrue(some.getValue(Hours.ASLEEP to d)[5].isNaN())
    }

    @Test
    fun whereItIsSetBackBothAreOne() {
        // At three o'clock it is two again.
        val book = book(zones = mapOf(0L to 60, at(2.0) to 0))
        book.series("phone.light", at(1.1) to 10.0, at(1.2) to 20.0, at(2.1) to 90.0)
        val some = hours(book, d..d, sessions = listOf(session(at(0.5), at(3.5))))
        val screen = some.getValue(Hours.SCREEN to d)
        assertEquals(listOf(30.0, 60.0, 60.0, 30.0), screen.slice(3..6))
        assertEquals(20.0, some.getValue(Hours.LIGHT to d)[4], 0.0)
        assertEquals(listOf(30.0, 120.0), screen.toList().byHour(Hours.SCREEN).slice(1..2))
    }

    @Test
    fun onAFlightTheHalfHoursFollowTheClockOfThePlace() {
        // Four hours to the east at ten o'clock, and back the next day, when the same hours come round twice.
        val book = book(zones = mapOf(0L to 0, at(10.0) to 240, at(10.0, d + 1) to 0))
        val some = hours(book, d..d + 1, sessions = listOf(session(at(9.5), at(10.5)), session(at(6.0, d + 1), at(14.0, d + 1))))
        val out = some.getValue(Hours.SCREEN to d)
        assertEquals(30.0, out[19], 0.0)
        assertTrue((20..27).all { out[it].isNaN() })
        assertEquals(30.0, out[28], 0.0)
        val back = some.getValue(Hours.SCREEN to d + 1)
        assertTrue((20..27).all { back[it] == 60.0 })
    }

    @Test
    fun anHourWithoutTheRecorderIsNotAZero() {
        val book = book(at(0.0, d - 1) to at(10.0), at(11.0) to at(12.0 + 19.0 / 60), at(13.0 + 9.0 / 60) to at(0.0, d + 1))
        book.series("phone.steps", at(7.0) to 1_000.0, at(8.0) to 1_100.0)
        val some = hours(book, d..d, looks = looked(at(0.0) to at(10.0), at(11.0) to at(24.0)), sessions = listOf(session(at(10.0 + 1.0 / 6), at(10.25))))
        val steps = some.getValue(Hours.STEPS to d)
        assertEquals(100.0, steps[15], 0.0)
        assertEquals(0.0, steps[19], 0.0)
        assertTrue(steps[20].isNaN() && steps[21].isNaN())
        assertEquals(0.0, steps[22], 0.0)
        assertTrue("19 of 30 minutes aren't enough", steps[24].isNaN())
        assertEquals("21 are", 0.0, steps[26], 0.0)
        val screen = some.getValue(Hours.SCREEN to d)
        assertEquals("what was seen is kept", 5.0, screen[20], 0.0)
        assertTrue(screen[21].isNaN())
    }

    private fun Small.heart(from: Double, app: String, vararg beats: Int) =
        keep("health.heart_rate", at(from), at(from + 1), "app" to app, "samples" to beats.mapIndexed { i, b -> listOf(i * 10 * MIN, b) })

    @Test
    fun theWatchBringsPulseAndTheStepsThatThePhoneMissed() {
        val book = book(at(0.0, d - 1) to at(6.0))
        book.heart(7.0, "one", 60, 70, 80, 90, 90, 90)
        book.heart(7.0, "other", 200)
        book.heart(8.0, "one", 70, 70, 70, 70, 70, 70)
        book.keep("health.steps", at(7.5) - 5 * MIN, at(7.5) + 5 * MIN, "app" to "one", "count" to 400)
        val some = hours(book, d..d, looks = looked(at(0.0) to at(6.0)))
        val pulse = some.getValue(Hours.PULSE to d)
        assertEquals(listOf(70.0, 90.0), pulse.slice(14..15))
        assertTrue(pulse[13].isNaN())
        val steps = some.getValue(Hours.STEPS to d)
        assertEquals("shared out over the two half hours", listOf(200.0, 200.0), steps.slice(14..15))
        assertEquals("worn, and nothing counted", 0.0, steps[16], 0.0)
        assertTrue("worn for only ten minutes of it", steps[13].isNaN())
        assertTrue("neither the phone nor the watch", steps[20].isNaN())
    }

    @Test
    fun lightInAPocketDoesNotCount() {
        val book = book()
        book.series("phone.near", at(9.0) to 0.0, at(9.5) to 5.0)
        book.series("phone.light", at(9.1) to 0.0, at(9.6) to 100.0, at(9.7) to 300.0)
        val light = hours(book, d..d).getValue(Hours.LIGHT to d)
        assertTrue(light[18].isNaN())
        assertEquals(200.0, light[19], 0.0)
    }

    @Test
    fun aDateWithNothingKnownHasNoCourse() {
        assertEquals(emptyMap<Pair<String, Long>, DoubleArray>(), hours(Small(TreeMap(mapOf(0L to 0)), emptyList()), d..d, looks = Looks(emptyList(), emptyList())))
    }

    @Test
    fun hoursAreAddedForCountsAndAveragedForTheRest() {
        val half = DoubleArray(48) { Double.NaN }.also { it[0] = 1.0; it[1] = 3.0; it[2] = 5.0 }.toList()
        assertEquals(24, half.byHour(Hours.STEPS).size)
        assertEquals(4.0, half.byHour(Hours.STEPS)[0], 0.0)
        assertTrue("half of it unknown", half.byHour(Hours.STEPS)[1].isNaN())
        assertEquals(listOf(2.0, 5.0), half.byHour(Hours.PULSE).take(2))
        assertTrue(half.byHour(Hours.PULSE)[2].isNaN())
    }

    private fun all(one: Invented, now: Long): List<Chapter> {
        val book = object : Book {
            override fun read(stream: String, from: Long, to: Long) = one.read(stream, from, minOf(to, now)).filter { it.t0 <= now }
            override fun lives() = one.lives().filter { it.started < now }.map { Life(it.started, minOf(it.alive, now), it.reason) }
        }
        return (Chronicle.number(one.start)..Chronicle.number(now - 1)).map { Chronicle(book, one.start).write(it, now) }
    }

    /** E1: no two chapters tell of the same date, and none is left out, also while a chapter is still growing. */
    @Test
    fun eachDateIsToldByOneChapterOnly() {
        val one = Invented(402, 70, Invented.Habit.SHIFTS)
        val noon = one.start + 60 * DAY + DAY / 2
        for (now in listOf(one.end, noon, Chronicle.LENGTH * (Chronicle.number(one.start) + 2) + 3 * HOUR)) {
            val chapters = all(one, now)
            val dates = chapters.flatMap { c -> c.hours.map { it.day }.distinct() }
            assertEquals(dates.distinct(), dates)
            assertEquals((dates.first()..dates.last()).toList(), dates)
            assertEquals(Math.floorDiv(one.start + one.zone(one.start) * MIN, DAY), dates.first())
            assertEquals(Math.floorDiv(now - 1 + one.zone(now - 1) * MIN, DAY), dates.last())
        }
        val chapters = all(one, one.end)
        assertTrue(chapters.flatMap { it.hours }.map { it.name }.toSet().containsAll(listOf(Hours.PULSE, Hours.STEPS, Hours.SCREEN, Hours.LIGHT, Hours.ASLEEP)))
        val night = chapters.flatMap { it.hours }.filter { it.name == Hours.ASLEEP }
        val asleep = night.sumOf { h -> h.values.filter { !it.isNaN() }.sum() } / 60 / night.size
        assertTrue("$asleep hours a night", asleep in 6.0..10.0)
        // The newest date isn't over, so what hasn't come is a gap.
        val today = all(one, noon).flatMap { it.hours }.filter { it.name == Hours.SCREEN }.maxBy { it.day }
        assertTrue(today.values.takeLast(8).all { it.isNaN() })
    }

    @Test
    fun aNightsWorkIsHandedTheHours() {
        val values = DoubleArray(48) { it.toDouble() }
        val planted = Planted(1)
        val inner = planted.known(mapOf("steps" to planted.noise()))
        val known = object : Known by inner {
            override fun hours(name: String) = if (name == Hours.PULSE) mapOf(19_000L to values) else emptyMap()
        }
        var seen: Map<Long, DoubleArray> = emptyMap()
        val computes = mapOf("look" to Computation { work -> seen = work.known.hours(Hours.PULSE); emptyMap() })
        val register = Register.of(
            mapOf("sleep" to """{"measures":[{"id":"steps","title":"T","unit":"number","high":"h","low":"l","ways":[{"id":"invented","title":"W","from":"series","stream":"phone.steps","field":"steps","take":"sum","seen":["value"]}]}],"methods":[{"id":"a","title":"T","question":"Q?","reads":["steps"],"compute":"look","view":"day","days":14,"expects":"E","origin":"O"}]}"""),
            computes = computes.keys,
        )
        val store = object : Results by Kept(emptyList()) {
            override fun known(side: Side) = known
        }
        Night(register, store, computes).work()
        assertEquals(values.toList(), seen[19_000L]?.toList())
        assertEquals(listOf(19_000L), Chosen(known) { true }.hours(Hours.PULSE).keys.toList())
        assertTrue(Chosen(known) { false }.hours(Hours.PULSE).isEmpty())
    }
}
