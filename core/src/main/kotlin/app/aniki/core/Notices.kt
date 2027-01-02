package app.aniki.core

/** A notification as an app shows it, before anything of it is kept. */
class Posted(
    /** Android's own name for it. It stays the same while the app changes what it says. */
    val id: String,
    val app: String,
    val at: Long,
    /** What the app says it is: `msg`, `call`, `email`, `event` and so on. */
    val kind: String? = null,
    val channel: String? = null,
    val title: String? = null,
    val text: String? = null,
    /** The messages of a conversation, if the app shows them one by one. */
    val lines: List<Line> = emptyList(),
    /** The name of a conversation among several people. */
    val chat: String? = null,
    /** It stays until the app takes it away, like a timer or a player. */
    val lasting: Boolean = false,
    /** It has a bar that moves. */
    val moving: Boolean = false,
    /** It only stands for others that are shown as well. */
    val stands: Boolean = false,
    /** Whether it may make a sound or come up over other apps. */
    val loud: Boolean? = null,
) {
    /** One message. [who] is null for the owner's own. */
    data class Line(val who: String?, val text: String?, val at: Long)
}

/**
 * Turns notifications into entries: one that says who wrote through which app and when, and one with the words, so that
 * the words can be erased by themselves. Secrets are taken out here, before anything is stored.
 *
 * Apps show the same thing again and again. What says nothing new makes no entry.
 */
class Notices(private val same: (String, String) -> Boolean = { a, b -> a == b }, private val zone: (Long) -> Int) {
    private class Seen(val first: Long) {
        var said: List<String?> = emptyList()
        var kept: Long? = null
        var lines: Set<Posted.Line> = emptySet()
    }

    /** Android doesn't always say when one is gone, so the oldest are forgotten some time. */
    private val seen = object : LinkedHashMap<String, Seen>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Seen>?) = size > MANY
    }

    /** Apps, and people or conversations, that the owner has left out. Nothing about them is kept. */
    @Volatile var withoutApps: Set<String> = emptySet()
    var withoutPeople: Set<String> = emptySet()
        set(value) {
            field = value
            people = LeftOut(value, same)
        }
    @Volatile private var people = LeftOut(emptySet(), same)

    fun posted(p: Posted): List<Entry> {
        if (p.app in withoutApps || p.stands) return emptyList()
        if (p.chat in people || (personal(p) && p.title in people)) return emptyList()
        val before = seen[p.id]
        val now = before ?: Seen(p.at).also { seen[p.id] = it }
        val last = now.said
        now.said = listOf(p.title, p.text)
        if (p.lines.isNotEmpty()) {
            val new = p.lines.filter { it !in now.lines && it.who !in people }
            now.lines = p.lines.toSet()
            return new.flatMap { line -> entries(p, line.at, from = line.who, own = line.who == null, title = null, text = line.text) }
        }
        val again = before != null && now.said == last
        val soon = before != null && (p.lasting || p.moving) && p.title == last.firstOrNull() && now.kept?.let { p.at - it in 0 until PAUSE } == true
        if (again || soon) return emptyList()
        now.kept = p.at
        val from = p.title.takeIf { personal(p) }
        return entries(p, p.at, from, own = false, title = p.title.takeIf { from == null }, text = p.text)
    }

    /** It is gone, for the reason that has [reason] as its number with Android. Of one that was never kept, nothing is said. */
    fun removed(id: String, app: String, reason: Int, at: Long): List<Entry> {
        val was = seen.remove(id) ?: return emptyList()
        if (app in withoutApps) return emptyList()
        val json = Json.obj("id" to id, "app" to app, "how" to (HOW[reason] ?: "$reason"), "after_s" to ((at - was.first) / 1000).coerceAtLeast(0))
        return listOf(Entry.packed("phone.notices_gone", at, at, zone(at), 1, json, "$id@$at"))
    }

    private fun personal(p: Posted) = p.kind in PERSONAL

    private fun entries(p: Posted, at: Long, from: String?, own: Boolean, title: String?, text: String?): List<Entry> {
        val id = "${p.id}@$at"
        val (cleanTitle, cleanText, cleanFrom, cleanChat) = Redact.clean(listOf(title, text, from, p.chat))
        val who = Json.obj(
            "id" to id, "app" to p.app, "kind" to p.kind, "channel" to p.channel, "from" to cleanFrom, "own" to own.takeIf { it }, "chat" to cleanChat,
            "lasting" to p.lasting.takeIf { it }, "loud" to p.loud,
        )
        val words = if (cleanTitle.isNullOrBlank() && cleanText.isNullOrBlank()) null else Json.obj("of" to id, "title" to cleanTitle?.short(), "text" to cleanText?.short())
        return listOfNotNull(
            Entry.packed("phone.notices", at, at, zone(at), 1, who, id),
            words?.let { Entry.packed("phone.notice_words", at, at, zone(at), 1, it, id) },
        )
    }

    private companion object {
        /** Kinds whose title is a person. */
        val PERSONAL = setOf("msg", "call", "missed_call", "email", "social", "voicemail")

        /** Android's numbers for how a notification went away. */
        val HOW = mapOf(1 to "opened", 2 to "dismissed", 3 to "cleared", 8 to "app", 9 to "app", 12 to "group", 18 to "snoozed", 19 to "timeout")

        /** What stays on the screen and changes all the time is kept once in this while. */
        const val PAUSE = 5 * 60_000L
        const val MANY = 500
    }
}

/** The words of one message are cut here. Nobody writes that much; some apps do. */
internal fun String.short(): String = if (length > 4_000) take(4_000) + "…" else this

/** A text message as the phone keeps it. */
class Texted(val id: Long, val at: Long, val out: Boolean, val number: String?, val text: String?, val line: String? = null)

object TextMessages {
    /** One entry that says with whom and when, and one with the words. */
    fun entries(m: Texted, zone: Int): List<Entry> {
        val id = "${m.id}@${m.at}"
        val words = m.text?.let(Redact::clean)?.short()
        return listOfNotNull(
            Entry.packed("phone.texts", m.at, m.at, zone, 1, Json.obj("way" to if (m.out) "out" else "in", "number" to m.number, "line" to m.line, "length" to m.text?.length), id),
            words?.takeIf { it.isNotBlank() }?.let { Entry.packed("phone.text_words", m.at, m.at, zone, 1, Json.obj("of" to id, "text" to it), id) },
        )
    }
}

/** What a player says of itself at one moment. [elsewhere] is whether it plays on another device, or null if nobody knows. */
class Playing(
    val app: String, val state: String, val title: String? = null, val by: String? = null, val album: String? = null, val lengthMs: Long? = null, val atMs: Long? = null,
    val elsewhere: Boolean? = null,
)

/** Turns what players say into entries: one when a piece begins, and one when it stops, goes on or moves to another device. */
class Plays(private val zone: (Long) -> Int) {
    private val last = HashMap<String, List<Any?>>()

    /** Apps that the owner has left out. */
    @Volatile var withoutApps: Set<String> = emptySet()

    fun said(p: Playing, at: Long): Entry? {
        if (p.app in withoutApps) return null
        val now = listOf(p.state, p.title, p.by, p.album, p.elsewhere)
        val before = last.put(p.app, now)
        // A player that was left behind days ago still says that it is paused. That is news only after it has played.
        if (before == now || (before == null && p.state != PLAYS)) return null
        val json = Json.obj(
            "app" to p.app, "state" to p.state, "title" to p.title?.short(), "by" to p.by?.short(), "album" to p.album?.short(),
            "length_s" to p.lengthMs?.takeIf { it > 0 }?.let { it / 1000 }, "at_s" to p.atMs?.takeIf { it >= 0 }?.let { it / 1000 }, "elsewhere" to p.elsewhere,
        )
        return Entry.packed("phone.playing", at, at, zone(at), 1, json, "${p.app}@$at")
    }

    companion object {
        const val PLAYS = "playing"
        const val PAUSED = "paused"
        const val STOPPED = "stopped"
    }
}

/**
 * What the companion hands over in one go: the [entries] it made while it listened [from] one moment [to] another, and
 * how much it heard in that time. [upTo] is where it goes on afterwards.
 */
class Parcel(val upTo: Long, val from: Long, val to: Long, val seen: Int, val entries: List<Entry>) {
    /** One row as it comes over: an entry, or, without one, the end of a parcel. */
    class Row(val id: Long, val entry: Entry?, val from: Long = 0, val to: Long = 0, val seen: Int = 0)

    /** Puts rows together into parcels, however they are cut into answers. */
    class Desk {
        private val open = ArrayList<Entry>()

        fun take(row: Row): Parcel? {
            row.entry?.let {
                open += it
                return null
            }
            return Parcel(row.id, row.from, row.to, maxOf(row.seen, open.size), open.toList()).also { open.clear() }
        }
    }
}
