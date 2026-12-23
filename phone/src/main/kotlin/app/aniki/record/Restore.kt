package app.aniki.record

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import app.aniki.core.Age
import app.aniki.store.Joined
import app.aniki.store.Ledger
import app.aniki.store.Reach
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * Brings a ledger back from its backup files: on a new phone, or after the old file was damaged (L7, L11).
 *
 * What this phone has recorded by itself goes in behind it. The whole then waits beside the ledger, and takes its place
 * at the next start of the app.
 */
class Restore(private val context: Context, private val ledger: Ledger, private val shelf: (Uri) -> Shelf = { BackupFolder(context, it) }) {
    /** Files that belong together and open with one passphrase, in the order in which they were written. */
    class Set(val mark: String, val files: List<String>, val from: String, val to: String)

    /** What came of it. [missing] are the first and the last number of entries for which there was no file. */
    class Back(val entries: Long, val missing: List<LongRange>)

    /** The ledgers whose files lie in [folder], apart from the one in use. The one with the newest file comes first. */
    fun sets(folder: Uri): List<Set> {
        val names = shelf(folder).names()
        val own = "aniki-${ledger.device.uid.take(4)}-"
        return names.filter { !it.startsWith(own) }.mapNotNull { NAME.matchEntire(it) }.groupBy { it.groupValues[1] }.filter { (mark, _) -> "$mark-key.age" in names }
            .map { (mark, some) ->
                val files = some.sortedBy { it.groupValues[3].toLong() }
                Set(mark, files.map { it.value }, files.minOf { it.groupValues[2] }, files.maxOf { it.groupValues[2] })
            }.sortedByDescending { it.to }
    }

    /** Puts [set] together, and tells how many files are [done]. Nothing may be recorded meanwhile, or it would stay behind. */
    fun bring(folder: Uri, set: Set, passphrase: String, done: (Int) -> Unit = {}): Back {
        val shelf = shelf(folder)
        val key = try {
            Age.openWith(shelf.open("${set.mark}-key.age"), passphrase).use { it.readBytes() }.decodeToString()
        } catch (e: Age.Refused) {
            if (e.why == Age.Why.KEY) error("this isn't the passphrase") else throw e
        }
        val opens = key.lines().filter { it.startsWith("AGE-SECRET-KEY-") }
        val piece = File(context.cacheDir, "piece-back.db")
        val missing = ArrayList<LongRange>()
        try {
            Joined(context).use { joined ->
                for ((i, name) in set.files.withIndex()) {
                    SQLiteDatabase.deleteDatabase(piece)
                    GZIPInputStream(Age.openBy(shelf.open(name), opens)).use { from -> piece.outputStream().use { from.copyTo(it, 64 * 1024) } }
                    val first = NAME.matchEntire(name)!!.groupValues[3].toLong()
                    val reached = if (i == 0) 0 else joined.newestId
                    if (first > reached + 1) missing += reached + 1 until first
                    joined.add(piece)
                    done(i + 1)
                }
                SQLiteDatabase.deleteDatabase(piece)
                if (ledger.copyTo(piece, Reach(0, 0)) != null) joined.behind(piece)
                // The next backup begins with the whole ledger again.
                ledger.marks().filterKeys { !it.startsWith("backup.") }.forEach(joined::mark)
                return Back(joined.finish(), missing)
            }
        } finally {
            SQLiteDatabase.deleteDatabase(piece)
        }
    }

    private companion object {
        /** The signs of the ledger and of its lock, the date, and the number of the first entry. */
        val NAME = Regex("""(aniki-\w{4}-\w{4})-(\d{4}-\d\d-\d\d)-(\d+)\.db\.gz\.age""")
    }
}
