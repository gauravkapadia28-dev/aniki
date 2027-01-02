package app.aniki.engine

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Life
import app.aniki.core.Series
import app.aniki.core.SeriesCodec

/** An entry of the ledger with its number, taken apart when somebody asks. */
class Page(val id: Long, val entry: Entry) {
    val t0 get() = entry.t0
    val t1 get() = entry.t1

    /** The fields of an event or an import. */
    val said: Map<String, Any?> by lazy(LazyThreadSafetyMode.NONE) { Json.fields(Entry.text(entry.enc, entry.body)) }

    /** The numbers of a series. */
    val series: Series by lazy(LazyThreadSafetyMode.NONE) { SeriesCodec.decode(entry.body, entry.t0) }

    fun text(name: String): String? = said[name] as? String
    fun long(name: String): Long? = (said[name] as? Number)?.toLong()
    fun yes(name: String): Boolean? = said[name] as? Boolean

    @Suppress("UNCHECKED_CAST")
    fun rows(name: String): List<List<Any?>> = said[name] as? List<List<Any?>> ?: emptyList()
}

/**
 * The ledger as the engine sees it. It can only be read: what is worked out is kept elsewhere, so that all of it can be
 * thrown away and worked out again.
 */
interface Book {
    /** The entries of [stream] that touch the time from [from] to [to], in the order in which they begin. */
    fun read(stream: String, from: Long, to: Long): List<Page>

    /** When the recorder was up. */
    fun lives(): List<Life>
}

/**
 * When [source] was listening: while the recorder was up, and as long as the recorder didn't write that the source was
 * off, waiting or missing, or that nothing is known of the time any more. Only then does silence mean that nothing happened.
 */
fun Book.listening(source: String, from: Long, to: Long): List<Span> {
    val lives = lives().filter { it.alive >= from && it.started <= to }
    // Each time it starts, the recorder says anew how every source stands.
    val states = read("recorder.source", (lives.minOfOrNull { it.started } ?: return emptyList()) - 1_000, to).filter { it.text("source") == source }
    return lives.flatMap { life ->
        val said = states.filter { it.t0 >= life.started - 1_000 && it.t0 <= life.alive }
        said.mapIndexedNotNull { i, page -> if (page.text("state") == "working") Span(page.t0, said.getOrNull(i + 1)?.t0 ?: life.alive) else null }
    }.map { Span(maxOf(it.from, from), minOf(it.to, to)) }.filter { it.length > 0 }.merged(60_000).without(blank(source, from, to))
}

/** Of what time nothing that [source] brought is known any more, in the order of time. */
fun Book.blank(source: String, from: Long, to: Long): List<Span> =
    read(BLANK, from, to).filter { it.text("source").let { of -> of == null || of == source } }.map { Span(it.t0, it.t1 + 1) }.merged()

/** The recorder's note that nothing is known of a time any more, because it was erased. */
const val BLANK = "recorder.blank"

/** What is left of these when the time of [others] is taken out. */
internal fun List<Span>.without(others: List<Span>): List<Span> = others.fold(this) { left, gone ->
    if (left.none(gone::touches)) left else left.flatMap { listOf(Span(it.from, minOf(it.to, gone.from)), Span(maxOf(it.from, gone.to), it.to)) }.filter { it.length > 0 }
}
