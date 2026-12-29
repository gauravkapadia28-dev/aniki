package app.aniki.reader

import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import app.aniki.core.FULL
import app.aniki.core.Field
import app.aniki.core.LONGEST
import app.aniki.core.Memory
import app.aniki.core.Redact
import app.aniki.core.Secrets

/**
 * What one reading of a window gave. [lines], [title] and [address] are cleaned. [fields] are **not**: see [Input].
 * [whole]: nothing was cut off or failed. [buttons]: the pieces that can be clicked. [letters]: how much text stood
 * in the window, before anything was taken out. [named]: [title] is the window's own, not a heading inside it.
 * [refused]: it is a page that isn't read.
 */
class Read(
    val lines: List<String>,
    val title: String?,
    val address: String?,
    val fields: List<Input>,
    val pad: Boolean,
    val whole: Boolean,
    val buttons: Int,
    val letters: Int,
    val named: Boolean = false,
    val refused: Boolean = false,
)

/**
 * A place that can be typed into and isn't secret. [text] is **not cleaned**: it goes through `Redact.clean` before
 * it is kept anywhere, and is never logged. It is null when only a hint stands there. [key] tells the field from the
 * others of its window. The hint and the label of [field] are cleaned.
 */
class Input(val field: Field, val text: String?, val key: String, val focused: Boolean)

/** What was asked of the field that an announcement came from. [hint] and [label] are **not cleaned**. */
class Judged(
    val secret: Boolean,
    val editable: Boolean,
    val visible: Boolean,
    val focused: Boolean,
    val id: String?,
    val unique: String?,
    val hint: String?,
    val label: String?,
    val bar: Boolean,
)

/**
 * Reads one window of one app, from top to bottom. [memory] is kept by the caller from reading to reading. The caller
 * has checked that the app may be read (`Secrets.app`).
 *
 * Of each piece, first what tells whether it is secret is asked for. Its text is asked for only once it has passed,
 * and once everything inside it has passed too.
 */
class Walk(private val memory: Memory, private val window: Int, private val clock: () -> Long = SystemClock::elapsedRealtime) {
    fun lines(root: AccessibilityNodeInfo?, windowTitle: CharSequence?): Read = Reading().read(root, windowTitle)

    /**
     * Judges one field by itself, as it was handed over with an announcement: its own signs, what [memory] holds of it,
     * what it stands in and what stands in it. Its text is not asked for. Null: it can't be told, so nothing is kept.
     */
    fun judge(node: AccessibilityNodeInfo): Judged? = attempt {
        val id = node.viewIdResourceName
        val editable = node.isEditable || node.className?.toString() == EDIT_TEXT
        val hint = cut(node.hintText)
        val label = label(node)
        val field = Field(node.isPassword, node.inputType, id, hint, label, node.maxTextLength, editable)
        val unique = if (Build.VERSION.SDK_INT >= 33) node.uniqueId else null
        var secret = memory.source(window, field, unique)
        // The box around a field is often named, and not the field in it.
        var around = if (secret) null else node.parent
        var levels = 0
        while (!secret && around != null && levels++ < AROUND) {
            secret = Secrets.secret(plain(around))
            around = around.parent
        }
        // A field whose label stands inside it.
        if (!secret) {
            for (i in 0 until minOf(node.childCount, INSIDE)) {
                val child = node.getChild(i) ?: continue
                secret = Secrets.secret(plain(child))
                if (!secret) {
                    val words = cut(child.text) ?: cut(child.contentDescription)
                    secret = words != null && words.length <= LABEL && Secrets.secret(Field(false, field.input, id, words, label, field.longest, true))
                }
                if (secret) break
            }
        }
        if (secret) memory.mark(window, id, unique)
        Judged(secret, editable, node.isVisibleToUser, node.isFocused, id, unique, hint, label, isAddress(id))
    }

    /** What stands in the field that has passed [judge], or null if nothing or only its hint does. */
    fun text(node: AccessibilityNodeInfo): String? {
        if (node.isShowingHintText) return null
        val text = cut(node.text) ?: return null
        return text.takeUnless { it == cut(node.hintText) }
    }

    private fun plain(node: AccessibilityNodeInfo) = Field(node.isPassword, node.inputType, node.viewIdResourceName, null, null, -1, false)

    private fun label(node: AccessibilityNodeInfo): String? {
        val label = node.labeledBy ?: return null
        if (label.isEditable || Secrets.secret(Field(label.isPassword, label.inputType, label.viewIdResourceName, null, null, -1, false))) return null
        return cut(label.text) ?: cut(label.contentDescription)
    }

    /** What was asked of a piece to judge it. */
    private class Facts(val field: Field, val unique: String?, val place: Int, val visible: Boolean, val focused: Boolean, val secret: Boolean)

    /** A piece whose children are being read. */
    private class Frame(val node: AccessibilityNodeInfo, val facts: Facts, val address: Boolean, val clickable: Boolean, val depth: Int, val slot: Int) {
        var children = 0
        var next = 0

        /** Something inside gave text of its own. */
        var brought = false
        var secret = false

        /** Not all that is inside was seen, so a secret may be in the part that wasn't. */
        var unseen = false

        /** What the direct children say, for a button without words of its own. */
        val below = mutableListOf<String>()

        /** Short words inside a field, which may be its label. */
        val names = mutableListOf<String>()
    }

    private inner class Reading {
        private val began = clock()
        private val stack = ArrayList<Frame>()
        private val slots = ArrayList<String?>()
        private val fields = mutableListOf<Input>()
        private val places = HashMap<String, Int>()
        private val others = HashMap<String, Int>()
        private val pad = mutableListOf<String>()
        private var heading = -1
        private var address: String? = null
        private var addressSeen = false
        private var passwords = false
        private var pieces = 0
        private var buttons = 0
        private var letters = 0
        private var whole = true

        /** How many of the pieces on the stack can be typed into. */
        private var typing = 0

        fun read(root: AccessibilityNodeInfo?, windowTitle: CharSequence?): Read {
            if (root != null) {
                enter(root, 0)
                while (stack.isNotEmpty() && !passwords) {
                    val frame = stack.last()
                    if (frame.next >= frame.children) leave() else step(frame)
                }
                if (!passwords && !addressSeen) seek(root)
            }
            if (passwords) return Read(emptyList(), null, null, emptyList(), false, whole, 0, 0, refused = true)
            return result(windowTitle)
        }

        private fun step(frame: Frame) {
            if (pieces >= PIECES || clock() - began > MS) return cut()
            if (frame.depth + 1 >= LEVELS) {
                whole = false
                frame.unseen = true
                frame.next = frame.children
                return
            }
            val i = frame.next++
            val child = attempt { frame.node.getChild(i) }
            if (child == null) {
                pieces++
                whole = false
                frame.unseen = true
            } else {
                enter(child, frame.depth + 1)
            }
        }

        /** Gives up. What is still open has not been seen to its end. */
        private fun cut() {
            whole = false
            stack.forEach {
                it.unseen = true
                it.next = it.children
            }
            while (stack.isNotEmpty()) leave()
        }

        private fun enter(node: AccessibilityNodeInfo, depth: Int) {
            pieces++
            val parent = stack.lastOrNull()
            val facts = attempt { facts(node) }
            if (facts == null) {
                whole = false
                parent?.unseen = true
                return
            }
            val clickable = facts.visible && attempt { node.isClickable } == true
            if (clickable) buttons++
            if (facts.secret) {
                parent?.secret = true
                return
            }
            if (!facts.visible) return
            val frame = Frame(node, facts, isAddress(facts.field.id), clickable, depth, slots.size)
            val children = attempt { node.childCount }
            if (children == null) {
                whole = false
                frame.unseen = true
            }
            frame.children = children ?: 0
            slots.add(null)
            stack.add(frame)
            if (facts.field.editable) typing++
        }

        private fun facts(node: AccessibilityNodeInfo): Facts {
            val password = node.isPassword
            val input = node.inputType
            val id = node.viewIdResourceName
            val editable = node.isEditable || node.className?.toString() == EDIT_TEXT
            val field: Field
            var unique: String? = null
            var focused = false
            val place: Int
            if (editable) {
                field = Field(password, input, id, cut(node.hintText), label(node), node.maxTextLength, true)
                if (Build.VERSION.SDK_INT >= 33) unique = node.uniqueId
                focused = node.isFocused
                place = places.merge(id.orEmpty(), 1, Int::plus)!! - 1
            } else {
                field = Field(password, input, id, null, null, -1, false)
                if (Build.VERSION.SDK_INT >= 33) unique = node.uniqueId
                // Below zero, so that what is only shown never shifts or takes the place of a field.
                place = -others.merge(id.orEmpty(), 1, Int::plus)!!
            }
            return Facts(field, unique, place, node.isVisibleToUser, focused, memory.secret(window, field, unique, place))
        }

        private fun leave() {
            val frame = stack.removeAt(stack.lastIndex)
            val field = frame.facts.field
            if (field.editable) typing--
            val inside = typing > 0
            // A field whose label stands inside it.
            if (field.editable && frame.names.any { named(frame.facts, it) }) frame.secret = true
            var said: String? = null
            var gave = false
            if (!frame.secret && !frame.unseen) {
                val done = attempt {
                    when {
                        field.editable -> {
                            if (!inside) typed(frame)
                            gave = true
                        }
                        frame.address -> {
                            address(frame.node)
                            gave = true
                        }
                        else -> {
                            val text = cut(frame.node.text)
                            val own = text ?: if (!frame.brought || frame.clickable) cut(frame.node.contentDescription) else null
                            said = own
                            if (inside) {
                                name(own)
                            } else if (own != null && (text != null || !frame.brought)) {
                                line(frame.slot, own)
                                gave = true
                            }
                        }
                    }
                }
                if (done == null) whole = false
            }
            if (frame.clickable && !frame.secret && !frame.unseen && !field.editable) {
                pad.addAll(said?.let(::listOf) ?: frame.below)
            }
            if (!inside && attempt { frame.node.isHeading } == true && heading < 0) {
                heading = (frame.slot until slots.size).firstOrNull { slots[it] != null } ?: -1
            }
            val parent = stack.lastOrNull() ?: return
            parent.secret = parent.secret || frame.secret
            parent.unseen = parent.unseen || frame.unseen
            parent.brought = parent.brought || frame.brought || gave || frame.secret || field.editable || frame.address
            said?.let { parent.below.add(it) }
        }

        private fun named(facts: Facts, words: String): Boolean {
            val field = facts.field
            return memory.secret(window, Field(false, field.input, field.id, words, field.label, field.longest, true), facts.unique, facts.place)
        }

        /** Notes what may be the label of the field that this piece is in. */
        private fun name(words: String?) {
            if (words == null || words.length > LABEL) return
            stack.lastOrNull { it.facts.field.editable }?.names?.add(words)
        }

        private fun line(slot: Int, text: String) {
            if (letters + text.length > FULL) {
                whole = false
                return
            }
            letters += text.length
            slots[slot] = text
        }

        private fun typed(frame: Frame) {
            val node = frame.node
            val facts = frame.facts
            val field = facts.field
            val text = if (node.isShowingHintText) null else cut(node.text)
            if (frame.address) {
                addressSeen = true
                if (text != null && Secrets.passwordPage(text)) passwords = true
                if (!facts.focused) {
                    if (address == null) address = text
                    return
                }
            }
            // Some apps put what was typed into the hint as well.
            val hint = field.hint?.takeUnless { text != null && (it == text || text.length >= 4 && text in it) }
            val clean = Field(false, field.input, field.id, hint?.let(Redact::clean), field.label?.let(Redact::clean), field.longest, true)
            fields.add(Input(clean, text, facts.unique ?: "${field.id.orEmpty()}\n${facts.place}", facts.focused))
        }

        private fun address(node: AccessibilityNodeInfo) {
            addressSeen = true
            if (node.isShowingHintText) return
            val text = cut(node.text) ?: return
            if (Secrets.passwordPage(text)) passwords = true
            if (address == null) address = text
        }

        /**
         * The address bar of a browser may be out of sight, or further down than the reading came. It is looked up by
         * its name, so that a page of passwords is known all the same.
         */
        private fun seek(root: AccessibilityNodeInfo) {
            attempt {
                val app = root.packageName ?: return@attempt
                for (name in ADDRESS_BARS) {
                    for (node in root.findAccessibilityNodeInfosByViewId("$app:id/$name").orEmpty()) {
                        val field = Field(node.isPassword, node.inputType, node.viewIdResourceName, null, null, -1, false)
                        if (Secrets.secret(field) || node.isShowingHintText) continue
                        val text = cut(node.text) ?: continue
                        if (Secrets.passwordPage(text)) passwords = true
                        if (node.isVisibleToUser && !node.isFocused && address == null) address = text
                    }
                }
            }
        }

        private fun result(windowTitle: CharSequence?): Read {
            val numbers = Secrets.pad(pad)
            val own = attempt { cut(windowTitle) }
            val shown = slots.indices.filter { slots[it] != null }
            // A text of several lines is judged line by line, so that a label and its value are seen as two.
            val parts = (listOf(own) + shown.map { slots[it] }).map { text -> text?.split(BREAKS)?.filter { it.isNotBlank() }.orEmpty() }
            val cleaned = Redact.page(parts.flatten()).iterator()
            val joined = parts.map { piece -> List(piece.size) { cleaned.next() }.joinToString(" ") { it.trim() } }
            fun short(raw: String) = numbers && Secrets.besidePad(listOf(raw)).isEmpty()
            val lines = shown.indices.filterNot { short(slots[shown[it]]!!) }.map { joined[it + 1] }
            var title = joined[0].takeIf { own != null }
            if (title == null) {
                val at = shown.indexOf(heading)
                if (at >= 0) title = joined[at + 1].takeUnless { short(slots[heading]!!) && it.any(Char::isDigit) }
            }
            return Read(
                lines, title?.let { head(it, TITLE) }?.ifBlank { null }, address?.let(Redact::address)?.ifBlank { null },
                if (numbers) emptyList() else fields, numbers, whole, buttons, letters, own != null,
            )
        }
    }

    private companion object {
        const val PIECES = 1500
        const val LEVELS = 60
        const val MS = 150L
        const val TITLE = 200
        const val LABEL = 40
        const val AROUND = 6
        const val INSIDE = 5
        const val EDIT_TEXT = "android.widget.EditText"
        val ADDRESS_BARS = listOf("url_bar", "location_bar_edit_text", "mozac_browser_toolbar_url_view", "address_bar", "omnibarTextInput")
        val BREAKS = Regex("[\\r\\n\\u2028\\u2029]+")

        /** A piece of another app may be gone or broken at any call. */
        inline fun <T> attempt(call: () -> T): T? = try {
            call()
        } catch (e: RuntimeException) {
            null
        }

        fun isAddress(id: String?): Boolean = id != null && ADDRESS_BARS.any { id == it || id.endsWith(":id/$it") }

        fun head(text: String, most: Int): String =
            if (text.length <= most) text else text.substring(0, if (text[most - 1].isHighSurrogate()) most - 1 else most)

        /**
         * At most [LONGEST] letters. Where it is cut, the last word goes, and the digits before it, because half a card
         * number would not be known as one.
         */
        fun cut(text: CharSequence?): String? {
            if (text.isNullOrEmpty()) return null
            val kept = if (text.length <= LONGEST) {
                text.toString()
            } else {
                val start = head(text.subSequence(0, LONGEST).toString(), LONGEST)
                start.dropLastWhile { !it.isWhitespace() }.dropLastWhile { it.isWhitespace() || it.isDigit() || it in "-‐‑‒–—" }
            }
            return kept.ifBlank { null }
        }
    }
}
