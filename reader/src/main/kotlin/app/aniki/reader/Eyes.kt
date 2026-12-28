package app.aniki.reader

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Memory
import app.aniki.core.Secrets
import app.aniki.core.Turn
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Reads the screen. Android binds it once the owner has switched it on. This is the wiring only: what is a visit stands
 * in [Visits], how a window is read in [Walk], what is never read in `Secrets`.
 *
 * Android's main thread only notes that something changed. All reading and writing happens on one thread of its own.
 * Nothing of what is read goes into Android's log, not in an error either.
 */
class Eyes : AccessibilityService() {
    /** When a window changed for the first and for the last time since it was last read. */
    private class Changes(var first: Long, var last: Long)

    private val lens get() = Lens.of(this)

    /** The reading thread's. */
    @Volatile internal var hand: Handler? = null
        private set

    /** Whether changes are noted at all. */
    @Volatile private var watching = false

    /** The events that Android has been asked for. */
    var events = EVENTS
        private set

    /** What the main thread has noted, by window. */
    private val noted = HashMap<Int, Changes>()

    // All below belongs to the reading thread.

    private val visits = Visits(::zone)
    private val memory = Memory()
    private val around by lazy { Around(this) }

    /** The windows that have changed and wait to be read. */
    private val waiting = HashMap<Int, Changes>()

    /** The windows that were in front at the last look. */
    private var front = emptySet<Int>()
    private val readAt = HashMap<Int, Long>()

    /** The windows that have been read, and since when Android no longer lists one, if it doesn't. */
    private val remembered = HashMap<Int, Long?>()
    private var before = -Turn.STEPS.last()
    private var started = false

    /** At least so long between two readings. Null: titles alone, without the lines. */
    var gap: Long? = Turn.STEPS[0]

    private val dark = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = safely { away() }
    }

    private val turn = Runnable { safely { run() } }

    override fun onServiceConnected() {
        current = this
        val thread = HandlerThread("reader").apply { start() }
        val on = Handler(thread.looper)
        hand = on
        val filter = IntentFilter().apply { Doors.SCREEN_PAGES.announced.forEach(::addAction) }
        registerReceiver(dark, filter, null, on, RECEIVER_NOT_EXPORTED)
        follow()
        val wanted = wanted()
        on.post {
            safely {
                if (!wanted) return@safely
                around.ask(SystemClock.elapsedRealtime(), anew = true)
                started = true
                state("started")
            }
        }
    }

    private fun wanted(): Boolean = lens.wants.let { it.listening && (it.on(Doors.SCREEN_PAGES) || it.on(Doors.SCREEN_TYPED)) }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !watching) return
        note(event.windowId)
    }

    private fun note(window: Int) {
        val on = hand ?: return
        val now = SystemClock.elapsedRealtime()
        synchronized(noted) {
            // One message is enough: what comes before it has run is found beside the first.
            val first = noted.isEmpty()
            noted.getOrPut(window) { Changes(now, now) }.last = now
            if (first) on.post { safely { plan() } }
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        shut()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shut()
        super.onDestroy()
    }

    /** Does as Aniki has said. Runs on the main thread. */
    fun follow() {
        val wants = lens.wants
        val listening = wants.listening
        val pages = listening && wants.on(Doors.SCREEN_PAGES)
        ask(if (pages || listening && wants.on(Doors.SCREEN_TYPED)) EVENTS else 0)
        watching = pages
        val on = hand ?: return
        val without = wants.withoutApps
        on.post {
            safely {
                if (!pages) {
                    away()
                } else {
                    write(visits.drop(without))
                    // What is in front is looked at, also if nothing on it moves.
                    note(NONE)
                    plan()
                }
            }
        }
    }

    /** Asks Android for these events, or for none. */
    private fun ask(types: Int) {
        events = types
        val info = serviceInfo ?: return
        if (info.eventTypes == types) return
        info.eventTypes = types
        serviceInfo = info
    }

    /** Ends every visit and waits for that, a few seconds at most. What Aniki is about to erase isn't read again. */
    fun end() = onThread {
        write(visits.endAll(now()))
        synchronized(noted) { noted.clear() }
        waiting.clear()
    }

    private fun onThread(work: () -> Unit) {
        val on = hand ?: return
        val done = CountDownLatch(1)
        if (!on.post {
                safely(work)
                done.countDown()
            }
        ) return
        try {
            done.await(PATIENCE, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun shut() {
        if (current === this) current = null
        val on = hand ?: return
        watching = false
        onThread {
            away()
            if (started) state("ended")
            started = false
        }
        hand = null
        runCatching { unregisterReceiver(dark) }
        on.removeCallbacks(turn)
        on.looper.quitSafely()
    }

    /** Nothing is in front any more, as far as the reader is concerned. */
    private fun away() {
        write(visits.endAll(now()))
        synchronized(noted) { noted.clear() }
        waiting.clear()
        front = emptySet()
        // Nobody looks, so no window is known to be gone. (And nothing is left to be due at once, again and again.)
        remembered.replaceAll { _, _ -> null }
    }

    /** When the next reading is due, or null if nothing waits for one. */
    private fun reading(): Long? {
        val all = synchronized(noted) { noted.values.map { it.first to it.last } } + waiting.values.map { it.first to it.last }
        if (all.isEmpty()) return null
        return Turn.nextRead(all.minOf { it.first }, all.maxOf { it.second }, before, gap ?: Turn.STEPS.last())
    }

    private fun forgetting(): Long? = remembered.values.filterNotNull().minOfOrNull { it + FORGET }

    private fun plan() {
        val on = hand ?: return
        on.removeCallbacks(turn)
        val next = listOfNotNull(reading(), visits.due(), forgetting()).minOrNull() ?: return
        on.postDelayed(turn, maxOf(0, next - SystemClock.elapsedRealtime()))
    }

    private fun run() {
        val now = SystemClock.elapsedRealtime()
        val read = reading().let { it != null && now >= it }
        if (read || visits.due().let { it != null && now >= it } || forgetting().let { it != null && now >= it }) look(read)
        plan()
    }

    /** Looks at what is in front, and reads one window of it if [read]. */
    private fun look(read: Boolean) {
        val wants = lens.wants
        if (!wants.listening) {
            away()
            mainExecutor.execute(::follow)
            return
        }
        if (!wants.on(Doors.SCREEN_PAGES)) return away()
        // With the screen off or locked, nothing at all is read.
        if (!getSystemService(PowerManager::class.java).isInteractive || getSystemService(KeyguardManager::class.java).isKeyguardLocked) return away()
        val at = now()
        val listed = windows
        forget(listed.mapTo(HashSet()) { it.id }, at.up)
        // Applications alone: never a keyboard, a status bar, a notification, a divider or a picture in a picture.
        val apps = listed.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !it.isInPictureInPictureMode }.associateBy { it.id }
        if (read) {
            synchronized(noted) {
                for ((window, changes) in noted) waiting.getOrPut(window) { changes }.last = changes.last
                noted.clear()
            }
            before = at.up
        }
        write(visits.front(apps.keys, at))
        for (window in apps.keys - front + visits.rolled) waiting.getOrPut(window) { Changes(at.up, at.up) }
        front = apps.keys.toSet()
        readAt.keys.retainAll(front)
        if (!read) return
        waiting.keys.retainAll(front)
        // One window a reading, the one that was read longest ago.
        val window = waiting.keys.minByOrNull { readAt[it] ?: Long.MIN_VALUE } ?: return
        waiting.remove(window)
        read(apps.getValue(window), at)
    }

    private fun read(window: AccessibilityWindowInfo, at: At) {
        readAt[window.id] = at.up
        // A window without a root can't be told from any other, so it gives nothing. It is read after its next change.
        val root = window.root ?: return
        val app = root.packageName?.toString() ?: return
        around.ask(at.up)
        val leftOut = app in lens.wants.withoutApps
        if (leftOut || Secrets.app(app, false, around.keyboard, around.providers, around.browsers)) {
            write(visits.refuse(window.id, app, leftOut, at))
            return
        }
        remembered[window.id] = null
        val read = Walk(memory, window.id).lines(root, window.title)
        // Without a gap the day's work is spent: the title and the address, and no line.
        val kept = if (gap != null) read else Read(emptyList(), read.title, read.address, read.fields, read.pad, read.whole, read.buttons, read.letters, read.named)
        write(visits.read(window.id, app, kept, at))
    }

    /** What was secret in a window is forgotten once Android hasn't listed it for a while. */
    private fun forget(listed: Set<Int>, up: Long) {
        for (window in remembered.keys.toList()) {
            val since = remembered[window]
            if (window in listed) {
                remembered[window] = null
            } else if (since == null) {
                remembered[window] = up
            } else if (up - since >= FORGET) {
                memory.forget(window)
                remembered.remove(window)
            }
        }
    }

    private fun write(notes: List<Note>) {
        for (note in notes) {
            when (note) {
                is Open -> lens.pages.open(note.key, note.entries)
                is Done -> lens.pages.finish(note.key, note.entries)
                is Drop -> lens.pages.drop(note.key)
            }
        }
    }

    private fun state(what: String) {
        val now = System.currentTimeMillis()
        lens.state.heard(listOf(Entry.json("screen.reader", now, zone(now), "what" to what)), now)
    }

    private fun now() = At(SystemClock.elapsedRealtime(), System.currentTimeMillis())

    /** An error of another app's window or of the box must not reach Android's log, which would hold its words. */
    private inline fun safely(work: () -> Unit) {
        try {
            work()
        } catch (e: RuntimeException) {
            // Nothing: what is missing is a gap.
        }
    }

    companion object {
        /** The service that Android has bound, if it has. */
        @Volatile var current: Eyes? = null
            private set

        /** Has the service do as Aniki now says. Only Android can bind it, so there is nothing to ask for. */
        fun rouse() {
            current?.follow()
        }

        private const val EVENTS = AccessibilityEvent.TYPE_VIEW_CLICKED or AccessibilityEvent.TYPE_VIEW_LONG_CLICKED or
            AccessibilityEvent.TYPE_VIEW_SCROLLED or AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED or AccessibilityEvent.TYPE_VIEW_FOCUSED or
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED

        /** No window has this number, so it only asks for a look. */
        private const val NONE = -1
        private const val FORGET = 5_000L
        private const val PATIENCE = 3_000L

        private fun zone(t: Long): Int = TimeZone.getDefault().getOffset(t) / 60_000
    }
}
