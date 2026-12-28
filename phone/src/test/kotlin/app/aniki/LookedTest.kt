package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Chapter
import app.aniki.engine.Day
import app.aniki.engine.Figure
import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.NightForecasts
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.made.Both
import app.aniki.made.Leads
import app.aniki.made.Looked
import app.aniki.store.Ledger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val DAY = 24 * 3_600_000L

/** E17: forecasts that were seen beforehand are kept apart from the rest. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LookedTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val first = 100L

    private fun ledger() = Ledger(app, "phone", "invented", "test", null) { 0L }

    /** A finished chapter of [days] dates, each with a valid figure of 100 steps. */
    private fun made(days: Int): Both {
        val both = Both(app, null)
        val numbers = (0 until days).map { first + it }
        val figures = numbers.map { Figure("steps", it, 100.0, "watch", 1.0, emptyMap()) }
        val chapter = Chapter(
            1, first * DAY, (first + days) * DAY, true,
            days = numbers.map { Day(it, it * DAY, (it + 1) * DAY, true) }, zones = mapOf(0L to 0), figures = figures,
        )
        for (side in Side.entries) both.of(side).put(chapter, 0, Register.own.print)
        return both
    }

    private fun write(ledger: Ledger, side: Side, date: Long, low: Double, high: Double, base: List<Double>) {
        val row = Forecast(mapOf("method" to "outlook", "version" to 1, "choice" to "all", "measure" to "steps", "low" to low, "high" to high, "base" to base))
        val entry = NightForecasts.of(side, Forecasts.DAY, date, date, listOf(row))
        ledger.append(listOf(Entry.packed(Forecasts.STREAM, date * DAY, date * DAY, 0, 1, entry.json(), "${side.name.lowercase()}/day/$date/1")))
    }

    @Test
    fun notingTheSameTwiceLeavesOneEntry() {
        val ledger = ledger()
        val looked = Looked(ledger) { 0 }
        looked.note(Side.WITH, "day", 123)
        looked.note(Side.WITH, "day", 123)
        val entries = ledger.read("made.looked", 0, Long.MAX_VALUE / 2, Int.MAX_VALUE)
        assertEquals(1, entries.size)
        assertEquals("with@day@123", entries.single().entry.key)
        val fields = Json.fields(Entry.text(entries.single().entry.enc, entries.single().entry.body))
        assertEquals("with", fields["side"])
        assertEquals("day", fields["view"])
        assertEquals(123L, (fields["date"] as Number).toLong())
        assertEquals(setOf(123L), looked.dates(Side.WITH, "day"))
        assertEquals(emptySet<Long>(), looked.dates(Side.WITH, "week"))
        assertEquals(emptySet<Long>(), looked.dates(Side.ALONE, "day"))
    }

    @Test
    fun aScoreChangesSidesInCameWhenItsDateIsNoted() {
        val both = made(10)
        val ledger = ledger()
        val looked = Looked(ledger) { 0 }
        val leads = Leads(ledger, both, looked)
        val held = first + 1
        val missed = first + 2
        write(ledger, Side.WITH, held, 99.0, 101.0, listOf(0.0, 1_000.0))
        write(ledger, Side.WITH, missed, 0.0, 1.0, listOf(0.0, 1_000.0))

        val before = leads.came(Side.WITH, "day")
        assertEquals(1, before.first.right)
        assertEquals(2, before.first.of)
        assertEquals(0, before.second.right)
        assertEquals(0, before.second.of)

        looked.note(Side.WITH, "day", held)
        val after = leads.came(Side.WITH, "day")
        assertEquals(0, after.first.right)
        assertEquals(1, after.first.of)
        assertEquals(1, after.second.right)
        assertEquals(1, after.second.of)
    }

    @Test
    fun withTwentySevenUnlookedAllCountAndWithTwentyEightOnlyThose() {
        val target = first + 50

        // 27 unseen and 10 seen, all good: all 37 count, so the lead stands.
        val both = made(50)
        val ledger = ledger()
        val looked = Looked(ledger) { 0 }
        val leads = Leads(ledger, both, looked)
        write(ledger, Side.WITH, target, 0.0, 1.0, listOf(0.0, 1.0))
        for (i in 0 until 37) {
            val date = first + i
            write(ledger, Side.WITH, date, 100.0, 100.0, listOf(99.5, 100.5))
            if (i >= 27) looked.note(Side.WITH, "day", date)
        }
        assertNotNull(leads.lead(Side.WITH, "steps", "day", target))

        // 28 unseen and 10 seen, the seen ones poor: only the 28 unseen count, so the lead still stands.
        val other = made(50)
        val otherLedger = ledger()
        val otherLooked = Looked(otherLedger) { 0 }
        val otherLeads = Leads(otherLedger, other, otherLooked)
        write(otherLedger, Side.WITH, target, 0.0, 1.0, listOf(0.0, 1.0))
        for (i in 0 until 28) write(otherLedger, Side.WITH, first + i, 100.0, 100.0, listOf(99.5, 100.5))
        for (i in 28 until 38) {
            val date = first + i
            write(otherLedger, Side.WITH, date, 0.0, 1_000.0, listOf(99.95, 100.05))
            otherLooked.note(Side.WITH, "day", date)
        }
        assertNotNull(otherLeads.lead(Side.WITH, "steps", "day", target))
    }
}
