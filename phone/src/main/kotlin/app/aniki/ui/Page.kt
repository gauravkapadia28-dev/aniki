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
    fun episode(e: Episode) = episode(e.kind, e.from, e.what)
    fun episode(kind: Kind, from: Long, what: String?) = "episode:${kind.name}:$from:${what.orEmpty()}"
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

    /** The entries of one stream, or of several with commas between them, that lie between two moments. */
    fun entries(stream: String, from: Long, to: Long) = "entries:$from:$to:$stream"

    /** Some entries by their numbers. */
    fun these(ids: List<Long>) = "these:${ids.joinToString(",")}"

    /** All that is known of one moment. */
    fun moment(at: Long) = "moment:$at"

    /** The page where a question is asked: about anything, about a long time, or about one day. */
    fun ask(about: String = "") = "ask:$about"

    /** What one version has for a [page], beside what the other one has. */
    fun both(page: String) = "both:$page"
    const val VERSIONS = "versions:"

    /** Erases what [what] stands for: the text of another page, such as `place:3` or `day:20000`. */
    fun erase(what: String) = "erase:$what"

    /** The methods of the register, one of them, a measure, and its figure on one date. */
    const val METHODS = "methods:"
    fun method(id: String) = "method:$id"
    fun measure(id: String) = "measure:$id"
    fun figure(measure: String, day: Long) = "figure:$measure:$day"
    const val FIND = "find:"
    const val REPORT = "report:"
    const val SOURCES = "sources:"
    const val READS = "reads:"
    const val CHECKS = "checks:"
    const val GAPS = "gaps:"
    const val BATTERY = "battery:"
    const val STORAGE = "storage:"
    const val PASSPHRASE = "passphrase:"
    const val TRY = "try:"
    const val BACK = "back:"
    const val BACKUP = "backup:"
    const val LOCK = "lock:"
    const val FILES = "files:"
    const val RIGHTS = "rights:"
    const val CHANGES = "changes:"
    const val TOMORROW = "ahead:tomorrow"
    const val WEEK = "ahead:week"

    /** Who is in the owner's life, and everybody who ever was. */
    const val PEOPLE = "people:"
    const val EVERYBODY = "everybody:"

    /** A link by its id, what happened after the date [lastBefore], and the review that was made on a [date]. */
    fun finding(id: String) = "finding:$id"
    fun event(kind: String, lastBefore: Long) = "event:$kind:$lastBefore"
    fun review(date: Long) = "review:$date"
    fun week(number: Long) = "week:$number"

    /** What played, and what comes back. */
    const val LISTENING = "listening:"

    /** What each source tells about its owner by itself. */
    const val GIVES = "gives:"

    /** What looks closer at the findings or the numbers. */
    fun tool(id: String) = "tool:$id"

    /** What uses one kind of reading. */
    fun uses(stream: String) = "uses:$stream"

    /** Android's own totals of app use. */
    const val MONTHS = "months:"
}
