package app.aniki.record

import android.Manifest.permission
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.Settings
import app.aniki.record.sources.Health
import app.aniki.record.sources.Mate

/** Android has no constant for these in [android.Manifest.permission]. */
private const val READ_CELL_BROADCASTS = "android.permission.READ_CELL_BROADCASTS"
private const val ACCESS_AMBIENT_LIGHT_STATS = "android.permission.ACCESS_AMBIENT_LIGHT_STATS"

/**
 * What the phone app asks for. [HEALTH] has a page of its own, in Health Connect; for [EXPORT] the owner picks a folder,
 * and [DUMP] and [LIGHT_DAY] can only be given by a computer.
 */
enum class PhoneNeed(override val title: String, override val why: String) : Need {
    BATTERY("Run without battery limits", "Otherwise the phone puts the recorder to sleep and days go missing. It doesn't make the recorder use more."),
    NEVER_SLEEP("Stay off Samsung's sleeping list", "Samsung puts apps to sleep that you haven't opened for a few days. On the page that opens, add Aniki."),
    KEEP("Go on when you don't open it", "After some months Android stops an app that nobody opens, and takes back what you allowed. On the page that opens, look for the switch about unused apps and turn it off."),
    NOTIFY("Show the recording notification", "Android wants one while an app records."),
    USAGE("See which apps are used", "A switch in Android's settings, under usage access."),
    LOCATION("Know where the phone is", "For places, trips and time at home."),
    LOCATION_ALWAYS("Know it all the time", "Choose \"Allow all the time\", or places stop after a restart."),
    ACTIVITY("Count steps", "Android calls this physical activity."),
    NOTICES("Hear notifications", "Who writes and through which app, and what plays. The access goes to Aniki's companion, a small app without a screen."),
    TEXTS("Read text messages", "The right goes to Aniki's companion. On the page that opens, look under Permissions."),
    CALLS("Read the call list", "Who called, when and for how long."),
    CALENDAR("Read the calendar", "For meetings, busy hours and free days."),
    PHOTOS("See when and where you took photos", "It tells of days before Aniki, too. If Android asks which photos, choose all of them. The pictures themselves aren't looked at."),
    RECORDINGS("See when you recorded something", "How long a voice note is and with which app you made it. Android has one right for all sound files. Aniki asks only for recordings, and nobody listens to them."),
    BLUETOOTH("See Bluetooth devices", "Which earbuds, watches and cars belong to the phone, and when they connect and disconnect."),
    HEALTH("Read Health Connect", "Sleep, heart rate and the rest, as your health apps share them on the phone."),
    CONTACTS("Know names for numbers", "To see that a caller and a sender are the same person. Only for people you had contact with."),
    FILES("See the list of your files", "What you downloaded, sent and saved, and when. With this, Aniki reads the list and opens only an export from Samsung Health. It changes nothing."),
    WARNINGS("See public warnings", "Warnings that the phone received for your area, with their time."),
    DUMP("Read Android's own diary", "Only the install script can give this, over the cable. Run it once more if it is missing."),
    LIGHT_DAY("Read Android's count of the light", "Only the install script can give this, over the cable. Run it once more if it is missing."),
    EXPORT("Read Samsung Health's export", "Make one first: in Samsung Health, Settings, Download personal data. Then choose the folder Samsung Health, under Download."),
    ;

    override val id get() = name.lowercase()

    /** Whether it is about recording as such, and not about something that is read. */
    val forItself get() = this == BATTERY || this == NEVER_SLEEP || this == KEEP || this == NOTIFY

    override val action: String?
        get() = when (this) {
            DUMP, LIGHT_DAY -> null
            NEVER_SLEEP, KEEP, TEXTS -> "Open"
            EXPORT -> "Choose"
            else -> "Allow"
        }

    override val permissions: List<String>
        get() = when (this) {
            BATTERY, NEVER_SLEEP, KEEP, USAGE, HEALTH, EXPORT, DUMP, LIGHT_DAY, NOTICES, TEXTS, FILES -> emptyList()
            NOTIFY -> if (Build.VERSION.SDK_INT >= 33) listOf(permission.POST_NOTIFICATIONS) else emptyList()
            LOCATION -> listOf(permission.ACCESS_FINE_LOCATION, permission.ACCESS_COARSE_LOCATION)
            LOCATION_ALWAYS -> listOf(permission.ACCESS_BACKGROUND_LOCATION)
            ACTIVITY -> listOf(permission.ACTIVITY_RECOGNITION)
            CALLS -> listOf(permission.READ_CALL_LOG)
            CONTACTS -> listOf(permission.READ_CONTACTS)
            CALENDAR -> listOf(permission.READ_CALENDAR)
            WARNINGS -> listOf(READ_CELL_BROADCASTS)
            PHOTOS -> (if (Build.VERSION.SDK_INT >= 33) listOf(permission.READ_MEDIA_IMAGES, permission.READ_MEDIA_VIDEO) else listOf(permission.READ_EXTERNAL_STORAGE)) + permission.ACCESS_MEDIA_LOCATION
            RECORDINGS -> listOf(if (Build.VERSION.SDK_INT >= 33) permission.READ_MEDIA_AUDIO else permission.READ_EXTERNAL_STORAGE)
            BLUETOOTH -> listOf(permission.BLUETOOTH_CONNECT)
        }

    override fun met(context: Context): Boolean = when (this) {
        BATTERY -> context.unlimited
        KEEP -> context.spared
        NOTICES -> Mate.hears(context)
        TEXTS -> Mate.readsTexts(context)
        USAGE -> usageAccess(context)
        // A storage Android can't tell about is no access, not a crash.
        FILES -> runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        // The switch in the settings is enough for the list of apps in use, but the diary wants the right behind it as well.
        DUMP -> context.has(permission.DUMP) && context.has(permission.PACKAGE_USAGE_STATS)
        LIGHT_DAY -> context.has(ACCESS_AMBIENT_LIGHT_STATS)
        HEALTH -> Health.allowed(context)
        // Samsung tells no app whether it is on the list, so the page is offered once.
        NEVER_SLEEP -> !Build.MANUFACTURER.equals("samsung", ignoreCase = true) || id in Prefs(context).asked
        EXPORT -> Prefs(context).exportFolder?.let { folder -> context.contentResolver.persistedUriPermissions.any { it.uri == folder && it.isReadPermission } } ?: false
        // Rough location is enough to be useful, so either one will do.
        LOCATION -> permissions.any { context.has(it) }
        else -> permissions.all { context.has(it) }
    }

    override fun page(context: Context): Intent = when (this) {
        BATTERY -> context.batteryPage()
        // As Samsung describes it for the makers of apps. The number stands for the list of apps that never sleep.
        NEVER_SLEEP -> Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY").setPackage("com.samsung.android.lool").putExtra("activity_type", 2)
        USAGE -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        FILES -> Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
        NOTICES -> Mate.hearingPage()
        TEXTS -> Mate.ownPage()
        // Android 14 and later have a page for what one app may read. Before that, Health Connect shows all of them.
        HEALTH -> if (Build.VERSION.SDK_INT >= 34) {
            Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS").putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
        } else {
            Intent("androidx.health.ACTION_HEALTH_CONNECT_SETTINGS")
        }
        else -> context.ownPage()
    }
}

@Suppress("DEPRECATION")
private fun usageAccess(context: Context): Boolean {
    val ops = context.getSystemService(AppOpsManager::class.java)
    val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    return mode == AppOpsManager.MODE_ALLOWED ||
        (mode == AppOpsManager.MODE_DEFAULT && context.has(permission.PACKAGE_USAGE_STATS))
}
