package app.aniki

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.content.Context
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Plain
import app.aniki.engine.Register
import app.aniki.record.State
import app.aniki.record.sources.AppDataBucket
import app.aniki.record.sources.AppTotalRow
import app.aniki.record.sources.appData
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

    private fun bucket(uid: Int, network: String, begin: Long, received: Long, sent: Long, end: Long = begin + 2 * HOUR) =
        AppDataBucket(uid, network, begin, end, received, sent)

    private fun counted(
        buckets: List<AppDataBucket>, now: Long, erased: Long? = null, without: Set<String> = emptySet(),
        packages: Map<Int, List<String>> = emptyMap(),
    ) = appData(buckets, now, erased, without, { uid -> packages[uid].orEmpty() }) { 0 }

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

    @Test
    fun twoNetworksInOneStretchMakeOneEntryWithARowForEach() {
        val now = 10 * DAY
        val begin = now - 5 * HOUR
        val end = begin + 2 * HOUR
        val one = counted(
            listOf(bucket(1001, "mobile", begin, 100, 10), bucket(1001, "wifi", begin, 200, 20)),
            now, packages = mapOf(1001 to listOf("com.example.reader")),
        ).entries.single()
        assertEquals("$begin", one.key)
        assertEquals(begin, one.t0)
        assertEquals(end - 1, one.t1)
        val fields = Json.fields(Entry.text(one.enc, one.body))
        assertEquals(
            listOf(listOf("com.example.reader", "mobile", 100L, 10L), listOf("com.example.reader", "wifi", 200L, 20L)),
            fields["rows"],
        )
    }

    @Test
    fun anAppWithoutANameIsCalledAndroidOrWhatTheUidStandsFor() {
        val now = 10 * DAY
        val begin = now - 5 * HOUR
        val rows = counted(
            listOf(
                bucket(9999, "mobile", begin, 1, 0),
                bucket(NetworkStats.Bucket.UID_REMOVED, "mobile", begin, 2, 0),
                bucket(NetworkStats.Bucket.UID_TETHERING, "mobile", begin, 3, 0),
            ),
            now,
        ).entries.single().let { Json.fields(Entry.text(it.enc, it.body))["rows"] as List<*> }
        assertEquals(listOf("Android", "removed", "hotspot"), rows.map { (it as List<*>)[0] })
    }

    @Test
    fun twoAppsWithOneUidAreOneRowWithBothNamesSorted() {
        val now = 10 * DAY
        val begin = now - 5 * HOUR
        val rows = counted(
            listOf(bucket(1002, "wifi", begin, 50, 5)),
            now, packages = mapOf(1002 to listOf("com.example.two", "com.example.one")),
        ).entries.single().let { Json.fields(Entry.text(it.enc, it.body))["rows"] as List<*> }
        assertEquals(listOf("com.example.one+com.example.two", "wifi", 50L, 5L), rows.single())
    }

    @Test
    fun aDataStretchThatIsNotOverIsNotKept() {
        val now = 10 * DAY
        assertTrue(counted(listOf(bucket(1, "mobile", now - 3 * HOUR, 10, 0)), now).entries.isEmpty())
        assertEquals(1, counted(listOf(bucket(1, "mobile", now - 4 * HOUR, 10, 0)), now).entries.size)
    }

    @Test
    fun aStretchAskedForTwiceIsStoredOnceAndNotAgainLater() {
        val now = 10 * DAY
        val begin = now - 5 * HOUR
        val buckets = listOf(bucket(1001, "mobile", begin, 100, 10))
        val packages = mapOf(1001 to listOf("com.example.reader"))
        val ledger = Ledger(app, "phone", "invented", "test", "app-data.db") { now }
        try {
            assertEquals(1, ledger.append(counted(buckets, now, packages = packages).entries))
            assertEquals(0, ledger.append(counted(buckets, now + DAY, packages = packages).entries))
            assertEquals(1, ledger.read("phone.app_data", 0, now + DAY).size)
        } finally {
            ledger.close()
        }
    }

    @Test
    fun dataOneThatBeganBeforeSomethingWasErasedIsNotKept() {
        val now = 10 * DAY
        val begin = now - 5 * HOUR
        val buckets = listOf(bucket(1001, "mobile", begin, 100, 10))
        val packages = mapOf(1001 to listOf("com.example.reader"))
        assertTrue(counted(buckets, now, erased = begin + 1, packages = packages).entries.isEmpty())
        assertEquals(1, counted(buckets, now, erased = begin, packages = packages).entries.size)
    }

    @Test
    fun aRowWithNoBytesAndAnAppThatIsLeftOutAreInNoRow() {
        val now = 10 * DAY
        val begin = now - 5 * HOUR
        val one = counted(
            listOf(
                bucket(1001, "mobile", begin, 0, 0), bucket(1002, "mobile", begin, 100, 10),
                bucket(1003, "mobile", begin, 300, 30), bucket(1002, "mobile", begin, 50, 5),
            ),
            now, without = setOf("com.example.private"),
            packages = mapOf(1001 to listOf("com.example.blank"), 1002 to listOf("com.example.reader"), 1003 to listOf("com.example.private")),
        ).entries.single()
        val rows = Json.fields(Entry.text(one.enc, one.body))["rows"] as List<*>
        assertEquals(listOf("com.example.reader", "mobile", 150L, 15L), rows.single())
    }

    @Test
    fun theMarkIsTheEndOfTheLastStretchKept() {
        val now = 10 * DAY
        val early = now - 7 * HOUR
        val late = now - 5 * HOUR
        val kept = counted(
            listOf(bucket(1001, "mobile", early, 1, 0), bucket(1001, "mobile", late, 2, 0), bucket(1001, "mobile", now - HOUR, 3, 0)),
            now, packages = mapOf(1001 to listOf("com.example.reader")),
        )
        assertEquals(2, kept.entries.size)
        assertEquals(late + 2 * HOUR, kept.until)
    }

    @Test
    fun theWordsGiveTheSumAndTheFiveAppsWithTheMost() {
        val now = 10 * DAY
        val begin = now - 5 * HOUR
        val rows = (1..6).map { i -> bucket(i, "mobile", begin, (7 - i) * 1_000L, 1_000L) }
        val packages = (1..6).associateWith { listOf("com.example.app$it") }
        val said = Plain({ "at $it" }) { name -> name.substringAfterLast('.').replaceFirstChar { it.uppercase() } }.of(counted(rows, now, packages = packages).entries.single())
        assertEquals("Data of 6 apps", said.title)
        assertEquals("In all, 21 KB received and 6 KB sent", said.lines.first())
        assertEquals("App1: 6 KB received and 1 KB sent", said.lines[1])
        assertEquals("App5: 2 KB received and 1 KB sent", said.lines[5])
        assertEquals(6, said.lines.size)
        assertTrue(said.lines.none { "App6" in it })
    }

    @Test
    fun twoAppsThatShareTheirDataAreBothNamed() {
        val now = 10 * DAY
        val one = counted(listOf(bucket(1002, "wifi", now - 5 * HOUR, 5_000, 1_000)), now, packages = mapOf(1002 to listOf("com.example.two", "com.example.one"))).entries.single()
        assertEquals("One and Two: 5 KB received and 1 KB sent", Plain({ "at $it" }) { name -> name.substringAfterLast('.').replaceFirstChar { it.uppercase() } }.of(one).lines[1])
    }

    @Test
    fun noMeasureReadsTheData() {
        assertFalse("phone.app_data" in Register.own.streams)
    }

    @Test
    fun theTimelineDoesNotBeginEarlierForTheData() {
        val now = System.currentTimeMillis()
        val old = now - 400 * DAY
        app.ledger.append(
            listOf(
                Entry.packed("phone.app_data", old, old, 0, 1, Json.obj("rows" to listOf(listOf("com.example.reader", "mobile", 10L, 0L))), "$old"),
                Entry.json("phone.screen", now, 0, "is" to "on"),
            ),
        )
        val range = runBlocking { Story(app, Log(app)).range() }!!
        assertTrue("$range", range.first > Math.floorDiv(old, DAY) && range.first <= Math.floorDiv(now + DAY, DAY))
    }

    @Test
    fun withoutTheRightTheDataWaitsAndNothingBreaks() {
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_ERRORED)
        app.recorder.start("test")
        shadowOf(app.recorder.handler.looper).idle()
        val board = app.recorder.state.value
        assertEquals(State.WAITING, board.sources.first { it.source.id == "app_data" }.state)
        assertTrue(board.sources.none { it.state == State.FAILING })
        assertTrue(app.ledger.read("phone.app_data", 0, Long.MAX_VALUE / 2).isEmpty())
    }
}
