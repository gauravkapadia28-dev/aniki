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
        check(onPhone(folder)) { ONLINE }
        val after = last?.through ?: NOTHING
        // The ledger's own mark keeps the files of two ledgers in one folder apart, say of an old and a new phone.
        val name = "aniki-${ledger.device.uid.take(4)}-${SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(now))}-${after.records + 1}.db.gz"
        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        return copy(after) { file, top ->
            val target = DocumentsContract.createDocument(context.contentResolver, parent, "application/gzip", name)
                ?: error("the backup folder is gone; pick it again")
            val bytes = write(file, target)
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
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
            error(ONLINE)
        }
        return copy(NOTHING) { file, _ -> write(file, target) }
    }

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
        private const val ONLINE = "that folder isn't on the phone itself. Choose one that no online service keeps"
        private val NOTHING = Reach(0, 0)

        /** The keepers of files that Android itself brings along: the phone's storage and a card in it, and the list of downloads. */
        private val KEEPERS = setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents")

        /** Whether [place] lies on the phone. Online services keep files under names of their own. */
        fun onPhone(place: Uri): Boolean = place.authority in KEEPERS
    }
}
