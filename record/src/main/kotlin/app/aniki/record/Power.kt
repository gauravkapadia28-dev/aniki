package app.aniki.record

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager

/** How the battery stands. */
class Power(
    /** In percent, or null when the phone doesn't say. */
    val level: Double?,
    val charging: Boolean,
    /** Whether the phone is in its battery saving mode. */
    val saver: Boolean,
    /** In degrees Celsius. */
    val heat: Double? = null,
) {
    /** Whether long work may be done now. Heat is what ages a battery, so a warm one is left alone. */
    val ample: Boolean get() = charging && (heat == null || heat <= WARM)

    companion object {
        const val WARM = 38.0

        fun of(context: Context): Power {
            val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            fun extra(name: String) = battery?.getIntExtra(name, -1)?.takeIf { it >= 0 }?.toDouble()
            val scale = extra(BatteryManager.EXTRA_SCALE)
            return Power(
                extra(BatteryManager.EXTRA_LEVEL)?.let { if (scale != null && scale > 0) it * 100 / scale else null },
                (extra(BatteryManager.EXTRA_PLUGGED) ?: 0.0) > 0,
                context.getSystemService(PowerManager::class.java).isPowerSaveMode,
                extra(BatteryManager.EXTRA_TEMPERATURE)?.let { it / 10 },
            )
        }
    }
}

/** What the battery can hold, in milliampere-hours. */
object Capacity {
    private val SENSIBLE = 1_000.0..15_000.0

    /** Taken where neither the phone nor its maker's figures say anything. */
    const val USUAL = 4_500.0

    /** What it holds now, by the charge that is left at the present level. */
    fun now(context: Context): Double? {
        val manager = context.getSystemService(BatteryManager::class.java)
        val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val left = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        // Near empty the division would magnify every error.
        return if (level < 30 || left <= 0) null else (left / 1_000.0 / level * 100).takeIf { it in SENSIBLE }
    }

    /** What it held when it was new, from the figures the maker ships for Android's own estimates. */
    fun new(context: Context): Double? = runCatching {
        val profile = Class.forName("com.android.internal.os.PowerProfile")
        val it = profile.getConstructor(Context::class.java).newInstance(context)
        profile.getMethod("getBatteryCapacity").invoke(it) as Double
    }.getOrNull()?.takeIf { it in SENSIBLE }

    fun best(context: Context): Double = now(context) ?: new(context) ?: USUAL
}
