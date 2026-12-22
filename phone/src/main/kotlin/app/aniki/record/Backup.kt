package app.aniki.record

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.aniki.store.Ledger
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPOutputStream

/**
 * Copies the ledger into a folder the owner picked.
 *
 * Each night adds one file with everything that is new since the last one; earlier files are never touched.
 * Every file is an ordinary SQLite database, compressed, so it can be read without this app. Together they
 * are the whole ledger. The files are plain: whoever has them can read them.
 */
class Backup(private val context: Context, private val ledger: Ledger, private val prefs: Prefs) {
    class Last(val at: Long, val through: Long)

    val last: Last? get() {
        val folder = prefs.backupFolder ?: return null
        if (ledger.mark(FOLDER) != folder.toString()) return null
        return Last(ledger.mark(AT)?.toLongOrNull() ?: return null, ledger.mark(THROUGH)?.toLongOrNull() ?: return null)
    }

    /** Once a night, or as soon as possible when a night was missed. */
    fun ifDue(now: Long = System.currentTimeMillis()) {
        if (prefs.backupFolder == null) return
        val since = now - (last?.at ?: 0)
        val hour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
        // A last backup in the future means that the clock was wrong then.
        if (since < 0 || since > 30 * HOUR || (since > 18 * HOUR && hour in 2..5)) piece(now)
    }

    /** Adds what is new since the last file. Returns how many bytes it wrote, or null when there was nothing new. */
    fun piece(now: Long = System.currentTimeMillis()): Long? {
        val folder = prefs.backupFolder ?: return null
        val after = last?.through ?: 0
        // The ledger's own mark keeps the files of two ledgers in one folder apart, say of an old and a new phone.
        val name = "aniki-${ledger.device.uid.take(4)}-${SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(now))}-${after + 1}.db.gz"
        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        return copy(after) { file, top ->
            val target = DocumentsContract.createDocument(context.contentResolver, parent, "application/gzip", name)
                ?: error("the backup folder is gone; pick it again")
            val bytes = write(file, target)
            ledger.mark(FOLDER, folder.toString())
            ledger.mark(THROUGH, "$top")
            ledger.mark(AT, "$now")
            bytes
        }
    }

    /** The whole ledger in one file. */
    fun whole(target: Uri): Long? = copy(0) { file, _ -> write(file, target) }

    private fun copy(after: Long, use: (File, Long) -> Long): Long? {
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

    private companion object {
        const val HOUR = 60 * 60_000L
        const val FOLDER = "backup.folder"
        const val THROUGH = "backup.through"
        const val AT = "backup.at"
    }
}
