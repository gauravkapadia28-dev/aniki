package app.aniki.engine

import app.aniki.core.Streams
import kotlin.math.abs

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

/**
 * What the owner has called wrong, by its kind and its beginning. The version with what is entered takes their word for it.
 * A sleep can begin some minutes earlier or later when it is worked out from other readings, and is still the same sleep.
 */
class Wrong private constructor(private val said: Map<Pair<String, Long>, Boolean>) {
    private val all = said.filterValues { it }.keys

    fun holds(e: Episode): Boolean = if (e.kind != Kind.SLEEP) (e.kind.name to e.from) in all else
        said.entries.filter { (it, _) -> it.first == e.kind.name && abs(it.second - e.from) <= SHIFT }.minByOrNull { abs(it.key.second - e.from) }?.value == true

    /** Whether any of it began in [span]. */
    fun touches(span: Span) = all.any { it.second in span.from..span.to }

    companion object {
        const val STREAM = "said.wrong"
        val NOTHING = Wrong(emptyMap())
        private const val SHIFT = 60 * 60_000L

        fun of(book: Book): Wrong {
            val last = HashMap<Pair<String, Long>, Boolean>()
            for (page in book.read(STREAM, 0, Long.MAX_VALUE / 2).sortedBy { it.id }) last["${page.text("kind")}" to (page.long("from") ?: continue)] = page.yes("wrong") == true
            return Wrong(last)
        }
    }
}
