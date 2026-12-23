package app.aniki.record

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.store.Ledger

/** A moment that the owner marked, with a word of theirs or without. */
class Marked(val at: Long, val word: String?)

/**
 * Moments that the owner marks (Y1): a headache, a coffee, or something that has no name yet. Each word on a mark is an
 * entry of its own, and the last one holds (L5).
 */
class Marks(private val ledger: Ledger, private val zone: (Long) -> Int, private val now: () -> Long = System::currentTimeMillis) {
    @Volatile private var known: Pair<Long, List<Marked>>? = null

    /** Marks this moment and returns when it was, by which the mark is known from then on. */
    fun mark(word: String? = null): Long = now().also { say(it, word) }

    /** Gives the mark at [at] a word, or another one, or none. */
    fun call(at: Long, word: String) = say(at, word.trim().ifEmpty { null })

    fun remove(at: Long) = say(at, null, gone = true)

    private fun say(at: Long, word: String?, gone: Boolean? = null) {
        ledger.append(listOf(Entry.json(STREAM, at, zone(at), "word" to word, "gone" to gone)))
        known = null
    }

    /** Goes up with everything that is said of a mark. */
    val count: Long get() = ledger.lastOf(STREAM)

    /** All marks as they stand now, in the order in which they were set. */
    fun all(): List<Marked> {
        val last = count
        known?.takeIf { it.first == last }?.let { return it.second }
        val by = LinkedHashMap<Long, Marked>()
        for (s in ledger.read(STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).sortedBy { it.id }) {
            val o = Json.fields(Entry.text(s.entry.enc, s.entry.body))
            if (o["gone"] == true) by.remove(s.entry.t0) else by[s.entry.t0] = Marked(s.entry.t0, o["word"] as? String)
        }
        return by.values.sortedBy { it.at }.also { known = last to it }
    }

    /** The words that were used, those of the last weeks and the frequent ones first. */
    fun words(most: Int): List<String> {
        val since = now() - RECENT
        return all().filter { it.word != null }.groupBy { it.word!! }.entries.sortedByDescending { (_, some) -> some.sumOf { if (it.at > since) 3L else 1L } }.take(most).map { it.key }
    }

    companion object {
        const val STREAM = "said.mark"
        private const val RECENT = 30L * 24 * 60 * 60_000
    }
}
