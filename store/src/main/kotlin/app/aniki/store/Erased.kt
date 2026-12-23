package app.aniki.store

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Streams
import java.security.MessageDigest
import java.util.Base64

/**
 * The note that stays where something was erased (L6). It doesn't say what it was. It has the numbers of the entries, so
 * that an older backup doesn't bring them back, and a print of each import among them, so that it isn't read in anew.
 */
class Erased(val count: Int, val numbers: List<LongRange>, val prints: Set<String>, val files: List<String>) {
    fun entry(at: Long, zone: Int): Entry {
        val pressed = ByteArray(prints.size * PRINT / 2)
        prints.sorted().forEachIndexed { i, print -> for (k in 0 until PRINT / 2) pressed[i * PRINT / 2 + k] = print.substring(2 * k, 2 * k + 2).toInt(16).toByte() }
        return Entry.packed(
            STREAM, at, at, zone, 1,
            Json.obj("entries" to count, "numbers" to numbers.map { listOf(it.first, it.last) }, "not_again" to Base64.getEncoder().encodeToString(pressed), "files" to files),
        )
    }

    /** The same in as many entries as it takes, because Android reads none that is larger than 2 MB. The first one has the count and the files. */
    fun entries(at: Long, zone: Int): List<Entry> {
        val prints = prints.sorted().chunked(MOST)
        val numbers = numbers.chunked(MOST)
        return List(maxOf(1, prints.size, numbers.size)) { i ->
            Erased(if (i == 0) count else 0, numbers.getOrElse(i) { emptyList() }, prints.getOrElse(i) { emptyList() }.toSet(), if (i == 0) files else emptyList()).entry(at, zone)
        }
    }

    companion object {
        private const val MOST = 50_000
        const val STREAM = "recorder.erased"

        /** How the ledger remembers a print, among its marks. */
        const val MARK = "erased/"
        private const val PRINT = 16

        /** Tells an import again without saying what it was. A health record keeps its name when it is written anew, and only that counts. */
        fun print(stream: String, key: String): String =
            MessageDigest.getInstance("SHA-256").digest("$stream/${if (stream.startsWith(Streams.HEALTH)) key.substringBefore('@') else key}".toByteArray()).take(PRINT / 2).joinToString("") { "%02x".format(it) }

        fun of(entry: Entry): Erased {
            val o = Json.fields(Entry.text(entry.enc, entry.body))
            val pressed = Base64.getDecoder().decode(o["not_again"] as String)
            return Erased(
                (o["entries"] as Number).toInt(), (o["numbers"] as List<*>).map { row -> (row as List<*>).let { (it[0] as Number).toLong()..(it[1] as Number).toLong() } },
                pressed.toList().chunked(PRINT / 2).map { some -> some.joinToString("") { "%02x".format(it) } }.toSet(), (o["files"] as List<*>).map { "$it" },
            )
        }

        /** Puts numbers that follow on each other together. */
        fun ranges(numbers: Collection<Long>): List<LongRange> {
            val out = ArrayList<LongRange>()
            for (n in numbers.sorted()) if (out.isNotEmpty() && out.last().last + 1 == n) out[out.size - 1] = out.last().first..n else out += n..n
            return out
        }
    }
}
