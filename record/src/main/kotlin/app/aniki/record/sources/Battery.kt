package app.aniki.record.sources

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import app.aniki.core.SeriesBuffer
import app.aniki.core.Streams
import app.aniki.record.Capacity
import app.aniki.record.Group
import app.aniki.record.Recording
import app.aniki.record.Source
import java.util.TimeZone
import kotlin.math.abs

/** [series] takes the level and the rest, [events] the charger and the sleep of the device, [wear] what the battery still holds. */
class Battery(series: String, private val events: String, private val wear: String) : Announced(
    "battery", "Battery", "Level, charger, heat, and how the battery ages.", Group.DEVICE,
    Intent.ACTION_BATTERY_CHANGED, Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED,
    PowerManager.ACTION_POWER_SAVE_MODE_CHANGED, PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED,
) {
    private val buffer = SeriesBuffer(Streams[series], { TimeZone.getDefault().getOffset(it) / 60_000 }, maxSpanMs = 6 * 60 * 60_000L)
    private var last: DoubleArray? = null
    private var lastAt = 0L
    private var heat: PowerManager.OnThermalStatusChangedListener? = null

    override fun start(r: Recording) {
        super.start(r)
        val listener = PowerManager.OnThermalStatusChangedListener { status -> r.handler.post { r.event(events, "heat" to status) } }
        r.context.power.addThermalStatusListener(listener)
        heat = listener
    }

    override fun stop(r: Recording) {
        heat?.let { r.context.power.removeThermalStatusListener(it) }
        heat = null
        super.stop(r)
    }

    override fun visit(r: Recording) {
        val state = r.context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        sample(r, state, always = true)
        wear(r, state)
    }

    /** Once a day, when there is enough charge to reckon with. */
    private fun wear(r: Recording, state: Intent) {
        if (r.now() - (r.ledger.newest(wear)?.entry?.t0 ?: 0) < Source.ONCE_A_DAY) return
        val holds = Capacity.now(r.context) ?: return
        r.event(
            wear, "holds_mAh" to holds, "new_mAh" to Capacity.new(r.context),
            "cycles" to state.getIntExtra("android.os.extra.CYCLE_COUNT", -1).takeIf { it > 0 }, // named only from Android 14 on
            "health" to state.getIntExtra(BatteryManager.EXTRA_HEALTH, 0).takeIf { it > 0 },
        )
    }

    override fun heard(r: Recording, intent: Intent) = when (intent.action) {
        Intent.ACTION_BATTERY_CHANGED -> sample(r, intent, always = false)
        Intent.ACTION_POWER_CONNECTED -> r.event(events, "charger" to true)
        Intent.ACTION_POWER_DISCONNECTED -> r.event(events, "charger" to false)
        PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> r.event(events, "saver" to r.context.power.isPowerSaveMode)
        else -> r.event(events, "deep_sleep" to r.context.power.isDeviceIdleMode)
    }

    private fun sample(r: Recording, intent: Intent, always: Boolean) {
        fun extra(name: String) = intent.getIntExtra(name, Int.MIN_VALUE).let { if (it == Int.MIN_VALUE) Double.NaN else it.toDouble() }
        val scale = extra(BatteryManager.EXTRA_SCALE)
        val now = r.context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val v = doubleArrayOf(
            extra(BatteryManager.EXTRA_LEVEL) * 100 / scale,
            extra(BatteryManager.EXTRA_TEMPERATURE) / 10,
            extra(BatteryManager.EXTRA_VOLTAGE),
            // Android asks for microamperes; some makers report milliamperes.
            if (now == Int.MIN_VALUE || now == 0) Double.NaN else if (abs(now) > 20_000) now / 1000.0 else now.toDouble(),
            extra(BatteryManager.EXTRA_PLUGGED),
            if (r.context.power.isInteractive) 1.0 else 0.0,
        )
        val t = r.now()
        val before = last
        val news = before == null || before[0] != v[0] || before[4] != v[4] || before[5] != v[5] || abs(before[1] - v[1]) >= 1
        if (news || (always && t - lastAt > 4 * 60_000)) {
            r.write(buffer.add(t, *v))
            last = v
            lastAt = t
        }
    }

    override fun flush(r: Recording) = r.write(buffer.flush())
}

private val Context.power get() = getSystemService(PowerManager::class.java)
