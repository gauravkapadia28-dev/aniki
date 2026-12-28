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
import app.aniki.record.sources.AppTotalRow
import app.aniki.record.sources.appTotals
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

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** R18, L4: Android's own totals of app use, by the day, week, month and year. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppHistoryTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki

    private fun row(span: String, begin: Long, app: String, millis: Long) = AppTotalRow(span, begin, app, millis)

    private fun totals(rows: List<AppTotalRow>, now: Long, erased: Long? = null, without: Set<String> = emptySet()) =
        appTotals(rows, now, erased, without) { 0 }

    @Test
    fun aStretchThatIsNotOverIsNotKept() {
        val now = 10 * DAY
        assertTrue(totals(listOf(row("day", now - HOUR, "com.example.reader", HOUR)), now).isEmpty())
        val over = totals(listOf(row("day", now - DAY, "com.example.reader", HOUR)), now).single()
        assertEquals("day:${now - DAY}", over.key)
        assertEquals(now - DAY, over.t0)
        assertEquals(now - DAY, over.t1)
    }

    @Test
    fun aStretchThatIsOverIsKeptOnceAndNotAgainOnTheNextDay() {
        val now = 10 * DAY
        val begin = now - DAY
        val ledger = Ledger(app, "phone", "invented", "test", "app-history.db") { now }
        try {
            assertEquals(1, ledger.append(totals(listOf(row("day", begin, "com.example.reader", HOUR)), now)))
            assertEquals(0, ledger.append(totals(listOf(row("day", begin, "com.example.reader", HOUR)), now + DAY)))
            assertEquals(1, ledger.read("phone.app_totals", 0, now + DAY).size)
        } finally {
            ledger.close()
        }
    }

    @Test
    fun oneThatBeganBeforeSomethingWasErasedIsNotKept() {
        val now = 10 * DAY
        val begin = now - 2 * DAY
        val rows = listOf(row("day", begin, "com.example.reader", HOUR))
        assertTrue(totals(rows, now, erased = begin + 1).isEmpty())
        assertEquals(1, totals(rows, now, erased = begin).size)
    }

    @Test
    fun anAppThatIsLeftOutIsInNoRow() {
        val now = 10 * DAY
        val begin = now - DAY
        val one = totals(
            listOf(
                row("day", begin, "com.example.reader", HOUR), row("day", begin, "com.example.reader", HOUR),
                row("day", begin, "com.example.private", 3 * HOUR), row("day", begin, "com.example.blank", 0),
            ),
            now, without = setOf("com.example.private"),
        ).single()
        val fields = Json.fields(Entry.text(one.enc, one.body))
        assertEquals(listOf(listOf("com.example.reader", 2 * HOUR)), fields["rows"])
    }

    @Test
    fun theWordsGiveTheSumAndTheFiveLongestApps() {
        val now = 10 * DAY
        val begin = now - DAY
        val rows = listOf("one", "two", "three", "four", "five", "six").mapIndexed { i, name -> row("day", begin, "com.example.$name", (6 - i) * HOUR) }
        val said = Plain({ "at $it" }) { name -> name.substringAfterLast('.').replaceFirstChar { it.uppercase() } }.of(totals(rows, now).single())
        assertEquals("Android's total for 1 day", said.title)
        assertEquals("In all, 21 h", said.lines.first())
        assertEquals("One: 6 h", said.lines[1])
        assertEquals(6, said.lines.size)
        assertTrue(said.lines.none { "Six" in it })
    }

    @Test
    fun noMeasureReadsTheTotals() {
        assertFalse("phone.app_totals" in Register.own.streams)
    }

    @Test
    fun theTimelineDoesNotBeginEarlierForIt() {
        val now = System.currentTimeMillis()
        val old = now - 400 * DAY
        app.ledger.append(
            listOf(
                Entry.packed("phone.app_totals", old, old, 0, 1, Json.obj("span" to "year", "until" to old + 365 * DAY, "rows" to listOf(listOf("com.example.reader", HOUR))), "year:$old"),
                Entry.json("phone.screen", now, 0, "is" to "on"),
            ),
        )
        val range = runBlocking { Story(app, Log(app)).range() }!!
        assertTrue("$range", range.first > Math.floorDiv(old, DAY) && range.first <= Math.floorDiv(now + DAY, DAY))
    }

    @Test
    fun withoutTheRightItWaitsAndNothingBreaks() {
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_ERRORED)
        app.recorder.start("test")
        shadowOf(app.recorder.handler.looper).idle()
        val board = app.recorder.state.value
        assertEquals(State.WAITING, board.sources.first { it.source.id == "app_totals" }.state)
        assertTrue(board.sources.none { it.state == State.FAILING })
        assertTrue(app.ledger.read("phone.app_totals", 0, Long.MAX_VALUE / 2).isEmpty())
    }
}
