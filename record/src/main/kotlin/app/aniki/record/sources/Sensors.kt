package app.aniki.record.sources

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import app.aniki.core.Json
import app.aniki.core.MotionBinner
import app.aniki.core.SeriesBuffer
import app.aniki.core.Streams
import app.aniki.core.Thinner
import app.aniki.record.Group
import app.aniki.record.Need
import app.aniki.record.Recording
import app.aniki.record.Source

/**
 * A source fed by one of the device's sensors.
 *
 * Readings are taken by the sensor chip and handed over in batches, so the device can sleep in between.
 * A sensor that can wake it is only used when its own memory holds enough readings to make that rare.
 */
abstract class SensorSource(
    id: String,
    title: String,
    about: String,
    group: Group,
    private val type: Int,
    private val periodUs: Int,
    private val batchUs: Int = BATCH_US,
) : Source(id, title, about, group), SensorEventListener {
    protected var recording: Recording? = null

    override fun missing(context: Context): String? =
        if (context.sensors.getDefaultSensor(type) == null) "This device has no such sensor" else null

    override fun start(r: Recording) {
        recording = r
        val sensors = r.context.sensors
        val waking = sensors.getDefaultSensor(type, true)?.takeIf { it.fifoMaxEventCount >= DEEP }
        val sensor = waking ?: sensors.getDefaultSensor(type) ?: error("the sensor is gone")
        check(sensors.registerListener(this, sensor, periodUs, batchUs, r.handler)) { "the sensor did not start" }
    }

    override fun stop(r: Recording) {
        r.context.sensors.unregisterListener(this)
        flush(r)
        recording = null
    }

    final override fun onSensorChanged(event: SensorEvent) {
        val r = recording ?: return
        val t = r.time(event.timestamp)
        r.rates.seen(title, t)
        reading(r, t, event)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    protected abstract fun reading(r: Recording, t: Long, event: SensorEvent)

    protected companion object {
        const val BATCH_US = 5 * 60 * 1_000_000
        const val DEEP = 300
    }
}

private val Context.sensors get() = getSystemService(SensorManager::class.java)

/** One number that is stored when it changes enough. */
class ChangingSensor(
    id: String,
    title: String,
    about: String,
    group: Group,
    type: Int,
    stream: String,
    override val needs: List<Need> = emptyList(),
    override val large: Boolean = false,
    private val thinner: () -> Thinner,
) : SensorSource(id, title, about, group, type, SensorManager.SENSOR_DELAY_NORMAL) {
    private var thin = thinner()
    private val buffer = SeriesBuffer(Streams[stream], { recording?.zone(it) ?: 0 }, maxSpanMs = 60 * 60_000L)

    override fun start(r: Recording) {
        thin = thinner()
        super.start(r)
    }

    override fun reading(r: Recording, t: Long, event: SensorEvent) =
        thin.offer(t, event.values[0].toDouble()) { at, v -> r.write(buffer.add(at, v)) }

    override fun flush(r: Recording) {
        thin.settle { at, v -> r.write(buffer.add(at, v)) }
        r.write(buffer.flush())
    }
}

class Motion(stream: String, about: String) : SensorSource("motion", "Movement", about, Group.BODY, Sensor.TYPE_ACCELEROMETER, 100_000) {
    override val large get() = true
    private val buffer = SeriesBuffer(Streams[stream], { recording?.zone(it) ?: 0 }, maxSpanMs = 60 * 60_000L)
    private val bins = MotionBinner { t, v -> recording?.write(buffer.add(t, *v)) }

    override fun reading(r: Recording, t: Long, event: SensorEvent) =
        bins.add(t, event.values[0].toDouble(), event.values[1].toDouble(), event.values[2].toDouble())

    override fun stop(r: Recording) {
        bins.close()
        super.stop(r)
    }

    override fun flush(r: Recording) = r.write(buffer.flush())
}

/** Air pressure shows floors climbed, lifts, trains and weather. The mean of ten seconds takes out the jitter. */
class Pressure(stream: String) : SensorSource("pressure", "Air pressure", "Shows floors, lifts, trains and the weather turning.", Group.PLACES, Sensor.TYPE_PRESSURE, 1_000_000) {
    private val buffer = SeriesBuffer(Streams[stream], { recording?.zone(it) ?: 0 }, maxSpanMs = 60 * 60_000L)
    private var bin = 0L
    private var sum = 0.0
    private var n = 0

    override fun reading(r: Recording, t: Long, event: SensorEvent) {
        val here = Math.floorDiv(t, BIN)
        if (here != bin) {
            if (n > 0) r.write(buffer.add(bin * BIN, sum / n))
            bin = here
            sum = 0.0
            n = 0
        }
        sum += event.values[0]
        n++
    }

    override fun flush(r: Recording) = r.write(buffer.flush())

    private companion object {
        const val BIN = 10_000L
    }
}

/** Notes which sensors the device has. Reads the list only; it takes no readings. [more] is stored beside it. */
class SensorList(private val stream: String, private val more: (Context) -> Map<String, Any?> = { emptyMap() }) :
    Source("sensors", "List of sensors", "Which sensors there are and what they can do.", Group.DEVICE) {
    override fun visit(r: Recording) = r.snapshot(stream, Json.write(more(r.context) + ("sensors" to list(r.context))))

    companion object {
        private fun list(context: Context): List<Map<String, Any?>> =
            context.sensors.getSensorList(Sensor.TYPE_ALL).map {
                mapOf(
                    "name" to it.name,
                    "vendor" to it.vendor,
                    "type" to it.type,
                    "kind" to it.stringType,
                    "version" to it.version,
                    "wakes" to it.isWakeUpSensor,
                    "range" to it.maximumRange,
                    "resolution" to it.resolution,
                    "power_mA" to it.power,
                    "min_delay_us" to it.minDelay,
                    "max_delay_us" to it.maxDelay,
                    "memory" to it.fifoMaxEventCount,
                    "memory_reserved" to it.fifoReservedEventCount,
                    "mode" to it.reportingMode,
                )
            }

        /** One line per sensor for the report, waking twins folded into one. */
        fun lines(context: Context): List<String> = context.sensors.getSensorList(Sensor.TYPE_ALL)
            .groupBy { it.name.removeSuffix(" Wakeup").removeSuffix(" (WAKE_UP)").removeSuffix("  Non-wakeup").trim() }
            .map { (name, twins) ->
                val memory = twins.maxOf { it.fifoMaxEventCount }
                val waking = twins.filter { it.isWakeUpSensor }.maxOfOrNull { it.fifoMaxEventCount }
                "$name (${twins.first().stringType.substringAfterLast('.')}), memory $memory" + (waking?.let { ", waking $it" } ?: "")
            }.sorted()
    }
}

/** Which device this is, stored again after every system update. */
class DeviceFacts(private val stream: String) :
    Source("device", "The device itself", "Model and software versions, so a jump in the data can be traced to an update.", Group.DEVICE) {
    override fun visit(r: Recording) = r.snapshot(stream, Json.write(facts().toMap()))

    companion object {
        fun facts(): List<Pair<String, String>> = listOfNotNull(
            "maker" to Build.MANUFACTURER,
            "model" to Build.MODEL,
            "android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            oneUi()?.let { "one_ui" to it },
            "patch" to Build.VERSION.SECURITY_PATCH,
            "build" to Build.DISPLAY,
        )

        /** Samsung keeps its own version number beside Android's: 170000 stands for One UI 8.0. Other makers don't have it. */
        private fun oneUi(): String? = runCatching {
            val code = Build.VERSION::class.java.getField("SEM_PLATFORM_INT").getInt(null) - 90_000
            if (code > 0) "${code / 10_000}.${code % 10_000 / 100}" else null
        }.getOrNull()
    }
}
