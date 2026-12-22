package app.aniki

import android.app.Application
import android.hardware.Sensor
import android.os.Build
import app.aniki.core.Thinner
import app.aniki.record.Backup
import app.aniki.record.Group
import app.aniki.record.Host
import app.aniki.record.PhoneNeed
import app.aniki.record.PhoneService
import app.aniki.record.Prefs
import app.aniki.record.Recorder
import app.aniki.record.Source
import app.aniki.record.sources.Apps
import app.aniki.record.sources.Audio
import app.aniki.record.sources.Battery
import app.aniki.record.sources.Bluetooth
import app.aniki.record.sources.CalendarEvents
import app.aniki.record.sources.Calls
import app.aniki.record.sources.Cells
import app.aniki.record.sources.ChangingSensor
import app.aniki.record.sources.Clock
import app.aniki.record.sources.DeviceFacts
import app.aniki.record.sources.Health
import app.aniki.record.sources.Installed
import app.aniki.record.sources.Motion
import app.aniki.record.sources.NetworkState
import app.aniki.record.sources.PhoneSettings
import app.aniki.record.sources.Places
import app.aniki.record.sources.Pressure
import app.aniki.record.sources.Screen
import app.aniki.record.sources.SensorList
import app.aniki.record.sources.WatchLink
import app.aniki.store.Ledger

class Aniki : Application(), Host {
    val prefs by lazy { Prefs(this) }
    val ledger by lazy { Ledger(this, "phone", "${Build.MANUFACTURER} ${Build.MODEL}", BuildConfig.VERSION_NAME, archive = true) }
    val backup by lazy { Backup(this, ledger, prefs) }
    override val recorder by lazy { Recorder(this, ledger, sources(), BuildConfig.VERSION_NAME, prefs::isOn, afterRounds = { backup.ifDue() }) }
    override val recording get() = prefs.recording
    override val service = PhoneService::class.java
    override val screen = MainActivity::class.java
    override val icon = R.drawable.ic_eye

    /** Every source the app has, in the order they are shown. None of them uses the microphone or the camera. */
    private fun sources(): List<Source> = listOf(
        WatchLink(),
        Health(),
        ChangingSensor(
            "steps", "Steps", "Steps counted by the phone itself.", Group.BODY, Sensor.TYPE_STEP_COUNTER, "phone.steps", listOf(PhoneNeed.ACTIVITY),
        ) { Thinner(step = 1.0, share = 1.0, minGapMs = 30_000, maxGapMs = 6 * 60 * 60_000L) },
        Motion("phone.motion", "How the phone lies and how much it moves, summed up every ten seconds."),
        Screen(),
        Apps(),
        Audio(),
        PhoneSettings(),
        Places(),
        NetworkState(),
        Cells(),
        ChangingSensor("light", "Light", "How bright it is around the phone.", Group.PLACES, Sensor.TYPE_LIGHT, "phone.light", large = true) {
            Thinner(step = 50.0, share = 0.1, minGapMs = 1_000, maxGapMs = 10 * 60_000L)
        },
        Pressure("phone.pressure"),
        ChangingSensor("temperature", "Air temperature", "Few phones measure this.", Group.PLACES, Sensor.TYPE_AMBIENT_TEMPERATURE, "phone.temperature") {
            Thinner(step = 0.3, share = 1.0, minGapMs = 60_000, maxGapMs = 30 * 60_000L)
        },
        ChangingSensor("humidity", "Humidity", "Few phones measure this.", Group.PLACES, Sensor.TYPE_RELATIVE_HUMIDITY, "phone.humidity") {
            Thinner(step = 1.0, share = 1.0, minGapMs = 60_000, maxGapMs = 30 * 60_000L)
        },
        ChangingSensor("near", "Something close", "Whether the phone is at an ear, in a pocket or face down.", Group.PLACES, Sensor.TYPE_PROXIMITY, "phone.near") {
            Thinner(step = 0.5, share = 0.1, minGapMs = 200, maxGapMs = 6 * 60 * 60_000L)
        },
        Bluetooth(),
        Calls(),
        CalendarEvents(),
        Battery("phone.battery", "phone.power"),
        Clock(),
        Installed(),
        SensorList("phone.sensors"),
        DeviceFacts("phone.device"),
    )
}
