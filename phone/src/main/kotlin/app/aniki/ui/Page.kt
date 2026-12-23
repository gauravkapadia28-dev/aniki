package app.aniki.ui

import app.aniki.engine.Episode
import app.aniki.engine.Kind
import app.aniki.engine.Tie
import app.aniki.record.Part

/** A page that lies on top of the tabs. It is a line of text, so that it survives when Android puts the app away. */
object Page {
    fun source(id: String) = "source:$id"
    fun look(id: Long) = "look:$id"
    fun entry(id: Long) = "entry:$id"
    fun leave(part: Part) = "leave:${part.name}"
    fun episode(e: Episode) = "episode:${e.kind.name}:${e.from}:${e.what.orEmpty()}"
    fun place(site: Int) = "place:$site"

    /** By the name under which the screens know them. */
    fun tie(tie: Tie, name: String) = "tie:${tie.name}:$name"

    /** All episodes of a kind, or only those about [what]. */
    fun kind(kind: Kind, what: String? = null) = "kind:${kind.name}:${what.orEmpty()}"
    fun day(number: Long) = "day:$number"

    /** A moment that the owner marked, and all with the same word. */
    fun mark(at: Long) = "mark:$at"
    fun marked(word: String) = "marked:$word"

    /** A file that is about to be added, and one kind of those that were. */
    fun add(uri: String) = "add:$uri"
    fun table(stream: String) = "table:$stream"

    /** The entries of one stream that lie between two moments. */
    fun entries(stream: String, from: Long, to: Long) = "entries:$from:$to:$stream"

    /** Erases what [what] stands for: the text of another page, such as `place:3` or `day:20000`. */
    fun erase(what: String) = "erase:$what"

    /** The methods of the register, one of them, a measure, and its figure on one date. */
    const val METHODS = "methods:"
    fun method(id: String) = "method:$id"
    fun measure(id: String) = "measure:$id"
    fun figure(measure: String, day: Long) = "figure:$measure:$day"
    const val FIND = "find:"
    const val REPORT = "report:"
    const val PASSPHRASE = "passphrase:"
    const val TRY = "try:"
    const val BACK = "back:"

    /** Whether a [page] shows what was worked out, which there is in two versions. */
    fun isWorkedOut(page: String) = page.substringBefore(':') in setOf("episode", "place", "tie", "kind", "day", "find", "methods", "method", "measure", "figure")
}
