package app.aniki.watch

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.SeriesCodec
import app.aniki.record.Recorder
import app.aniki.record.State
import app.aniki.record.Time
import app.aniki.store.Ledger
import com.samsung.android.service.health.tracking.HealthTracker
import com.samsung.android.service.health.tracking.HealthTrackerException
import com.samsung.android.service.health.tracking.Script
import com.samsung.android.service.health.tracking.data.DataPoint
import com.samsung.android.service.health.tracking.data.HealthTrackerType
import com.samsung.android.service.health.tracking.data.ValueKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BeatsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val minute = 60_000L

    private class Hands(var wall: Long) : Time {
        override fun now() = wall
        override fun up() = wall - 1_797_000_000_000L
    }

    private val time = Hands(1_797_946_200_000L) // 22 December 2026, 23:00 at +09:30
    private lateinit var ledger: Ledger
    private var mode = Beating.NIGHTS

    @Before
    fun open() {
        TimeZone.setDefault(TimeZone.getTimeZone("Australia/Darwin"))
        ledger = Ledger(context, "watch", "Test watch", "0.1", archive = false, name = "beats.db") { time.wall }
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.BODY_SENSORS, android.Manifest.permission.BODY_SENSORS_BACKGROUND)
        Script.refusal = null
        Script.connections = 0
        Script.flushes = 0
        Script.hang = null
        Script.service = null
        battery()
    }

    @After
    fun close() = ledger.close()

    @Suppress("DEPRECATION")
    private fun battery(plugged: Boolean = false, level: Int = 80) = context.sendStickyBroadcast(
        Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_PLUGGED, if (plugged) 1 else 0)
            .putExtra(BatteryManager.EXTRA_LEVEL, level).putExtra(BatteryManager.EXTRA_SCALE, 100),
    )

    private fun Recorder.settle() = also { shadowOf(it.handler.looper).idle() }
    private fun Recorder.later(ms: Long) = also {
        time.wall += ms
        visit()
    }.settle()

    /** Lets the watch's own clock run, for what is due in seconds. */
    private fun Recorder.seconds(n: Long) = also { shadowOf(it.handler.looper).idleFor(n, TimeUnit.SECONDS) }

    private fun heart(t: Long, rate: Int, vararg beats: Pair<Int, Int>) = DataPoint(
        t,
        mapOf(
            ValueKey.HeartRateSet.HEART_RATE to rate,
            ValueKey.HeartRateSet.HEART_RATE_STATUS to 1,
            ValueKey.HeartRateSet.IBI_LIST to beats.map { it.first },
            ValueKey.HeartRateSet.IBI_STATUS_LIST to beats.map { it.second },
        ),
    )

    private fun hear(type: HealthTrackerType, vararg points: DataPoint) = Script.service!!.trackers.getValue(type).listener!!.onDataReceived(points.asList())
    private fun series(stream: String) = ledger.read(stream, 0, Long.MAX_VALUE / 2).map { SeriesCodec.decode(it.entry.body, it.entry.t0) }

    @Test
    fun readingsAreKeptAsTheyWereGiven() {
        val beats = Beats({ mode })
        val r = Recorder(context, ledger, listOf(beats), "0.1", time = time).also { it.start("test") }.settle()
        assertEquals("", beats.status)
        val t = time.wall
        hear(HealthTrackerType.HEART_RATE_CONTINUOUS, heart(t, 60, 1000 to 0), heart(t + 1000, 61), heart(t + 2000, 61, 900 to 0, 1010 to -1))
        // The display goes off, and the next minutes come in one piece: all their beats on the first reading.
        hear(HealthTrackerType.HEART_RATE_CONTINUOUS, heart(t + 3000, 62, *Array(300) { 1000 to 0 }), *Array(299) { heart(t + 4000 + it * 1000L, 62) })
        hear(HealthTrackerType.EDA_CONTINUOUS, DataPoint(t, mapOf(ValueKey.EdaSet.SKIN_CONDUCTANCE to 0.42f, ValueKey.EdaSet.STATUS to 0)))
        hear(HealthTrackerType.SKIN_TEMPERATURE_CONTINUOUS, DataPoint(t, mapOf(ValueKey.SkinTemperatureSet.OBJECT_TEMPERATURE to 33.5f, ValueKey.SkinTemperatureSet.AMBIENT_TEMPERATURE to 30f)))
        r.settle()
        r.later(minute)

        val s = series("watch.beats").single()
        assertEquals("each beat has the time of its reading", listOf(t, t + 1000, t + 2000, t + 2000, t + 3000, t + 3000), s.times.take(6))
        assertEquals(1000.0, s.channels[0][0], 0.0)
        assertTrue("a second without a beat has no interval", s.channels[0][1].isNaN())
        assertEquals(1010.0, s.channels[0][3], 0.0)
        assertEquals("a doubtful beat is kept and marked", -1.0, s.channels[1][3], 0.0)
        assertEquals(61.0, s.channels[2][3], 0.0)
        assertEquals("read back, the last beat comes five minutes later", t + 303_000, app.aniki.core.Beats.read(listOf(s)).last().t)
        assertEquals(0.42, series("watch.sweat").single().channels[0][0], 0.001)
        assertEquals(33.5, series("watch.skin").single().channels[0][0], 0.01)
        assertTrue("what the watch leaves out stays empty", series("watch.skin").single().channels[2][0].isNaN())
    }

    @Test
    fun nightsBeginAtTenAndEndAtNine() {
        val beats = Beats({ mode })
        val r = Recorder(context, ledger, listOf(beats), "0.1", time = time).also { it.start("test") }.settle()
        assertTrue(Script.service!!.connected)
        r.later(9 * 60 * minute + 45 * minute) // 08:45
        assertTrue("one connection lasts the night", Script.service!!.connected && Script.connections == 1)
        r.later(15 * minute)
        assertTrue("the last readings get a little time", Script.service!!.connected)
        r.seconds(11)
        assertFalse("nine in the morning", Script.service!!.connected)
        assertEquals("", beats.status)
        r.later(4 * 60 * minute)
        assertEquals(1, Script.connections)
        mode = Beating.ALWAYS
        r.later(15 * minute)
        assertTrue(Script.service!!.connected)
        battery(plugged = true)
        r.later(15 * minute).seconds(11)
        assertFalse("nothing to measure on the charger", Script.service!!.connected)
        mode = Beating.OFF
        r.later(15 * minute)
        assertEquals("switched off on the watch", beats.status)
    }

    @Test
    fun theLightGoesOutOffTheWristAndBeforeTheBatteryIsEmpty() {
        var worn = true
        val beats = Beats({ mode }, worn = { worn })
        val r = Recorder(context, ledger, listOf(beats), "0.1", time = time).also { it.start("test") }.settle()
        assertTrue(Script.service!!.connected)
        worn = false
        r.later(15 * minute).seconds(11)
        assertFalse("on the bedside table", Script.service!!.connected)
        worn = true
        r.later(15 * minute)
        assertTrue("back on the wrist", Script.service!!.connected && Script.connections == 2)
        battery(level = 34)
        r.later(15 * minute).seconds(11)
        assertFalse("the watch has to last until the morning", Script.service!!.connected)
        r.later(15 * minute)
        assertEquals(2, Script.connections)
    }

    @Test
    fun aHangingKitDoesNotHoldUpTheRest() {
        Script.hang = CountDownLatch(1)
        val beats = Beats({ mode })
        val r = Recorder(context, ledger, listOf(beats), "0.1", time = time).also { it.start("test") }.settle()
        repeat(3) { r.later(15 * minute) } // each round asks the kit for what it holds back
        assertEquals(State.WORKING, r.state.value.sources.single().state)
        assertEquals("the recorder signed in meanwhile", time.wall, ledger.lives("watch").last().alive)
        assertEquals(0, Script.flushes)
        Script.hang!!.countDown()
    }

    @Test
    fun aWatchThatOnlyMeasuresAwakeIsKeptAwake() {
        val beats = Beats({ mode })
        val r = Recorder(context, ledger, listOf(beats), "0.1", time = time).also { it.start("test") }.settle()
        fun notes() = ledger.read("recorder.note", 0, Long.MAX_VALUE / 2).map { Entry.text(it.entry.enc, it.entry.body) }
        repeat(2) {
            val from = time.wall
            hear(HealthTrackerType.HEART_RATE_CONTINUOUS, *Array(15 * 60) { heart(from + it * 1000L, 60, 1000 to 0) })
            r.later(15 * minute)
        }
        assertEquals("a reading a second needs no help", emptyList<String>(), notes())
        repeat(3) { r.later(15 * minute) } // and then silence
        assertTrue("${notes()}", notes().single().contains("kept awake from now on"))
        r.later(15 * minute)
        assertEquals("said once", 1, notes().size)
    }

    @Test
    fun aKitThatRefusesSaysWhyAndIsAskedAgain() {
        Script.refusal = HealthTrackerException.PACKAGE_NOT_INSTALLED
        val beats = Beats({ mode })
        val r = Recorder(context, ledger, listOf(beats), "0.1", time = time).also { it.start("test") }.settle()
        assertEquals("it refused: package not installed", beats.status)
        assertEquals("the source itself is well", State.WORKING, r.state.value.sources.single().state)
        Script.refusal = null
        r.later(15 * minute)
        assertEquals("", beats.status)
        assertEquals(2, Script.connections)
    }

    @Test
    fun aKitThatStopsInTheNightIsStartedAgain() {
        val beats = Beats({ mode })
        val r = Recorder(context, ledger, listOf(beats), "0.1", time = time).also { it.start("test") }.settle()
        Script.service!!.trackers.getValue(HealthTrackerType.HEART_RATE_CONTINUOUS).listener!!.onError(HealthTracker.TrackerError.SDK_POLICY_ERROR)
        r.settle()
        assertTrue(beats.status.startsWith("Samsung's test mode is off"))
        r.later(15 * minute)
        assertEquals("", beats.status)
        Script.service!!.listener.onConnectionEnded()
        r.settle()
        assertEquals("the connection ended", beats.status)
        r.seconds(61)
        assertEquals("Samsung's service has started again, and so has this", 3, Script.connections)
        assertEquals("", beats.status)
    }

    @Test
    fun aNewKitIsTriedAtOnceEvenByDay() {
        time.wall += 15 * 60 * minute // two in the afternoon
        var there = false
        val beats = Beats({ mode }, { there })
        val r = Recorder(context, ledger, listOf(beats), "0.1", time = time).also { it.start("test") }.settle()
        assertEquals("Samsung's sensor kit is not on the watch yet", beats.status)
        there = true
        r.later(minute)
        assertEquals("", beats.status)
        assertTrue(Script.service!!.connected)
        assertEquals(3, beats.kinds.size)
        r.later(15 * minute).seconds(11)
        assertFalse("then it waits for the night", Script.service!!.connected)
        assertEquals("", beats.status)
    }

    @Test
    fun withoutTheKitTheWatchSaysSo() {
        val beats = Beats({ mode }, { false })
        val r = Recorder(context, ledger, listOf(beats), "0.1", time = time).also { it.start("test") }.settle()
        assertEquals("Samsung's sensor kit is not on the watch yet", beats.status)
        assertEquals(State.WORKING, r.state.value.sources.single().state)
        assertEquals(0, Script.connections)
    }

    @Test
    fun aKitThatCannotBeLoadedDoesNoHarm() {
        val beats = Beats({ mode }, { true }) { error("bad file") }
        Recorder(context, ledger, listOf(beats), "0.1", time = time).also { it.start("test") }.settle()
        assertEquals("it can't be loaded: bad file", beats.status)
    }
}
