package app.aniki.record

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Something only the owner can allow. The app works without any of these; each one opens up more.
 *
 * Each app has a list of its own.
 */
interface Need {
    /** Short and stable: it is written into the ledger. */
    val id: String
    val title: String
    val why: String

    /** What the button says, or null where a tap on the phone can't do it. */
    val action: String? get() = "Allow"

    /** Asked for in a dialog. Empty for those with a page of their own in the settings. */
    val permissions: List<String>

    fun met(context: Context): Boolean

    /** The settings page to open, for needs without a dialog and for those turned down for good. */
    fun page(context: Context): Intent
}

fun Context.has(permission: String): Boolean = checkSelfPermission(permission) == PERMISSION_GRANTED

/** Whether the phone lets the app run without battery limits. */
val Context.unlimited: Boolean get() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

/** Whether Android leaves the app alone when nobody opens it. From Android 11 on it takes the rights of such an app away after some months, and later versions stop it as well. */
val Context.spared: Boolean get() = Build.VERSION.SDK_INT < 30 || packageManager.isAutoRevokeWhitelisted

/** The app's own page in the settings, which every device has. */
fun Context.ownPage(): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

@Suppress("BatteryLife") // the app is for its owner, not for a store, and recording is all it does
fun Context.batteryPage(): Intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", packageName, null))
