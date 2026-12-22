package app.aniki.watch

import android.hardware.Sensor
import android.hardware.SensorEvent
import app.aniki.core.SeriesBuffer
import app.aniki.core.Streams
import app.aniki.record.Group
import app.aniki.record.Need
import app.aniki.record.Recording
import app.aniki.record.sources.SensorSource

/** Heart rate as every Wear OS watch gives it, once a second. A reading that repeats the last one is only kept once a minute. */
class HeartRate : SensorSource("heart", "Heart rate", "All day, from the watch's ordinary sensor.", Group.BODY, Sensor.TYPE_HEART_RATE, 1_000_000) {
    override val needs: List<Need> get() = listOf(WatchNeed.BODY)
    override val helps: List<Need> get() = listOf(WatchNeed.BODY_ALWAYS)
    private val buffer = SeriesBuffer(Streams["watch.heart"], { recording?.zone(it) ?: 0 }, maxSpanMs = 60 * 60_000L)
    private var rate = Double.NaN
    private var quality = Double.NaN
    private var at = 0L

    override fun reading(r: Recording, t: Long, event: SensorEvent) {
        val now = event.values[0].toDouble()
        val good = event.accuracy.toDouble()
        if (now == rate && good == quality && t - at in 0 until 60_000) return
        rate = now
        quality = good
        at = t
        r.write(buffer.add(t, now, good))
    }

    override fun flush(r: Recording) = r.write(buffer.flush())
}

/** Whether the watch is on the wrist. A night without it is no short night. */
class Worn : SensorSource("worn", "On the wrist", "When the watch is put on and taken off.", Group.BODY, Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT, 200_000, batchUs = 0) {
    private var before: Boolean? = null

    override fun reading(r: Recording, t: Long, event: SensorEvent) {
        val on = event.values[0] > 0.5
        if (on == before) return
        before = on
        r.event("watch.worn", "on" to on)
    }
}
