package app.aniki.record.sources

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import app.aniki.core.Door
import app.aniki.core.Doors
import app.aniki.core.Json
import app.aniki.core.MotionBinner
import app.aniki.core.SeriesBuffer
import app.aniki.core.Streams
import app.aniki.core.Strides
import app.aniki.core.Thinner
import app.aniki.record.Group
import app.aniki.record.Need
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.Way

private val Context.sensors get() = getSystemService(SensorManager::class.java)

private const val SECOND_US = 1_000_000
private const val HOUR = 60 * 60_000L

/**
 * A source fed by the sensor behind [door], which it listens to only for as long as it has to.
 *
 * What a sensor notices while the phone sleeps waits in the sensor's own memory until the phone is awake for
 * another reason. None of these sources wakes it.
 */
abstract class SensorSource(protected val door: Door, title: String, about: String, group: Group, way: Way) :
    Source(door.source, title, about, group, way), SensorEventListener {
    private val type = checkNotNull(door.sensor) { "${door.id} is no sensor" }
    protected var recording: Recording? = null
    private var since: Long? = null
    private var sensor: Sensor? = null

    protected val listening get() = since != null

    override fun missing(context: Context): String? =
        if (context.sensors.getDefaultSensor(type) == null) "This device has no such sensor" else null

    override fun start(r: Recording) {
        recording = r
    }

    override fun stop(r: Recording) {
        quiet(r)
        flush(r)
        recording = null
    }

    protected fun listen(r: Recording, everyUs: Int, batchUs: Int = 0) {
        if (listening) return
        val one = r.context.sensors.run { getDefaultSensor(type, false) ?: getDefaultSensor(type) } ?: error("the sensor is gone")
        check(r.context.sensors.registerListener(this, one, everyUs, batchUs, r.handler)) { "the sensor did not start" }
        r.saw(door, 0)
        sensor = one
        since = SystemClock.elapsedRealtime()
    }

    protected fun quiet(r: Recording) {
        if (!listening) return
        r.context.sensors.unregisterListener(this)
        count(r)
        since = null
    }

    private fun count(r: Recording) {
        val from = since ?: return
        val now = SystemClock.elapsedRealtime()
        r.taken(this).drawn += (now - from) / 1000.0 * (sensor?.power ?: 0f)
        since = now
    }

    final override fun flush(r: Recording) {
        count(r)
        handOver(r)
    }

    protected abstract fun handOver(r: Recording)

    /** Asks for what the sensor still holds back. It arrives a moment later. */
    protected fun hurry(r: Recording) {
        if (listening) r.context.sensors.flush(this)
    }

    final override fun onSensorChanged(event: SensorEvent) {
        val r = recording ?: return
        r.saw(door)
        reading(r, r.time(event.timestamp), event.values)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    protected abstract fun reading(r: Recording, t: Long, v: FloatArray)
}

/** The step counter. It counts on its own chip whether anyone listens or not, so listening costs next to nothing. */
class Steps(stream: String, override val needs: List<Need>, private val strides: Strides) :
    SensorSource(Doors.STEPS, "Steps", "Steps counted by the phone itself, to the minute.", Group.BODY, Way.ARRIVES) {
    private var thin = thinner()
    private val buffer = SeriesBuffer(Streams[stream], { recording?.zone(it) ?: 0 }, maxSpanMs = 12 * HOUR)

    /** Called when it notices that a walk is going on. */
    var walking: () -> Unit = {}

    override fun start(r: Recording) {
        super.start(r)
        thin = thinner()
        listen(r, SensorManager.SENSOR_DELAY_NORMAL, 10 * 60 * SECOND_US)
    }

    override fun visit(r: Recording) = hurry(r)

    override fun screen(r: Recording, on: Boolean) = hurry(r)

    override fun reading(r: Recording, t: Long, v: FloatArray) {
        val total = v[0].toDouble()
        thin.offer(t, total) { at, n -> r.write(door, buffer.add(at, n)) }
        strides.add(t, total)
        if (strides.walking(r.now())) walking()
    }

    override fun handOver(r: Recording) {
        thin.settle { at, n -> r.write(door, buffer.add(at, n)) }
        r.write(door, buffer.flush())
    }

    private companion object {
        fun thinner() = Thinner(step = 1.0, share = 1.0, minGapMs = 60_000, maxGapMs = 6 * HOUR)
    }
}

/**
 * One reading a round. With a [live] thinner it also follows the sensor while the screen is on, when the phone
 * is awake in any case.
 */
class Glance(
    door: Door,
    title: String,
    about: String,
    stream: String,
    /** How many readings to take the mean of. A pressure sensor needs a moment to settle. */
    private val of: Int = 1,
    private val live: (() -> Thinner)? = null,
) : SensorSource(door, title, about, Group.PLACES, Way.ASKED) {
    private var thin = live?.invoke()
    private val buffer = SeriesBuffer(Streams[stream], { recording?.zone(it) ?: 0 }, maxSpanMs = 12 * HOUR)
    private var wanted = 0
    private var sum = 0.0
    private var sleep: () -> Unit = {}

    private val enough = Runnable {
        wanted = 0
        recording?.let { if (!following(it)) quiet(it) }
        sleep()
    }

    private fun following(r: Recording) = live != null && r.interactive

    override fun start(r: Recording) {
        super.start(r)
        thin = live?.invoke()
        if (following(r)) listen(r, SensorManager.SENSOR_DELAY_NORMAL)
    }

    override fun stop(r: Recording) {
        r.handler.removeCallbacks(enough)
        wanted = 0
        sleep()
        super.stop(r)
    }

    override fun screen(r: Recording, on: Boolean) {
        if (live == null) return
        if (on) listen(r, SensorManager.SENSOR_DELAY_NORMAL) else if (wanted == 0) quiet(r)
    }

    override fun visit(r: Recording) {
        if (following(r)) return
        wanted = of
        sum = 0.0
        listen(r, SensorManager.SENSOR_DELAY_NORMAL)
        sleep = r.awake(this, PATIENCE)
        r.handler.removeCallbacks(enough)
        r.handler.postDelayed(enough, PATIENCE)
    }

    override fun reading(r: Recording, t: Long, v: FloatArray) {
        if (wanted > 0) {
            sum += v[0]
            if (--wanted == 0) {
                r.write(door, buffer.add(t, sum / of))
                r.handler.removeCallbacks(enough)
                r.handler.post(enough)
            }
        } else {
            thin?.offer(t, v[0].toDouble()) { at, n -> r.write(door, buffer.add(at, n)) }
        }
    }

    override fun handOver(r: Recording) {
        thin?.settle { at, n -> r.write(door, buffer.add(at, n)) }
        r.write(door, buffer.flush())
    }

    private companion object {
        /** How long a sensor may take to answer. */
        const val PATIENCE = 2_000L
    }
}

/** How the phone is held while it is looked at. Android turns the picture by the same sensor, so it runs then anyway. */
class Hold(stream: String) : SensorSource(
    Doors.HOLD, "How you hold it", "Which way the phone is held and how steadily, per minute, while the screen is on.", Group.PHONE, Way.ASKED,
) {
    private val buffer = SeriesBuffer(Streams[stream], { recording?.zone(it) ?: 0 }, maxSpanMs = 12 * HOUR)
    private val bins = MotionBinner { t, v -> recording?.write(door, buffer.add(t, *v)) }

    override fun start(r: Recording) {
        super.start(r)
        screen(r, r.interactive)
    }

    override fun stop(r: Recording) {
        quiet(r)
        bins.close()
        super.stop(r)
    }

    override fun screen(r: Recording, on: Boolean) {
        if (on) {
            listen(r, SECOND_US / 5, 10 * SECOND_US)
        } else {
            quiet(r)
            bins.close()
        }
    }

    override fun reading(r: Recording, t: Long, v: FloatArray) = bins.add(t, v[0].toDouble(), v[1].toDouble(), v[2].toDouble())

    override fun handOver(r: Recording) = r.write(door, buffer.flush())
}

/**
 * The phone's full movement for a minute of a walk, a few times a day: enough to see how its owner walks.
 *
 * [Steps] says when a walk is going on. It can only say so while the phone is awake, so many walks pass unseen.
 */
class Walk(private val stream: String, override val needs: List<Need>) : SensorSource(
    Doors.WALK, "How you walk", "A minute of the phone's full movement during a walk, three times a day at most.", Group.BODY, Way.ASKED,
) {
    override val dear get() = true
    override val large get() = true
    private val buffer = SeriesBuffer(Streams[stream], { recording?.zone(it) ?: 0 }, maxCount = 16_384, maxSpanMs = 2 * WINDOW)
    private var until = 0L
    private var notBefore = 0L
    private var sleep: () -> Unit = {}
    private val enough = Runnable { recording?.let(::close) }

    override fun missing(context: Context): String? =
        super.missing(context) ?: if (context.sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) == null) "This device counts no steps, so a walk goes unnoticed" else null

    /** A walk is going on. Opens a window when it is time for one. */
    fun seen() {
        val r = recording ?: return
        if (listening || r.spares(this)) return
        val now = r.now()
        if (now in notBefore - 24 * HOUR until notBefore) return
        notBefore = now + 10 * 60_000L
        val today = r.ledger.read(stream, now - 24 * HOUR, now)
        if (today.size >= A_DAY || today.any { now - it.entry.t1 < APART }) return
        sleep = r.awake(this, WINDOW + 5_000)
        listen(r, SECOND_US / 50)
        until = now + WINDOW
        r.handler.postDelayed(enough, WINDOW + 2_000)
    }

    override fun stop(r: Recording) {
        r.handler.removeCallbacks(enough)
        sleep()
        super.stop(r)
    }

    override fun reading(r: Recording, t: Long, v: FloatArray) {
        if (t < until) r.write(door, buffer.add(t, v[0].toDouble(), v[1].toDouble(), v[2].toDouble())) else close(r)
    }

    private fun close(r: Recording) {
        r.handler.removeCallbacks(enough)
        quiet(r)
        r.write(door, buffer.flush())
        sleep()
    }

    // The window is kept in one piece, so it is handed over when it closes and not before.
    override fun handOver(r: Recording) = if (listening) Unit else r.write(door, buffer.flush())

    private companion object {
        const val WINDOW = 60_000L
        const val A_DAY = 3
        const val APART = 2 * HOUR
    }
}

/** Notes which sensors the device has. Reads the list only; it takes no readings. */
class SensorList(private val stream: String) :
    Source(Doors.SENSORS.source, "List of sensors", "Which sensors there are and what they can do.", Group.DEVICE, Way.KEPT) {
    override val every get() = ONCE_A_DAY

    override fun visit(r: Recording) = r.snapshot(Doors.SENSORS, stream) { Json.obj("sensors" to list(r.context)) }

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
    Source(Doors.DEVICE.source, "The device itself", "Model and software versions, so a jump in the data can be traced to an update.", Group.DEVICE, Way.KEPT) {
    override fun visit(r: Recording) = r.snapshot(Doors.DEVICE, stream) { Json.write(facts().toMap()) }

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
