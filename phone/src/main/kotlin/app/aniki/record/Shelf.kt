package app.aniki.record

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Where the backup files stand. */
interface Shelf {
    /** The names of the files that lie there. */
    fun names(): Set<String>

    /** Adds a file, whole or not at all. Returns how many bytes it has. */
    fun add(name: String, fill: (OutputStream) -> Unit): Long

    fun open(name: String): InputStream

    fun remove(name: String)

    companion object {
        /** How the name of a file ends for as long as it isn't whole. */
        const val HALF = ".part"
    }
}

/** The folder that the owner picked, by Android's way to it. */
class BackupFolder(context: Context, private val folder: Uri) : Shelf {
    private val files = context.contentResolver
    private val root = DocumentsContract.getTreeDocumentId(folder)

    override fun names(): Set<String> = there().keys

    override fun add(name: String, fill: (OutputStream) -> Unit): Long {
        val half = reach { DocumentsContract.createDocument(files, DocumentsContract.buildDocumentUriUsingTree(folder, root), PLAIN, name + Shelf.HALF) }
        try {
            // It gets its name once it is whole, so that half a file never passes for one.
            val bytes = files.write(half, fill)
            DocumentsContract.renameDocument(files, half, name)
            return bytes
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(files, half) }
            throw e
        }
    }

    override fun open(name: String): InputStream = files.openInputStream(there()[name] ?: error("$name is no longer in the folder")) ?: error("$name can't be opened")

    override fun remove(name: String) {
        there()[name]?.let { DocumentsContract.deleteDocument(files, it) }
    }

    private fun there(): Map<String, Uri> = reach {
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        files.query(DocumentsContract.buildChildDocumentsUriUsingTree(folder, root), columns, null, null, null)?.use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), DocumentsContract.buildDocumentUriUsingTree(folder, c.getString(1))) }
        }
    }

    private fun <T : Any> reach(ask: () -> T?): T = runCatching(ask).getOrNull() ?: error("the backup folder is gone. Pick it again")

    companion object {
        const val PLAIN = "application/octet-stream"

        /** The keepers of files that Android itself brings along: the phone's storage and a card in it, and the list of downloads. */
        private val KEEPERS = setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents")

        /** Whether [place] lies on the phone. Online services keep files under names of their own. */
        fun onPhone(place: Uri): Boolean = place.authority in KEEPERS
    }
}

/** Fills [file], reads it back to see that it is there as it was written, and returns how many bytes it has. */
internal fun ContentResolver.write(file: Uri, fill: (OutputStream) -> Unit): Long {
    var bytes = 0L
    val written = MessageDigest.getInstance("SHA-256")
    val out = openOutputStream(file, "w") ?: error("the backup file can't be opened")
    object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            written.update(b, off, len)
            bytes += len
        }
        override fun flush() = out.flush()
        override fun close() = out.close()
    }.use(fill)
    val there = MessageDigest.getInstance("SHA-256")
    openInputStream(file)?.use { input ->
        val some = ByteArray(64 * 1024)
        while (true) there.update(some, 0, input.read(some).also { if (it < 0) return@use })
    }
    check(written.digest().contentEquals(there.digest())) { "the file isn't there as it was written. The storage may be full or damaged" }
    return bytes
}
