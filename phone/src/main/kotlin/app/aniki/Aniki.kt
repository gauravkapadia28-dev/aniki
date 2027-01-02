package app.aniki

import android.app.Application
import android.os.Build
import app.aniki.core.Doors
import app.aniki.core.Strides
import app.aniki.core.Thinner
import app.aniki.made.Both
import app.aniki.made.Erasure
import app.aniki.made.Labels
import app.aniki.made.Leads
import app.aniki.made.Looked
import app.aniki.made.Scribe
import app.aniki.made.Tonight
import app.aniki.record.Backup
import app.aniki.record.Host
import app.aniki.record.Marks
import app.aniki.record.Notices
import app.aniki.record.PauseTile
import app.aniki.record.PhoneNeed
import app.aniki.record.PhoneService
import app.aniki.record.Prefs
import app.aniki.record.Recorder
import app.aniki.record.RecorderService
import app.aniki.record.Rounds
import app.aniki.record.Source
import app.aniki.record.Whereabout
import app.aniki.record.sources.AndroidsDiary
import app.aniki.record.sources.AppData
import app.aniki.record.sources.AppSizes
import app.aniki.record.sources.AppTotals
import app.aniki.record.sources.Apps
import app.aniki.record.sources.Audio
import app.aniki.record.sources.Battery
import app.aniki.record.sources.Bluetooth
import app.aniki.record.sources.CalendarEvents
import app.aniki.record.sources.Calls
import app.aniki.record.sources.CarScreen
import app.aniki.record.sources.Cells
import app.aniki.record.sources.CityWeather
import app.aniki.record.sources.Clock
import app.aniki.record.sources.Contacts
import app.aniki.record.sources.DeviceFacts
import app.aniki.record.sources.Glance
import app.aniki.record.sources.Guna
import app.aniki.record.sources.Health
import app.aniki.record.sources.Hold
import app.aniki.record.sources.Installed
import app.aniki.record.sources.LightDay
import app.aniki.record.sources.Listening
import app.aniki.record.sources.Namesakes
import app.aniki.record.sources.NetworkState
import app.aniki.record.sources.NextAlarm
import app.aniki.record.sources.Notifications
import app.aniki.record.sources.Operator
import app.aniki.record.sources.OwnFiles
import app.aniki.record.sources.Paired
import app.aniki.record.sources.PhoneSettings
import app.aniki.record.sources.Photos
import app.aniki.record.sources.Places
import app.aniki.record.sources.Recordings
import app.aniki.record.sources.SamsungExports
import app.aniki.record.sources.Screen
import app.aniki.record.sources.ScreenTotals
import app.aniki.record.sources.SensorList
import app.aniki.record.sources.Steps
import app.aniki.record.sources.TextsKept
import app.aniki.record.sources.Walk
import app.aniki.record.sources.Wallpaper
import app.aniki.store.Joined
import app.aniki.store.Ledger
import app.aniki.ui.Noticed

class Aniki : Application(), Host {
    val prefs by lazy { Prefs(this) }
    val ledger by lazy {
        // A ledger that was put together from its backups comes into use here, before anybody has opened the other one.
        if (Joined.takeOver(this)) Both.FILES.forEach(::deleteDatabase)
        Ledger(this, "phone", "${Build.MANUFACTURER} ${Build.MODEL}", BuildConfig.VERSION_NAME)
    }
    val backup by lazy { Backup(this, ledger, prefs) }
    val made by lazy { Both(this) { ledger } }
    val scribe by lazy { Scribe(this, ledger, made) }
    val labels by lazy { Labels(ledger) }
    val erasure by lazy { Erasure(this, ledger, made, scribe, backup) { recorder.zone(it) } }
    val namesakes by lazy { Namesakes(prefs, ledger) }
    val marks by lazy { Marks(ledger, { recorder.zone(it) }) }
    val looked by lazy { Looked(ledger) { recorder.zone(it) } }
    val leads by lazy { Leads(ledger, made, looked) }
    val tonight by lazy { Tonight(ledger, made) }
    val gate by lazy { Gate(this, prefs::guarded) }
    val widgets by lazy { Widgets(this, { widgetNow() }) }
    override val recorder by lazy {
        Recorder(
            this, ledger, sources(), BuildConfig.VERSION_NAME, prefs::isOn,
            afterRounds = { battery ->
                Rounds.next(this)
                prefs.note(this)
                backup.ifDue(battery)
                scribe.onTheCharger(battery)
                widgets.soon(anew = false)
            },
            leftOut = namesakes::without,
            chosen = { prefs.without(it).size },
            stored = { dark -> Notices.refresh(this, dark) },
        )
    }

    /** While something is erased or brought back, the recorder stands still. That is no pause: if the app is ended meanwhile, it records again afterwards. */
    @Volatile var still = false
    override val recording get() = prefs.recording && !still
    override val service = PhoneService::class.java
    override val noticed get() = Noticed(this).last()
    override val screen = MainActivity::class.java
    override val icon = R.drawable.ic_eye

    override fun pause() {
        prefs.recording = false
        RecorderService.end(this)
        Notices.paused(this)
        PauseTile.refresh(this)
        widgets.soon()
    }

    override fun go() {
        prefs.recording = true
        if (!RecorderService.ensure(this, "started")) Notices.stopped(this)
        PauseTile.refresh(this)
        widgets.soon()
    }

    /**
     * Every source the app has, in the order they are shown. None of them uses the microphone or the camera, and
     * none runs a sensor all day: see [app.aniki.record.Way].
     */
    private fun sources(): List<Source> {
        val strides = Strides()
        val whereabout = Whereabout()
        val walk = Walk("phone.walk", listOf(PhoneNeed.ACTIVITY))
        val steps = Steps("phone.steps", listOf(PhoneNeed.ACTIVITY), strides).apply { walking = walk::seen }
        return listOf(
            Health(),
            SamsungExports(),
            steps,
            walk,
            Screen(),
            Apps(),
            AppTotals(),
            ScreenTotals(),
            AppData(),
            AppSizes { "phone.installed" in ledger.names() },
            AndroidsDiary(),
            Audio(),
            Hold("phone.hold"),
            PhoneSettings(),
            Wallpaper(),
            NextAlarm(),
            Places(strides, whereabout),
            NetworkState(whereabout),
            Cells(whereabout),
            Operator(),
            CarScreen(),
            LightDay(),
            Glance(Doors.LIGHT, "Light", "How bright it is around the phone.", "phone.light") {
                Thinner(step = 50.0, share = 0.25, minGapMs = 10_000, maxGapMs = 10 * 60_000L)
            },
            Glance(Doors.NEAR, "Something close", "Whether the phone is in a pocket or face down, which says what a light reading is worth.", "phone.near"),
            Glance(Doors.PRESSURE, "Air pressure", "Shows the weather turning, and heights.", "phone.pressure", of = 5),
            Glance(Doors.TEMPERATURE, "Air temperature", "Few phones measure this.", "phone.temperature"),
            Glance(Doors.HUMIDITY, "Humidity", "Few phones measure this.", "phone.humidity"),
            Bluetooth(),
            Paired(),
            Notifications(),
            Listening(),
            TextsKept(),
            Calls(),
            Contacts(namesakes),
            CalendarEvents(),
            Photos(),
            Recordings(),
            CityWeather(),
            Battery("phone.battery", "phone.power", "phone.capacity"),
            Clock(),
            Installed(),
            SensorList("phone.sensors"),
            DeviceFacts("phone.device"),
            Guna(),
            OwnFiles(),
        )
    }
}
