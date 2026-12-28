package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** Numbers that a function works out of the readings. */
class WorkingsTest {
    private val one = Invented(618, 70)

    private fun evening(day: WorkingDay, stream: String = "phone.notices") =
        day.pages(stream, day.zones.time(day.day.number, 18.0), day.zones.time(day.day.number + 1, 0.0)).size

    private val notices = Reading(setOf("phone.notices")) { Amount(evening(it).toDouble()) }

    private fun measure(id: String, reading: Reading, guna: Boolean = false) =
        Measure(id, "Number $id", "times", listOf(Way("worked", "worked out from the readings", From.WORKED, Take.LAST, listOf(Seen.Value), 0.5, by = id, working = reading)), guna = guna)

    private fun chapters(measures: List<Measure>, book: Book = one, now: Long = one.end) =
        Chronicle(book, one.start, measures).let { c -> (Chronicle.number(one.start)..Chronicle.number(now - 1)).map { c.write(it, now) } }

    private fun values(measures: List<Measure>, id: String = measures.first().id, book: Book = one, now: Long = one.end) =
        chapters(measures, book, now).flatMap { it.figures }.filter { it.measure == id }.associate { it.day to it.value }

    private fun days(now: Long = one.end) = chapters(emptyList(), now = now).flatMap { it.days }

    private fun counted(book: Book, number: Long): Double {
        val zones = Zones.of(book, one.start, one.end)
        val from = zones.time(number, 18.0)
        val to = zones.time(number + 1, 0.0)
        return book.read("phone.notices", from, to).count { it.t0 >= from && it.t0 < to }.toDouble()
    }

    @Test
    fun aWorkingThatCountsTheNoticesOfAnEveningGivesItsNumber() {
        val found = values(listOf(measure("evening", notices)))
        // A day that began after its own evening, or ended before it, has less of it in reach.
        val whole = days().filter { d -> Zones.of(one, one.start, one.end).let { d.from <= it.time(d.number, 18.0) && d.to >= it.time(d.number + 1, 0.0) } }
        assertTrue("${whole.size}", whole.size > 40)
        assertEquals(whole.map { counted(one, it.number) }, whole.map { found[it.number] })
        assertTrue(found.values.sumOf { it ?: 0.0 } > 0)
    }

    @Test
    fun aStreamThatArrivesAMonthLateChangesTheSameDay() {
        val measures = listOf(measure("evening", notices))
        val day = days()[20]
        val t = Zones.of(one, one.start, one.end).time(day.number, 19.0)
        val late = one.with(Invented.Said("phone.notices", t, t, "app" to "some.app", "kind" to "msg"))
        assertEquals(values(measures).getValue(day.number)!! + 1, values(measures, book = late).getValue(day.number)!!, 0.0)
        assertTrue("phone.notices" in Chronicle.reads(measures))
        assertTrue(Chronicle.reach(Chronicle.number(day.from), measures).touches(Span(t, t + 1)))
    }

    @Test
    fun aStreamThatWasNotNamedCannotBeReadAndTheOthersGoOn() {
        val asked = ArrayList<String>()
        fun sly(id: String, what: (WorkingDay) -> Any?) = measure(id, Reading(setOf("phone.notices")) { day ->
            runCatching { what(day) }.onSuccess { asked += id }.getOrThrow()
            Amount(1.0)
        })
        val bad = listOf(
            sly("pages") { it.pages("phone.calls", it.day.from, it.day.to) }, sly("samples") { it.samples("phone.light", "light", it.day.from, it.day.to) },
            sly("night") { it.night }, sly("sleeps") { it.episodes(Kind.SLEEP) }, sly("stays") { it.stays(Role.HOME) }, sly("steps") { it.steps(it.day.from, it.day.to) }, sly("looks") { it.looks },
        )
        val all = chapters(bad + measure("evening", notices))
        assertEquals(emptyList<String>(), asked)
        assertEquals(setOf("evening"), all.flatMap { it.figures }.map { it.measure }.toSet())
        for (chapter in all.filter { it.days.isNotEmpty() }) {
            assertEquals(bad.map { "Aniki couldn't work out the number “${it.title}” for some days." }, chapter.trouble)
        }
        assertEquals(values(listOf(measure("evening", notices))), all.flatMap { it.figures }.associate { it.day to it.value })
    }

    @Test
    fun whatIsNamedCanBeReadAndStopsAtTheDaysAskedFor() {
        val streams = Chronicle.USES.values.flatten().toSet() + "phone.notices"
        var seen = 0
        for (before in 0..2) for (after in 0..2) {
            val reading = Reading(streams, before, after) { day ->
                val a = day.day.from - before * DAY
                val b = day.day.to + after * DAY
                val pages = day.pages("phone.notices", 0, Long.MAX_VALUE)
                assertTrue(pages.all { it.t0 >= a && it.t0 < b })
                assertTrue(day.samples("phone.light", "light", 0, Long.MAX_VALUE).all { it.first >= a && it.first < b })
                assertTrue((Kind.entries.flatMap { day.episodes(it) }).all { it.from >= a && it.from < b && it.to <= b })
                assertTrue(Role.entries.flatMap { day.stays(it) }.all { it.to <= b && it.to > a })
                assertTrue(day.looks.all { it.from >= a && it.from < b })
                assertTrue(day.listening("screen").all { it.from >= a && it.to <= b })
                assertNull(day.steps(b, b + DAY))
                if (day.night != null) seen++
                Amount(pages.size.toDouble())
            }
            val all = chapters(listOf(measure("all", Reading(streams + "phone.light", before, after, reading.of))))
            assertEquals(emptyList<String>(), all.flatMap { it.trouble })
            assertTrue(all.flatMap { it.figures }.count { it.value != null } > 40)
        }
        assertTrue(seen > 100)
    }

    /** The value waits for the last day that it needs, also where that day lies past the end of its chapter. */
    @Test
    fun aDayThatNeedsLaterDaysIsAGapUntilThoseAreOver() {
        for (after in 1..2) {
            val later = Reading(setOf("phone.notices"), after = after) { day -> Amount(day.pages("phone.notices", day.day.to, day.day.to + after * DAY).size.toDouble()) }
            val measures = listOf(measure("later", later))
            fun truth(d: Day) = one.read("phone.notices", d.to, d.to + after * DAY).count { it.t0 >= d.to && it.t0 < d.to + after * DAY }.toDouble()
            val found = values(measures)
            val days = days()
            for (d in days) assertEquals("after $after, day ${d.number}", if (d.to + after * DAY < one.end) truth(d) else null, found[d.number])
            // Every chapter as it is once it has settled, with nothing later to be had.
            val chronicle = Chronicle(one, one.start, measures)
            for (number in Chronicle.number(one.start)..Chronicle.number(one.end - 1)) {
                val at = Chronicle.reach(number, measures).to
                if (at > one.end) continue
                val chapter = chronicle.write(number, at)
                assertTrue(chapter.settled)
                val values = chapter.figures.associate { it.day to it.value }
                for (d in chapter.days) assertEquals("after $after, chapter $number, day ${d.number}", truth(d), values[d.number])
            }
        }
    }

    @Test
    fun theVersionAloneIsTheSameWithAndWithoutEntries() {
        val guna = Reading(setOf("guna.food", "phone.notices")) { Amount(it.pages("guna.food", it.day.from, it.day.to).size.toDouble()) }
        val register = listOf(measure("evening", notices), Measure("mixed", "Mixed", "times", measure("food", guna).ways + measure("evening", notices).ways))
        val entered = one.with(*(1..60).map { d -> (one.start + d * DAY).let { Invented.Said("guna.food", it, it, "payload" to mapOf("name" to "dish"), key = "$d@1") } }.toTypedArray())
        val own = Register.of(emptyMap(), six = mapOf("a.json" to file(worked("food", "food"), worked("noticed", "noticed"))), workings = mapOf("food" to guna, "noticed" to notices))
        assertEquals(listOf("noticed"), own.on(Side.ALONE).measures.map { it.id })
        assertEquals(listOf("food", "noticed"), own.on(Side.WITH).measures.map { it.id })
        val alone = Register.of(emptyMap(), six = mapOf("a.json" to file(worked("mixed", "food", "noticed"))), workings = mapOf("food" to guna, "noticed" to notices)).on(Side.ALONE).measures
        assertEquals(listOf("noticed"), alone.single().ways.map { it.id })
        fun told(measures: List<Measure>, book: Book) = chapters(measures, Side.ALONE.of(book)).flatMap { it.figures }.map { it.toString() }
        val without = told(register.take(1), one)
        assertFalse(without.isEmpty())
        assertEquals(without, told(register.take(1), entered))
        assertEquals(told(alone, one), told(alone, entered))
    }

    @Test
    fun theRegisterRefusesAWorkedWayThatIsNotInOrder() {
        val some = mapOf("evening" to notices)
        fun why(way: String) = Register.of(emptyMap(), six = mapOf("a.json" to file(entry("evening", way))), workings = some).refused.singleOrNull()?.why
        val fine = """"from":"worked","by":"evening","during":"day","take":"last","seen":["value"]"""
        assertNull(why(fine))
        assertNull(why(""""from":"worked","by":"evening","seen":["value"]"""))
        assertEquals("only a worked way names its working in \"by\"", why(""""from":"worked","seen":["value"]"""))
        assertEquals("nothing works out \"noon\"", why(""""from":"worked","by":"noon","seen":["value"]"""))
        for (name in listOf("stream", "kind", "tie", "field", "role", "where", "unless", "none")) assertEquals("a worked way has no \"$name\"", why("$fine,\"$name\":\"x\""))
    }

    private fun entry(id: String, vararg ways: String) =
        """{"id":"$id","title":"Number $id","unit":"times","idea":"1.1","high":"much","low":"little","ways":[${ways.withIndex().joinToString { (i, w) -> """{"id":"${if (ways.size == 1) "worked" else "w$i"}","title":"worked out",$w}""" }}]}"""

    private fun worked(id: String, vararg by: String) =
        """{"id":"$id","title":"Number $id","unit":"times","idea":"1.1","high":"much","low":"little","ways":[${by.joinToString { """{"id":"$it","title":"worked out","from":"worked","by":"$it","seen":["value"]}""" }}]}"""

    private fun file(vararg measures: String) = """{"chapter":"tools","measures":[${measures.joinToString()}]}"""
}
