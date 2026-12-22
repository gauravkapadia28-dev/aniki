package app.aniki.record

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.aniki.store.Ledger
import app.aniki.store.Reach
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPOutputStream

/**
 * Copies the ledger into a folder the owner picked. This is the only way for it out of the app, and it ends on the
 * phone: a folder that belongs to an online service is refused.
 *
 * Each day adds one file with everything that is new since the last one; earlier files are never touched.
 * Every file is an ordinary SQLite database, compressed, so it can be read without this app. Together they
 * are the whole ledger. The files are plain: whoever has them can read them.
 */
class Backup(private val context: Context, private val ledger: Ledger, private val prefs: Prefs) {
    class Last(val at: Long, val through: Reach)

    val last: Last? get() {
        val folder = prefs.backupFolder ?: return null
        if (ledger.mark(FOLDER) != folder.toString()) return null
        val records = ledger.mark(THROUGH)?.toLongOrNull() ?: return null
        return Last(ledger.mark(AT)?.toLongOrNull() ?: return null, Reach(records, ledger.mark(READS)?.toLongOrNull() ?: 0))
    }

    /** What went wrong the last time. It stays until a backup goes well again. */
    val trouble: String? get() = if (prefs.backupFolder == null) null else ledger.mark(TROUBLE)?.ifEmpty { null }

    /** Once a day, while the phone charges. */
    fun ifDue(battery: Power, now: Long = System.currentTimeMillis()) {
        if (prefs.backupFolder == null || !battery.ample) return
        val since = now - (last?.at ?: 0)
        // A last backup in the future means that the clock was wrong then.
        if (since < 0 || since > 18 * HOUR) piece(now)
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
        check(onPhone(folder)) { ONLINE }
        val after = last?.through ?: NOTHING
        // The ledger's own mark keeps the files of two ledgers in one folder apart, say of an old and a new phone.
        val name = "aniki-${ledger.device.uid.take(4)}-${SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(now))}-${after.records + 1}.db.gz"
        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        // Left behind by a backup that was cut off.
        ledger.mark(HALF)?.ifEmpty { null }?.let {
            discard(Uri.parse(it))
            ledger.mark(HALF, "")
        }
        return copy(after) { file, top ->
            // It gets its name once it is whole, so that half a file never passes for one.
            val half = runCatching { DocumentsContract.createDocument(context.contentResolver, parent, "application/octet-stream", "$name.part") }.getOrNull()
                ?: error("the backup folder is gone. Pick it again")
            ledger.mark(HALF, "$half")
            val bytes = try {
                write(file, half).also { DocumentsContract.renameDocument(context.contentResolver, half, name) }
            } catch (e: Exception) {
                discard(half)
                throw e
            }
            ledger.mark(HALF, "")
            ledger.mark(FOLDER, folder.toString())
            ledger.mark(THROUGH, "${top.records}")
            ledger.mark(READS, "${top.reads}")
            ledger.mark(AT, "$now")
            bytes
        }
    }

    /** The whole ledger in one file. */
    fun whole(target: Uri): Long? {
        if (!onPhone(target)) {
            // The empty file is there already: the picker makes it before the app learns where.
            discard(target)
            error(ONLINE)
        }
        return try {
            copy(NOTHING) { file, _ -> write(file, target) }
        } catch (e: Exception) {
            discard(target)
            throw e
        }
    }

    private fun discard(file: Uri) = runCatching { DocumentsContract.deleteDocument(context.contentResolver, file) }

    private fun copy(after: Reach, use: (File, Reach) -> Long): Long? {
        val file = File(context.cacheDir, "piece.db")
        return try {
            ledger.copyTo(file, after)?.let { use(file, it) }
        } finally {
            android.database.sqlite.SQLiteDatabase.deleteDatabase(file)
        }
    }

    private fun write(file: File, target: Uri): Long {
        var written = 0L
        val out: OutputStream = context.contentResolver.openOutputStream(target, "w") ?: error("the backup file can't be opened")
        val counted = object : OutputStream() {
            override fun write(b: Int) {
                out.write(b)
                written++
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                out.write(b, off, len)
                written += len
            }
            override fun flush() = out.flush()
            override fun close() = out.close()
        }
        GZIPOutputStream(counted, 64 * 1024).use { zip -> file.inputStream().use { it.copyTo(zip, 64 * 1024) } }
        return written
    }

    companion object {
        private const val HOUR = 60 * 60_000L
        private const val FOLDER = "backup.folder"
        private const val THROUGH = "backup.through"
        private const val READS = "backup.reads"
        private const val AT = "backup.at"
        private const val HALF = "backup.half"
        private const val TROUBLE = "backup.trouble"
        private const val ONLINE = "that folder isn't on the phone itself. Choose one that no online service keeps"
        private val NOTHING = Reach(0, 0)

        /** The keepers of files that Android itself brings along: the phone's storage and a card in it, and the list of downloads. */
        private val KEEPERS = setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents")

        /** Whether [place] lies on the phone. Online services keep files under names of their own. */
        fun onPhone(place: Uri): Boolean = place.authority in KEEPERS
    }
}
