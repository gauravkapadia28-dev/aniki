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
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Field
import app.aniki.core.Memory
import app.aniki.core.Redact
import app.aniki.core.Secrets
import app.aniki.core.Turn
import app.aniki.hand.Tally
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Reads the screen. Android binds it once the owner has switched it on. This is the wiring only: what is a visit stands
 * in [Visits], what is kept of typing in [Typing], how a window is read in [Walk], what is never read in `Secrets`.
 *
 * Android's main thread only notes that something changed. All reading and writing happens on one thread of its own.
 * The one exception: a field that was typed into is judged and asked on the main thread, at once, because what stands
 * in it may be gone a moment later.
 * Nothing of what is read goes into Android's log, not in an error either.
 */
class Eyes : AccessibilityService() {
    /** What the last reading of a window said of what may be typed into it. */
    private class Look(val app: String, var up: Long, val pad: Boolean, val refused: Boolean, val speaks: Boolean, val title: String?)

    /** When a window changed for the first and for the last time since it was last read. */
    private class Changes(var first: Long, var last: Long)

    private val lens get() = Lens.of(this)

    /** The reading thread's. */
    @Volatile internal var hand: Handler? = null
        private set

    /** Whether changes are noted at all. */
    @Volatile private var watching = false

    /** Whether what is typed is kept. */
    @Volatile private var keeping = false

    /** The windows that showed a number pad when they were last read. */
    private val pads: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** The events that Android has been asked for. */
    var events = EVENTS
        private set

    /** What the main thread has noted, by window. */
    private val noted = HashMap<Int, Changes>()

    // All below belongs to the reading thread.

    private val visits = Visits(::zone)
    private val typing = Typing(::zone) { window, app -> visits[window]?.takeIf { it.app == app }?.begin }
    private val looks = HashMap<Int, Look>()

    /** Both threads use it. */
    private val memory = Memory()
    private val around by lazy { Around(this) }

    /** The windows that have changed and wait to be read. */
    private val waiting = HashMap<Int, Changes>()

    /** The windows that were in front at the last look. */
    private var front = emptySet<Int>()
    private val readAt = HashMap<Int, Long>()

    /**
     * The windows that have been read, the last one at the end. Android lists only those on the screen, so it never says that
     * one is gone for good. What was secret in a window is forgotten when very many others have come since.
     */
    private val remembered = LinkedHashSet<Int>()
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
        // One that an earlier run of the reader left standing is true no more.
        safely { lens.pause.hide() }
        if (!lens.pause.connected(this)) return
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
        if (event == null || lens.pause.marked) return
        if (keeping) safely { typed(event) }
        if (watching) safely {
            // Looked at when it happens, not when a window is next read, because an app may be gone before that.
            val type = event.eventType
            val at = now()
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                hand?.post {
                    safely {
                        fronted(at)
                        // The notice may be due to go.
                        plan()
                    }
                }
            }
            note(event.windowId, at.up)
            touched(type, event.windowId, at.up)
        }
    }

    /** Of a tap or a swipe, that it was one and in which window. Nothing else is asked: a button would tell a code. */
    private fun touched(type: Int, window: Int, up: Long) {
        val on = hand ?: return
        when (type) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> on.post { safely { visits.tap(window, false) } }
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> on.post { safely { visits.tap(window, true) } }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> on.post { safely { visits.scroll(window, up) } }
        }
    }

    /** Tells [Objections] which app is in front. */
    private fun fronted(at: At) {
        val wants = lens.wants
        if (lens.pause.marked || !wants.listening || !wants.on(Doors.SCREEN_PAGES)) return
        if (!awake()) return lens.objections.dark()
        val apps = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !it.isInPictureInPictureMode }
        val window = apps.firstOrNull { it.isActive } ?: apps.firstOrNull { it.isFocused } ?: apps.maxByOrNull { it.layer } ?: return
        val app = window.root?.packageName?.toString() ?: return
        around.ask(at.up)
        val role = when {
            // Also if the owner left the settings out: the sign is about the app that opened them.
            app in around.settings -> Role.SETTINGS
            app in wants.withoutApps || Secrets.app(app, false, around.keyboard, around.providers, around.browsers) -> Role.APART
            app in around.homes -> Role.HOME
            else -> Role.APP
        }
        objected(lens.objections.front(app, role, window.title?.toString(), around.page, at))
    }

    private fun judge(app: String, read: Read, at: At) {
        val words = listOfNotNull("accessibility", "screen reader", getString(R.string.app_name).lowercase(Locale.ROOT), around.page)
        objected(lens.objections.read(app, read.lines, read.letters, read.buttons, read.title, words, at))
    }

    private fun objected(signs: List<Sign>) {
        for (sign in signs) state("objects", "app" to sign.app, "sign" to sign.sign)
    }

    private fun awake() = getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /**
     * On the main thread. Of an announcement, its text and the text before it are not touched before its field has
     * passed. What says it is a password is dropped whole, and so is what can't be judged.
     */
    private fun typed(event: AccessibilityEvent) {
        val on = hand ?: return
        val window = event.windowId
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            val new = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            if (new || event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) on.post { safely { moved(window.takeIf { new }) } }
            return
        }
        // Asked before anything else: what Android calls a password is noted as one, and nothing more is done with it.
        val password = event.isPassword
        val app = event.packageName?.toString() ?: return
        if (app in lens.wants.withoutApps) return
        if (!getSystemService(PowerManager::class.java).isInteractive || getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        val now = now()
        around.ask(now.up)
        if (Secrets.app(app, false, around.keyboard, around.providers, around.browsers)) return
        if (password) return secret(event.source, app, window)
        if (window in pads) return
        val node = event.source ?: return
        if (node.packageName?.toString() != app) return
        val walk = Walk(memory, window)
        val field = walk.judge(node) ?: return
        val spot = Spot(window, app, node, field.id, field.unique)
        if (field.secret) {
            on.post { safely { forget { it == spot || it.window == window && known(it) } } }
            return
        }
        if (!field.editable) return
        // It has passed. Only now is anything of what stands in it asked for.
        var added = maxOf(0, event.addedCount)
        var removed = maxOf(0, event.removedCount)
        val before = if (removed > 0) event.beforeText?.toString() else null
        // While a word is written, the keyboard puts all of it in anew with each letter. Only what differs counts.
        if (added > 0 && before != null) {
            val after = event.text.joinToString("")
            // Some apps say that the hint came when a field was emptied.
            if (after == node.hintText?.toString()) {
                added = 0
            } else if (after.isNotEmpty()) {
                val start = before.commonPrefixWith(after).length
                val end = minOf(before.commonSuffixWith(after).length, before.length - start, after.length - start)
                removed = before.length - start - end
                added = after.length - start - end
            }
        }
        val text = walk.text(node)
        // Out of sight, only what is emptied still counts.
        if (!field.visible && added > 0) return
        val speaks = listOfNotNull(field.hint, field.label).any(Redact::strong)
        val ms = if (event.eventTime > 0) event.eventTime else SystemClock.uptimeMillis()
        val key = Keystroke(spot, now, ms, text, before, added, removed, field.focused, field.hint, field.label, null, speaks, field.bar)
        on.post { safely { keep(key) } }
    }

    /** A field said that it is secret, so whatever is open of it goes. Without the field, all of its window does. */
    private fun secret(node: AccessibilityNodeInfo?, app: String, window: Int) {
        val field = node?.let { Walk(memory, window).judge(it) }
        if (node != null && field != null) memory.mark(window, field.id, field.unique)
        val spot = node?.let { Spot(window, app, it, field?.id, field?.unique) }
        hand?.post { safely { forget { it.window == window && (field == null || it == spot || known(it)) } } }
    }

    private fun known(spot: Spot) = memory.source(spot.window, Field(false, 0, spot.id, null, null, -1, true), spot.unique)

    private fun forget(which: (Spot) -> Boolean) {
        wrote(typing.drop(which))
        plan()
    }

    private fun keep(key: Keystroke) {
        if (lens.pause.marked) return
        val wants = lens.wants
        if (!wants.listening) {
            away()
            mainExecutor.execute(::follow)
            return
        }
        val spot = key.spot
        if (!wants.on(Doors.SCREEN_TYPED) || spot.app in wants.withoutApps) return
        // Before anything is kept, the window has been looked at: for a number pad, secrets and a page that isn't read.
        val look = look(spot.window, spot.app, key.at)
        if (look == null || look.pad || look.refused || known(spot)) return forget { it == spot }
        key.speaks = key.speaks || look.speaks
        key.title = look.title
        wrote(typing.changed(key))
        plan()
    }

    /** The last look at a window, or a new one if that is old. No line of it is kept. */
    private fun look(window: Int, app: String, at: At): Look? {
        val last = looks[window]?.takeIf { it.app == app }
        if (last != null && at.up - last.up < LOOK) return last
        val shown = windows.firstOrNull { it.id == window && it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !it.isInPictureInPictureMode } ?: return last
        val root = shown.root ?: return last
        if (root.packageName?.toString() != app) return null
        return looked(window, app, Walk(memory, window).lines(root, shown.title), at)
    }

    /** Takes note of a reading. What it shows to be secret goes from what is open. */
    private fun looked(window: Int, app: String, read: Read, at: At): Look {
        remembered.remove(window)
        remembered.add(window)
        if (remembered.size > MANY) {
            remembered.first().let {
                memory.forget(it)
                looks.remove(it)
                pads.remove(it)
                remembered.remove(it)
            }
        }
        val speaks = (read.lines + listOfNotNull(read.title)).any(Redact::strong)
        val look = Look(app, at.up, read.pad, read.refused, speaks, read.title)
        looks[window] = look
        if (read.pad) pads.add(window) else pads.remove(window)
        wrote(typing.drop { it.window == window && (read.pad || read.refused || known(it)) })
        if (speaks) typing.speaks(window)
        return look
    }

    /** Windows came or went. [changed] is one that shows something new, so it is looked at anew. */
    private fun moved(changed: Int?) {
        looks[changed]?.up = -LOOK
        if (typing.window == null) return
        wrote(typing.front(windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.mapTo(HashSet()) { it.id }))
        plan()
    }

    private fun note(window: Int, now: Long = SystemClock.elapsedRealtime()) {
        val on = hand ?: return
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
        val typed = listening && wants.on(Doors.SCREEN_TYPED)
        ask(if (pages || typed) EVENTS else 0)
        watching = pages
        keeping = typed
        val on = hand ?: return
        val without = wants.withoutApps
        on.post {
            safely { if (pages) lens.objections.listed = wants.settings(Doors.SCREEN_PAGES).getStringArrayList(OBJECTING).orEmpty().toSet() else lens.objections.stop() }
            safely {
                wrote(typing.drop { it.app in without })
                if (!typed) wrote(typing.finish())
                if (!pages) {
                    leave()
                } else {
                    write(visits.drop(without))
                    // What is in front is looked at, also if nothing on it moves.
                    note(NONE)
                }
                plan()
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

    /** Switches itself off in Android, as a pause does. */
    fun quit() {
        if (current === this) current = null
        disableSelf()
    }

    /** Ends every visit and waits for that, a few seconds at most. What Aniki is about to erase isn't read again. */
    fun end() = onThread {
        wrote(typing.finish())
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
        keeping = false
        onThread {
            away()
            safely { lens.objections.stop() }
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
        safely { lens.objections.dark() }
        wrote(typing.finish())
        leave()
    }

    /** No window is read any more. */
    private fun leave() {
        write(visits.endAll(now()))
        synchronized(noted) { noted.clear() }
        waiting.clear()
        front = emptySet()
    }

    /** When the next reading is due, or null if nothing waits for one. */
    private fun reading(): Long? {
        val all = synchronized(noted) { noted.values.map { it.first to it.last } } + waiting.values.map { it.first to it.last }
        if (all.isEmpty()) return null
        return Turn.nextRead(all.minOf { it.first }, all.maxOf { it.second }, before, gap ?: Turn.STEPS.last())
    }

    private fun plan() {
        val on = hand ?: return
        on.removeCallbacks(turn)
        val next = listOfNotNull(reading(), visits.due(), typing.due(), lens.objections.due()).minOrNull() ?: return
        on.postDelayed(turn, maxOf(0, next - SystemClock.elapsedRealtime()))
    }

    private fun run() {
        // Nothing is read during a pause. What is open is closed by the one who paused.
        if (lens.pause.marked) return
        val now = SystemClock.elapsedRealtime()
        safely { lens.objections.tick(now) }
        if (typing.due().let { it != null && now >= it }) wrote(typing.tick(now()))
        val read = reading().let { it != null && now >= it }
        if (read || visits.due().let { it != null && now >= it }) {
            try {
                look(read)
            } catch (e: RuntimeException) {
                // Without this, changes would stay noted and nobody would ever be told of new ones.
                synchronized(noted) { noted.clear() }
                waiting.clear()
                hand?.postDelayed(turn, Turn.STEPS.last())
                return
            }
        }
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
        if (!wants.on(Doors.SCREEN_PAGES)) return leave()
        // With the screen off or locked, nothing at all is read.
        if (!awake()) return away()
        val at = now()
        safely { fronted(at) }
        // Applications alone: never a keyboard, a status bar, a notification, a divider or a picture in a picture.
        val apps = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !it.isInPictureInPictureMode }.associateBy { it.id }
        if (read) {
            synchronized(noted) {
                for ((window, changes) in noted) waiting.getOrPut(window) { changes }.last = changes.last
                noted.clear()
            }
            before = at.up
        }
        write(visits.front(apps.keys, at))
        wrote(typing.front(apps.keys))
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
        val read = Walk(memory, window.id).lines(root, window.title)
        looked(window.id, app, read, at)
        safely { judge(app, read, at) }
        // Without a gap the day's work is spent: the title and the address, and no line.
        val kept = if (gap != null) read else Read(emptyList(), read.title, read.address, read.fields, read.pad, read.whole, read.buttons, read.letters, read.named, read.refused)
        write(visits.read(window.id, app, kept, at, if (read.named) window.title?.toString() else null))
    }

    private fun write(notes: List<Note>) = put(lens.pages, notes)

    /** The same for what was typed. */
    private fun wrote(notes: List<Note>) = put(lens.typed, notes)

    private fun put(tally: Tally, notes: List<Note>) {
        for (note in notes) {
            when (note) {
                is Open -> tally.open(note.key, note.entries)
                is Done -> tally.finish(note.key, note.entries)
                is Drop -> tally.drop(note.key)
            }
        }
    }

    private fun state(what: String, vararg more: Pair<String, Any?>) {
        val now = System.currentTimeMillis()
        lens.state.heard(listOf(Entry.json("screen.reader", now, zone(now), "what" to what, *more)), now)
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
        /** The setting that comes with Aniki's order: its list of objecting apps. */
        private const val OBJECTING = "objecting"
        private const val MANY = 1_000

        /** How long a look at a window counts for what is typed into it. */
        private const val LOOK = 5_000L
        private const val PATIENCE = 3_000L

        private fun zone(t: Long): Int = TimeZone.getDefault().getOffset(t) / 60_000
    }
}
