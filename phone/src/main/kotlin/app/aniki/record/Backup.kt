package app.aniki.record

import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import app.aniki.core.Age
import app.aniki.store.Ledger
import app.aniki.store.Reach
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Copies the ledger into a folder the owner picked. This is the only way for it out of the app, and it ends on the
 * phone: a folder that belongs to an online service is refused.
 *
 * Each day adds one file with everything that is new since the last one; earlier files are never touched. Every file is
 * an ordinary SQLite database, compressed and then locked in the format of [Age], so it can be read without this app
 * but not without the passphrase. Together they are the whole ledger.
 *
 * The app can lock a file and not open it. What opens the files lies beside them, in a file of its own that is locked
 * with the passphrase. The passphrase itself is kept nowhere.
 */
class Backup(
    private val context: Context,
    private val ledger: Ledger,
    private val prefs: Prefs,
    private val cost: Int = Age.COST,
    private val shelf: (Uri) -> Shelf = { BackupFolder(context, it) },
) {
    class Last(val at: Long, val through: Reach)

    /** What the newest file was found to hold. */
    class Opened(val name: String, val entries: Long, val newest: Long)

    /** How the names of this ledger's files begin, so that those of an old and a new phone can lie in one folder. */
    private val ours get() = "aniki-${ledger.device.uid.take(4)}-"

    /** And how those begin that one passphrase opens. */
    private fun ours(lock: Prefs.Lock) = "$ours${lock.locks.takeLast(4)}-"

    private fun keyFile(lock: Prefs.Lock) = "${ours(lock)}key.age"

    /** The last backup into this folder and with this passphrase. A new one of either begins with the whole ledger. */
    val last: Last? get() {
        val folder = prefs.backupFolder ?: return null
        val lock = prefs.lock ?: return null
        if (ledger.mark(FOLDER) != folder.toString() || ledger.mark(LOCK) != lock.locks) return null
        val records = ledger.mark(THROUGH)?.toLongOrNull() ?: return null
        return Last(ledger.mark(AT)?.toLongOrNull() ?: return null, Reach(records, ledger.mark(READS)?.toLongOrNull() ?: 0))
    }

    /** What went wrong the last time. It stays until a backup goes well again. */
    val trouble: String? get() = if (prefs.backupFolder == null) null else ledger.mark(TROUBLE)?.ifEmpty { null }

    /** Once a day, while the phone charges. */
    fun ifDue(battery: Power, now: Long = System.currentTimeMillis()) {
        if (prefs.backupFolder == null || prefs.lock == null || !battery.ample) return
        val since = now - (last?.at ?: 0)
        // A last backup in the future means that the clock was wrong then.
        if (since < 0 || since > 18 * HOUR) piece(now)
    }

    /**
     * Takes a new passphrase. The files that are there keep the one they were locked with, and new ones begin with the
     * whole ledger. It takes a second or two, and as much memory as the phone can spare.
     */
    fun lock(passphrase: String, now: Long = System.currentTimeMillis()) {
        val keys = Age.keys()
        val text = "# Opens the backups of Aniki that were locked for ${keys.locks}\n${keys.opens}\n"
        val file = locked(text, passphrase)
        // Better no lock than one that doesn't open.
        check(Age.openWith(file.inputStream(), passphrase).use { it.readBytes() }.decodeToString() == text) { "the key file doesn't open again" }
        prefs.lock = Prefs.Lock(keys.locks, file, now)
    }

    /** Takes less memory, and gives less protection, only where the phone has no more to spare. */
    private fun locked(text: String, passphrase: String): ByteArray {
        var price = cost
        while (true) {
            try {
                return ByteArrayOutputStream().also { out -> Age.lockWith(out, passphrase, price).use { it.write(text.toByteArray()) } }.toByteArray()
            } catch (e: OutOfMemoryError) {
                if (price-- <= CHEAPEST) throw IllegalStateException("the phone has too little memory free just now", e)
            }
        }
    }

    /** Adds what is new since the last file. Returns how many bytes it wrote, or null when there was nothing new. */
    fun piece(now: Long = System.currentTimeMillis()): Long? {
        val folder = prefs.backupFolder ?: return null
        return try {
            add(folder, now).also { ledger.mark(TROUBLE, "") }
        } catch (e: Exception) {
            ledger.mark(TROUBLE, e.message ?: e.javaClass.simpleName)
            throw e
        }
    }

    private fun add(folder: Uri, now: Long): Long? {
        check(BackupFolder.onPhone(folder)) { ONLINE }
        val lock = checkNotNull(prefs.lock) { NO_LOCK }
        val shelf = shelf(folder)
        val there = shelf.names()
        // Left behind by a backup that was cut off.
        there.filter { it.startsWith(ours) && it.endsWith(Shelf.HALF) }.forEach(shelf::remove)
        // Without this one the others are worth nothing, so it is looked at every time.
        val key = keyFile(lock)
        val found = if (key in there) shelf.open(key).use { it.readBytes() } else null
        if (!found.contentEquals(lock.key)) {
            shelf.remove(key)
            shelf.add(key) { it.write(lock.key) }
        }
        val after = last?.through ?: NOTHING
        return copy(after) { file, top ->
            val name = "${ours(lock)}${day(now)}-${after.records + 1}$ENDS"
            // Only there if Aniki was cut off right after writing it. The new one holds the same and more.
            shelf.remove(name)
            val bytes = shelf.add(name) { pack(file, lock, it) }
            ledger.mark(FOLDER, folder.toString())
            ledger.mark(LOCK, lock.locks)
            ledger.mark(THROUGH, "${top.records}")
            ledger.mark(READS, "${top.reads}")
            ledger.mark(AT, "$now")
            bytes
        }
    }

    /** The whole ledger in one file. The key file from the folder opens it as well. */
    fun whole(target: Uri): Long? {
        val files = context.contentResolver
        return try {
            check(BackupFolder.onPhone(target)) { ONLINE }
            val lock = checkNotNull(prefs.lock) { NO_LOCK }
            copy(NOTHING) { file, _ -> files.write(target) { pack(file, lock, it) } }
        } catch (e: Exception) {
            // The empty file is there already: the picker makes it before the app learns where.
            runCatching { DocumentsContract.deleteDocument(files, target) }
            throw e
        }
    }

    /** Opens the newest file with the [passphrase], the way a new phone would have to, and says what is in it. */
    fun tryOut(passphrase: String): Opened {
        val shelf = shelf(checkNotNull(prefs.backupFolder) { "there is no backup folder yet" })
        val lock = checkNotNull(prefs.lock) { NO_LOCK }
        val name = shelf.names().filter { it.startsWith(ours(lock)) && it.endsWith(ENDS) }.maxByOrNull { it.removeSuffix(ENDS).substringAfterLast('-').toLongOrNull() ?: 0 }
            ?: error("there is no locked backup in the folder yet")
        val key = try {
            Age.openWith(shelf.open(keyFile(lock)), passphrase).use { it.readBytes() }.decodeToString()
        } catch (e: Age.Refused) {
            if (e.why == Age.Why.KEY) error("this isn't the passphrase") else throw e
        }
        val file = File(context.cacheDir, "tried.db")
        try {
            GZIPInputStream(Age.openBy(shelf.open(name), key.lines().filter { it.startsWith("AGE-SECRET-KEY-") })).use { from -> file.outputStream().use { from.copyTo(it) } }
            return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                Opened(name, DatabaseUtils.longForQuery(db, "SELECT count(*) FROM record", null), DatabaseUtils.longForQuery(db, "SELECT coalesce(max(seen), 0) FROM record", null))
            }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    /** The files from before there was a passphrase, once the locked ones hold everything that is in them. */
    fun open(): List<String> {
        val folder = prefs.backupFolder ?: return emptyList()
        if (last == null) return emptyList()
        return shelf(folder).names().filter { it.startsWith(ours) && it.endsWith(".gz") }.sorted()
    }

    fun removeOpen() {
        val shelf = shelf(prefs.backupFolder ?: return)
        open().forEach(shelf::remove)
    }

    /** The files in the folder that hold one of the entries with these [numbers]. Each goes as far as the next one begins. */
    fun holding(numbers: Set<Long>): List<String> {
        val folder = prefs.backupFolder ?: return emptyList()
        val through = last?.through?.records ?: Long.MAX_VALUE
        val now = prefs.lock?.locks?.takeLast(4)
        return shelf(folder).names().filter { it.startsWith(ours) }.mapNotNull { NAME.matchEntire(it) }.groupBy { it.groupValues[1] }.flatMap { (lock, some) ->
            val inOrder = some.sortedBy { it.groupValues[2].toLong() }
            inOrder.filterIndexed { i, file ->
                val held = file.groupValues[2].toLong()..(inOrder.getOrNull(i + 1)?.let { it.groupValues[2].toLong() - 1 } ?: if (lock == now) through else Long.MAX_VALUE)
                numbers.any { it in held }
            }.map { it.value }
        }.sorted()
    }

    /**
     * Begins anew with the whole ledger. Then it removes the [old] files, because they hold what was erased since, and
     * those that the new one takes the place of.
     */
    fun renew(old: List<String>, now: Long = System.currentTimeMillis()): Long? {
        ledger.mark(THROUGH, "")
        val before = checkNotNull(prefs.backupFolder) { "there is no backup folder yet" }.let { shelf(it) }
        val there = before.names().toSet()
        val bytes = piece(now)
        // The new one can have the name of one of them. Then it is in its place already.
        val new = "${ours(checkNotNull(prefs.lock) { NO_LOCK })}${day(now)}-1$ENDS"
        val lock = ours(prefs.lock!!)
        there.filter { it != new && (it in old || it.startsWith(lock) && it.endsWith(ENDS)) }.forEach(before::remove)
        return bytes
    }

    private fun copy(after: Reach, use: (File, Reach) -> Long): Long? {
        val file = File(context.cacheDir, "piece.db")
        return try {
            ledger.copyTo(file, after)?.let { use(file, it) }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    private fun pack(file: File, lock: Prefs.Lock, out: OutputStream) =
        GZIPOutputStream(Age.lockFor(out, lock.locks), 64 * 1024).use { zip -> file.inputStream().use { it.copyTo(zip, 64 * 1024) } }

    private fun day(t: Long) = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(t))

    companion object {
        private const val HOUR = 60 * 60_000L
        private const val CHEAPEST = 14
        private const val ENDS = ".db.gz.age"
        private const val FOLDER = "backup.folder"
        private const val LOCK = "backup.lock"
        private const val THROUGH = "backup.through"
        private const val READS = "backup.reads"
        private const val AT = "backup.at"
        private const val TROUBLE = "backup.trouble"
        private const val ONLINE = "that folder isn't on the phone itself. Choose one that no online service keeps"
        private const val NO_LOCK = "the backups need a passphrase first"
        private val NOTHING = Reach(0, 0)

        /** The signs of the lock, if there is one, and the number of the first entry. */
        private val NAME = Regex("""aniki-\w{4}-(?:(\w{4})-)?\d{4}-\d\d-\d\d-(\d+)\.db\.gz(?:\.age)?""")
    }
}
