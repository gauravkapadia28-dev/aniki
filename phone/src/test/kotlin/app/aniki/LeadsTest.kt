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
import app.aniki.made.Both
import app.aniki.made.Leads
import app.aniki.made.Looked
import app.aniki.made.Scribe
import app.aniki.store.Ledger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val DAY = 24 * 3_600_000L

/** E17 and E27: the days to come of an invented person, as they are written and when they lead. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LeadsTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val one = Invented(701, 100)

    private fun ledger(): Ledger {
        val ledger = Ledger(app, "phone", "invented", "test", null) { one.end }
        for (life in one.lives()) ledger.alive(ledger.begin(life.started, "test"), life.alive)
        ledger.append(Chronicle.READS.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry })
        return ledger
    }

    private fun Ledger.stored() = read(Forecasts.STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).sortedBy { it.id }.map { it.entry.key!! to Entry.text(it.entry.enc, it.entry.body) }

    private fun night(ledger: Ledger): Both {
        val both = Both(app, null)
        Scribe(app, ledger, both) { one.end }.run {
            write()
            assertTrue("$trouble", find())
            assertTrue("$trouble", play())
            assertNull(trouble)
        }
        return both
    }

    @Test
    fun theDaysPlayedAreWrittenOnceAndTheSameAgain() {
        val ledger = ledger()
        val both = night(ledger)
        val written = ledger.stored()
        assertEquals(listOf("alone/day", "alone/week", "with/day", "with/week"), written.map { it.first.split('/').take(2).joinToString("/") }.sorted())
        val entries = written.map { NightForecasts.read(it.second)!! }
        assertTrue(entries.all { e -> e.all.size > 3 && e.all.all { it.method == "outlook" && it.low!! <= it.high!! } })

        val scribe = Scribe(app, ledger, both) { one.end }
        assertTrue(scribe.play())
        assertEquals("nothing is added the second time", written, ledger.stored())
        assertTrue("there is no time", !scribe.play { false })
        assertNull(scribe.trouble)

        val again = ledger()
        night(again)
        assertEquals(written, again.stored())

        // What the methods expect for the same date goes into entries of its own, with the next number.
        scribe.work()
        val added = ledger.stored().drop(written.size)
        assertTrue("${added.map { it.first }}", added.any { it.first.startsWith("with/day/") && it.first.endsWith("/2") })
    }

    @Test
    fun aForecastThatWasBetterOftenEnoughLeads() {
        val ledger = ledger()
        val both = Both(app, null)
        Scribe(app, ledger, both) { one.end }.write()
        val made = both.with
        val zones = made.zones()
        val until = zones.day(made.chapters().filter { it.settled }.maxOf { it.to })
        val came = made.figures("steps").filter { it.valid && it.day < until }.takeLast(Forecasts.DAYS_TO_LEAD)
        assertEquals(Forecasts.DAYS_TO_LEAD, came.size)
        val next = made.dates()!!.last + 1

        fun write(date: Long, low: Double, high: Double) {
            val row = Forecast(mapOf("method" to "outlook", "version" to 1, "choice" to "all", "measure" to "steps", "low" to low, "high" to high, "base" to listOf(0.0, 1_000_000.0)))
            val entry = NightForecasts.of(Side.WITH, Forecasts.DAY, date, date, listOf(row))
            ledger.append(listOf(Entry.packed(Forecasts.STREAM, one.end, one.end, 0, 1, entry.json(), "with/day/$date/1")))
        }

        val leads = Leads(ledger, both, Looked(ledger) { one.zone(it) })
        write(next, 1.0, 2.0)
        for (f in came.drop(1)) write(f.day, f.value!! - 1, f.value!! + 1)
        assertNull("one date is missing", leads.lead(Side.WITH, "steps", "day", next))
        write(came[0].day, came[0].value!! - 1, came[0].value!! + 1)
        assertEquals(2.0, leads.lead(Side.WITH, "steps", "day", next)!!.high!!, 0.0)
        assertNull(leads.lead(Side.WITH, "steps", "day", next + 1))
        assertNull(leads.lead(Side.WITH, "steps", "week", next))
        assertNull(leads.lead(Side.WITH, "sleep_hours", "day", next))
        assertNull(leads.lead(Side.ALONE, "steps", "day", next))

        // It held every time and leads. The usual day did too, but its range has this one in it, so it says nothing else.
        val answers = leads.answers(Side.WITH, "day", "steps", next)
        assertEquals("outlook" to 95, answers.first().let { it.rival.method to it.sure })
        assertEquals(2.0, answers.first().row.high!!, 0.0)
        assertEquals(1, answers.size)
        assertTrue("nothing is written for that date", leads.answers(Side.WITH, "day", "steps", next + 1).isEmpty())
    }
}
