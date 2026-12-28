package app.aniki.reader

import app.aniki.core.Enc
import app.aniki.core.Entry
import app.aniki.core.FULL
import app.aniki.core.Json
import app.aniki.core.Sheet
import app.aniki.core.tidy

/*
 * Visits, without Android: times come in from outside. A visit is the time that one window of one app is in front.
 */

/** A moment by two clocks: [up] never jumps and measures how long, [wall] says when. */
class At(val up: Long, val wall: Long)

/** What is to be done with the box. [key] names a visit: app and begin. */
sealed class Note(val key: String)

/** The visit goes on. This is its form so far, in place of the one before. */
class Open(key: String, val entries: List<Entry>) : Note(key)

/** The visit is over. No entries: there was nothing worth keeping. */
class Done(key: String, val entries: List<Entry>) : Note(key)

/** Nothing of the visit is kept. */
class Drop(key: String) : Note(key)

/** One visit that is open. */
class Visit internal constructor(val window: Int, val app: String, val begin: Long, internal val up: Long) {
    internal val sheet = Sheet()
    internal var last = up
    internal var gone: Long? = null
    internal var written = up
    internal var changed = true

    /** The window's own title, which ends the visit when it changes. A heading in its place never does. */
    internal var windowTitle: String? = null
    var title: String? = null
        internal set
    var address: String? = null
        internal set
    var whole = true
        internal set
    var readings = 0
        internal set
    var taps = 0
    var longTaps = 0
    var scrolls = 0
    internal var pad = false
    internal var scrollAt: Long? = null

    val key get() = "$app|$begin"
}

/** The open visits, by window. [zone]: minutes east of UTC at a time. */
class Visits(private val zone: (Long) -> Int) {
    private val open = LinkedHashMap<Int, Visit>()
    private var begun = Long.MIN_VALUE

    /** The windows that were rolled over by the last [front]: they are still there and want reading again. */
    var rolled: Set<Int> = emptySet()
        private set

    operator fun get(window: Int): Visit? = open[window]

    /**
     * [window], of [app], is in front and was read. [name] is the window's own title as it stands there. It is compared and
     * never kept, because what is taken out of the cleaned one may change with the lines around it.
     */
    fun read(window: Int, app: String, read: Read, at: At, name: String? = read.title.takeIf { read.named }): List<Note> {
        val notes = mutableListOf<Note>()
        var visit = open[window]
        if (visit != null && (visit.app != app || over(visit, at) || another(visit, read, name))) {
            notes += end(visit, at)
            visit = null
        }
        // Two windows may begin in the same millisecond, and their keys must differ.
        val now = visit ?: Visit(window, app, maxOf(at.wall, begun + 1), at.up).also {
            begun = it.begin
            open[window] = it
        }
        now.gone = null
        now.last = at.up
        now.readings++
        now.pad = read.pad
        if (read.named && read.title != null) {
            if (now.title != read.title) now.changed = true
            now.title = read.title
        } else if (now.title == null && read.title != null) {
            now.title = read.title
            now.changed = true
        }
        if (read.address != null && now.address == null) {
            now.address = read.address
            now.changed = true
        }
        if (!read.whole && now.whole) {
            now.whole = false
            now.changed = true
        }
        if (name != null) now.windowTitle = name
        val had = now.sheet.lines.isNotEmpty()
        if (now.sheet.see(read.lines, ((at.up - now.up) / 1000).toInt()) > 0) now.changed = true
        // A full sheet ends the visit. The next one stands by itself, so it takes all of this reading.
        if (had && read.lines.any { left(now.sheet, it) }) {
            notes += end(now, at)
            notes += read(window, app, read, at, name)
        }
        return notes
    }

    private fun left(sheet: Sheet, text: String): Boolean {
        val line = tidy(text)
        return line.isNotEmpty() && line !in sheet.known && sheet.letters + line.length > FULL
    }

    private fun another(visit: Visit, read: Read, name: String?) =
        name != null && visit.windowTitle != null && name != visit.windowTitle ||
            read.address != null && visit.address != null && read.address != visit.address

    private fun over(visit: Visit, at: At) = visit.gone.let { it != null && at.up - it > BREAK } || at.up - visit.up >= MOST

    /**
     * [windows] are those in front now. Ends the visits that are over, and writes down those that have gone on for a
     * minute since they were last written and have changed.
     */
    fun front(windows: Set<Int>, at: At): List<Note> {
        val notes = mutableListOf<Note>()
        val again = HashSet<Int>()
        for (visit in open.values.toList()) {
            val there = visit.window in windows
            if (there && !over(visit, at)) {
                visit.gone = null
                visit.last = at.up
            } else if (!there && visit.gone == null) {
                visit.gone = at.up
                visit.last = at.up
            }
            if (over(visit, at)) {
                if (there) again += visit.window
                notes += end(visit, at)
            } else if (visit.changed && at.up - visit.written >= MINUTE) {
                visit.written = at.up
                visit.changed = false
                notes += Open(visit.key, entries(visit))
            }
        }
        rolled = again
        return notes
    }

    /** When [front] has something to do by the time alone, or null. */
    fun due(): Long? = open.values.minOfOrNull { visit ->
        minOf(
            visit.up + MOST,
            visit.gone?.let { it + BREAK + 1 } ?: Long.MAX_VALUE,
            if (visit.changed) visit.written + MINUTE else Long.MAX_VALUE,
        )
    }

    private fun end(visit: Visit, at: At): Note {
        if (visit.gone == null) visit.last = at.up
        visit.last = minOf(visit.last, visit.up + MOST)
        open.remove(visit.window)
        return Done(visit.key, entries(visit))
    }

    fun endAll(at: At): List<Note> = open.values.toList().map { end(it, at) }

    /**
     * [window] now belongs to [app], which isn't read. What it showed before ends. If that was [app] itself and the owner
     * has left it out, nothing of it is kept.
     */
    fun refuse(window: Int, app: String, leftOut: Boolean, at: At): List<Note> {
        val visit = open[window] ?: return emptyList()
        if (!leftOut || visit.app != app) return listOf(end(visit, at))
        open.remove(window)
        return listOf(Drop(visit.key))
    }

    /** Every visit to one of [apps] goes, and nothing of it is kept. */
    fun drop(apps: Set<String>): List<Note> = open.values.filter { it.app in apps }.map {
        open.remove(it.window)
        Drop(it.key)
    }

    fun tap(window: Int, long: Boolean) {
        val visit = open[window] ?: return
        if (visit.pad) return
        if (long) visit.longTaps++ else visit.taps++
        visit.changed = true
    }

    fun scroll(window: Int, up: Long) {
        val visit = open[window] ?: return
        val before = visit.scrollAt
        visit.scrollAt = up
        if (before != null && up - before <= SWIPE) return
        visit.scrolls++
        visit.changed = true
    }

    /** The two entries of a visit, or one without a line, or none for one without a line that hardly was there. */
    private fun entries(visit: Visit): List<Entry> {
        val lines = visit.sheet.lines
        if (lines.isEmpty() && visit.last - visit.up < SHORT) return emptyList()
        val t1 = visit.begin + (visit.last - visit.up)
        val zone = zone(visit.begin)
        val pages = Json.obj(
            "app" to visit.app, "title" to visit.title, "address" to visit.address, "lines" to lines.size, "letters" to visit.sheet.letters,
            "whole" to visit.whole, "readings" to visit.readings, "taps" to visit.taps, "long_taps" to visit.longTaps, "scrolls" to visit.scrolls,
        )
        val out = mutableListOf(Entry("screen.pages", visit.begin, t1, zone, 1, Enc.JSON, pages.toByteArray(Charsets.UTF_8), visit.key))
        if (lines.isNotEmpty()) {
            val text = Json.obj("app" to visit.app, "of" to visit.begin, "lines" to lines.map { listOf(it.first, it.second) })
            out += Entry.packed("screen.text", visit.begin, t1, zone, 1, text, visit.key)
        }
        return out
    }

    private companion object {
        const val BREAK = 5_000L
        const val MINUTE = 60_000L
        const val MOST = 30 * MINUTE
        const val SHORT = 2_000L
        const val SWIPE = 500L
    }
}
