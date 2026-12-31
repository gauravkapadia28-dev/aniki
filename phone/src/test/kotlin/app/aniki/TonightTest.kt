package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.engine.Chronicle
import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.Invented
import app.aniki.engine.NightForecasts
import app.aniki.engine.Side
import app.aniki.engine.find.MARKS
import app.aniki.made.Both
import app.aniki.made.Leads
import app.aniki.made.Looked
import app.aniki.made.Scribe
import app.aniki.made.Tonight
import app.aniki.store.Ledger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** E27 and S13: the rest of today, on an invented person. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TonightTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    /** A ledger that is filled as far as the clock has come. */
    private inner class Passing(val one: Invented) {
        private var clock = one.start
        val ledger = Ledger(app, "phone", "invented", "test", "passing.db") { clock }
        val both = Both(app, null)
        private val scribe = Scribe(app, ledger, both) { clock }
        val tonight = Tonight(ledger, both)
        private val entries = Chronicle.READS.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry }.sortedBy { it.t1 }
        private val lives = one.lives().sortedBy { it.started }
        private val begun = ArrayList<Long>()
        private var next = 0

        fun until(t: Long) {
            clock = t
            val from = next
            while (next < entries.size && entries[next].t1 <= t) next++
            ledger.append(entries.subList(from, next))
            while (begun.size < lives.size && lives[begun.size].started <= t) begun += ledger.begin(lives[begun.size].started, "test")
            begun.forEachIndexed { i, id -> ledger.alive(id, minOf(lives[i].alive, t)) }
            scribe.write()
            assertNull(scribe.trouble)
        }

        /** The entries for the rest of a day, as they are stored. */
        fun stored() = ledger.read(Forecasts.STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).sortedBy { it.id }.map { it.entry.key!! to Entry.text(it.entry.enc, it.entry.body) }
    }

    @Test
    fun atNoonTheRangeIsNarrowerThanInTheMorning() {
        val life = Passing(Invented(701, 100))
        val morning = HashMap<String, ArrayList<Double>>()
        val noon = HashMap<String, ArrayList<Double>>()
        for (d in 40 until 100) {
            val some = listOf(9L, 12L).map { hour ->
                life.until(life.one.start + d * DAY + hour * HOUR)
                val told = life.tonight.of(Side.WITH, life.one.start + d * DAY + hour * HOUR)
                val made = life.both.with
                val date = made.dates()!!.last
                for ((measure, whole) in told) {
                    val soFar = made.figures(measure, date, date).single().value!!
                    assertTrue("$d $measure ${whole.low} below $soFar", whole.low >= soFar)
                    assertTrue(whole.low <= whole.middle && whole.middle <= whole.high)
                }
                told
            }
            for (measure in some[0].keys intersect some[1].keys) {
                morning.getOrPut(measure) { ArrayList() }.add(some[0].getValue(measure).run { high - low })
                noon.getOrPut(measure) { ArrayList() }.add(some[1].getValue(measure).run { high - low })
            }
        }
        assertTrue("${morning.keys}", "steps" in morning && morning.getValue("steps").size >= 30)
        // Steps only: in some other measures of this person most of the day's spread is still open at noon, and the two differ by chance.
        assertTrue(noon.getValue("steps").average() < morning.getValue("steps").average())
    }

    @Test
    fun aboutEightInTenDaysEndWithinTheRange() {
        val one = Invented(702, 330)
        val ledger = Ledger(app, "phone", "invented", "test", null) { one.end }
        for (life in one.lives()) ledger.alive(ledger.begin(life.started, "test"), life.alive)
        ledger.append(Chronicle.READS.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry })
        val both = Both(app, null)
        Scribe(app, ledger, both) { one.end }.write()
        val made = both.with
        val dates = made.dates()!!.toList().dropLast(1).takeLast(300)
        assertEquals(300, dates.size)
        var held = 0
        var all = 0
        for (measure in listOf("steps", "screen_hours", "pickups", "notifications", "messages", "home_hours", "work_hours", "walk_hours")) {
            val figures = made.figures(measure)
            val parts = made.parts(measure).associateBy { it.day }
            MARKS.take(4).forEachIndexed { i, mark ->
                var inside = 0
                var told = 0
                for (date in dates) {
                    val so = parts[date] ?: continue
                    val came = figures.single { it.day == date }.value!!
                    val before = parts.values.filter { it.day < date }
                    val whole = Tonight.told(figures, before, date, so.values[i], mark.toDouble())?.whole ?: continue
                    assertTrue(whole.low >= so.values[i])
                    told++
                    if (came in whole.low..whole.high) inside++
                }
                held += inside
                all += told
            }
        }
        assertTrue("$held of $all", all > 1_000 && held.toDouble() / all in 0.75..0.85)
    }

    @Test
    fun openingNowTenTimesBetweenTwoMarksLeavesOneEntry() {
        val life = Passing(Invented(701, 70))
        val date = 60
        life.until(life.one.start + date * DAY + 12 * HOUR)
        val from = life.both.with.day(life.both.with.dates()!!.last)!!.from
        fun open(t: Long) {
            life.until(t)
            life.tonight.write(t)
        }
        for (i in 0 until 10) open(from + 6 * HOUR + i * 17 * 60_000L)
        val first = life.stored()
        assertEquals(listOf("alone/today", "with/today"), first.map { it.first.split('/').take(2).joinToString("/") }.sorted())
        for (entry in first.map { NightForecasts.read(it.second)!! }) {
            assertEquals(entry.from, entry.to)
            assertTrue(entry.all.isNotEmpty())
            assertTrue(entry.all.all { it.method == "tonight" && it.version == 1 && it.mark == 6 && it.low!! <= it.high!! && (it.fields["base"] as List<*>).size == 2 })
        }
        open(from + 9 * HOUR + 60_000)
        open(from + 10 * HOUR)
        assertEquals("the next mark adds one for each", 4, life.stored().size)
        assertEquals("never changed", first, life.stored().take(2))
    }

    @Test
    fun beforeTheFirstMarkAndWithoutEarlierDaysNothingIsWritten() {
        val life = Passing(Invented(701, 30))
        life.until(life.one.start + 10 * DAY + 14 * HOUR)
        life.tonight.write(life.one.start + 10 * DAY + 14 * HOUR)
        assertTrue(life.tonight.of(Side.WITH, life.one.start + 10 * DAY + 14 * HOUR).isEmpty())
        assertTrue(life.stored().isEmpty())
    }

    @Test
    fun theFirstForecastOfEachDateDecidesWhetherTheyLead() {
        val one = Invented(701, 100)
        val ledger = Ledger(app, "phone", "invented", "test", null) { one.end }
        for (life in one.lives()) ledger.alive(ledger.begin(life.started, "test"), life.alive)
        ledger.append(Chronicle.READS.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry })
        val both = Both(app, null)
        Scribe(app, ledger, both) { one.end }.write()
        val made = both.with
        val until = made.zones().day(made.chapters().filter { it.settled }.maxOf { it.to })
        val came = made.figures("steps").filter { it.valid && it.day < until }.takeLast(Forecasts.DAYS_TO_LEAD)

        var number = 0
        fun write(date: Long, mark: Int, low: Double, high: Double) {
            val row = Forecast(mapOf("method" to "tonight", "version" to 1, "choice" to "all", "measure" to "steps", "low" to low, "high" to high, "base" to listOf(0.0, 1_000_000.0), "mark" to mark))
            val entry = NightForecasts.of(Side.WITH, Forecasts.TODAY, date, date, listOf(row))
            ledger.append(listOf(Entry.packed(Forecasts.STREAM, one.end, one.end, 0, 1, entry.json(), "with/today/$date/${++number}")))
        }

        val leads = Leads(ledger, both, Looked(ledger) { 0 })
        for (f in came.drop(1)) write(f.day, 3, f.value!! - 1, f.value!! + 1)
        for (f in came.drop(1)) write(f.day, 6, 0.0, 2_000_000.0)
        assertFalse("one date is missing, however many entries there are", leads.tonightLeads(Side.WITH, "steps"))
        write(came[0].day, 3, came[0].value!! - 1, came[0].value!! + 1)
        assertTrue("the later and poorer ones don't count", leads.tonightLeads(Side.WITH, "steps"))
        assertFalse(leads.tonightLeads(Side.WITH, "screen_hours"))
        assertFalse(leads.tonightLeads(Side.ALONE, "steps"))
    }
}
