package app.aniki.watch

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.HeartRateAccuracy
import androidx.health.services.client.data.HeartRateAccuracy.SensorStatus
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.health.services.client.data.UserActivityInfo
import androidx.health.services.client.data.UserActivityState
import app.aniki.core.SeriesBuffer
import app.aniki.core.Streams
import app.aniki.record.Group
import app.aniki.record.Need
import app.aniki.record.RecorderService
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.sources.SensorSource

/**
 * Heart rate all day, as the watch measures it for itself, and whether it takes its wearer to be asleep or exercising.
 *
 * This only listens in, which costs nothing. A sensor of its own would have to shine without a break, and that empties
 * a watch in about eight hours. When the watch has shared nothing for a while, it looks for itself, a minute in every round.
 */
class HeartRate(private val worn: () -> Boolean = { true }) :
    Source("heart", "Heart rate", "All day, as the watch measures it by itself.", Group.BODY), SensorEventListener {
    override val needs: List<Need> get() = listOf(WatchNeed.BODY)
    override val helps: List<Need> get() = listOf(WatchNeed.BODY_ALWAYS, WatchNeed.ACTIVITY)

    private val buffer = SeriesBuffer(Streams["watch.heart"], { recording?.zone(it) ?: 0 }, maxSpanMs = 60 * 60_000L)
    private var recording: Recording? = null
    private var rate = Double.NaN
    private var quality = Double.NaN
    private var newest = 0L
    private var kept = 0L
    private var activity = false
    private var looking = false
    private var doing: String? = null

    override fun missing(context: Context): String? =
        if (context.sensors.getDefaultSensor(Sensor.TYPE_HEART_RATE) == null) "This device has no such sensor" else null

    override fun start(r: Recording) {
        recording = r
        listenIn(r)
    }

    override fun visit(r: Recording) {
        if (activity != WatchNeed.ACTIVITY.met(r.context)) listenIn(r)
        if (r.now() - newest > QUIET && worn()) look(r)
    }

    override fun stop(r: Recording) {
        lookAway()
        r.handler.removeCallbacks(enough)
        flush(r)
        recording = null
    }

    override fun flush(r: Recording) = r.write(buffer.flush())

    /** The watch remembers the request, also when this app isn't running, and wakes [Listening] with what it has. */
    private fun listenIn(r: Recording) {
        activity = WatchNeed.ACTIVITY.met(r.context)
        val wish = PassiveListenerConfig.builder().setDataTypes(setOf(DataType.HEART_RATE_BPM)).setShouldUserActivityInfoBeRequested(activity).build()
        // A watch that refuses or never answers is no trouble: then nothing comes, and visit() looks for itself.
        runCatching { HealthServices.getClient(r.context).passiveMonitoringClient.setPassiveListenerServiceAsync(Listening::class.java, wish) }
    }

    fun heard(t: Long, bpm: Double, how: Double) {
        val r = recording ?: return
        if (bpm <= 0) return
        r.rates.seen(title, t)
        if (t > newest) newest = t
        // A reading that repeats the last one is only kept once a minute.
        if (bpm == rate && how == quality && t - kept in 0 until 60_000) return
        rate = bpm
        quality = how
        kept = t
        r.write(buffer.add(t, bpm, how))
    }

    fun does(what: String, since: Long) {
        if (what == doing) return
        doing = what
        recording?.event("watch.state", "state" to what, "since" to since)
    }

    private fun look(r: Recording) {
        if (looking) return
        val sensor = r.context.sensors.getDefaultSensor(Sensor.TYPE_HEART_RATE) ?: return
        looking = r.context.sensors.registerListener(this, sensor, 1_000_000, 0, r.handler)
        if (!looking) return
        r.context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aniki:heart").acquire(LOOK + 5_000)
        r.handler.postDelayed(enough, LOOK)
    }

    private fun lookAway() {
        if (looking) recording?.context?.sensors?.unregisterListener(this)
        looking = false
    }

    private val enough = Runnable { lookAway() }

    override fun onSensorChanged(event: SensorEvent) {
        val r = recording ?: return
        heard(r.time(event.timestamp), event.values[0].toDouble(), event.accuracy.toDouble())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        val Context.sensors: SensorManager get() = getSystemService(SensorManager::class.java)
        const val QUIET = 20 * 60_000L
        const val LOOK = 60_000L
    }
}

/**
 * Where the watch hands over what it has measured for itself. Android starts it for each delivery, whether the app
 * is running or not, so it also brings back a recorder that was ended.
 */
class Listening : PassiveListenerService() {
    override fun onNewDataPointsReceived(dataPoints: DataPointContainer) = tell { r, heart ->
        for (point in dataPoints.getData(DataType.HEART_RATE_BPM)) {
            val how = when ((point.accuracy as? HeartRateAccuracy)?.sensorStatus) {
                SensorStatus.ACCURACY_HIGH -> 3.0
                SensorStatus.ACCURACY_MEDIUM -> 2.0
                SensorStatus.ACCURACY_LOW -> 1.0
                SensorStatus.UNRELIABLE -> 0.0
                SensorStatus.NO_CONTACT -> -1.0
                else -> Double.NaN
            }
            heart.heard(r.time(point.timeDurationFromBoot.toNanos()), point.value, how)
        }
    }

    override fun onUserActivityInfoReceived(info: UserActivityInfo) = tell { _, heart ->
        val what = when (info.userActivityState) {
            UserActivityState.USER_ACTIVITY_ASLEEP -> "asleep"
            UserActivityState.USER_ACTIVITY_EXERCISE -> "exercise"
            UserActivityState.USER_ACTIVITY_PASSIVE -> "neither"
            else -> return@tell
        }
        heart.does(what, info.stateChangeTime.toEpochMilli())
    }

    private fun tell(what: (Recording, HeartRate) -> Unit) {
        val app = application as? WatchApp ?: return
        if (!app.recording) return
        RecorderService.ensure(this, "brought back by the watch")
        app.recorder.handler.post { what(app.recorder, app.heart) }
    }
}

/** Whether the watch is on the wrist. A night without it is no short night. */
class Worn : SensorSource("worn", "On the wrist", "When the watch is put on and taken off.", Group.BODY, Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT, 200_000, batchUs = 0) {
    /** True as well while the watch hasn't said, so that nothing is left out for want of an answer. */
    @Volatile var on = true
        private set
    private var before: Boolean? = null

    override fun reading(r: Recording, t: Long, event: SensorEvent) {
        val now = event.values[0] > 0.5
        on = now
        if (now == before) return
        before = now
        r.event("watch.worn", "on" to now)
    }

    override fun stop(r: Recording) {
        super.stop(r)
        on = true
    }
}
