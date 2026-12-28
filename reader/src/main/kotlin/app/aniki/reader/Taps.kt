package app.aniki.reader

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import app.aniki.core.App

/**
 * The taps on the reader's notifications. This class alone, of all the apps, writes a setting of Android's: the reader's
 * own switch, and only when Resume is tapped. The build refuses it anywhere else.
 */
class Taps : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val lens = Lens.of(context)
        val app = intent.getStringExtra(APP)
        when (intent.action) {
            PAUSE -> app?.let(lens.pause::pause)
            NOT_NOW -> app?.let { lens.objections.notNow(it, System.currentTimeMillis()) }
            RESUME -> {
                // Held open while Android is waited for. There is none when the method is called outside a broadcast.
                val held: PendingResult? = goAsync()
                lens.pause.resume({ switchOn(context) }) { held?.finish() }
            }
        }
    }

    companion object {
        const val PAUSE = "app.aniki.reader.PAUSE"
        const val NOT_NOW = "app.aniki.reader.NOT_NOW"
        const val RESUME = "app.aniki.reader.RESUME"
        const val APP = "app"

        private const val SERVICES = "enabled_accessibility_services"
        private val EYES = ComponentName(App.READER.id, "app.aniki.reader.Eyes")

        /** [services] with the reader at its end, or as it is if the reader stands in it in either spelling. */
        fun withReader(services: String?): String {
            val there = services.orEmpty()
            if (there.split(':').any { ComponentName.unflattenFromString(it) == EYES }) return there
            val before = there.trimEnd(':')
            return if (before.isEmpty()) EYES.flattenToString() else "$before:${EYES.flattenToString()}"
        }

        private fun services(context: Context): String? = Settings.Secure.getString(context.contentResolver, SERVICES)

        /** Whether Android's list has the reader as switched on. */
        fun listed(context: Context): Boolean = runCatching { services(context).let { it != null && it == withReader(it) } }.getOrDefault(false)

        private fun switchOn(context: Context) {
            val there = services(context)
            val wanted = withReader(there)
            if (wanted != there) Settings.Secure.putString(context.contentResolver, SERVICES, wanted)
            Settings.Secure.putInt(context.contentResolver, "accessibility_enabled", 1)
        }
    }
}
