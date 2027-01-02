package app.aniki.core

/** Aniki is three apps: the recorder, a companion with the rights that Android's guards like least, and a reader for the screen. */
enum class App(val id: String) {
    ANIKI("app.aniki"),
    COMPANION("app.aniki.companion"),
    READER("app.aniki.reader"),
}

/**
 * A way by which one of the apps can learn something from the phone, and the one source that may use it.
 *
 * The apps read from this list. A sensor, an announcement, a provider or a report that isn't named here can't be
 * opened, because the code that opens them takes their names from here. Where Android has calls of its own for
 * something, [by] names them and [where] the classes that may use them. The build takes each finished app apart and
 * fails when another class does, or when it finds a call that is on no list at all: see tools/ci/apk.py.
 */
class Door(
    /** Short and stable: it is written into the ledger. */
    val id: String,
    /** The id of the source it belongs to. */
    val source: String,
    val title: String,
    /** What has to be allowed first: a permission by Android's name for it, or in words where it has none. */
    val rights: List<String> = emptyList(),
    /** The streams that are filled through it. */
    val brings: List<String>,
    val by: List<String> = emptyList(),
    val where: List<String> = emptyList(),
    /** Whether each look is logged by itself. What arrives by itself, or is asked for all the time, is counted by the hour. */
    val looked: Boolean = false,
    /** Android's number for the sensor. */
    val sensor: Int? = null,
    /** What the system calls out. */
    val announced: List<String> = emptyList(),
    /** The name of the store that is asked. */
    val provider: String? = null,
    /** The one report of the system that is asked for. */
    val report: String? = null,
    /** What is asked of the report. Fixed here, so that no other question can be put. */
    val words: List<String> = emptyList(),
    /** The app that opens it. What a helper app gets, it hands to the recorder. */
    val app: App = App.ANIKI,
)

/** Calls of Android that some classes may use, and what for. */
class Use(val what: String, val by: List<String>, val where: List<String>, val app: App = App.ANIKI)

object Doors {
    private const val COARSE = "ACCESS_COARSE_LOCATION"
    private const val FINE = "ACCESS_FINE_LOCATION"

    val HEALTH = Door(
        "health_connect", "health", "Health Connect", listOf("one right for each kind of record"), listOf("health.*"),
        listOf("androidx.health.connect.client"), listOf("Health", "HealthType", "HealthTypesKt"), looked = true,
    )
    val EXPORT = Door(
        "export_folder", "export", "The folder with Samsung Health's exports", listOf("the folder you chose"), listOf("samsung.*"),
        listOf("android.provider.DocumentsContract", "android.content.ContentResolver.openInputStream"), listOf("OwnersFolder", "SamsungExports"), looked = true,
    )
    val STEPS = Door("step_counter", "steps", "The step counter", listOf("ACTIVITY_RECOGNITION"), listOf("phone.steps"), sensor = 19)
    val WALK = Door("movement_on_a_walk", "walk", "The movement sensor, for a minute of a walk", brings = listOf("phone.walk"), sensor = 1)
    val HOLD = Door("movement_in_the_hand", "hold", "The movement sensor, while the screen is on", brings = listOf("phone.hold"), sensor = 1)
    val SCREEN = Door(
        "screen", "screen", "Screen on, off and unlocked, as Android calls it out", brings = listOf("phone.screen"),
        announced = listOf(
            "android.intent.action.SCREEN_ON", "android.intent.action.SCREEN_OFF", "android.intent.action.USER_PRESENT",
            "android.intent.action.DREAMING_STARTED", "android.intent.action.DREAMING_STOPPED",
        ),
    )
    val APPS = Door("usage_log", "apps", "Android's log of app use", listOf("usage access"), listOf("phone.apps"), listOf("android.app.usage"), listOf("Apps"), looked = true)
    val APP_TOTALS = Door(
        "usage_totals", "app_totals", "Android's own totals of app use", listOf("usage access"), listOf("phone.app_totals"),
        listOf("android.app.usage"), listOf("AppTotals"), looked = true,
    )
    val SCREEN_TOTALS = Door(
        "screen_totals", "screen_totals", "Android's own totals of the screen", listOf("usage access"), listOf("phone.screen_totals"),
        listOf("android.app.usage"), listOf("ScreenTotals"), looked = true,
    )
    val APP_DATA = Door(
        "data_use", "app_data", "Android's count of data for each app", listOf("usage access"), listOf("phone.app_data"),
        listOf("android.app.usage", "android.content.pm.PackageManager.getPackagesForUid"), listOf("AppData"), looked = true,
    )
    val APP_SIZES = Door(
        "app_storage", "app_sizes", "Android's count of the room that apps take", listOf("usage access"), listOf("phone.app_sizes"),
        listOf("android.app.usage.StorageStatsManager", "android.app.usage.StorageStats", "android.os.storage.StorageManager"), listOf("AppSizes"), looked = true,
    )
    val AUDIO = Door(
        "sound", "audio", "Where sound goes, never the sound itself", brings = listOf("phone.audio"), by = listOf("android.media"), where = listOf("Audio"),
        announced = listOf("android.media.VOLUME_CHANGED_ACTION", "android.media.RINGER_MODE_CHANGED"),
    )
    val SETTINGS = Door(
        "settings", "settings", "Android's settings for screen, sound and flight mode", brings = listOf("phone.settings"),
        by = listOf("android.provider.Settings.System", "android.provider.Settings.Global", "android.content.res.Configuration", "android.database.ContentObserver", "android.content.ContentResolver.registerContentObserver"),
        where = listOf("PhoneSettings"),
    )
    val WALLPAPER = Door(
        "wallpaper", "wallpaper", "The number and the main colours of the wallpaper, never the picture", brings = listOf("phone.wallpaper"),
        by = listOf("android.app.WallpaperManager", "android.app.WallpaperColors"), where = listOf("Wallpaper"), looked = true,
    )
    val ALARM = Door(
        "next_alarm", "alarm", "For when the next alarm clock is set, and by which app", brings = listOf("phone.alarm"),
        by = listOf("android.app.AlarmManager.getNextAlarmClock", "android.app.AlarmManager.AlarmClockInfo"), where = listOf("NextAlarm"),
        announced = listOf("android.app.action.NEXT_ALARM_CLOCK_CHANGED"),
    )
    val LOCATION = Door(
        "location", "places", "Android's network location service, and the positions other apps ask for", listOf(FINE, COARSE, "ACCESS_BACKGROUND_LOCATION"), listOf("phone.location", "phone.moves"),
        listOf("android.location"), listOf("Places"),
    )
    val MOTION = Door(
        "motion_alarm", "places", "The sensor that rings once when the phone is moved", brings = listOf("phone.moves"), sensor = 17,
        by = listOf("android.hardware.TriggerEvent", "android.hardware.TriggerEventListener", "android.hardware.SensorManager.requestTriggerSensor", "android.hardware.SensorManager.cancelTriggerSensor", "android.hardware.SensorManager.getDefaultSensor"),
        where = listOf("Places"),
    )
    val ANCHOR = Door(
        "wifi_stays", "places", "Whether the phone is on a Wi-Fi that stays in its place, without its name", brings = listOf("phone.moves"),
        by = listOf("android.net.ConnectivityManager", "android.net.Network", "android.net.NetworkCapabilities"), where = listOf("Places"),
    )
    val NETWORK = Door(
        "connection", "network", "Which connection is in use, and the name of the Wi-Fi", listOf(FINE), listOf("phone.network"),
        listOf("android.net.ConnectivityManager", "android.net.Network", "android.net.NetworkCapabilities", "android.net.wifi"), listOf("NetworkState"),
    )
    val CELLS = Door("cells", "cells", "The mobile cells in reach", listOf(FINE), listOf("phone.cells"), listOf("android.telephony"), listOf("Cells"))
    val OPERATOR = Door(
        "operator", "operator", "Which country's mobile network the phone is on, and whose SIM it has", brings = listOf("phone.operator"),
        by = listOf("android.telephony.TelephonyManager"), where = listOf("Operator"),
    )
    val CAR = Door(
        "car_screen", "car", "Whether Android Auto shows the phone on a car's screen", brings = listOf("phone.car"),
        by = listOf("android.content.pm.PackageManager.resolveContentProvider"), where = listOf("CarScreen"),
        announced = listOf("androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"), provider = "androidx.car.app.connection",
    )
    val LIGHT = Door("light", "light", "The light sensor", brings = listOf("phone.light"), sensor = 5)
    val LIGHT_DAY = Door(
        "light_by_day", "light_day", "Android's own count of the light around the lit screen, for the last seven days", listOf("ACCESS_AMBIENT_LIGHT_STATS"), listOf("phone.light_day"),
        listOf("android.hardware.display.DisplayManager", "java.lang.Class.getMethod", "java.lang.reflect"), listOf("LightDay"), looked = true,
    )
    val NEAR = Door("near", "near", "The sensor for something close to the screen", brings = listOf("phone.near"), sensor = 8)
    val PRESSURE = Door("pressure", "pressure", "The barometer", brings = listOf("phone.pressure"), sensor = 6)
    val TEMPERATURE = Door("temperature", "temperature", "The thermometer", brings = listOf("phone.temperature"), sensor = 13)
    val HUMIDITY = Door("humidity", "humidity", "The humidity sensor", brings = listOf("phone.humidity"), sensor = 12)
    val BLUETOOTH = Door(
        "bluetooth", "bluetooth", "Bluetooth devices, as Android calls them out, and how full they are", listOf("BLUETOOTH_CONNECT"), listOf("phone.bluetooth"),
        listOf("android.bluetooth", "java.lang.Class.getMethod", "java.lang.reflect"), listOf("Bluetooth"),
        announced = listOf("android.bluetooth.device.action.ACL_CONNECTED", "android.bluetooth.device.action.ACL_DISCONNECTED"),
    )
    val PAIRED = Door("paired_devices", "paired", "The list of paired Bluetooth devices", listOf("BLUETOOTH_CONNECT"), listOf("phone.paired"), listOf("android.bluetooth"), listOf("Paired"), looked = true)
    val CALLS = Door(
        "call_list", "calls", "The phone's call list", listOf("READ_CALL_LOG"), listOf("phone.calls"), listOf("android.provider.CallLog"), listOf("Calls"),
        looked = true, provider = "call_log",
    )
    val CONTACTS = Door(
        "contacts", "contacts", "The names and numbers in the phone's contacts", listOf("READ_CONTACTS"), listOf("phone.contacts"), listOf("android.provider.ContactsContract"), listOf("Contacts"),
        looked = true, provider = "com.android.contacts",
    )
    val CALENDAR = Door(
        "calendar", "calendar", "The phone's calendar", listOf("READ_CALENDAR"), listOf("phone.calendar"), listOf("android.provider.CalendarContract"), listOf("CalendarEvents"),
        looked = true, provider = "com.android.calendar",
    )
    val PHOTOS = Door(
        "photos", "photos", "The phone's list of photos and videos, and in each photo the lines about where it was taken",
        listOf("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_EXTERNAL_STORAGE", "ACCESS_MEDIA_LOCATION"), listOf("phone.photos"),
        listOf("android.provider.MediaStore", "android.media.ExifInterface", "android.content.ContentResolver.openFileDescriptor", "android.os.ParcelFileDescriptor"), listOf("Photos"),
        looked = true, provider = "media",
    )
    val RECORDINGS = Door(
        "recordings", "recordings", "The phone's list of sound recordings, and the length of one from its file where the list has none", listOf("READ_MEDIA_AUDIO", "READ_EXTERNAL_STORAGE"), listOf("phone.recordings"),
        listOf("android.provider.MediaStore", "android.media.MediaMetadataRetriever", "android.content.ContentResolver.openFileDescriptor", "android.os.ParcelFileDescriptor"), listOf("Recordings"),
        looked = true, provider = "media",
    )
    val WEATHER = Door(
        "weather_file", "weather", "The file with the weather of many cities that comes inside Aniki", brings = listOf("world.weather"),
        by = listOf("android.content.res.AssetManager", "android.content.Context.getAssets"), where = listOf("CityWeather"), looked = true,
    )
    val BATTERY = Door(
        "battery", "battery", "What Android says of the battery", brings = listOf("phone.battery", "phone.power", "phone.capacity"),
        by = listOf("android.os.BatteryManager", "android.content.Context.registerReceiver", "android.os.PowerManager.isDeviceIdleMode", "android.os.PowerManager.isPowerSaveMode", "android.os.PowerManager.isInteractive", "android.os.PowerManager.addThermalStatusListener", "android.os.PowerManager.removeThermalStatusListener", "android.os.PowerManager.OnThermalStatusChangedListener"),
        where = listOf("Battery", "BatteryKt"),
        announced = listOf(
            "android.intent.action.BATTERY_CHANGED", "android.intent.action.ACTION_POWER_CONNECTED", "android.intent.action.ACTION_POWER_DISCONNECTED",
            "android.os.action.POWER_SAVE_MODE_CHANGED", "android.os.action.DEVICE_IDLE_MODE_CHANGED",
        ),
    )
    val DIARY = Door("battery_diary", "diary", "Android's own battery diary", listOf("DUMP", "usage access"), listOf("phone.diary"), looked = true, report = "batterystats")
    val CLOCK = Door(
        "clock", "clock", "The clock and the time zone", brings = listOf("phone.clock"), by = listOf("android.provider.Settings.Global"), where = listOf("Clock"),
        announced = listOf("android.intent.action.TIMEZONE_CHANGED", "android.intent.action.TIME_SET"),
    )
    val INSTALLED = Door(
        "installed_apps", "installed", "The list of installed apps", listOf("QUERY_ALL_PACKAGES"), listOf("phone.installed"),
        listOf("android.content.pm.PackageManager.getInstalledPackages", "android.content.pm.PackageManager.getApplicationLabel"), listOf("Installed"), looked = true,
    )
    val SENSORS = Door(
        "sensor_list", "sensors", "The list of sensors", brings = listOf("phone.sensors"), by = listOf("android.hardware.SensorManager.getSensorList"), where = listOf("SensorList"), looked = true,
    )
    val DEVICE = Door(
        "about_the_phone", "device", "Model and software version", brings = listOf("phone.device"),
        by = listOf("android.os.Build", "java.lang.Class.getField", "java.lang.reflect.Field"), where = listOf("DeviceFacts"), looked = true,
    )
    val NOTICES = Door(
        "notifications", "notices", "Notifications, as Android hands them to a listener", listOf("notification access for the companion"),
        listOf("phone.notices", "phone.notice_words", "phone.notices_gone"),
        listOf("android.service.notification", "android.app.Notification", "android.app.Person"), listOf("Ears"), app = App.COMPANION,
    )
    val PLAYERS = Door(
        "players", "playing", "What players tell Android about what they play, never the sound itself", listOf("notification access for the companion"), listOf("phone.playing"),
        listOf("android.media.session", "android.media.MediaMetadata"), listOf("Players"), app = App.COMPANION,
    )
    val TEXTS = Door(
        "text_messages", "texts", "The phone's text messages", listOf("the companion's right to read them, and on Android 17 the one for what the system keeps back"), listOf("phone.texts", "phone.text_words"),
        listOf("android.provider.Telephony", "android.content.ContentResolver.query"), listOf("Texts"), looked = true, provider = "sms", app = App.COMPANION,
    )
    // The reader's.
    val SCREEN_PAGES = Door(
        "screen_pages", "pages", "The text on the screen, as Android hands it to an accessibility service", listOf("accessibility access for the reader"), listOf("screen.pages", "screen.text"),
        listOf(
            "android.accessibilityservice.AccessibilityService", "android.accessibilityservice.AccessibilityServiceInfo", "android.view.accessibility.AccessibilityEvent",
            "android.view.accessibility.AccessibilityNodeInfo", "android.view.accessibility.AccessibilityWindowInfo",
        ),
        listOf("Eyes", "Walk"), app = App.READER, announced = listOf("android.intent.action.SCREEN_OFF"),
    )
    val SCREEN_TYPED = Door(
        "screen_typed", "typed", "What you type, as Android tells an accessibility service of it", listOf("accessibility access for the reader"), listOf("screen.typed", "screen.keys"),
        listOf("android.accessibilityservice.AccessibilityService", "android.view.accessibility.AccessibilityEvent", "android.view.accessibility.AccessibilityNodeInfo"),
        listOf("Eyes", "Walk"), app = App.READER,
    )
    val READER_STATE = Door(
        "reader_state", "pages", "What the reader itself did: started, ended, held back or paused", listOf("accessibility access for the reader"), listOf("screen.reader"),
        listOf("android.accessibilityservice.AccessibilityService"), listOf("Eyes"), app = App.READER,
    )
    val GUNA = Door(
        "guna_entries", "guna", "What you entered in Guna, as far as Guna hands it over", listOf("the switch in Guna's settings"), listOf("guna.*"),
        provider = "app.guna.tracker.handover", looked = true,
    )

    val FILES = Door(
        "your_files", "files", "A file that you open with Aniki or share with it", listOf("the file you picked"), listOf("file.*"),
        listOf("android.content.ContentResolver.openInputStream", "android.content.ContentResolver.query", "android.content.ContentResolver.getType", "android.provider.OpenableColumns"), listOf("Added"), looked = true,
    )

    /** In the order in which the app shows its sources. */
    val all = listOf(
        HEALTH, EXPORT, STEPS, WALK, SCREEN, APPS, AUDIO, HOLD, SETTINGS, WALLPAPER, ALARM, LOCATION, MOTION, ANCHOR, NETWORK, CELLS, OPERATOR, CAR, LIGHT, LIGHT_DAY, NEAR, PRESSURE,
        TEMPERATURE, HUMIDITY, BLUETOOTH, PAIRED, NOTICES, PLAYERS, TEXTS,
        SCREEN_PAGES, SCREEN_TYPED, READER_STATE,
        CALLS, CONTACTS, CALENDAR, PHOTOS, RECORDINGS, WEATHER, BATTERY, DIARY, CLOCK, INSTALLED, SENSORS, DEVICE, GUNA, FILES,
        APP_TOTALS,
        SCREEN_TOTALS,
        APP_DATA,
        APP_SIZES,
    )

    /** The classes that open the doors of one kind. They take what they open from [all]. */
    val openers = listOf(
        Use("Sensors, by their numbers", listOf("android.hardware.SensorManager", "android.hardware.SensorEventListener", "android.hardware.SensorEvent"), listOf("SensorSource", "Steps", "Glance", "Hold", "Walk")),
        Use("What Android calls out", listOf("android.content.Context.registerReceiver", "android.content.Context.unregisterReceiver"), listOf("Announced", "AnnouncedKt")),
        Use("Lists that the phone or another app keeps", listOf("android.content.ContentResolver.query"), listOf("KeptKt", "OwnersFolder")),
        Use("Reports of the system", listOf("java.lang.ProcessBuilder", "java.lang.Process"), listOf("SystemReport")),
        Use("What Android calls out, to the reader", listOf("android.content.Context.registerReceiver", "android.content.Context.unregisterReceiver"), listOf("Eyes"), App.READER),
    )

    /** What the app looks at for its own running, whatever is switched off. None of it goes into the ledger but as words about the recorder. */
    val own = listOf(
        Use("How full the battery is, whether it charges, how warm it is and what it holds", listOf("android.os.BatteryManager", "android.os.PowerManager.isPowerSaveMode", "android.content.Context.registerReceiver", "java.lang.Class.forName", "java.lang.Class.getConstructor", "java.lang.Class.getMethod", "java.lang.reflect"), listOf("Power", "Capacity")),
        Use("Whether the screen is on and the charger connected", listOf("android.os.PowerManager.isInteractive", "android.content.Context.registerReceiver", "android.content.Context.unregisterReceiver"), listOf("Recorder")),
        Use("Whether the phone is unlocked, so that its notification says no more than \"Recording\" on a locked one", listOf("android.app.KeyguardManager.isKeyguardLocked", "android.os.PowerManager.isInteractive"), listOf("Notices")),
        Use("Whether Aniki's own notification is still there, so that one you swiped away stays away. Android shows an app only its own here", listOf("android.service.notification.StatusBarNotification.getId"), listOf("Notices")),
        Use("Whether the screen is on, because the widget is only drawn while it is", listOf("android.os.PowerManager.isInteractive"), listOf("Widgets")),
        Use("How its last run ended", listOf("android.app.ActivityManager", "android.app.ApplicationExitInfo"), listOf("Recorder")),
        Use("How often the phone was started", listOf("android.provider.Settings.Global"), listOf("Time")),
        Use("What it took from the battery itself", listOf("android.os.health"), listOf("CostBook")),
        Use("Its own rights, and asking for them", listOf("android.app.AppOpsManager", "android.os.PowerManager.isIgnoringBatteryOptimizations", "android.content.pm.PackageManager.isAutoRevokeWhitelisted", "androidx.health.connect.client.PermissionController"), listOf("PhoneNeedKt", "NeedKt", "MainActivity")),
        Use(
            "The rights that the phone knows, which app made them and which of them Aniki's apps have, for the page that lists them one by one. The test report gets one number from it, and nothing is kept",
            listOf("android.content.pm.PackageManager.getInstalledPackages", "android.content.pm.PackageManager.getPackageInfo", "android.content.pm.PackageManager.checkPermission", "android.content.pm.PackageManager.getApplicationInfo", "android.content.pm.PackageManager.getApplicationLabel", "android.content.pm.PermissionInfo", "android.content.Context.getAssets", "android.content.res.AssetManager"),
            listOf("RightsBook"),
        ),
        Use("Whether the list of files may be read", listOf("android.os.Environment.isExternalStorageManager"), listOf("PhoneNeed")),
        Use("Which file you have just opened with it or shared with it. It is read by the door for your files, and stored once you say so", listOf("android.content.Intent.getData"), listOf("MainActivity")),
        Use("Which phone this is, for the name of the ledger and for a page of Samsung's", listOf("android.os.Build.MANUFACTURER", "android.os.Build.MODEL"), listOf("Aniki", "PhoneNeed")),
        Use("Which software it runs, to keep one copy of a report that can't be read", listOf("android.os.Build.DISPLAY"), listOf("SystemReport")),
        Use("Whether Samsung Health is installed, for the first screen", listOf("android.content.pm.PackageManager.getPackageInfo"), listOf("MainModel")),
        Use("Whether Guna is installed, and whether it hands anything over", listOf("android.content.pm.PackageManager.getPackageInfo", "android.content.pm.PackageManager.resolveContentProvider"), listOf("Guna")),
        Use(
            "Whether its companion is installed and what that may do, telling it what to listen to, and fetching what it has heard",
            listOf("android.content.pm.PackageManager.getPackageInfo", "android.content.pm.PackageManager.checkPermission", "android.provider.Settings.Secure", "android.content.ContentResolver.call", "android.content.ContentResolver.query"),
            listOf("Mate"),
        ),
        Use("Whether Aniki is on the phone, and whether it is Aniki that asks", listOf("android.content.pm.PackageManager.checkSignatures", "android.content.pm.PackageManager.getPackageInfo"), listOf("Hatch", "Wants"), App.COMPANION),
        Use("Having Android bind the listener again, once Aniki wants it to listen", listOf("android.service.notification.NotificationListenerService.requestRebind"), listOf("Ears"), App.COMPANION),
        Use("Whether Aniki is on the phone, and whether it is Aniki that asks", listOf("android.content.pm.PackageManager.checkSignatures", "android.content.pm.PackageManager.getPackageInfo"), listOf("Hatch", "Wants"), App.READER),
        Use("Whether the screen is on and unlocked, because nothing is read while it isn't", listOf("android.os.PowerManager.isInteractive", "android.app.KeyguardManager.isKeyguardLocked"), listOf("Eyes"), App.READER),
        Use(
            "Which app is the keyboard, which keep passwords and which are browsers, so that the first two are never read. And which are the settings and the home screen, and what the phone calls its page for accessibility, to tell whether an app objects",
            listOf("android.provider.Settings.Secure.getString", "android.content.pm.PackageManager.queryIntentActivities", "android.content.pm.PackageManager.queryIntentServices", "android.content.pm.ServiceInfo"),
            listOf("Around"), App.READER,
        ),
        Use("The name of an app that seems to object, for the notification that offers to pause the reader", listOf("android.content.pm.PackageManager.getApplicationInfo", "android.content.pm.PackageManager.getApplicationLabel"), listOf("Pause"), App.READER),
        Use(
            "Android's switch for the reader, to switch it on again when you tap Resume. No other class of any of the apps writes a setting",
            listOf("android.provider.Settings.Secure.getString", "android.provider.Settings.Secure.putString", "android.provider.Settings.Secure.putInt"),
            listOf("Taps"), App.READER,
        ),
    )

    /** All that leaves the app, and only when its owner sets it going. */
    val out = listOf(
        Use(
            "The backup, locked, into the folder you chose on the phone. There it looks for its own files, and opens the newest when you try the passphrase",
            listOf("android.content.ContentResolver.openOutputStream", "android.content.ContentResolver.openInputStream", "android.content.ContentResolver.query", "android.provider.DocumentsContract"),
            listOf("BackupFolder", "ShelfKt"),
        ),
        Use("A full copy, locked as well, in the place you chose on the phone", listOf("android.provider.DocumentsContract"), listOf("Backup")),
        Use("The test report, once you have seen it and tapped Share", listOf("android.content.Intent.createChooser", "android.content.Context.startActivity", "android.app.Activity.startActivity"), listOf("MainActivity")),
        Use("The day as a picture and one sentence, to the home screen, if you add the widget", listOf("android.appwidget", "android.widget.RemoteViews"), listOf("Widget", "Widgets")),
        Use("One line in Android's own log, when the recorder isn't let start. It says nothing about you", listOf("android.util.Log"), listOf("RecorderService")),
        Use("What it has heard, to Aniki and to no other app", listOf("android.content.ContentProvider", "android.content.ContentValues", "android.database.MatrixCursor"), listOf("Hatch"), App.COMPANION),
        Use("What it has kept, to Aniki and to no other app", listOf("android.content.ContentProvider", "android.content.ContentValues", "android.database.MatrixCursor"), listOf("Hatch"), App.READER),
    )

    fun of(source: String): List<Door> = all.filter { it.source == source }

    fun find(id: String): Door? = all.firstOrNull { it.id == id }

    /** One line of the table in docs/doors.md, for a door. */
    internal fun line(d: Door): String {
        val names = listOfNotNull(
            d.sensor?.let { "sensor number $it" }, d.provider?.let { "the store `$it`" },
            d.report?.let { "the report `${(listOf(it) + d.words).joinToString(" ")}`" },
            d.announced.takeIf { it.isNotEmpty() }?.joinToString(", ") { "the call `$it`" },
        )
        val uses = names + d.by.map { "`$it`" }
        return "| `${d.id}` | `${d.source}` | ${d.title} | ${d.rights.joinToString(", ").ifEmpty { "none" }} | ${d.brings.joinToString(", ") { "`$it`" }} | ${uses.joinToString(", ")} | ${d.where.joinToString(", ") { "`$it`" }} |"
    }

    /** docs/doors.md, doors-companion.md and doors-reader.md are this text; a test keeps them the same, and the build reads them when it takes the apps apart. */
    fun markdown(app: App): String = buildString {
        val whose = mapOf(App.ANIKI to "Aniki", App.COMPANION to "Aniki's companion", App.READER to "Aniki's reader")
        appendLine("# What ${whose[app]} can read, and through what")
        appendLine()
        appendLine("Written from `Doors.kt`; change it there. The build takes the finished app `${app.id}` apart and compares it with these tables. It")
        appendLine("fails when a class uses something that is listed for another, or that is listed nowhere.")
        if (app == App.COMPANION) {
            appendLine()
            appendLine("The companion has no screen. It listens only to what is switched on in Aniki, takes out codes, passwords and card numbers before")
            appendLine("anything is stored, and hands the rest to Aniki, which writes it into the ledger with the door it came through.")
        }
        if (app == App.READER) {
            appendLine()
            appendLine("The reader has no screen of its own. It reads only while it is switched on in Aniki and in Android's accessibility settings.")
            appendLine("Then it keeps the text of the windows in front of you, and never that of a password field, of a password app or of an app you")
            appendLine("left out. It takes out codes, passwords and card numbers before anything is stored, presses nothing and changes nothing on the")
            appendLine("screen, and hands what it keeps to Aniki alone. What you type is kept only while that source is on.")
        }
        appendLine()
        appendLine("## Doors")
        appendLine()
        appendLine("| Door | Source | What it is | Right | Fills | Uses | In |")
        appendLine("| --- | --- | --- | --- | --- | --- | --- |")
        for (d in all.filter { it.app == app }) appendLine(line(d))
        if (app == App.ANIKI) {
            for ((helper, name, page) in listOf(Triple(App.COMPANION, "companion", "doors-companion.md"), Triple(App.READER, "reader", "doors-reader.md"))) {
                appendLine()
                appendLine("The doors ${all.filter { it.app == helper }.joinToString(", ") { "`${it.id}`" }} are opened by the $name. They have a page of their own, $page.")
            }
        }
        for ((title, about, whole) in listOf(
            Triple("What opens them", "These classes open what the table above names, and nothing else.", openers),
            Triple("What it looks at for its own running", "Also while every source is off. It reaches the ledger only as words about the recorder, such as its pace. While recording is paused, nothing is looked at.", own),
            Triple("What can leave", "Nothing leaves the phone by itself.", out),
        )) {
            val uses = whole.filter { it.app == app }
            if (uses.isEmpty()) continue
            appendLine()
            appendLine("## $title")
            appendLine()
            appendLine(about)
            appendLine()
            appendLine("| What | Uses | In |")
            appendLine("| --- | --- | --- |")
            for (u in uses) appendLine("| ${u.what} | ${u.by.joinToString(", ") { "`$it`" }} | ${u.where.joinToString(", ") { "`$it`" }} |")
        }
    }
}
