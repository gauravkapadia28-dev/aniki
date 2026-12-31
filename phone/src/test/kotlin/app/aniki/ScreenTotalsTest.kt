package app.aniki

import android.app.AppOpsManager
import android.content.Context
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Plain
import app.aniki.engine.Register
import app.aniki.record.State
import app.aniki.record.sources.ScreenTotalRow
import app.aniki.record.sources.screenTotals
import app.aniki.store.Ledger
import app.aniki.ui.Log
import app.aniki.ui.Story
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val HOUR = 60 * 60_000L
private const val DAY = 24 * HOUR

/** R18, L6: Android's own totals of the screen and the lock, by the day, week, month and year. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreenTotalsTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki

    private fun on(span: String, begin: Long, times: Int, millis: Long) = ScreenTotalRow(span, begin, false, times, millis)
    private fun unlocked(span: String, begin: Long, times: Int, millis: Long) = ScreenTotalRow(span, begin, true, times, millis)
    private fun totals(rows: List<ScreenTotalRow>, now: Long, erased: Long? = null) = screenTotals(rows, now, erased) { 0 }
    private fun fields(e: Entry) = Json.fields(Entry.text(e.enc, e.body))

    @Test
    fun aStretchHoldsTheScreenAndTheLock() {
        val now = 100 * DAY
        val begin = now - 8 * DAY
        val one = totals(listOf(on("week", begin, 300, 20 * HOUR), unlocked("week", begin, 90, 15 * HOUR)), now).single()
        assertEquals("phone.screen_totals", one.stream)
        assertEquals("week:$begin", one.key)
        assertEquals(listOf(begin, begin), listOf(one.t0, one.t1))
        assertEquals(mapOf("span" to "week", "until" to begin + 7 * DAY, "on" to 300L, "on_ms" to 20 * HOUR, "unlocked" to 90L, "unlocked_ms" to 15 * HOUR), fields(one))
    }

    @Test
    fun aStretchThatIsNotOverIsNotKept() {
        val now = 10 * DAY
        assertTrue(totals(listOf(on("day", now - HOUR, 5, HOUR)), now).isEmpty())
        assertEquals(1, totals(listOf(on("day", now - DAY, 5, HOUR)), now).size)
    }

    @Test
    fun oneEndsWhereTheNextBegins() {
        val now = 10 * DAY
        val (first, second) = now - 2 * DAY to now - 2 * DAY + 20 * HOUR
        val kept = totals(listOf(on("day", first, 5, HOUR), on("day", second, 6, HOUR)), now)
        assertEquals(listOf(second, second + DAY), kept.map { fields(it)["until"] })
    }

    @Test
    fun aStretchIsKeptOnceAndNotAgainOnTheNextDay() {
        val now = 10 * DAY
        val rows = listOf(on("day", now - DAY, 5, HOUR))
        val ledger = Ledger(app, "phone", "invented", "test", "screen-totals.db") { now }
        try {
            assertEquals(1, ledger.append(totals(rows, now)))
            assertEquals(0, ledger.append(totals(rows, now + DAY)))
            assertEquals(1, ledger.read("phone.screen_totals", 0, now + DAY).size)
        } finally {
            ledger.close()
        }
    }

    @Test
    fun oneThatBeganBeforeSomethingWasErasedIsNotKept() {
        val now = 10 * DAY
        val begin = now - 2 * DAY
        assertTrue(totals(listOf(on("day", begin, 5, HOUR)), now, erased = begin + 1).isEmpty())
        assertEquals(1, totals(listOf(on("day", begin, 5, HOUR)), now, erased = begin).size)
    }

    /** A phone without a lock tells nothing of one, and that is no zero. */
    @Test
    fun whatAndroidHasNoTotalOfIsLeftOut() {
        val now = 10 * DAY
        val one = totals(listOf(on("day", now - DAY, 5, HOUR)), now).single()
        assertEquals(setOf("span", "until", "on", "on_ms"), fields(one).keys)
    }

    @Test
    fun theWordsSayHowOftenAndHowLong() {
        val now = 10 * DAY
        val plain = Plain({ "at $it" })
        val said = plain.of(totals(listOf(on("day", now - DAY, 40, 3 * HOUR), unlocked("day", now - DAY, 1, 2 * HOUR)), now).single())
        assertEquals("Android's total of the screen for 1 day", said.title)
        assertEquals(listOf("The screen went on 40 times, 3 h in all", "You unlocked the phone 1 time, 2 h in all"), said.lines)
    }

    @Test
    fun noMeasureReadsTheTotals() {
        assertFalse("phone.screen_totals" in Register.own.streams)
    }

    @Test
    fun theTimelineDoesNotBeginEarlierForIt() {
        val now = System.currentTimeMillis()
        val old = now - 400 * DAY
        app.ledger.append(totals(listOf(on("year", old, 9_000, 900 * HOUR)), now) + Entry.json("phone.screen", now, 0, "is" to "on"))
        val range = runBlocking { Story(app, Log(app)).range() }!!
        assertTrue("$range", range.first > Math.floorDiv(old, DAY) && range.first <= Math.floorDiv(now + DAY, DAY))
    }

    @Test
    fun withoutTheRightItWaitsAndNothingBreaks() {
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_ERRORED)
        app.recorder.start("test")
        shadowOf(app.recorder.handler.looper).idle()
        val board = app.recorder.state.value
        assertEquals(State.WAITING, board.sources.first { it.source.id == "screen_totals" }.state)
        assertTrue(board.sources.none { it.state == State.FAILING })
        assertTrue(app.ledger.read("phone.screen_totals", 0, Long.MAX_VALUE / 2).isEmpty())
    }
}
