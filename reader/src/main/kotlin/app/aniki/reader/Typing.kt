package app.aniki.reader

import app.aniki.core.Enc
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Redact
import app.aniki.core.Secrets

/*
 * What is typed, without Android: times come in from outside. Only a field that has passed as not secret comes here.
 */

/** A field, as far as it can be told apart from others. Two are one if they are the same [node] of the same window. */
class Spot(val window: Int, val app: String, val node: Any, val id: String?, val unique: String?) {
    override fun equals(other: Any?) = other is Spot && other.window == window && other.app == app && other.node == node
    override fun hashCode() = 31 * window + node.hashCode()
}

/**
 * One announcement that the text of a field changed. [ms] is the time of the announcement by a clock that never jumps.
 * [text] is what stands in the field now, null if nothing does, and [before] what stood there before, both **not
 * cleaned**. [added] and [removed] are letters. [speaks]: the field or what is around it speaks clearly of a secret.
 * [bar]: the address bar of a browser.
 */
class Keystroke(
    val spot: Spot,
    val at: At,
    val ms: Long,
    val text: String?,
    val before: String?,
    val added: Int,
    val removed: Int,
    val focused: Boolean,
    val hint: String?,
    val label: String?,
    var title: String?,
    var speaks: Boolean,
    val bar: Boolean,
)

/**
 * The text that is being typed, and when its letters came and went. There is one at a time: another field or window
 * finishes it. [zone]: minutes east of UTC at a time. [visit]: the begin of the visit that is open in a window, if one is.
 */
class Typing(private val zone: (Long) -> Int, private val visit: (window: Int, app: String) -> Long?) {
    /** Times since [ms], letters that came and letters that went. */
    private class Stretch(val wall: Long, val ms: Long) {
        val changes = mutableListOf<List<Long>>()
    }

    private class Text(val spot: Spot, val begin: Long, up: Long, var of: Long?, val bar: Boolean) {
        var text: String? = null
        var hint: String? = null
        var label: String? = null
        var title: String? = null
        var speaks = false
        var last = up
        var written = up
        var changed = true
        val stretches = mutableListOf<Stretch>()

        val key get() = "${spot.app}|$of|$begin"
    }

    private var open: Text? = null

    /** The last text that was kept of each field in each visit, so that it isn't kept twice. */
    private val kept = LinkedHashMap<Pair<Spot, Long>, String>()

    val window: Int? get() = open?.spot?.window

    fun changed(key: Keystroke): List<Note> {
        val notes = mutableListOf<Note>()
        // Another field comes with the owner in it. What an app writes into another one says nothing.
        open?.let { if (key.at.up - it.last >= IDLE || it.spot != key.spot && key.focused) notes += finish() }
        val now = open?.takeIf { it.spot == key.spot }
        val before = key.before?.takeIf { it.isNotEmpty() }
        // Emptied at once: sent, as a rule. What stood there just before is the text. Not every app says what stood there.
        val emptied = key.added == 0 && key.removed >= 2 && if (before != null) key.removed >= before.length else key.text == null
        if (emptied) {
            if (now != null) {
                note(now, key)
                now.text = if (now.bar) now.text ?: before else before ?: now.text
                notes += finish()
            }
            return notes
        }
        // A field without the focus is filled by the app, and so is one that has just lost it.
        if (!key.focused) return if (now != null) notes + finish() else notes
        if (key.added == 0 && key.removed == 0) return notes
        // A browser writes addresses into its bar by itself. More than one letter at once of an address isn't typing.
        if (key.bar && key.added > 1 && key.text != null && address(key.text)) return notes
        val text = now ?: Text(key.spot, key.at.wall, key.at.up, visit(key.spot.window, key.spot.app), key.bar).also { open = it }
        note(text, key)
        // Nothing stands there although letters came: it was emptied before it could be asked, and that is said next.
        if (key.text != null || key.added == 0) text.text = key.text
        return notes
    }

    private fun note(text: Text, key: Keystroke) {
        var stretch = text.stretches.lastOrNull()
        if (stretch == null || key.ms - stretch.ms >= IDLE) {
            stretch = Stretch(key.at.wall, key.ms)
            text.stretches.add(stretch)
        }
        stretch.changes.add(listOf(maxOf(0, key.ms - stretch.ms), key.added.toLong(), key.removed.toLong()))
        key.hint?.let { text.hint = it }
        key.label?.let { text.label = it }
        key.title?.let { text.title = it }
        text.speaks = text.speaks || key.speaks
        text.last = key.at.up
        text.changed = true
    }

    /** What is around the field of [window] speaks of a secret. */
    fun speaks(window: Int) {
        open?.let { if (it.spot.window == window) it.speaks = true }
    }

    /** When [tick] has something to do, or null. */
    fun due(): Long? = open?.let { minOf(it.last + IDLE, if (it.changed) it.written + MINUTE else Long.MAX_VALUE) }

    /** Finishes what has not changed for long, and writes down once a minute what has. */
    fun tick(at: At): List<Note> {
        val text = open ?: return emptyList()
        if (at.up - text.last >= IDLE) return finish()
        if (!text.changed || at.up - text.written < MINUTE) return emptyList()
        text.written = at.up
        text.changed = false
        val entries = entries(text, over = false)
        return listOf(if (entries == null) Drop(text.key) else Open(text.key, entries))
    }

    /** The windows that are in front now. */
    fun front(windows: Set<Int>): List<Note> = if (open?.spot?.window in windows) emptyList() else finish()

    fun finish(): List<Note> {
        val text = open ?: return emptyList()
        open = null
        val entries = entries(text, over = true)
        return listOf(if (entries == null) Drop(text.key) else Done(text.key, entries))
    }

    /** Nothing of the open text is kept, if it is one that [which] names. */
    fun drop(which: (Spot) -> Boolean): List<Note> {
        val text = open?.takeIf { which(it.spot) } ?: return emptyList()
        open = null
        resolve(text)
        return listOf(Drop(text.key))
    }

    private fun resolve(text: Text): Long = text.of ?: (visit(text.spot.window, text.spot.app) ?: text.begin).also { text.of = it }

    /** The entries of a text as it stands. Null: it is a secret, and not even its times are kept. */
    private fun entries(text: Text, over: Boolean): List<Entry>? {
        val of = resolve(text)
        val app = text.spot.app
        val out = mutableListOf<Entry>()
        val raw = text.text?.trim()
        if (!raw.isNullOrEmpty()) {
            if (text.bar && Secrets.passwordPage(raw)) return null
            if (text.speaks && code(raw)) return null
            if (raw.codePointCount(0, raw.length) >= 2) {
                val clean = clean(text, raw)
                // A card that isn't typed to its end isn't known as one.
                if (digits(clean) >= HALF_A_CARD) return null
                val field = text.spot to of
                if (clean.isNotBlank() && kept[field] != clean) {
                    if (over) {
                        if (kept.size >= MANY) kept.clear()
                        kept[field] = clean
                    }
                    val end = text.stretches.last().let { it.wall + it.changes.last()[0] }
                    val json = Json.obj("app" to app, "of" to of, "text" to clean, "into" to into(text, raw))
                    out += Entry("screen.typed", text.begin, maxOf(text.begin, end), zone(text.begin), 1, Enc.JSON, json.toByteArray(Charsets.UTF_8), text.key)
                }
            }
        }
        for ((i, stretch) in text.stretches.withIndex()) {
            val json = Json.obj("app" to app, "changes" to stretch.changes)
            out += Entry.packed("screen.keys", stretch.wall, stretch.wall + stretch.changes.last()[0], zone(stretch.wall), stretch.changes.size, json, "${text.key}|$i")
        }
        return out
    }

    private fun clean(text: Text, raw: String): String {
        if (text.bar && address(raw)) return Redact.address(raw)
        // Judged together with what stands around the field, then line by line, so that a label and its value are seen.
        val message = Redact.clean(listOf(text.hint, text.label, text.title, raw)).last()!!
        return Redact.page(message.split('\n')).joinToString("\n").trim()
    }

    private fun into(text: Text, raw: String): String? {
        // Some apps put what was typed into the hint as well.
        val hint = text.hint?.takeUnless { it == raw || raw.length >= 4 && raw in it || it.length >= 4 && it in raw } ?: return null
        return Redact.clean(hint).take(INTO).ifBlank { null }
    }

    private companion object {
        const val IDLE = 5 * 60_000L
        const val MINUTE = 60_000L
        const val INTO = 100
        const val MANY = 100
        const val HALF_A_CARD = 12

        fun address(text: String): Boolean = "://" in text || '.' in text && text.none { it.isWhitespace() }

        /** Whether this could be the code or password that the words around it ask for. */
        fun code(text: String): Boolean {
            val joined = text.filterNot { it.isWhitespace() || it == '-' }
            if (joined.length !in 4..10 || joined.none { it.isDigit() }) return false
            return joined.all { it.isDigit() } || text.none { it.isWhitespace() }
        }

        /** The digits of a text that holds nothing but digits, spaces and dashes. */
        fun digits(text: String): Int = if (text.all { it.isDigit() || it.isWhitespace() || it == '-' }) text.count { it.isDigit() } else 0
    }
}
