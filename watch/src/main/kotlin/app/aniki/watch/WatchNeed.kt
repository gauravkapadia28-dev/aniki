package app.aniki.watch

import android.Manifest.permission
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import app.aniki.record.Need
import app.aniki.record.has
import app.aniki.record.ownPage

/** What the watch app asks for. */
enum class WatchNeed(override val title: String, override val why: String) : Need {
    BODY("Read the body sensors", "For heart rate."),
    BODY_ALWAYS("Read them all the time", "Choose \"Allow all the time\", or nights go missing."),
    ACTIVITY("Count steps", "Android calls this physical activity."),
    BLUETOOTH("Talk to the phone", "Android calls this nearby devices."),
    NOTIFY("Show that it records", "Android wants a notification while an app records."),
    ;

    override val id get() = name.lowercase()

    override val permissions: List<String>
        get() = when (this) {
            BODY -> listOf(permission.BODY_SENSORS)
            BODY_ALWAYS -> if (Build.VERSION.SDK_INT >= 33) listOf(permission.BODY_SENSORS_BACKGROUND) else emptyList()
            ACTIVITY -> listOf(permission.ACTIVITY_RECOGNITION)
            BLUETOOTH -> if (Build.VERSION.SDK_INT >= 31) listOf(permission.BLUETOOTH_CONNECT) else emptyList()
            NOTIFY -> if (Build.VERSION.SDK_INT >= 33) listOf(permission.POST_NOTIFICATIONS) else emptyList()
        }

    override fun met(context: Context): Boolean = permissions.all { context.has(it) }

    override fun page(context: Context): Intent = context.ownPage()

    companion object {
        /** Samsung's own permission, which guards sweat response on newer watches. Only asked for where it exists. */
        private const val SAMSUNG = "com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA"

        /** What to ask for next, in dialogs that belong together. Background reading has to come last and alone. */
        fun next(context: Context): List<String> {
            val first = (listOf(BODY, ACTIVITY, BLUETOOTH, NOTIFY).flatMap { it.permissions } + SAMSUNG).filter { context.knows(it) && !context.has(it) }
            return first.ifEmpty { BODY_ALWAYS.permissions.filterNot { context.has(it) } }
        }

        private fun Context.knows(permission: String): Boolean = try {
            packageManager.getPermissionInfo(permission, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }
}
