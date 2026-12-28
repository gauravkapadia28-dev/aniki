package app.aniki.engine

import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json

/** A ledger from which some streams are gone, as if the sources that are [off] had never been switched on. */
class Less(private val book: Book, private val off: Set<String>, private val gone: (String) -> Boolean) : Book {
    /** Without one [source] of those in Doors.kt. */
    constructor(book: Book, source: String) : this(book, setOf(source), Doors.of(source).flatMap { it.brings }.let { all -> { stream -> all.any { matches(it, stream) } } })

    override fun read(stream: String, from: Long, to: Long): List<Page> = when {
        stream == "recorder.source" -> book.read(stream, from, to).map {
            if (it.text("source") in off) Page(it.id, Entry.packed(stream, it.t0, it.t1, it.entry.zone, 1, Json.obj("source" to it.text("source"), "state" to "off"))) else it
        }
        gone(stream) -> emptyList()
        else -> book.read(stream, from, to)
    }

    override fun lives() = book.lives()

    companion object {
        /** So many of the last finished chapters are worked out again without each source: a year. */
        const val CHAPTERS = 13

        /** The sources that can be taken out one at a time: those that bring something which [measures] read. */
        fun sources(measures: List<Measure>): List<String> {
            val reads = measures.flatMap { m -> m.ways.flatMap { it.reads } }.toSet()
            return Doors.all.filter { door -> door.brings.any { b -> reads.any { matches(b, it) } } }.map { it.source }.distinct()
        }

        /** Nothing but what [source] brings, and what the recorder says about itself. All other [sources] read as switched off. */
        fun only(book: Book, source: String, sources: Collection<String>): Book {
            val brings = Doors.of(source).flatMap { it.brings }
            return Less(book, sources.toSet() - source) { stream -> !stream.startsWith("recorder.") && brings.none { matches(it, stream) } }
        }

        /** Those of the figures in [less] that aren't as they were in [all]. What nobody could tell any more is blank. */
        fun differing(all: List<Figure>, less: List<Figure>): List<Figure> {
            val had = all.associateBy { it.measure to it.day }
            val has = less.associateBy { it.measure to it.day }
            return less.filter { "$it" != "${had[it.measure to it.day]}" } + all.filter { (it.measure to it.day) !in has }.map { Figure(it.measure, it.day, null, null, 0.0, emptyMap()) }
        }

        private fun matches(brings: String, stream: String) = if (brings.endsWith("*")) stream.startsWith(brings.dropLast(1)) else stream == brings
    }
}
