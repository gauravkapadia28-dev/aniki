package app.aniki

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import app.aniki.record.Part
import app.aniki.record.State
import app.aniki.record.sources.NextAlarm
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 75.6, G3, T5: the next alarm. It needs no right, so all of this is with nothing allowed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NextAlarmTest {
    private var out = emptySet<String>()
    private val one = Lone(NextAlarm()) { if (it == Part.APP) out else emptySet() }
    private val alarms = one.app.getSystemService(AlarmManager::class.java)
    private val shows = PendingIntent.getActivity(one.app, 1, Intent("com.example.SHOW"), PendingIntent.FLAG_IMMUTABLE)
    private val rings = PendingIntent.getBroadcast(one.app, 2, Intent("com.example.RING"), PendingIntent.FLAG_IMMUTABLE)

    private fun set(at: Long) = alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, shows), rings)

    /** As Android does it. */
    private fun tell() {
        one.app.sendBroadcast(Intent(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED))
        one.settle()
        one.round()
    }

    @Test
    fun itIsStoredWhenItChanges() {
        val seven = System.currentTimeMillis() + 8 * 60 * 60_000L
        one.start()
        assertEquals(State.WORKING, one.standing.state)
        assertEquals(listOf("No alarm is set"), one.words())
        set(seven)
        tell()
        tell()
        assertEquals(mapOf("at" to seven, "by" to one.app.packageName), one.kept().last())
        assertEquals("told twice, stored once", 2, one.kept().size)
        alarms.cancel(rings)
        tell()
        assertEquals(3, one.kept().size)
        assertEquals(emptyMap<String, Any?>(), one.kept().last())
        one.stop()
        one.start()
        assertEquals("a start of the recorder sets no alarm", 3, one.kept().size)
    }

    @Test
    fun anAppThatIsLeftOutIsNotNamed() {
        out = setOf(one.app.packageName)
        val seven = System.currentTimeMillis() + 8 * 60 * 60_000L
        set(seven)
        one.start()
        assertEquals(listOf(mapOf("at" to seven)), one.kept())
    }
}
