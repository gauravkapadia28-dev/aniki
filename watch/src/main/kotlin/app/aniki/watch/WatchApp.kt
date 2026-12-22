package app.aniki.watch

import android.app.Application
import android.hardware.Sensor
import android.os.Build
import app.aniki.core.Thinner
import app.aniki.record.Group
import app.aniki.record.Host
import app.aniki.record.Recorder
import app.aniki.record.Source
import app.aniki.record.sources.Battery
import app.aniki.record.sources.ChangingSensor
import app.aniki.record.sources.DeviceFacts
import app.aniki.record.sources.Motion
import app.aniki.record.sources.Pressure
import app.aniki.record.sources.SensorList
import app.aniki.store.Ledger

class WatchApp : Application(), Host {
    val choices by lazy { Choices(this) }
    val ledger by lazy { Ledger(this, "watch", "${Build.MANUFACTURER} ${Build.MODEL}", BuildConfig.VERSION_NAME, archive = false) }
    private val worn = Worn()
    val beats = Beats({ choices.beats }, worn = { worn.on })
    val heart = HeartRate { worn.on }
    override val recorder by lazy { Recorder(this, ledger, sources(), BuildConfig.VERSION_NAME) }
    override val recording get() = choices.recording
    override val service = WatchService::class.java
    override val screen = MainActivity::class.java
    override val icon = R.drawable.ic_eye

    /** The phone comes last, so that a call takes along what the others have just written down. */
    private fun sources(): List<Source> = listOf(
        worn,
        beats,
        heart,
        Motion("watch.motion", "How the wrist lies and how much it moves, summed up every ten seconds."),
        ChangingSensor("steps", "Steps", "Steps counted by the watch itself.", Group.BODY, Sensor.TYPE_STEP_COUNTER, "watch.steps", listOf(WatchNeed.ACTIVITY)) {
            Thinner(step = 1.0, share = 1.0, minGapMs = 30_000, maxGapMs = 6 * 60 * 60_000L)
        },
        ChangingSensor("light", "Light", "How bright it is around the wrist.", Group.PLACES, Sensor.TYPE_LIGHT, "watch.light", large = true) {
            Thinner(step = 50.0, share = 0.1, minGapMs = 1_000, maxGapMs = 10 * 60_000L)
        },
        Pressure("watch.pressure"),
        Battery("watch.battery", "watch.power"),
        SensorList("watch.sensors") { mapOf("kit" to beats.status, "kit_offers" to beats.kinds) },
        DeviceFacts("watch.device"),
        PhoneLink(),
    )
}
