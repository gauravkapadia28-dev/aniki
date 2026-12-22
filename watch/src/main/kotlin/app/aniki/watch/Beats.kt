package app.aniki.watch

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import app.aniki.core.SeriesBuffer
import app.aniki.core.Streams
import app.aniki.record.Group
import app.aniki.record.Need
import app.aniki.record.Recording
import app.aniki.record.Source

/**
 * Every single heartbeat, the skin's conductance and its temperature, through Samsung's [Kit].
 *
 * The sensor's light costs a watch about a tenth of its battery an hour, so this runs in chosen hours, only on
 * the wrist, and stops while there is still enough left for the morning. With the display off the kit collects by
 * itself and hands over minutes at a time. When it is absent or refuses, [status] says why in words the phone can show.
 */
class Beats(
    private val mode: () -> Beating,
    private val present: (Context) -> Boolean = Kit::present,
    private val worn: () -> Boolean = { true },
    private val open: (Context) -> Kit? = Kit::open,
) : Source("beats", "Every heartbeat", "With sweat response and skin temperature, in the hours you choose.", Group.BODY) {
    override val needs: List<Need> get() = listOf(WatchNeed.BODY)
    override val helps: List<Need> get() = listOf(WatchNeed.BODY_ALWAYS)

    /** Empty when all is well, otherwise why there are no single beats. */
    @Volatile var status = ""
        private set

    /** What the kit offers on this watch, once it has said so. */
    @Volatile var kinds: List<String> = emptyList()
        private set

    private var kit: Kit? = null
    private var failed = false
    private var tried = false
    private var retried = false
    private var leaving = false
    private var since = 0L
    private var heard = 0L
    private var awake: PowerManager.WakeLock? = null
    private var recording: Recording? = null
    private val beats = buffer("watch.beats")
    private val sweat = buffer("watch.sweat")
    private val skin = buffer("watch.skin")

    private fun buffer(stream: String) = SeriesBuffer(Streams[stream], { recording?.zone(it) ?: 0 }, maxSpanMs = 30 * 60_000L)

    override fun start(r: Recording) {
        recording = r
    }

    /** Looks at the clock every quarter of an hour. */
    override fun visit(r: Recording) {
        retried = false
        look(r)
        if (kit != null && !leaving) {
            keepUp(r)
            kit?.flush()
        }
    }

    /** A kit that is new to this run is tried at once, by day too, so that nobody has to wait for the night to see whether it works. */
    private fun look(r: Recording) {
        val there = present(r.context)
        val power = power(r.context)
        val wanted = there && mode() != Beating.OFF && !power.charging && (!tried || (mode().now(r.now()) && power.level >= ENOUGH && worn()))
        when {
            kit != null && failed -> close(r)
            kit != null && !wanted -> leave(r)
            wanted && leaving -> stay(r)
        }
        when {
            mode() == Beating.OFF -> status = "switched off on the watch"
            !there -> status = "Samsung's sensor kit is not on the watch yet"
            wanted && kit == null -> attach(r)
        }
    }

    override fun stop(r: Recording) {
        close(r)
        flush(r)
        recording = null
    }

    override fun flush(r: Recording) {
        r.write(beats.flush())
        r.write(sweat.flush())
        r.write(skin.flush())
    }

    private fun attach(r: Recording) {
        failed = false
        tried = true
        val opened = try {
            open(r.context)
        } catch (e: Exception) {
            return fail(r, "it can't be loaded: ${e.message ?: e.javaClass.simpleName}")
        }
        if (opened == null) return
        kit = opened
        since = r.now()
        heard = 0
        try {
            opened.connect(
                r.context,
                object : Kit.Listener {
                    override fun ready(types: List<String>) = on(r, opened) { listen(r, opened, types) }
                    override fun ended(why: String) = on(r, opened) { fail(r, why) }
                },
            )
        } catch (e: Exception) {
            fail(r, "it can't be started: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** The kit answers on threads of its own. What it says counts only while it is still the one in use. */
    private fun on(r: Recording, from: Kit, work: () -> Unit) {
        r.handler.post { if (kit === from) work() }
    }

    private fun listen(r: Recording, kit: Kit, types: List<String>) {
        kinds = types
        fun hear(kind: String, set: String, keep: (Kit.Reading) -> Unit) {
            if (types.isNotEmpty() && kind !in types) return
            try {
                kit.listen(kind, set, { readings -> on(r, kit) { readings.forEach { r.rates.seen(kind.lowercase(), it.t); keep(it) } } }) { why -> on(r, kit) { fail(r, words(why)) } }
            } catch (e: Exception) {
                r.event("recorder.note", "note" to "Samsung's kit, $kind: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        hear("HEART_RATE_CONTINUOUS", "HeartRateSet") { beat(r, it) }
        hear("EDA_CONTINUOUS", "EdaSet") { r.write(sweat.add(time(r, it), it.number("SKIN_CONDUCTANCE"), it.number("STATUS"))) }
        hear("SKIN_TEMPERATURE_CONTINUOUS", "SkinTemperatureSet") {
            r.write(skin.add(time(r, it), it.number("OBJECT_TEMPERATURE"), it.number("AMBIENT_TEMPERATURE"), it.number("STATUS")))
        }
        if (!failed) status = ""
    }

    /**
     * Stored as given: each interval with the time of the reading that carried it, although minutes of beats can hang on
     * one reading. [app.aniki.core.Beats] puts every beat in its place, and can do so again if the rule turns out wrong.
     */
    private fun beat(r: Recording, reading: Kit.Reading) {
        heard++
        val rate = reading.number("HEART_RATE")
        val good = reading.number("HEART_RATE_STATUS")
        val intervals = (reading.value("IBI_LIST") as? List<*>).orEmpty().map { (it as Number).toDouble() }
        val states = (reading.value("IBI_STATUS_LIST") as? List<*>).orEmpty().map { (it as Number).toDouble() }
        val t = time(r, reading)
        if (intervals.isEmpty()) r.write(beats.add(t, Double.NaN, Double.NaN, rate, good))
        intervals.forEachIndexed { i, interval -> r.write(beats.add(t, interval, states.getOrElse(i) { Double.NaN }, rate, good)) }
    }

    private fun time(r: Recording, reading: Kit.Reading) = if (reading.t > YEAR_2001) reading.t else r.now()

    private fun Kit.Reading.number(key: String): Double = (value(key) as? Number)?.toDouble() ?: Double.NaN

    /** There should be a reading a second. When half are missing, this watch only measures while it is awake, so it is kept awake. */
    private fun keepUp(r: Recording) {
        val seconds = (r.now() - since) / 1000
        if (awake != null || failed || seconds < PATIENCE || heard * 2 > seconds) return
        awake = r.context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aniki:beats").apply { acquire(MOST) }
        r.event("recorder.note", "note" to "Samsung's kit gave $heard readings in $seconds seconds. The watch is kept awake from now on.")
    }

    private fun words(error: String) = when {
        "POLICY" in error -> "Samsung's test mode is off. On the watch: Settings, Apps, Health Platform or Health Sensor Service, tap the title ten times"
        "PERMISSION" in error -> "it is not allowed to read the body sensors"
        else -> "it reported $error"
    }

    /** Samsung restarts its service now and then, so the first failure after a round is followed by another try soon. */
    private fun fail(r: Recording, why: String) {
        failed = true
        if (status != why) r.event("recorder.note", "note" to "Samsung's kit: $why")
        status = why
        if (!retried) {
            retried = true
            r.handler.postDelayed(again, SOON)
        }
    }

    private val again = Runnable { recording?.let { if (failed) look(it) } }

    /** Asks for the last readings and gives them a little time to arrive. */
    private fun leave(r: Recording) {
        if (leaving) return
        leaving = true
        kit?.flush()
        r.handler.postDelayed(gone, GRACE)
    }

    private fun stay(r: Recording) {
        leaving = false
        r.handler.removeCallbacks(gone)
    }

    private val gone = Runnable { recording?.let(::close) }

    private fun close(r: Recording) {
        r.handler.removeCallbacks(gone)
        leaving = false
        kit?.close()
        kit = null
        awake?.takeIf { it.isHeld }?.release()
        awake = null
    }

    private class Power(val charging: Boolean, val level: Int)

    private fun power(context: Context): Power {
        val now = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return Power(false, 100)
        val scale = now.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return Power(now.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0, now.getIntExtra(BatteryManager.EXTRA_LEVEL, scale) * 100 / scale)
    }

    private companion object {
        /** Percent of the battery. Below it the beats stop, and the watch still has a day's start left in the morning. */
        const val ENOUGH = 35
        const val SOON = 60_000L
        const val GRACE = 10_000L

        /** Seconds. The readings of a sleeping watch come ten minutes late, so half an hour has to pass before any are missed. */
        const val PATIENCE = 30 * 60L

        /** No night lasts longer; after this the watch may sleep again even if everything else went wrong. */
        const val MOST = 26 * 60 * 60_000L
        const val YEAR_2001 = 1_000_000_000_000L
    }
}
