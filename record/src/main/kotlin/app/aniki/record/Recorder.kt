package app.aniki.record

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteException
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.Process
import app.aniki.core.BootClock
import app.aniki.core.Budget
import app.aniki.core.Door
import app.aniki.core.Entry
import app.aniki.core.Pace
import app.aniki.core.Taken
import app.aniki.store.Ledger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * What the screens show. [visited] is when the recorder last made its rounds; [held] names the sources that
 * have taken too much of the battery, each with the day it returns.
 */
class Board(
    val recording: Boolean,
    val since: Long?,
    val visited: Long?,
    val sources: List<Standing>,
    val troubles: List<String> = emptyList(),
    val pace: Pace = Pace.FULL,
    val held: Map<String, Long> = emptyMap(),
)

/**
 * Runs the sources and brings what they find to the ledger.
 *
 * Everything happens on one thread of its own. Each source is called inside a guard: one that breaks is
 * stopped, noted and tried again later, while the others go on.
 *
 * It is made to cost little. A round is made once an hour while the phone rests, and every quarter of an hour
 * while it is awake or on its way anyway. When the battery is low, the sources stop asking for things.
 *
 * Whatever a source reads passes through here with the door it came in by, and is counted in the log of reads.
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
    private val power: () -> Power = { Power.of(context) },
    /** Called at the end of every round. */
    private val afterRounds: (Power) -> Unit = {},
    /** What the owner has left out of the sources, by the names they give it. */
    private val leftOut: (Part) -> Set<String> = { emptySet() },
    /** How much of it the owner chose. A person can stand there under names and numbers that came along. */
    private val chosen: (Part) -> Int = { leftOut(it).size },
    /** Called when something new has been stored, and with true when the screen went off. */
    private val stored: (Boolean) -> Unit = {},
) : Recording {
    private class Failure(val message: String, val times: Int, val again: Long)

    /** Something to store, and the door it came in by. The recorder's words about itself have none. */
    private class Waiting(val door: Door?, val entry: Entry)

    /** What has come in through a door since it was last written down. */
    private class Counted(val from: Long) {
        var to = from
        var seen = 0
    }

    /** A line of the log of reads that still counts. */
    private class Hour(val line: Long, val from: Long)

    private val thread = HandlerThread("recorder", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    override val handler = Handler(thread.looper)
    private val clock = BootClock(time::now, time::nanos)
    private val costs = CostBook(context)
    private val waiting = ArrayList<Waiting>()
    private val counted = LinkedHashMap<Door, Counted>()
    private val hours = HashMap<Door, Hour>()
    private val working = LinkedHashMap<Source, List<Boolean>>()
    private val failures = HashMap<Source, Failure>()
    private val noted = HashMap<String, String>()

    /** The sources that know that they are switched off. */
    private val told = HashSet<Source>()

    /** When each source was last visited, by the time since the device started. */
    private val calls = HashMap<Source, Long>()

    /** Android lets go of a lock that nobody remembers. */
    private val locks = ConcurrentHashMap<String, PowerManager.WakeLock>()
    private var life: Long? = null

    /** Why it was to start, as long as it couldn't write that down. */
    private var wish: String? = null
    private var since: Long? = null
    private var visited: Long? = null
    @Volatile private var visitedUp = 0L
    private var signed = 0L // by the time since the device started
    private var signedAt = 0L // the same moment by its clock
    private var crowded = false
    private var trouble: String? = null
    private var space: String? = null
    private var countedFrom = 0L
    private var pace = Pace.FULL
    private var plugged = false

    /** When the charger was seen for the first time since it was last away, by the time since the device started. */
    private var connected = 0L
    private var held = emptyMap<String, Long>()
    private var heldFor = Long.MIN_VALUE

    /** When the numbers in memory were last written down for somebody who is looking. */
    private var shown = Long.MIN_VALUE / 2

    @Volatile override var interactive = false
        private set

    @Volatile override var moving = false

    private val board = MutableStateFlow(Board(false, null, null, sources.map { Standing(it, State.IDLE) }))
    val state: StateFlow<Board> = board

    /** Whether it has made a round within the last half hour. */
    val fresh: Boolean get() = board.value.recording && time.up() - visitedUp < HALF_AN_HOUR

    /** How soon someone should look after it again: sooner while there is something to miss. */
    val next: Long get() = if (interactive || moving) SOON_AGAIN else REST

    override fun now(): Long = time.now()

    override fun time(eventNanos: Long): Long = clock.wall(eventNanos)

    override fun zone(t: Long): Int = TimeZone.getDefault().getOffset(t) / 60_000

    override fun saw(door: Door, n: Int) {
        val now = now()
        val count = counted.getOrPut(door) { Counted(now) }
        count.to = maxOf(count.to, now)
        count.seen += n
    }

    override fun write(door: Door, entry: Entry?) {
        if (entry == null) return
        saw(door, 0)
        waiting += Waiting(door, entry)
    }

    /** Something about the recorder itself. */
    private fun say(stream: String, vararg fields: Pair<String, Any?>) {
        val t = now()
        waiting += Waiting(null, Entry.json(stream, t, zone(t), *fields))
    }

    override val looks = Looks(ledger, ::now, context::rights)

    override fun snapshot(door: Door, stream: String, json: () -> String) = look(door) { look ->
        val text = json()
        look.saw(1)
        val mark = "snapshot.$stream"
        val print = "${text.length}:${text.hashCode()}"
        if (ledger.mark(mark) != print) {
            val t = now()
            look.keep(listOf(Entry.packed(stream, t, t, zone(t), 1, text)), mark, print)
        }
    }

    override fun without(part: Part): Set<String> = leftOut(part)

    override fun spares(source: Source): Boolean = pace != Pace.FULL || source.id in held

    // Work on the charger takes nothing from the battery, so it isn't counted.
    override fun taken(source: Source): Taken = if (plugged) Taken() else costs.of(source.id)

    override fun awake(source: Source, ms: Long): () -> Unit {
        hold(source.id, ms)
        val from = time.up()
        var counts = false
        handler.post {
            counts = !interactive
            if (counts) taken(source).awakeMs += ms
        }
        return {
            release(source.id)
            val spared = ms - (time.up() - from)
            handler.post {
                if (counts && spared > 0) taken(source).run { awakeMs = maxOf(0, awakeMs - spared) }
                counts = false
            }
        }
    }

    private fun release(name: String) = locks[name]?.takeIf { it.isHeld }?.release()

    private fun hold(name: String, ms: Long) = locks.getOrPut(name) {
        context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aniki:$name").apply { setReferenceCounted(false) }
    }.acquire(ms)

    override fun stir() {
        if (life != null && (interactive || moving) && time.up() - visitedUp >= OFTEN) rounds(asked = false)
    }

    override fun ended(errand: Errand, trouble: Exception?) {
        handler.post {
            if (trouble == null) failures.remove(errand) else if (errand in working) guard(errand) { throw trouble }
            if (life != null) {
                log(standing(errand, false))
                commit()
            }
            publish()
        }
    }

    /** Starts recording, or makes sure it goes on. [reason] is only noted for a fresh start. */
    fun start(reason: String) = handler.post {
        if (life == null && begun(reason)) rounds(asked = false)
    }

    /**
     * Begins, or says why it can't. On a phone without any room left nothing can be written, and ending over it would only
     * have Android start the app again and again. The next round tries once more.
     */
    private fun begun(reason: String): Boolean = try {
        begin(reason)
        wish = null
        true
    } catch (e: SQLiteException) {
        life = null
        since = null
        wish = reason
        trouble = "Can't write: ${e.message ?: e.javaClass.simpleName}"
        publish()
        false
    }

    /** Stops in good order and says why. When it isn't the owner's doing, it [goesOn] soon. */
    fun stop(why: String, goesOn: Boolean = false) = handler.post {
        wish = null
        if (life == null) return@post
        for (source in working.keys.toList()) guard(source) { source.stop(this) }
        working.clear()
        if (!goesOn) for (source in sources) if (told.add(source)) guard(source) { source.off(this) }
        waiting += Waiting(null, costs.close(now(), ::zone))
        commit()
        hours.clear()
        // Without room for it, the next start finds out by itself.
        life?.let { runCatching { ledger.ended(it, why) } }
        runCatching { context.unregisterReceiver(ears) }
        handler.removeCallbacks(tick)
        handler.removeCallbacks(onCharger)
        release(CHARGER)
        life = null
        since = null
        publish()
    }

    /**
     * One round now: checks the sources, reads what is due, stores everything. When it was [asked] for by the
     * owner, everything is due. [done] runs afterwards.
     */
    fun visit(asked: Boolean = false, done: () -> Unit = {}) = handler.post {
        val began = time.up()
        try {
            if (life == null) wish?.let(::begun)
            if (life != null) rounds(asked)
        } finally {
            // Waking the phone and letting it sleep again takes longer than most rounds.
            if (!interactive && !plugged) costs.of(CostBook.ROUNDS).awakeMs += time.up() - began + WAKING
            done()
        }
    }

    /**
     * Somebody is looking at the screens: brings up to date what can be had for little. What is kept elsewhere is read as
     * often as each source allows for this, and what has arrived is written down. It costs nothing once nobody looks.
     */
    fun look() = handler.post {
        if (life == null || !interactive) return@post
        val up = time.up()
        for (source in sources.filter { it in working }) if (soon(source, up)) {
            calls[source] = up
            guard(source) { source.visit(this) }
        }
        // Each time it is written down, a series of numbers is cut in two, so that isn't done every few seconds.
        if (up - shown >= MINUTE) {
            shown = up
            for (source in working.keys.toList()) guard(source) { source.flush(this) }
        }
        commit()
        publish()
    }

    private fun soon(source: Source, up: Long): Boolean {
        val least = source.watched ?: return false
        if (pace == Pace.BARE && source.way != Way.ARRIVES || source.way == Way.KEPT && up < STARTED_UP) return false
        if (up - (calls[source] ?: 0) < least) return false
        // The first time is the long one, and that still waits for the charger.
        return !source.heavy || ledger.reads(source.id, limit = 1).any { it.trouble == null }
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
        told.clear()
        failures.clear()
        calls.clear()
        interactive = context.getSystemService(PowerManager::class.java).isInteractive
        val end = ledger.openEnded(id)?.let { explain(it) }
        time.starts(context)?.let { ledger.mark(STARTS, it) }
        say("recorder.start", "reason" to reason, "app" to version, "last_end" to end, "up_ms" to time.up())
        costs.open(t)
        countedFrom = t
        val filter = IntentFilter()
        for (action in listOf(Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED, PowerManager.ACTION_POWER_SAVE_MODE_CHANGED, Intent.ACTION_USER_PRESENT)) filter.addAction(action)
        context.registerReceiver(ears, filter, null, handler)
        handler.postDelayed(tick, FLUSH)
    }

    /**
     * Asks Android how the run before this one ended. This is what tells a recorder that was killed from one
     * that was paused. Android also knows the moment, which the last sign-in can miss by an hour.
     */
    private fun explain(last: Long): String {
        val run = ledger.life(last)
        val why = when {
            restarted(run?.alive ?: 0) -> "the device restarted"
            else -> context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(null, 0, 8)
                .filter { it.timestamp in (run?.started ?: 0)..now() }
                .minByOrNull { it.timestamp }
                ?.let {
                    ledger.alive(last, it.timestamp)
                    words(it)
                }
        } ?: "unknown"
        ledger.ended(last, why)
        return why
    }

    /** Android counts its starts. Where it doesn't, the clock has to do, although a flat battery can set it back. */
    private fun restarted(alive: Long): Boolean {
        val before = ledger.mark(STARTS)
        val starts = time.starts(context)
        return if (before != null && starts != null) starts != before else time.now() - time.up() > alive
    }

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

    private fun rounds(asked: Boolean) {
        val up = time.up()
        visitedUp = up
        val battery = power()
        if (battery.charging && !plugged) connected = up
        plugged = battery.charging
        val left = free()
        crowded = left < FULL
        space = when {
            crowded -> "Storage is almost full: ${left / MB} MB left. The largest streams are paused, the rest goes on."
            left < LOW -> "Storage is filling up: ${left / MB} MB left."
            else -> null
        }
        // Before anything is read or counted by the clock, for this is also where a clock that was moved is noticed.
        commit()
        repace(battery)
        review(fresh = asked)
        // In the order of the catalogue, whichever began first: some take along what others have just found out.
        for (source in sources.filter { it in working }) {
            val due = due(source, battery, asked, up)
            if (due) calls[source] = up
            val well = guard(source) {
                if (due) source.visit(this)
                source.flush(this)
            }
            // Of an errand it is only known that it has begun.
            if (well && source !is Errand) failures.remove(source)
        }
        if (now() - countedFrom >= COUNTS) {
            waiting += Waiting(null, costs.close(now(), ::zone))
            countedFrom = now()
        }
        commit()
        visited = now()
        try {
            afterRounds(battery)
        } catch (e: Exception) {
            note(e.message ?: e.javaClass.simpleName)
        }
        publish()
    }

    /** Whether [source] should be visited on this round. */
    private fun due(source: Source, battery: Power, asked: Boolean, up: Long): Boolean = asked || due(source, battery, up) && !early(source)

    /** Whether the last look of a source whose looks lie [Source.apart] is still too new. The log knows it after a restart as well. */
    private fun early(source: Source): Boolean {
        val gap = source.apart ?: return false
        val last = ledger.reads(source.id, limit = 1).firstOrNull() ?: return false
        return last.trouble == null && now() - last.from in 0 until gap
    }

    private fun due(source: Source, battery: Power, up: Long): Boolean {
        val last = calls[source]
        return when {
            pace == Pace.BARE && source.way != Way.ARRIVES -> false
            // What is kept can wait until the phone has started up. By then its clock is right as well.
            source.way == Way.KEPT && up < STARTED_UP -> false
            source.heavy && !battery.ample -> false
            last == null -> true
            source.atCharge -> last < connected || up - last >= source.every
            // On the charger it costs nothing to be up to date.
            battery.charging -> up - last >= minOf(source.every, HOURLY)
            else -> up - last >= source.every
        }
    }

    /** Fits the pace to the battery and to what has been taken from it lately, and tells the sources when that changes something. */
    private fun repace(battery: Power) {
        val before = pace
        pace = Pace.of(battery.level, battery.charging, battery.saver, before)
        val today = CostBook.day(now())
        val back = if (today == heldFor) held else Budget.held(CostBook.days(ledger, now()), today, sources.filter { it.dear }.map { it.id }.toSet())
        val changed = back != held
        held = back
        heldFor = today
        if (pace == before && !changed) return
        say(
            "recorder.pace", "pace" to pace.name.lowercase(), "level" to battery.level, "saver" to battery.saver, "charging" to battery.charging,
            "held" to held.keys.sorted().ifEmpty { null },
        )
        for (source in working.keys.toList()) guard(source) { source.paced(this) }
    }

    /** Starts what can work, stops what no longer can. [fresh] also retries what failed. */
    private fun review(fresh: Boolean) {
        for (source in sources) {
            val standing = standing(source, fresh)
            val runs = source in working
            when {
                standing.state == State.WORKING && !runs -> {
                    val helped = source.helps.map { it.met(context) }
                    calls.remove(source)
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
            if (standing.state != State.OFF) told.remove(source) else if (told.add(source)) guard(source) { source.off(this) }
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
        // It may have to wait for its next try, for the charger for instance. Until then the trouble isn't over.
        return Standing(source, State.WORKING, detail = failure?.message)
    }

    private fun log(standing: Standing) {
        // How many parts are left out is worth knowing later. Which ones is the owner's business.
        val without = standing.source.parts.sumOf(chosen).takeIf { it > 0 }
        val print = "${standing.state}/${standing.need?.id}/${standing.detail}/$without"
        if (noted.put(standing.source.id, print) == print) return
        say(
            "recorder.source", "source" to standing.source.id, "state" to standing.state.name.lowercase(),
            "need" to standing.need?.id, "detail" to standing.detail, "left_out" to without,
        )
    }

    /** Runs [work]; when it breaks, the source is put down and tried again later, first soon, then less often. */
    private fun guard(source: Source, work: () -> Unit): Boolean = try {
        if (plugged) work() else costs.measured(source.id, work)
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

    private fun note(text: String) = say("recorder.note", "note" to text)

    /** Brings what is waiting to disk. When the disk refuses, it stays in memory for the next try, up to a limit. */
    private fun commit() {
        val new = waiting.any { it.door != null }
        try {
            signIn()
            if (waiting.isNotEmpty() || counted.isNotEmpty()) ledger.together(::book)
            waiting.clear()
            counted.clear()
            hours.keys.retainAll(working.keys.flatMapTo(HashSet()) { it.doors })
            trouble = null
            if (new && interactive) tell(false)
        } catch (e: Exception) {
            trouble = "Can't write: ${e.message ?: e.javaClass.simpleName}"
            hours.clear() // their lines may have been taken back
            if (waiting.size > LIMIT) waiting.subList(0, waiting.size - LIMIT).clear()
        }
    }

    private fun tell(dark: Boolean) = runCatching { stored(dark) }

    /** Writes down what came in, door by door, each with its line in the log of reads. */
    private fun book() {
        for ((door, count) in counted) {
            val going = hours[door]?.takeIf { count.to - it.from < HOUR && ledger.counted(it.line, count.to, count.seen) }
            if (going != null) continue
            val line = ledger.opened(door.source, door.id, context.rights(door), null, count.from)
            ledger.counted(line, count.to, count.seen)
            hours[door] = Hour(line, count.from)
        }
        for ((door, some) in waiting.groupBy { it.door }) ledger.append(some.map { it.entry }, door?.let { hours.getValue(it).line })
    }

    /**
     * Notes that the recorder is up. When the device kept it from running for longer than the longest time
     * between two rounds, that was a gap even though nothing was ended: the run is closed where it fell silent.
     * A run also ends where the clock was moved, or it would claim hours, even years, that never were.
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
            hours.clear()
            if (moved) {
                costs.open(now)
                countedFrom = now
            }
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
            if (ledger.damaged.isEmpty()) emptyList() else listOf("A damaged ledger was set aside. Recording goes on in a new one, and nothing was deleted. What its backups hold can be brought back under Recorder, Backup and lock.")
        board.value = Board(running, since, visited, sources.map { if (running) standing(it, false) else Standing(it, State.IDLE) }, troubles, pace, held)
    }

    /** Comes round every few minutes that the phone is awake, and never wakes it. */
    private val tick = object : Runnable {
        override fun run() {
            store()
            stir()
            handler.postDelayed(this, FLUSH)
        }
    }

    private fun store() {
        for (source in working.keys.toList()) guard(source) { source.flush(this) }
        commit()
        publish()
    }

    private val onCharger = Runnable {
        if (life != null) rounds(asked = false)
        release(CHARGER)
    }

    private val ears = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (life == null) return
            when (intent.action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF -> {
                    interactive = intent.action == Intent.ACTION_SCREEN_ON
                    if (!interactive) tell(true)
                    for (source in working.keys.toList()) guard(source) { source.screen(this@Recorder, interactive) }
                    // The phone may sleep for an hour now, and what is only in memory would be lost if it were ended.
                    if (interactive) stir() else store()
                }
                Intent.ACTION_USER_PRESENT -> tell(false)
                Intent.ACTION_POWER_CONNECTED -> {
                    // Long work waits for the charger. A phone that is only moved from one to another is left in peace.
                    hold(CHARGER, SETTLED + MINUTE)
                    handler.removeCallbacks(onCharger)
                    handler.postDelayed(onCharger, SETTLED)
                }
                else -> {
                    if (intent.action == Intent.ACTION_POWER_DISCONNECTED) {
                        handler.removeCallbacks(onCharger)
                        release(CHARGER)
                    }
                    val battery = power()
                    plugged = plugged && battery.charging
                    repace(battery)
                    publish()
                }
            }
        }
    }

    companion object {
        private const val MINUTE = 60_000L

        /** At most this much waking time is lost when the device dies. */
        private const val FLUSH = 5 * MINUTE

        /** Between two rounds while the phone is awake or on its way. */
        const val OFTEN = 15 * MINUTE

        /** When someone looks after the recorder: a little later than its own next round, so that it is only woken when it missed one. */
        private const val SOON_AGAIN = 20 * MINUTE

        /** Between two rounds while the phone rests. */
        const val REST = 60 * MINUTE
        private const val HALF_AN_HOUR = 30 * MINUTE
        private const val HOURLY = 55 * MINUTE
        private const val COUNTS = 55 * MINUTE

        /** How long a line of the log of reads goes on counting. */
        private const val HOUR = 60 * MINUTE

        /** By then a phone that was switched on has got through its own work. */
        private const val STARTED_UP = 5 * MINUTE

        /** After this long on the charger, long work may begin. */
        private const val SETTLED = 2 * MINUTE
        private const val WAKING = 1_500L

        /** The rounds of a resting phone come once an hour. This leaves them some time to be late. */
        const val SILENCE = 75 * MINUTE

        /** Clocks are corrected by a second or two all the time. More than this is a clock that was wrong. */
        private const val MOVED = 60_000L

        /** A source that broke is tried again after this long, then after twice as long each time, up to [LATER]. */
        const val SOON = 15 * 60_000L
        const val LATER = 6 * 60 * 60_000L

        private const val LIMIT = 20_000
        private const val STARTS = "recorder.starts"
        private const val CHARGER = "charger"
        private const val MB = 1_000_000L
        const val LOW = 2_000 * MB
        const val FULL = 500 * MB
    }
}
