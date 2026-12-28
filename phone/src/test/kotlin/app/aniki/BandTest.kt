package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Chronicle
import app.aniki.engine.Invented
import app.aniki.engine.Side
import app.aniki.engine.Span
import app.aniki.made.Scribe
import app.aniki.ui.DayBand
import app.aniki.ui.Log
import app.aniki.ui.Page
import app.aniki.ui.Story
import app.aniki.ui.Tone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** S13 and S15: the day as a picture of what is in it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BandTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki

    /** Puts the days of [one] into the ledger, up to [now], with [extra] beside them, and has them worked out. */
    private fun load(one: Invented, now: Long, from: Long = 0, extra: List<Entry> = emptyList()) {
        val entries = Chronicle.READS.flatMap { one.read(it, one.start, now) }.filter { it.t1 <= now && it.t0 >= from }.sortedBy { it.id }.map { it.entry }
        app.ledger.append(entries + extra)
        val scribe = Scribe(app, app.ledger, app.made) { now }
        assertTrue("${scribe.trouble}", scribe.write())
    }

    private fun band(now: Long): DayBand = runBlocking { Story(app, Log(app), Side.WITH).band(now) }

    @Test
    fun atHalfPastTwoNothingEndsAfterIt() {
        val one = Invented(721, 5)
        val now = one.start + 2 * DAY + 14 * HOUR + 30 * MIN
        app.ledger.alive(app.ledger.begin(one.start, "test"), now)
        load(one, now)
        val band = band(now)
        assertTrue("${band.parts.size}", band.parts.isNotEmpty())
        assertTrue("${band.parts.map { it.to - now }}", band.parts.all { it.from < it.to && it.to <= now })
        assertTrue(band.ways.all { it.to <= now } && band.phone.all { it.to <= now })
        val asleep = band.parts.indexOfFirst { it.tone == Tone.ASLEEP }
        assertTrue("${band.parts.map { it.tone }}", asleep == -1 || band.parts.drop(asleep).all { it.tone == Tone.ASLEEP })
    }

    @Test
    fun afterMidnightTheBandHasTheNewDate() {
        val one = Invented(721, 5)
        val now = one.start + 3 * DAY + 20 * MIN
        app.ledger.alive(app.ledger.begin(one.start, "test"), now)
        load(one, now)
        val band = band(now)
        assertEquals(one.start + 3 * DAY, band.from)
        assertEquals(one.start + 4 * DAY, band.to)
        assertTrue(now in band.from until band.to)
        assertTrue(band.parts.all { it.from >= band.from && it.to <= now })
    }

    @Test
    fun plansLaterTodayAreThereAndTheOthersAreNot() {
        val one = Invented(721, 5)
        val now = one.start + 2 * DAY + 14 * HOUR + 30 * MIN
        fun plan(key: String, title: String, from: Long, vararg more: Pair<String, Any?>): Entry =
            Entry.packed("phone.calendar", from, from + HOUR, 120, 1, Json.obj("title" to title, "status" to 1, "all_day" to false, *more), key)
        val later = plan("a#1", "Plan C", now + 2 * HOUR)
        val extra = listOf(
            later,
            plan("b#1", "Plan D", now + DAY),
            plan("c#1", "Plan E", now + 3 * HOUR, "status" to 2),
            plan("d#1", "Plan F", now + 4 * HOUR, "all_day" to true),
        )
        app.ledger.alive(app.ledger.begin(one.start, "test"), now)
        load(one, now, extra = extra)
        val band = band(now)
        assertEquals(listOf("Plan C"), band.plans.map { it.label })
        val p = band.plans.single()
        val id = app.ledger.read("phone.calendar", now, now + DAY, Int.MAX_VALUE).first { it.entry.t0 == now + 2 * HOUR }.id
        assertEquals(Page.entry(id), p.page)
        assertEquals(Tone.INK, p.tone)
        assertEquals(now + 2 * HOUR, p.from)
        assertEquals(now + 3 * HOUR, p.to)
    }

    @Test
    fun onTheFirstDayBeforeIsThere() {
        val one = Invented(721, 5)
        val midnight = one.start
        val began = midnight + 7 * HOUR
        val now = midnight + 10 * HOUR
        app.ledger.alive(app.ledger.begin(began, "test"), now)
        load(one, now, from = began)
        val band = band(now)
        assertEquals(Span(midnight, began), band.before)
    }

    @Test
    fun anHourThatNobodyRecordedIsInUnknown() {
        val one = Invented(721, 5)
        val midnight = one.start + 2 * DAY
        val now = midnight + 14 * HOUR + 30 * MIN
        val first = app.ledger.begin(midnight, "test")
        app.ledger.alive(first, midnight + 9 * HOUR)
        app.ledger.ended(first, "the device restarted")
        app.ledger.alive(app.ledger.begin(midnight + 10 * HOUR, "test"), now)
        load(one, now, from = midnight)
        val band = band(now)
        assertTrue("${band.unknown}", band.unknown.any { it == Span(midnight + 9 * HOUR, midnight + 10 * HOUR) })
    }

    @Test
    fun withNothingRecordedItSaysSo() {
        val one = Invented(721, 5)
        val now = one.start + 2 * DAY + 9 * HOUR
        val band = band(now)
        assertEquals("Nothing is known of today yet.", band.says)
        assertTrue(band.parts.isEmpty() && band.ways.isEmpty() && band.phone.isEmpty() && band.plans.isEmpty() && band.unknown.isEmpty())
        assertNull(band.before)
        assertEquals(4, band.axis.size)
    }
}
