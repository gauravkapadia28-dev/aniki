package app.aniki.watch

import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.SeriesCodec
import app.aniki.record.Recorder
import app.aniki.record.State
import app.aniki.record.Time
import app.aniki.store.Ledger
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
import org.robolectric.shadows.ShadowSensor
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HeartRateTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val minute = 60_000L

    private class Hands(var wall: Long) : Time {
        override fun now() = wall
        override fun up() = wall - 1_797_000_000_000L
    }

    private val time = Hands(1_797_922_800_000L)
    private val ledger = Ledger(context, "watch", "Test watch", "0.1", archive = false, name = "heart.db") { time.wall }
    private var worn = true
    private val heart = HeartRate { worn }
    private val recorder = Recorder(context, ledger, listOf(heart), "0.1", time = time)

    private fun later(ms: Long) {
        time.wall += ms
        recorder.visit()
        shadowOf(recorder.handler.looper).idle()
    }

    private fun seconds(n: Long) = shadowOf(recorder.handler.looper).idleFor(n, TimeUnit.SECONDS)

    @Before
    fun open() {
        shadowOf(sensors).addSensor(ShadowSensor.newInstance(Sensor.TYPE_HEART_RATE))
        shadowOf(context as Application).grantPermissions(android.Manifest.permission.BODY_SENSORS, android.Manifest.permission.BODY_SENSORS_BACKGROUND)
        recorder.start("test")
        shadowOf(recorder.handler.looper).idle()
    }

    @After
    fun close() = ledger.close()

    @Test
    fun itListensInAndKeepsItsOwnLightOff() {
        assertEquals("a watch without a health service is no trouble", State.WORKING, recorder.state.value.sources.single().state)
        seconds(61)
        for (i in 0 until 12) {
            heart.heard(time.wall, if (i == 3) 0.0 else 58.0 + i % 2, 3.0)
            later(5 * minute)
            assertFalse("the watch measures for itself", shadowOf(sensors).hasListener(heart))
        }
        val series = ledger.read("watch.heart", 0, Long.MAX_VALUE / 2).map { SeriesCodec.decode(it.entry.body, it.entry.t0) }
        assertEquals("a rate of nothing is no reading", 11, series.sumOf { it.size })
        assertEquals(58.0, series.first().channels[0][0], 0.0)
    }

    @Test
    fun whenTheWatchSharesNothingItLooksAMinuteInEveryRound() {
        assertTrue("it has heard nothing yet", shadowOf(sensors).hasListener(heart))
        seconds(61)
        assertFalse("a minute is enough", shadowOf(sensors).hasListener(heart))
        later(15 * minute)
        assertTrue(shadowOf(sensors).hasListener(heart))
        seconds(61)
        worn = false
        later(15 * minute)
        assertFalse("nobody to look at", shadowOf(sensors).hasListener(heart))
    }

    @Test
    fun sleepIsNotedOnceAndWithItsTime() {
        heart.does("neither", time.wall)
        heart.does("asleep", time.wall - 20 * minute)
        heart.does("asleep", time.wall - 20 * minute)
        later(15 * minute)
        val states = ledger.read("watch.state", 0, Long.MAX_VALUE / 2).map { Entry.text(it.entry.enc, it.entry.body) }
        assertEquals(2, states.size)
        assertTrue(states.last(), """"state":"asleep"""" in states.last() && "${time.wall - 35 * minute}" in states.last())
    }
}
