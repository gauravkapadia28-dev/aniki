package app.aniki.store

import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.io.File

/**
 * Puts a ledger together again from the copies that [Ledger.copyTo] made of it, entry for entry, as `ledger.py` does on
 * a computer.
 *
 * It grows beside the ledger that is in use. [finish] gives it the name under which [takeOver] finds it at the next
 * start of the app, so half a ledger never comes into use.
 */
class Joined(private val context: Context) : Closeable {
    private val file = context.getDatabasePath(GROWING)
    private var open: SQLiteDatabase? = null
    private val db get() = checkNotNull(open) { "there is no first piece yet" }

    val newestId: Long get() = DatabaseUtils.longForQuery(db, "SELECT coalesce(max(id), 0) FROM record", null)
    val records: Long get() = DatabaseUtils.longForQuery(db, "SELECT count(*) FROM record", null)

    /** Adds the [piece] that follows on what is there. The first one is the ground for the others. */
    fun add(piece: File) {
        if (open == null) {
            SQLiteDatabase.deleteDatabase(file)
            file.parentFile?.mkdirs()
            piece.copyTo(file, overwrite = true)
            open = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
            check(db.version == Schema.VERSION) { "these files are from a newer version of Aniki" }
        } else {
            with(piece, PIECES)
        }
    }

    /** Adds what another install has recorded, with numbers of its own behind those that are there. It is the one that goes on. */
    fun behind(other: File) {
        val records = newestId
        val reads = DatabaseUtils.longForQuery(db, "SELECT coalesce(max(id), 0) FROM read", null)
        with(other, OTHERS.map { it.replace("{records}", "$records").replace("{reads}", "$reads") })
    }

    /** How far the imports of the install that goes on have read. */
    fun mark(name: String, value: String) = db.execSQL("INSERT OR REPLACE INTO mark(name, value) VALUES(?,?)", arrayOf(name, value))

    private fun with(piece: File, steps: List<String>) {
        db.execSQL("ATTACH ? AS piece", arrayOf(piece.path))
        try {
            db.beginTransaction()
            try {
                steps.forEach(db::execSQL)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.execSQL("DETACH piece")
        }
    }

    /** Looks it over, and lays it ready. Returns how many entries it holds. */
    fun finish(): Long {
        val found = DatabaseUtils.stringForQuery(db, "PRAGMA quick_check(1)", null)
        check(found == "ok") { "the files don't fit together: $found" }
        Schema.tables.filter { it.startsWith("CREATE TRIGGER") }.forEach(db::execSQL)
        val count = records
        close()
        val ready = context.getDatabasePath(READY)
        SQLiteDatabase.deleteDatabase(ready)
        check(file.renameTo(ready)) { "the phone wouldn't put it in its place" }
        return count
    }

    override fun close() {
        open?.close()
        open = null
    }

    companion object {
        private const val GROWING = "ledger-joining.db"
        private const val READY = "ledger-joined.db"

        /**
         * Puts a ledger that lies ready in the place of the one called [name], before anybody opens it. The old one is set
         * aside and not deleted. Returns whether there was one.
         */
        fun takeOver(context: Context, name: String = "ledger.db", now: Long = System.currentTimeMillis()): Boolean {
            val ready = context.getDatabasePath(READY)
            if (!ready.exists()) return false
            val place = context.getDatabasePath(name)
            for (tail in listOf("", "-wal", "-shm")) File(place.path + tail).takeIf { it.exists() }?.renameTo(File("${place.path.removeSuffix(".db")}-before-$now.db$tail"))
            return ready.renameTo(place)
        }

        /** The same steps as in `ledger.py`. */
        private val PIECES = listOf(
            "INSERT OR IGNORE INTO main.meta SELECT * FROM piece.meta",
            "INSERT OR IGNORE INTO main.stream SELECT * FROM piece.stream",
            "INSERT OR IGNORE INTO main.device SELECT * FROM piece.device",
            """INSERT INTO main.life SELECT * FROM piece.life WHERE true ON CONFLICT(id) DO UPDATE
                SET alive = excluded.alive, ended = coalesce(excluded.ended, ended) WHERE excluded.alive >= alive""",
            """INSERT INTO main.tally SELECT * FROM piece.tally WHERE true ON CONFLICT(device, stream, day) DO UPDATE
                SET records = excluded.records, samples = excluded.samples, bytes = excluded.bytes, last = excluded.last WHERE excluded.records > records""",
            """INSERT INTO main.read SELECT * FROM piece.read WHERE true ON CONFLICT(id) DO UPDATE
                SET t1 = excluded.t1, seen = excluded.seen, kept = excluded.kept, first = excluded.first, last = excluded.last, trouble = excluded.trouble
                WHERE excluded.t1 >= t1 AND excluded.seen >= seen AND excluded.kept >= kept""",
            "INSERT OR IGNORE INTO main.record SELECT * FROM piece.record",
        )

        private const val DEVICE = "(SELECT m.id FROM main.device m JOIN piece.device p ON p.uid = m.uid WHERE p.id = o.device)"
        private const val STREAM = "(SELECT m.id FROM main.stream m JOIN piece.stream p ON p.name = m.name WHERE p.id = o.stream)"

        // What an import brought to both is there once, under the number it had first.
        private val OTHERS = listOf(
            "INSERT OR IGNORE INTO main.device(uid, kind, label, first_seen) SELECT uid, kind, label, first_seen FROM piece.device",
            "INSERT OR IGNORE INTO main.stream(name, kind, columns, about) SELECT name, kind, columns, about FROM piece.stream",
            "INSERT INTO main.life(device, origin, started, alive, app, reason, ended) SELECT $DEVICE, o.origin, o.started, o.alive, o.app, o.reason, o.ended FROM piece.life o ORDER BY o.id",
            """INSERT INTO main.read(id, device, source, door, rights, about, t0, t1, seen, kept, first, last, trouble)
                SELECT o.id + {reads}, $DEVICE, o.source, o.door, o.rights, o.about, o.t0, o.t1, o.seen, o.kept, o.first + {records}, o.last + {records}, o.trouble FROM piece.read o ORDER BY o.id""",
            """INSERT OR IGNORE INTO main.record(id, device, origin, stream, t0, t1, zone, n, enc, body, key, seen, read)
                SELECT o.id + {records}, $DEVICE, o.origin, $STREAM, o.t0, o.t1, o.zone, o.n, o.enc, o.body, o.key, o.seen, o.read + {reads} FROM piece.record o ORDER BY o.id""",
            "INSERT OR REPLACE INTO main.tally(device, stream, day, records, samples, bytes, last) SELECT $DEVICE, $STREAM, o.day, o.records, o.samples, o.bytes, o.last FROM piece.tally o",
            "INSERT OR REPLACE INTO main.meta SELECT * FROM piece.meta",
        )
    }
}
