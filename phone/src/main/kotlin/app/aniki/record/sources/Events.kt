package app.aniki.record.sources

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.WallpaperManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiInfo
import android.provider.Settings
import android.telephony.TelephonyManager
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Group
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.Way
import app.aniki.record.Whereabout
import java.util.TimeZone

class Screen : Announced(Doors.SCREEN, "Screen", "When the screen goes on and off and when you unlock it.", Group.PHONE) {
    override fun heard(r: Recording, intent: Intent) {
        val what = when (intent.action) {
            Intent.ACTION_SCREEN_ON -> "on"
            Intent.ACTION_SCREEN_OFF -> "off"
            Intent.ACTION_USER_PRESENT -> "unlocked"
            Intent.ACTION_DREAMING_STARTED -> "screensaver"
            Intent.ACTION_DREAMING_STOPPED -> "screensaver over"
            else -> return
        }
        r.event(door, "phone.screen", "is" to what)
    }
}

/** Where sound goes, never the sound itself: this needs no microphone and doesn't use one. */
class Audio : Announced(
    Doors.AUDIO, "Listening", "Headphones, speaker, volume, and whether something is playing or a call is on. It uses no microphone.", Group.PHONE,
) {
    override val parts get() = listOf(Part.DEVICE)
    private var devices: AudioDeviceCallback? = null
    private var playing: AudioManager.AudioPlaybackCallback? = null
    private var mode: AudioManager.OnModeChangedListener? = null
    private var before = ""

    override fun start(r: Recording) {
        super.start(r)
        val audio = r.context.audio
        devices = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = told(r)
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = told(r)
        }.also { audio.registerAudioDeviceCallback(it, r.handler) }
        playing = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) = told(r)
        }.also { audio.registerAudioPlaybackCallback(it, r.handler) }
        mode = AudioManager.OnModeChangedListener { told(r) }.also { audio.addOnModeChangedListener({ work -> r.handler.post(work) }, it) }
        told(r)
    }

    override fun stop(r: Recording) {
        val audio = r.context.audio
        devices?.let(audio::unregisterAudioDeviceCallback)
        playing?.let(audio::unregisterAudioPlaybackCallback)
        mode?.let(audio::removeOnModeChangedListener)
        super.stop(r)
    }

    override fun heard(r: Recording, intent: Intent) = note(r)

    private fun told(r: Recording) {
        r.saw(door)
        note(r)
    }

    private fun note(r: Recording) {
        val audio = r.context.audio
        val without = r.without(Part.DEVICE).map { it.substringAfter('|') }
        fun name(device: AudioDeviceInfo) = if ("${device.productName}" in without) "left out" else "${device.productName}"
        val fields = arrayOf(
            "playing" to audio.activePlaybackConfigurations.map { "${it.audioAttributes.usage}/${it.audioAttributes.contentType}" }.sorted(),
            "to" to audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type !in BUILT_IN }.map { "${it.type}:${name(it)}" }.distinct().sorted(),
            "mode" to audio.mode,
            "volume" to audio.getStreamVolume(AudioManager.STREAM_MUSIC),
            "volume_max" to audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
            "ringer" to audio.ringerMode,
        )
        val now = Json.obj(*fields)
        if (now == before) return
        before = now
        r.event(door, "phone.audio", *fields)
    }

    private val Context.audio get() = getSystemService(AudioManager::class.java)

    private companion object {
        val BUILT_IN = setOf(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_TELEPHONY, 24 /* the safe speaker */)
    }
}

/** Which kind of connection the phone is on. Reading this doesn't connect to anything; the app can't. */
class NetworkState(private val whereabout: Whereabout) : Source("network", "Wi-Fi or mobile", "Which connection the phone uses. With location allowed, the Wi-Fi's name too, which tells places apart indoors.", Group.PLACES, Way.ARRIVES) {
    override val helps get() = listOf(PhoneNeed.LOCATION)
    override val parts get() = listOf(Part.WIFI)
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var before = ""

    override fun start(r: Recording) {
        val listener = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, now: NetworkCapabilities) = note(r, now)
            override fun onLost(network: Network) = note(r, null)
        }
        r.context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(listener, r.handler)
        callback = listener
    }

    override fun stop(r: Recording) {
        callback?.let { r.context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        callback = null
    }

    private fun note(r: Recording, now: NetworkCapabilities?) {
        r.saw(Doors.NETWORK)
        val over = when {
            now == null -> "none"
            now.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            now.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            now.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            now.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "cable"
            else -> "other"
        }
        val wifi = now?.transportInfo as? WifiInfo
        val seen = wifi?.ssid?.trim('"')?.takeIf { it != "<unknown ssid>" }
        val free = whereabout.joined(r, wifi?.bssid?.takeIf { it != "02:00:00:00:00:00" })
        val name = seen?.takeIf { it !in r.without(Part.WIFI) && free }
        val fields = arrayOf(
            "over" to over,
            "wifi" to name,
            "router" to wifi?.bssid?.takeIf { it != "02:00:00:00:00:00" && name == seen },
            "metered" to now?.let { !it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) },
        )
        val text = Json.obj(*fields)
        if (text == before) return
        before = text
        r.event(Doors.NETWORK, "phone.network", *fields)
    }
}

/**
 * The entry of [stream] that came last, to compare with, so that a start of the recorder isn't taken for a change. The time
 * it bears doesn't count, because one that was made while the clock was wrong may seem to come from the future.
 */
private fun Recording.last(stream: String): String = ledger.record(ledger.lastOf(stream))?.entry?.let { Entry.text(it.enc, it.body) }.orEmpty()

/** Which country's network the phone is on (72.3). None of the four answers needs a right, and none names the phone or its number. */
class Operator : Source("operator", "Your network and its country", "Which country's mobile network the phone is on, whether it is roaming, and whose SIM it has. Never your number.", Group.PLACES, Way.ARRIVES) {
    private var before = ""

    override fun missing(context: Context): String? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) null else "This device has no mobile network"

    override fun start(r: Recording) {
        before = r.last("phone.operator")
    }

    override fun visit(r: Recording) {
        r.saw(Doors.OPERATOR)
        val phone = r.context.getSystemService(TelephonyManager::class.java)
        val fields = arrayOf(
            "network_country" to phone.networkCountryIso?.lowercase()?.ifEmpty { null },
            "sim_country" to phone.simCountryIso?.lowercase()?.ifEmpty { null },
            "provider" to phone.simOperatorName?.trim()?.ifEmpty { null },
            "roaming" to phone.isNetworkRoaming,
        )
        val now = Json.obj(*fields)
        if (now == before) return
        before = now
        r.event(Doors.OPERATOR, "phone.operator", *fields)
    }
}

/** Whether the phone is shown on a car's screen (78.1). Android Auto tells it to any app that asks, so its library isn't needed. */
class CarScreen : Announced(Doors.CAR, "On the car's screen", "When Android Auto showed the phone on a car's screen.", Group.PLACES) {
    private var before = ""
    private var unanswered = false

    override fun missing(context: Context): String? =
        if (context.packageManager.resolveContentProvider(checkNotNull(door.provider), 0) != null) null else "Android Auto isn't on this phone"

    override fun start(r: Recording) {
        super.start(r)
        before = r.last("phone.car")
        r.saw(door)
        note(r)
    }

    /**
     * What the call itself says isn't believed, because any app could send it. Android Auto may be gone for a moment, while
     * it is updated for instance. Then it is asked once more on the next round.
     */
    override fun heard(r: Recording, intent: Intent) {
        unanswered = runCatching { note(r) }.isFailure
    }

    override fun visit(r: Recording) {
        if (!unanswered) return
        unanswered = false
        r.saw(door)
        note(r)
    }

    private fun note(r: Recording) {
        val uri = Uri.Builder().scheme("content").authority(door.provider).build()
        val state = r.context.ask(door, uri, arrayOf(STATE)) { long(0) }.firstOrNull()
        val fields = arrayOf("is" to (STATES[state?.toInt()] ?: return))
        val now = Json.obj(*fields)
        if (now == before) return
        before = now
        r.event(door, "phone.car", *fields)
    }

    private companion object {
        const val STATE = "CarConnectionState"
        val STATES = mapOf(0 to "no", 1 to "built_in", 2 to "screen")
    }
}

@SuppressLint("MissingPermission") // only started once Bluetooth is allowed
class Bluetooth : Announced(Doors.BLUETOOTH, "Bluetooth devices", "When earbuds, the car or the watch connect and disconnect, and how full they are if they say so.", Group.PLACES) {
    /** A device that is there, and how full it was when it last said so. */
    private class There(val device: BluetoothDevice, var charge: Int? = null)

    private val there = HashMap<String, There>()
    private val waiting = HashMap<String, Runnable>()
    override val needs get() = listOf(PhoneNeed.BLUETOOTH)
    override val parts get() = listOf(Part.DEVICE)

    override fun missing(context: Context): String? = Paired.lacking(context)

    @Suppress("DEPRECATION")
    override fun heard(r: Recording, intent: Intent) {
        val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
        waiting.remove(device.address)?.let(r.handler::removeCallbacks)
        if (isOut(r, device)) return
        if (intent.action == BluetoothDevice.ACTION_ACL_CONNECTED) {
            there[device.address] = There(device)
            note(r, device, true, null)
            // It tells how full it is a little after it has joined.
            val later = Runnable {
                waiting -= device.address
                there[device.address]?.takeIf { !isOut(r, device) }?.let { charge(r, it) }?.let { note(r, device, true, it) }
            }
            waiting[device.address] = later
            r.handler.postDelayed(later, A_MINUTE)
        } else {
            val gone = there.remove(device.address) ?: There(device)
            note(r, device, false, charge(r, gone) ?: gone.charge)
        }
    }

    private fun isOut(r: Recording, device: BluetoothDevice) = r.without(Part.DEVICE).any { it.substringBefore('|') == device.address }

    /** Nobody calls out those that are there already. Of them Android knows how full they are, and of the others it doesn't. */
    override fun start(r: Recording) {
        super.start(r)
        val paired = r.context.getSystemService(BluetoothManager::class.java).adapter.bondedDevices.orEmpty()
        for (device in paired) if (!isOut(r, device)) There(device).let { if (charge(r, it) != null) there[device.address] = it }
    }

    /** Once a device has gone, Android may no longer know how full it was. */
    override fun visit(r: Recording) {
        there.values.removeAll { isOut(r, it.device) }
        for (one in there.values) if (one.device.address !in waiting) charge(r, one)
    }

    override fun stop(r: Recording) {
        waiting.values.forEach(r.handler::removeCallbacks)
        waiting.clear()
        there.clear()
        super.stop(r)
    }

    /** Between 0 and 100, or null if nobody knows. Android has it at hand, so the device isn't asked. */
    private fun charge(r: Recording, one: There): Int? {
        r.saw(door)
        val now = runCatching { BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(one.device) as? Int }.getOrNull()?.takeIf { it in 0..100 }
        return now?.also { one.charge = it }
    }

    private fun note(r: Recording, device: BluetoothDevice, connected: Boolean, charge: Int?) = r.event(
        door, "phone.bluetooth",
        "connected" to connected,
        "name" to runCatching { device.name }.getOrNull(),
        "address" to device.address,
        "class" to runCatching { device.bluetoothClass?.deviceClass }.getOrNull(),
        "charge" to charge,
    )

    private companion object {
        const val A_MINUTE = 60_000L
    }
}

/** Since when a watch, earbuds or a car belong to the phone (72.5). Only a device that joins or goes is news. */
@SuppressLint("MissingPermission") // only visited once Bluetooth is allowed
class Paired : Source("paired", "Paired devices", "Since when you have a watch, earbuds or a car: which devices the phone is paired with.", Group.PLACES, Way.KEPT) {
    /** With Bluetooth off, Android hands over an empty list, which says nothing. Then it is asked again soon. */
    private var off = false
    override val needs get() = listOf(PhoneNeed.BLUETOOTH)
    override val every get() = if (off) 0 else ONCE_A_DAY
    override val parts get() = listOf(Part.DEVICE)

    override fun missing(context: Context): String? = lacking(context)

    override fun visit(r: Recording) {
        val adapter = r.context.getSystemService(BluetoothManager::class.java).adapter
        off = !adapter.isEnabled
        if (off) return
        r.look(Doors.PAIRED) { look ->
            // Without an answer nobody knows, and that is not "none".
            val all: Set<BluetoothDevice> = adapter.bondedDevices ?: error("Bluetooth gave no answer")
            look.saw(all.size)
            val without = r.without(Part.DEVICE).map { it.substringBefore('|') }
            val devices = all.filter { it.address !in without }.sortedBy { it.address }
            val before = r.last("phone.paired").ifEmpty { null }?.let { Json.fields(it)["devices"] as? List<*> }?.map { (it as? Map<*, *>)?.get("address") }
            if (devices.map { it.address } == before) return@look
            val t = r.now()
            val rows = devices.map { mapOf("name" to it.name, "address" to it.address, "class" to it.bluetoothClass?.deviceClass) }
            look.keep(listOf(Entry.packed("phone.paired", t, t, r.zone(t), 1, Json.obj("devices" to rows))))
        }
    }

    companion object {
        /** It stands in here because only a class that a door names may touch Bluetooth. */
        fun lacking(context: Context): String? =
            if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH) && context.getSystemService(BluetoothManager::class.java)?.adapter != null) null else "This phone has no Bluetooth"
    }
}

/** Settings that say something about the moment: brightness, dark mode, do-not-disturb. */
class PhoneSettings : Source("settings", "Settings you change", "Brightness, font size, dark mode, do-not-disturb, flight mode.", Group.PHONE, Way.ARRIVES) {
    private var observer: ContentObserver? = null
    private var before = ""

    override fun start(r: Recording) {
        val watcher = object : ContentObserver(r.handler) {
            override fun onChange(self: Boolean) = note(r)
        }
        val resolver = r.context.contentResolver
        for (uri in WATCHED) resolver.registerContentObserver(uri, false, watcher)
        observer = watcher
    }

    override fun stop(r: Recording) {
        observer?.let { r.context.contentResolver.unregisterContentObserver(it) }
        observer = null
    }

    override fun visit(r: Recording) = note(r)

    private fun note(r: Recording) {
        r.saw(Doors.SETTINGS)
        val c = r.context.contentResolver
        fun system(name: String) = runCatching { Settings.System.getInt(c, name) }.getOrNull()
        fun global(name: String) = runCatching { Settings.Global.getInt(c, name) }.getOrNull()
        val configuration = r.context.resources.configuration
        val fields = arrayOf(
            "brightness" to system(Settings.System.SCREEN_BRIGHTNESS),
            "auto_brightness" to system(Settings.System.SCREEN_BRIGHTNESS_MODE),
            "screen_timeout_ms" to system(Settings.System.SCREEN_OFF_TIMEOUT),
            "font_scale" to configuration.fontScale,
            "dark" to (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES),
            "flight_mode" to global(Settings.Global.AIRPLANE_MODE_ON),
            "do_not_disturb" to global("zen_mode"),
            "language" to configuration.locales[0]?.toLanguageTag(),
        )
        val now = Json.obj(*fields)
        if (now == before) return
        before = now
        r.event(Doors.SETTINGS, "phone.settings", *fields)
    }

    private companion object {
        val WATCHED: List<Uri> = listOf(
            Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
            Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE),
            Settings.System.getUriFor(Settings.System.FONT_SCALE),
            Settings.Global.getUriFor(Settings.Global.AIRPLANE_MODE_ON),
            Settings.Global.getUriFor("zen_mode"),
        )
    }
}

/**
 * When the phone got another face (73.6). The picture itself is never read, only its number and its main colours. A note
 * beside the ledger holds the last number and the days on which it changed, so that a wallpaper that changes by itself
 * stays unheard for as long as it does so.
 */
class Wallpaper : Source("wallpaper", "Wallpaper", "When you gave the phone another wallpaper, and its main colours. The picture itself is never looked at.", Group.PHONE, Way.KEPT) {
    private var busy = false
    override val every get() = ONCE_A_DAY
    override val apart get() = ONCE_A_DAY
    override val word get() = if (busy) "Your wallpaper changes by itself, on more than $OFTEN of 28 days. That says nothing about you, so for now nothing is noted." else null
    private var numbered = false

    override fun missing(context: Context): String? {
        if (!numbered) numbered = WallpaperManager.getInstance(context).getWallpaperId(WallpaperManager.FLAG_SYSTEM) >= 0
        return if (numbered) null else "This phone gives its wallpaper no number"
    }

    private fun day(r: Recording) = r.now().let { t -> Math.floorDiv(t + r.zone(t) * 60_000L, DAY) }

    private fun changes(mark: List<Long>, today: Long) = mark.drop(1).filter { it in today - 27..today }.toSet()

    private fun mark(r: Recording) = r.ledger.mark(MARK)?.split(' ')?.map { it.toLong() }

    /** So that the page can say why nothing comes, also before the next look. */
    override fun start(r: Recording) {
        busy = changes(mark(r).orEmpty(), day(r)).size > OFTEN
    }

    override fun visit(r: Recording) = r.look(Doors.WALLPAPER) { look ->
        val wallpapers = WallpaperManager.getInstance(r.context)
        val number = wallpapers.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        numbered = number >= 0
        if (!numbered) return@look
        look.saw(1)
        val t = r.now()
        val today = day(r)
        val before = mark(r)
        // The one that was there first is no change.
        val new = before != null && before[0] != number.toLong()
        val days = changes(before.orEmpty(), today) + if (new) setOf(today) else emptySet()
        busy = days.size > OFTEN
        val colours = if (new && !busy) wallpapers.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) else null
        val three = listOfNotNull(colours?.primaryColor, colours?.secondaryColor, colours?.tertiaryColor).map { "#%06X".format(it.toArgb() and 0xFFFFFF) }
        val entry = Entry.json("phone.wallpaper", t, r.zone(t), "number" to number, "colours" to three.ifEmpty { null })
        look.keep(if (new && !busy) listOf(entry) else emptyList(), MARK, (listOf(number.toLong()) + days).joinToString(" "))
        Unit
    }

    private companion object {
        const val OFTEN = 10
        const val DAY = 24 * 60 * 60_000L
        const val MARK = "wallpaper.seen"
    }
}

/** For when the next alarm is set, and since when that is the next one (75.6). That one rang is in `phone.audio`. */
class NextAlarm : Announced(Doors.ALARM, "The next alarm", "For when your alarm clock is set, and since when that is the next one.", Group.PHONE) {
    override val parts get() = listOf(Part.APP)
    private var before = ""

    override fun start(r: Recording) {
        super.start(r)
        before = r.last("phone.alarm")
        r.saw(door)
        note(r)
    }

    override fun heard(r: Recording, intent: Intent) = note(r)

    private fun note(r: Recording) {
        val next = r.context.getSystemService(AlarmManager::class.java).nextAlarmClock
        val fields = arrayOf("at" to next?.triggerTime, "by" to next?.showIntent?.creatorPackage?.takeIf { it !in r.without(Part.APP) })
        val now = Json.obj(*fields)
        if (now == before) return
        before = now
        r.event(door, "phone.alarm", *fields)
    }
}

/** Changes of the clock and the time zone, which every other time in the ledger leans on. */
class Clock : Announced(Doors.CLOCK, "Clock and time zone", "Travel across time zones, and corrections of the clock.", Group.DEVICE) {
    override fun start(r: Recording) {
        super.start(r)
        r.saw(door)
        note(r, "started")
    }

    override fun heard(r: Recording, intent: Intent) {
        note(r, if (intent.action == Intent.ACTION_TIMEZONE_CHANGED) "zone" else "clock")
    }

    private fun note(r: Recording, why: String) {
        val automatic = runCatching { Settings.Global.getInt(r.context.contentResolver, Settings.Global.AUTO_TIME) == 1 }.getOrNull()
        r.event(door, "phone.clock", "why" to why, "zone" to TimeZone.getDefault().id, "automatic" to automatic, "up_ms" to android.os.SystemClock.elapsedRealtime())
    }
}
