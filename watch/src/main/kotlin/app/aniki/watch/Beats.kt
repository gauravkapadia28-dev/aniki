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
 * The kit only delivers while the watch is awake, so this holds it awake, which is why it runs in chosen
 * hours. When the kit is absent or refuses, [status] says why in words the phone can show.
 */
class Beats(private val mode: () -> Beating, private val present: (Context) -> Boolean = Kit::present, private val open: (Context) -> Kit? = Kit::open) :
    Source("beats", "Every heartbeat", "With sweat response and skin temperature, in the hours you choose.", Group.BODY) {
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
    private var awake: PowerManager.WakeLock? = null
    private var recording: Recording? = null
    private val beats = buffer("watch.beats")
    private val sweat = buffer("watch.sweat")
    private val skin = buffer("watch.skin")

    private fun buffer(stream: String) = SeriesBuffer(Streams[stream], { recording?.zone(it) ?: 0 }, maxSpanMs = 30 * 60_000L)

    override fun start(r: Recording) {
        recording = r
    }

    /**
     * Looks at the clock every quarter of an hour. A kit that failed gets another chance each time, and one that
     * is new to this run is tried at once, by day too, so that nobody has to wait for the night to see whether it works.
     */
    override fun visit(r: Recording) {
        val there = present(r.context)
        val wanted = there && mode() != Beating.OFF && (!tried || (mode().now(r.now()) && !charging(r.context)))
        if (kit != null && (!wanted || failed)) close(r)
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
        awake = r.context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aniki:beats").apply { acquire(MOST) }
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
        r.handler.postDelayed(pull, PULL)
    }

    /** One reading a second, with the intervals that ended in it. The last interval ends at the reading's time, the others before it. */
    private fun beat(r: Recording, reading: Kit.Reading) {
        val rate = reading.number("HEART_RATE")
        val good = reading.number("HEART_RATE_STATUS")
        val intervals = (reading.value("IBI_LIST") as? List<*>).orEmpty().map { (it as Number).toDouble() }
        val states = (reading.value("IBI_STATUS_LIST") as? List<*>).orEmpty().map { (it as Number).toDouble() }
        val t = time(r, reading)
        if (intervals.isEmpty()) r.write(beats.add(t, Double.NaN, Double.NaN, rate, good))
        var end = t - intervals.sum().toLong()
        intervals.forEachIndexed { i, interval ->
            end += interval.toLong()
            r.write(beats.add(end, interval, states.getOrElse(i) { Double.NaN }, rate, good))
        }
    }

    private fun time(r: Recording, reading: Kit.Reading) = if (reading.t > YEAR_2001) reading.t else r.now()

    private fun Kit.Reading.number(key: String): Double = (value(key) as? Number)?.toDouble() ?: Double.NaN

    private val pull = object : Runnable {
        override fun run() {
            val open = kit ?: return
            open.flush()
            recording?.handler?.postDelayed(this, PULL)
        }
    }

    private fun words(error: String) = when {
        "POLICY" in error -> "Samsung's test mode is off. On the watch: Settings, Apps, Health Platform, tap the title ten times"
        "PERMISSION" in error -> "it is not allowed to read the body sensors"
        else -> "it reported $error"
    }

    private fun fail(r: Recording, why: String) {
        failed = true
        if (status != why) r.event("recorder.note", "note" to "Samsung's kit: $why")
        status = why
    }

    private fun close(r: Recording) {
        r.handler.removeCallbacks(pull)
        kit?.close()
        kit = null
        awake?.takeIf { it.isHeld }?.release()
        awake = null
    }

    private fun charging(context: Context): Boolean =
        (context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

    private companion object {
        const val PULL = 30_000L

        /** No night lasts longer; after this the watch may sleep again even if everything else went wrong. */
        const val MOST = 26 * 60 * 60_000L
        const val YEAR_2001 = 1_000_000_000_000L
    }
}
