package app.aniki.engine

import app.aniki.core.Streams

/** The two versions of everything that is worked out (V3): from the devices alone, and with what the owner enters. */
enum class Side {
    ALONE, WITH;

    val other get() = if (this == ALONE) WITH else ALONE

    /** The ledger as this version may see it. */
    fun of(book: Book): Book = if (this == ALONE) Alone(book) else book
}

/** A ledger in which nobody has entered anything. The version alone gets no other, so nothing can slip through to it (V4). */
class Alone(private val book: Book) : Book {
    override fun read(stream: String, from: Long, to: Long): List<Page> = if (Streams.entered(stream)) emptyList() else book.read(stream, from, to)
    override fun lives() = book.lives()
}

/** What the owner has called wrong, by its kind and its beginning. The version with what is entered takes their word for it. */
class Wrong private constructor(private val all: Set<Pair<String, Long>>) {
    fun holds(e: Episode) = (e.kind.name to e.from) in all

    /** Whether any of it began in [span]. */
    fun touches(span: Span) = all.any { it.second in span.from..span.to }

    companion object {
        const val STREAM = "said.wrong"
        val NOTHING = Wrong(emptySet())

        fun of(book: Book): Wrong {
            val last = HashMap<Pair<String, Long>, Boolean>()
            for (page in book.read(STREAM, 0, Long.MAX_VALUE / 2).sortedBy { it.id }) last["${page.text("kind")}" to (page.long("from") ?: continue)] = page.yes("wrong") == true
            return Wrong(last.filterValues { it }.keys)
        }
    }
}
