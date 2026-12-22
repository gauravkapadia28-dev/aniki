package app.aniki.record

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import app.aniki.core.BootClock
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Rates
import app.aniki.store.Ledger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.TimeZone
import kotlin.math.abs

/** What the screens show. [visited] is when the recorder last made its rounds. */
class Board(val recording: Boolean, val since: Long?, val visited: Long?, val sources: List<Standing>, val troubles: List<String> = emptyList())

/**
 * Runs the sources and brings what they find to the ledger.
 *
 * Everything happens on one thread of its own. Each source is called inside a guard: one that breaks is
 * stopped, noted and tried again later, while the others go on.
 */
class Recorder(
    override val context: Context,
    override val ledger: Ledger,
    private val sources: List<Source>,
    private val version: String,
    /** Whether the owner has a source switched on, by its id. */
    private val isOn: (String) -> Boolean = { true },
    private val time: Time = Time.Real,
    /** Bytes of storage left on the device. */
    private val free: () -> Long = { context.filesDir.usableSpace },
    /** Called at the end of every round. */
    private val afterRounds: () -> Unit = {},
) : Recording {
    private class Failure(val message: String, val times: Int, val again: Long)

    private val thread = HandlerThread("recorder", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    override val handler = Handler(thread.looper)
    private val clock = BootClock(time::now, time::nanos)
    private val waiting = ArrayList<Entry>()
    private val working = LinkedHashMap<Source, List<Boolean>>()
    private val failures = HashMap<Source, Failure>()
    private val noted = HashMap<String, String>()
    private var life: Long? = null
    private var since: Long? = null
    private var visited: Long? = null
    private var signed = 0L // by the time since the device started
    private var signedAt = 0L // the same moment by its clock
    private var crowded = false
    private var trouble: String? = null
    private var space: String? = null
    private var ratesFrom = 0L
    override var rates = Rates(0, true)
        private set

    private val board = MutableStateFlow(Board(false, null, null, sources.map { Standing(it, State.IDLE) }))
    val state: StateFlow<Board> = board

    override fun now(): Long = time.now()

    override fun time(eventNanos: Long): Long = clock.wall(eventNanos)

    override fun zone(t: Long): Int = TimeZone.getDefault().getOffset(t) / 60_000

    override fun write(entry: Entry?) {
        if (entry != null) waiting += entry
    }

    override fun snapshot(stream: String, json: String) {
        val mark = "snapshot.$stream"
        val print = "${json.length}:${json.hashCode()}"
        if (ledger.mark(mark) == print) return
        val t = now()
        ledger.appendAndMark(listOf(Entry.packed(stream, t, t, zone(t), 1, json)), mark, print)
    }

    /** Starts recording, or makes sure it goes on. [reason] is only noted for a fresh start. */
    fun start(reason: String) = handler.post {
        if (life == null) begin(reason)
        rounds()
    }

    /** Stops in good order and says why. */
    fun stop(why: String) = handler.post {
        if (life == null) return@post
        for (source in working.keys.toList()) guard(source) { source.stop(this) }
        working.clear()
        endRates()
        commit()
        life?.let { ledger.ended(it, why) }
        runCatching { context.unregisterReceiver(screen) }
        handler.removeCallbacks(tick)
        life = null
        since = null
        publish()
    }

    /** One round now: checks the sources, reads what is to be read, stores everything. [done] runs afterwards. */
    fun visit(done: () -> Unit = {}) = handler.post {
        try {
            if (life != null) rounds()
        } finally {
            done()
        }
    }

    /** After a permission or a switch has changed: only looks at the sources. */
    fun review() = handler.post {
        if (life != null) {
            review(fresh = true)
            commit()
        }
        publish()
    }

    private fun begin(reason: String) {
        val t = now()
        val id = ledger.begin(t, reason)
        life = id
        since = t
        signed = time.up()
        signedAt = t
        noted.clear()
        failures.clear()
        val end = ledger.openEnded(id)?.let { explain(it) }
        starts()?.let { ledger.mark(STARTS, it) }
        event("recorder.start", "reason" to reason, "app" to version, "last_end" to end, "up_ms" to time.up())
        countAgain(t)
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        context.registerReceiver(screen, filter, null, handler)
        handler.postDelayed(tick, FLUSH)
    }

    /** Asks Android how the run before this one ended. This is what tells a recorder that was killed from one that was paused. */
    private fun explain(last: Long): String {
        val run = ledger.life(last)
        val why = when {
            restarted(run?.alive ?: 0) -> "the device restarted"
            Build.VERSION.SDK_INT >= 30 -> context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(null, 0, 8)
                .filter { it.timestamp >= (run?.started ?: 0) }
                .minByOrNull { it.timestamp }
                ?.let { words(it) }
            else -> null
        } ?: "unknown"
        ledger.ended(last, why)
        return why
    }

    /** Android counts its starts. Where it doesn't, the clock has to do, although a flat battery can set it back. */
    private fun restarted(alive: Long): Boolean {
        val before = ledger.mark(STARTS)
        val starts = starts()
        return if (before != null && starts != null) starts != before else time.now() - time.up() > alive
    }

    private fun starts(): String? = Settings.Global.getString(context.contentResolver, Settings.Global.BOOT_COUNT)

    private fun words(exit: ApplicationExitInfo): String {
        val what = when (exit.reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> "stopped by Android: low memory"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "closed or updated"
            ApplicationExitInfo.REASON_USER_STOPPED -> "stopped in settings"
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "crashed"
            ApplicationExitInfo.REASON_ANR -> "stopped answering"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "stopped by Android: used too much"
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "a permission changed"
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "something it depends on ended"
            ApplicationExitInfo.REASON_SIGNALED -> "killed by the system (signal ${exit.status})"
            ApplicationExitInfo.REASON_EXIT_SELF -> "ended itself"
            14 -> "frozen by Android" // these three have names only from Android 13 and 14 on
            15 -> "the app was switched off or cleared"
            16 -> "the app was updated"
            else -> "ended by Android (reason ${exit.reason})"
        }
        return exit.description?.takeIf { it.isNotBlank() }?.let { "$what: ${it.take(120)}" } ?: what
    }

    private fun rounds() {
        val left = free()
        crowded = left < FULL
        space = when {
            crowded -> "Storage is almost full: ${left / MB} MB left. Movement and light are paused, the rest goes on."
            left < LOW -> "Storage is filling up: ${left / MB} MB left."
            else -> null
        }
        review(fresh = false)
        // In the order of the catalogue, whichever began first: some take along what others have just found out.
        for (source in sources.filter { it in working }) {
            val well = guard(source) {
                source.visit(this)
                source.flush(this)
            }
            if (well) failures.remove(source)
        }
        if (now() - ratesFrom > RATES) endRates()
        commit()
        visited = now()
        try {
            afterRounds()
        } catch (e: Exception) {
            note(e.message ?: e.javaClass.simpleName)
        }
        publish()
    }

    /** Starts what can work, stops what no longer can. [fresh] also retries what failed. */
    private fun review(fresh: Boolean) {
        for (source in sources) {
            val standing = standing(source, fresh)
            val runs = source in working
            when {
                standing.state == State.WORKING && !runs -> {
                    val helped = source.helps.map { it.met(context) }
                    if (guard(source) { source.start(this) }) working[source] = helped
                }
                standing.state == State.WORKING && working[source] != source.helps.map { it.met(context) } -> {
                    guard(source) { source.stop(this) }
                    working.remove(source)
                    if (guard(source) { source.start(this) }) working[source] = source.helps.map { it.met(context) }
                }
                standing.state != State.WORKING && runs -> {
                    working.remove(source)
                    guard(source) { source.stop(this) }
                }
            }
            log(standing(source, false))
        }
    }

    private fun standing(source: Source, fresh: Boolean): Standing {
        if (!isOn(source.id)) return Standing(source, State.OFF)
        val missing = try {
            source.missing(context)
        } catch (e: Exception) {
            "No answer from this device: ${e.message ?: e.javaClass.simpleName}"
        } catch (e: LinkageError) {
            "This device doesn't know how: ${e.message ?: e.javaClass.simpleName}"
        }
        if (missing != null) return Standing(source, State.MISSING, detail = missing)
        if (crowded && source.large) return Standing(source, State.IDLE, detail = "Paused, storage is almost full")
        source.needs.firstOrNull { !it.met(context) }?.let { return Standing(source, State.WAITING, need = it) }
        val failure = failures[source]
        if (failure != null && !fresh && source !in working && time.up() < failure.again) return Standing(source, State.FAILING, detail = failure.message)
        return Standing(source, State.WORKING)
    }

    private fun log(standing: Standing) {
        val print = "${standing.state}/${standing.need?.id}/${standing.detail}"
        if (noted.put(standing.source.id, print) == print) return
        event(
            "recorder.source", "source" to standing.source.id, "state" to standing.state.name.lowercase(),
            "need" to standing.need?.id, "detail" to standing.detail,
        )
    }

    /** Runs [work]; when it breaks, the source is put down and tried again later, first soon, then less often. */
    private fun guard(source: Source, work: () -> Unit): Boolean = try {
        work()
        true
    } catch (e: Throwable) {
        // A device may lack a method that its Android version promises. That is no Exception, but no reason to stop either.
        if (e is VirtualMachineError) throw e
        val times = (failures[source]?.times ?: 0) + 1
        val pause = minOf(SOON shl minOf(times - 1, 5), LATER)
        failures[source] = Failure("${e.javaClass.simpleName}: ${e.message ?: "no message"}".take(300), times, time.up() + pause)
        working.remove(source)
        runCatching { source.stop(this) } // it may have got halfway
        false
    }

    private fun note(text: String) = event("recorder.note", "note" to text)

    private fun endRates() {
        val t = now()
        val seen = rates.report(t)
        if (seen.isNotEmpty()) {
            write(
                Entry.packed(
                    "recorder.rates", ratesFrom, t, zone(ratesFrom), seen.size,
                    Json.obj(
                        "hours_on" to rates.hoursOn(t), "hours_off" to rates.hoursOff(t),
                        "sensors" to seen.map { listOf(it.sensor, it.seenOn, it.seenOff) },
                    ),
                ),
            )
        }
        countAgain(t)
    }

    private fun countAgain(from: Long) {
        rates = Rates(from, context.getSystemService(PowerManager::class.java).isInteractive)
        ratesFrom = from
    }

    /** Brings what is waiting to disk. When the disk refuses, it stays in memory for the next try, up to a limit. */
    private fun commit() {
        try {
            signIn()
            ledger.append(waiting)
            waiting.clear()
            trouble = null
        } catch (e: Exception) {
            trouble = "Can't write: ${e.message ?: e.javaClass.simpleName}"
            if (waiting.size > LIMIT) waiting.subList(0, waiting.size - LIMIT).clear()
        }
    }

    /**
     * Notes that the recorder is up. When the device kept it from running for longer than the time between
     * two rounds, that was a gap even though nothing was ended: the run is closed where it fell silent. A run
     * also ends where the clock was moved, or it would claim hours, even years, that never were.
     */
    private fun signIn() {
        val id = life ?: return
        val now = now()
        val up = time.up()
        val slept = up - signed > SILENCE
        val moved = abs(now - signedAt - (up - signed)) > MOVED
        // The run may be gone with a damaged ledger that was set aside.
        val lost = ledger.life(id) == null
        if (slept || moved || lost) {
            if (!slept) ledger.alive(id, signedAt + up - signed)
            ledger.ended(id, if (slept) "held back by the device" else "the clock was moved")
            if (moved) countAgain(now)
            since = now
            life = ledger.begin(now, if (lost) "went on in a new ledger" else if (slept) "went on" else "the clock was moved")
        }
        signed = up
        signedAt = now
        life?.let { ledger.alive(it, now) }
    }

    private fun publish() {
        val running = life != null
        val troubles = listOfNotNull(trouble, space) +
            if (ledger.damaged.isEmpty()) emptyList() else listOf("A damaged ledger was set aside. Recording goes on in a new one, and nothing was deleted.")
        board.value = Board(running, since, visited, sources.map { if (running) standing(it, false) else Standing(it, State.IDLE) }, troubles)
    }

    private val tick = object : Runnable {
        override fun run() {
            for (source in working.keys.toList()) guard(source) { source.flush(this@Recorder) }
            commit()
            publish()
            handler.postDelayed(this, FLUSH)
        }
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = rates.screen(now(), intent.action == Intent.ACTION_SCREEN_ON)
    }

    companion object {
        /** At most this much of a sensor's readings can be lost when the device dies. */
        private const val FLUSH = 5 * 60_000L
        private const val RATES = 60 * 60_000L

        /** The rounds come every 15 minutes. This leaves them a little time to be late. */
        const val SILENCE = 20 * 60_000L

        /** Clocks are corrected by a second or two all the time. More than this is a clock that was wrong. */
        private const val MOVED = 60_000L

        /** A source that broke is tried again after this long, then after twice as long each time, up to [LATER]. */
        const val SOON = 15 * 60_000L
        const val LATER = 6 * 60 * 60_000L

        private const val LIMIT = 20_000
        private const val STARTS = "recorder.starts"
        private const val MB = 1_000_000L
        const val LOW = 2_000 * MB
        const val FULL = 500 * MB
    }
}
