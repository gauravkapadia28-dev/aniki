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
    class Line(val who: String?, val text: String?, val at: Long)
}

/**
 * Turns notifications into entries: one that says who wrote through which app and when, and one with the words, so that
 * the words can be erased by themselves. Secrets are taken out here, before anything is stored.
 *
 * Apps show the same thing again and again. What says nothing new makes no entry.
 */
class Notices(private val zone: (Long) -> Int) {
    private class Seen(val first: Long, var said: List<String?>, var kept: Long, var line: Long)

    private val seen = HashMap<String, Seen>()

    /** Apps, and people or conversations, that the owner has left out. Nothing about them is kept. */
    @Volatile var withoutApps: Set<String> = emptySet()
    @Volatile var withoutPeople: Set<String> = emptySet()

    fun posted(p: Posted): List<Entry> {
        if (p.app in withoutApps || p.stands) return emptyList()
        if (p.chat in withoutPeople || (personal(p) && p.title in withoutPeople)) return emptyList()
        val before = seen[p.id]
        val said = listOf(p.title, p.text)
        val now = before ?: Seen(p.at, said, Long.MIN_VALUE, Long.MIN_VALUE).also { seen[p.id] = it }
        if (p.lines.isNotEmpty()) {
            val new = p.lines.filter { it.at > now.line && it.who !in withoutPeople }
            now.line = maxOf(now.line, p.lines.maxOf { it.at })
            now.said = said
            return new.flatMap { line -> entries(p, "${p.id}@${line.at}", line.at, from = line.who, own = line.who == null, title = null, text = line.text) }
        }
        val again = before != null && said == before.said
        val soon = before != null && (p.lasting || p.moving) && p.at - before.kept < PAUSE && p.title == before.said[0]
        if (again || soon) return emptyList()
        now.said = said
        now.kept = p.at
        val from = p.title.takeIf { personal(p) }
        return entries(p, "${p.id}@${p.at}", p.at, from, own = false, title = p.title.takeIf { from == null }, text = p.text)
    }

    /** It is gone, and [how]. Of one that was never kept, nothing is said. */
    fun removed(id: String, app: String, how: String, at: Long): List<Entry> {
        val was = seen.remove(id) ?: return emptyList()
        if (app in withoutApps) return emptyList()
        val json = Json.obj("id" to id, "app" to app, "how" to how, "after_s" to ((at - was.first) / 1000).coerceAtLeast(0))
        return listOf(Entry.packed("phone.notices_gone", at, at, zone(at), 1, json, "$id@$at"))
    }

    private fun personal(p: Posted) = p.kind in PERSONAL

    private fun entries(p: Posted, id: String, at: Long, from: String?, own: Boolean, title: String?, text: String?): List<Entry> {
        val (cleanTitle, cleanText, cleanFrom, cleanChat) = Redact.clean(listOf(title, text, from, p.chat))
        val who = Json.obj(
            "id" to id, "app" to p.app, "kind" to p.kind, "channel" to p.channel, "from" to cleanFrom, "own" to own.takeIf { it }, "chat" to cleanChat,
            "lasting" to p.lasting.takeIf { it }, "loud" to p.loud,
        )
        val words = if (cleanTitle.isNullOrBlank() && cleanText.isNullOrBlank()) null else Json.obj("of" to id, "title" to cleanTitle?.short(), "text" to cleanText?.short())
        return listOfNotNull(
            Entry.packed("phone.notices", at, at, zone(at), 1, who, id),
            words?.let { Entry.packed("phone.words", at, at, zone(at), 1, it, id) },
        )
    }

    private fun String.short() = if (length > LONGEST) take(LONGEST) + "…" else this

    private companion object {
        /** Kinds whose title is a person. */
        val PERSONAL = setOf("msg", "call", "missed_call", "email", "social", "voicemail")

        /** What stays on the screen and changes all the time is kept once in this while. */
        const val PAUSE = 5 * 60_000L
        const val LONGEST = 4_000
    }
}
