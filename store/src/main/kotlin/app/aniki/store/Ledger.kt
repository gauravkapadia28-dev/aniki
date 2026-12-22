package app.aniki.store

import android.content.Context
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteStatement
import app.aniki.core.Entry
import app.aniki.core.Life
import app.aniki.core.Streams
import app.aniki.core.link.Device
import app.aniki.core.link.LifeRow
import app.aniki.core.link.Row
import java.io.File
import java.util.UUID

/** Totals of one stream over some days. [last] is the time of the newest record. */
class Total(val stream: String, val records: Long, val samples: Long, val bytes: Long, val last: Long)

/** A record as stored. */
class Stored(val id: Long, val entry: Entry, val seen: Long)

/**
 * The one store on a device. Records go in and are never changed; see [Schema].
 *
 * [archive] is true on the phone, which keeps everything. All methods may be called from any thread.
 */
class Ledger(
    context: Context,
    private val kind: String,
    private val label: String,
    private val app: String,
    private val archive: Boolean,
    name: String? = "ledger.db",
    private val now: () -> Long = System::currentTimeMillis,
) : SQLiteOpenHelper(context, name, null, Schema.VERSION, SetAside) {

    init {
        setWriteAheadLoggingEnabled(true)
    }

    private val folder: File? = name?.let { context.getDatabasePath(it).parentFile }
    private val db get() = writableDatabase
    private val streams = HashMap<String, Long>()
    private val devices = HashMap<String, Long>()

    /** This device. The number is made up on first use and says nothing about the hardware. */
    val device: Device by lazy { Device(meta("uid") { UUID.randomUUID().toString() }, kind, label, app) }

    /** Ledgers that turned out to be damaged. They are left as they were, for repair or for the backups to fill in. */
    val damaged: List<File> get() = folder?.listFiles { f -> f.name.contains(DAMAGED) && f.name.endsWith(".db") }.orEmpty().sorted()

    override fun onCreate(db: SQLiteDatabase) {
        // Also reached when a damaged ledger was set aside in mid-run: what was remembered belongs to the old file.
        synchronized(streams) { streams.clear() }
        synchronized(devices) { devices.clear() }
        Schema.tables.forEach(db::execSQL)
        if (archive) db.execSQL(Schema.KEEP_ALL)
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = error("no upgrade from $old to $new")

    // Records

    /** Stores [entries] together. Returns how many were new; an import seen before is skipped. */
    fun append(entries: List<Entry>): Int = if (entries.isEmpty()) 0 else insert(deviceId(device), entries.map { Row(0, it, now()) }, ours = true)

    private fun insert(device: Long, rows: List<Row>, ours: Boolean): Int = db.atomically {
        var stored = 0
        compileStatement(
            "INSERT OR IGNORE INTO record(device, origin, stream, t0, t1, zone, n, enc, body, key, seen) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
        ).use { insert ->
            for (row in rows) {
                val e = row.entry
                val stream = streamId(e.stream)
                insert.clearBindings()
                insert.bindLong(1, device)
                if (!ours) insert.bindLong(2, row.id)
                insert.bindLong(3, stream)
                insert.bindLong(4, e.t0)
                insert.bindLong(5, e.t1)
                insert.bindLong(6, e.zone.toLong())
                insert.bindLong(7, e.n.toLong())
                insert.bindLong(8, e.enc.toLong())
                insert.bindBlob(9, e.body)
                e.key?.let { insert.bindString(10, it) }
                insert.bindLong(11, row.seen)
                if (insert.executeInsert() != -1L) {
                    stored++
                    tally(this, device, stream, e)
                }
            }
        }
        stored
    }

    private fun tally(db: SQLiteDatabase, device: Long, stream: Long, e: Entry) {
        val day = Math.floorDiv(e.t0 + e.zone * 60_000L, DAY)
        val values = arrayOf<Any>(e.n, e.body.size, e.t1, device, stream, day)
        val changed = db.compileStatement(
            "UPDATE tally SET records = records + 1, samples = samples + ?, bytes = bytes + ?, last = max(last, ?) WHERE device = ? AND stream = ? AND day = ?",
        ).use { it.bind(values).executeUpdateDelete() }
        if (changed == 0) {
            db.execSQL("INSERT INTO tally(records, samples, bytes, last, device, stream, day) VALUES(1,?,?,?,?,?,?)", values)
        }
    }

    /** Records of [stream] that overlap the time from [from] to [to], oldest first. */
    fun read(stream: String, from: Long, to: Long, limit: Int = 5_000): List<Stored> {
        val id = streams()[stream] ?: return emptyList()
        // A record spans at most a few hours, so looking a day back finds the ones that began earlier.
        return db.rawQuery(
            "SELECT id, t0, t1, zone, n, enc, body, key, seen FROM record WHERE stream = ? AND t0 BETWEEN ? AND ? AND t1 >= ? ORDER BY t0 LIMIT ?",
            arrayOf("$id", "${from - DAY}", "$to", "$from", "$limit"),
        ).map { Stored(getLong(0), entry(stream, 1), getLong(8)) }
    }

    /** The newest record of [stream], or null. */
    fun newest(stream: String): Stored? {
        val id = streams()[stream] ?: return null
        return db.rawQuery(
            "SELECT id, t0, t1, zone, n, enc, body, key, seen FROM record WHERE stream = ? ORDER BY t0 DESC LIMIT 1",
            arrayOf("$id"),
        ).map { Stored(getLong(0), entry(stream, 1), getLong(8)) }.firstOrNull()
    }

    /** Totals per stream for devices of [kind], from [fromDay] on. Days count from 1970 in local time. */
    fun totals(kind: String, fromDay: Long = 0): List<Total> = db.rawQuery(
        """SELECT s.name, sum(t.records), sum(t.samples), sum(t.bytes), max(t.last)
            FROM tally t JOIN stream s ON s.id = t.stream JOIN device d ON d.id = t.device
            WHERE d.kind = ? AND t.day >= ? GROUP BY s.name ORDER BY s.name""",
        arrayOf(kind, "$fromDay"),
    ).map { Total(getString(0), getLong(1), getLong(2), getLong(3), getLong(4)) }

    val newestId: Long get() = DatabaseUtils.longForQuery(db, "SELECT coalesce(max(id), 0) FROM record", null)

    /** Bytes on disk, including the write-ahead file. */
    fun sizeOnDisk(): Long = databaseName?.let { File(db.path).length() + File(db.path + "-wal").length() } ?: 0

    // Lives of the recorder

    fun begin(started: Long, reason: String): Long = db.compileStatement(
        "INSERT INTO life(device, started, alive, app, reason) VALUES(?,?,?,?,?)",
    ).use { it.bind(arrayOf(deviceId(device), started, started, app, reason)).executeInsert() }

    fun alive(life: Long, at: Long) = db.execSQL("UPDATE life SET alive = max(alive, ?) WHERE id = ?", arrayOf(at, life))

    fun ended(life: Long, why: String) = db.execSQL("UPDATE life SET ended = ? WHERE id = ? AND ended IS NULL", arrayOf(why, life))

    /** The run before the newest one on this device, if it has no known end yet. */
    fun openEnded(before: Long): Long? = db.rawQuery(
        "SELECT id FROM life WHERE device = ? AND id < ? AND ended IS NULL ORDER BY id DESC LIMIT 1",
        arrayOf("${deviceId(device)}", "$before"),
    ).map { getLong(0) }.firstOrNull()

    fun lives(kind: String): List<Life> = db.rawQuery(
        "SELECT l.started, l.alive, l.reason, l.ended FROM life l JOIN device d ON d.id = l.device WHERE d.kind = ? ORDER BY l.started",
        arrayOf(kind),
    ).map { Life(getLong(0), getLong(1), getString(2), getString(3)) }

    /** One run by its number, or null if this ledger doesn't know it. */
    fun life(id: Long): Life? = db.rawQuery("SELECT started, alive, reason, ended FROM life WHERE id = ?", arrayOf("$id"))
        .map { Life(getLong(0), getLong(1), getString(2), getString(3)) }.firstOrNull()

    fun lifeRows(): List<LifeRow> = db.rawQuery(
        "SELECT id, started, alive, app, reason, ended FROM life WHERE device = ? ORDER BY id DESC LIMIT 200",
        arrayOf("${deviceId(device)}"),
    ).map { LifeRow(getLong(0), getLong(1), getLong(2), getString(3), getString(4), getString(5)) }

    // Marks: how far an import has read

    fun mark(name: String): String? = db.rawQuery("SELECT value FROM mark WHERE name = ?", arrayOf(name)).map { getString(0) }.firstOrNull()

    fun mark(name: String, value: String) = db.execSQL("INSERT OR REPLACE INTO mark(name, value) VALUES(?,?)", arrayOf(name, value))

    /** Stores [entries] and moves the mark in one step, so a crash can neither lose nor repeat them. */
    fun appendAndMark(entries: List<Entry>, name: String, value: String): Int = db.atomically {
        append(entries).also { mark(name, value) }
    }

    // Transfer between watch and phone

    fun last(from: Device): Long = DatabaseUtils.longForQuery(db, "SELECT coalesce(max(origin), 0) FROM record WHERE device = ?", arrayOf("${deviceId(from)}"))

    fun store(from: Device, rows: List<Row>): Int = insert(deviceId(from), rows, ours = false)

    fun storeLives(from: Device, lives: List<LifeRow>) = db.atomically {
        val id = deviceId(from)
        for (l in lives) {
            val changed = compileStatement("UPDATE life SET alive = ?, ended = ? WHERE device = ? AND origin = ?").use {
                it.bind(arrayOf(l.alive, l.ended, id, l.id)).executeUpdateDelete()
            }
            if (changed == 0) {
                execSQL(
                    "INSERT INTO life(device, origin, started, alive, app, reason, ended) VALUES(?,?,?,?,?,?,?)",
                    arrayOf(id, l.id, l.started, l.alive, l.app, l.reason, l.ended),
                )
            }
        }
    }

    /** This device's own records after [id], up to about [maxBytes] but at least one if there is any. */
    fun rowsAfter(id: Long, maxBytes: Int): List<Row> {
        val names = streams().entries.associate { (name, n) -> n to name }
        val rows = ArrayList<Row>()
        var bytes = 0
        db.rawQuery(
            "SELECT id, t0, t1, zone, n, enc, body, key, seen, stream FROM record WHERE id > ? AND origin IS NULL ORDER BY id LIMIT 2000",
            arrayOf("$id"),
        ).use { c ->
            while (c.moveToNext()) {
                val row = Row(c.getLong(0), c.entry(names.getValue(c.getLong(9)), 1), c.getLong(8))
                if (rows.isNotEmpty() && bytes + row.entry.body.size > maxBytes) break
                rows += row
                bytes += row.entry.body.size
            }
        }
        return rows
    }

    /** Lets go of records up to [id] that are older than [before]. Refused on the phone. */
    fun forget(id: Long, before: Long): Int {
        check(!archive) { "the phone keeps everything" }
        return db.delete("record", "id <= ? AND t1 < ?", arrayOf("$id", "$before"))
    }

    // Backup

    /**
     * Writes everything after record [after] into a new, self-contained SQLite file. Returns the number of
     * the last record in it, or null when there is nothing new. Devices, streams and lives go along whole,
     * so any piece can be read without the others.
     */
    fun copyTo(file: File, after: Long): Long? {
        val top = newestId
        if (top <= after) return null
        SQLiteDatabase.deleteDatabase(file)
        val out = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            out.atomically {
                Schema.tables.filterNot { it.startsWith("CREATE TRIGGER") }.forEach(::execSQL)
                execSQL("PRAGMA user_version = ${Schema.VERSION}")
                for (table in listOf("meta", "device", "stream", "life", "tally")) copy(db, this, table, null, null)
                copy(db, this, "record", "id > ? AND id <= ?", arrayOf("$after", "$top"))
            }
        } finally {
            out.close()
        }
        return top
    }

    private fun copy(from: SQLiteDatabase, to: SQLiteDatabase, table: String, where: String?, args: Array<String>?) {
        from.rawQuery("SELECT * FROM $table" + (where?.let { " WHERE $it" } ?: ""), args).use { c ->
            val holes = List(c.columnCount) { "?" }.joinToString(",")
            to.compileStatement("INSERT INTO $table VALUES($holes)").use { insert ->
                while (c.moveToNext()) {
                    insert.clearBindings()
                    for (i in 0 until c.columnCount) {
                        when (c.getType(i)) {
                            Cursor.FIELD_TYPE_INTEGER -> insert.bindLong(i + 1, c.getLong(i))
                            Cursor.FIELD_TYPE_FLOAT -> insert.bindDouble(i + 1, c.getDouble(i))
                            Cursor.FIELD_TYPE_STRING -> insert.bindString(i + 1, c.getString(i))
                            Cursor.FIELD_TYPE_BLOB -> insert.bindBlob(i + 1, c.getBlob(i))
                        }
                    }
                    insert.executeInsert()
                }
            }
        }
    }

    // Names and numbers

    private fun meta(name: String, make: () -> String): String =
        db.rawQuery("SELECT value FROM meta WHERE name = ?", arrayOf(name)).map { getString(0) }.firstOrNull()
            ?: make().also { db.execSQL("INSERT INTO meta(name, value) VALUES(?,?)", arrayOf(name, it)) }

    private fun deviceId(d: Device): Long = synchronized(devices) {
        devices.getOrPut(d.uid) {
            val known = db.rawQuery("SELECT id FROM device WHERE uid = ?", arrayOf(d.uid)).map { getLong(0) }.firstOrNull()
            if (known != null) {
                db.execSQL("UPDATE device SET label = ? WHERE id = ?", arrayOf(d.label, known))
                known
            } else {
                db.compileStatement("INSERT INTO device(uid, kind, label, first_seen) VALUES(?,?,?,?)").use {
                    it.bind(arrayOf(d.uid, d.kind, d.label, now())).executeInsert()
                }
            }
        }
    }

    private fun streams(): Map<String, Long> = synchronized(streams) {
        if (streams.isEmpty()) db.rawQuery("SELECT name, id FROM stream", null).use { while (it.moveToNext()) streams[it.getString(0)] = it.getLong(1) }
        HashMap(streams)
    }

    private fun streamId(name: String): Long {
        streams()[name]?.let { return it }
        val spec = Streams.describe(name)
        val columns = spec.columns.joinToString(";") { "${it.name}|${it.unit}|${it.decimals}" }
        val id = db.compileStatement("INSERT INTO stream(name, kind, columns, about) VALUES(?,?,?,?)").use {
            it.bind(arrayOf(name, spec.kind.name.lowercase(), columns, spec.about)).executeInsert()
        }
        synchronized(streams) { streams[name] = id }
        return id
    }

    /** All of [work] or none of it. After a failure the remembered numbers may point at rows that never came to be, so they are dropped. */
    private fun <T> SQLiteDatabase.atomically(work: SQLiteDatabase.() -> T): T {
        beginTransactionNonExclusive()
        var done = false
        try {
            val result = work()
            setTransactionSuccessful()
            done = true
            return result
        } finally {
            endTransaction()
            if (!done) {
                synchronized(streams) { streams.clear() }
                synchronized(devices) { devices.clear() }
            }
        }
    }

    /** Android's own answer to a damaged file is to delete it. This one moves it out of the way instead. */
    private object SetAside : DatabaseErrorHandler {
        override fun onCorruption(db: SQLiteDatabase) {
            val path = db.path ?: return
            // A file that is found damaged while it is being opened must not be closed, or Android can't go on to open the new one.
            if (db.isOpen) runCatching { db.close() }
            val name = path.removeSuffix(".db") + DAMAGED + System.currentTimeMillis() + ".db"
            for (end in listOf("-wal", "-shm", "-journal", "")) {
                val file = File(path + end)
                if (file.exists() && !file.renameTo(File(name + end))) file.copyTo(File(name + end), overwrite = true).also { file.delete() }
            }
        }
    }

    private companion object {
        const val DAY = 24 * 60 * 60_000L
        const val DAMAGED = "-damaged-"
    }
}

private fun Cursor.entry(stream: String, at: Int) =
    Entry(stream, getLong(at), getLong(at + 1), getInt(at + 2), getInt(at + 3), getInt(at + 4), getBlob(at + 5), getString(at + 6))

private inline fun <T> Cursor.map(read: Cursor.() -> T): List<T> = use {
    val out = ArrayList<T>(it.count)
    while (it.moveToNext()) out += it.read()
    out
}

private fun SQLiteStatement.bind(values: Array<out Any?>): SQLiteStatement = apply {
    clearBindings()
    values.forEachIndexed { i, v ->
        when (v) {
            null -> bindNull(i + 1)
            is String -> bindString(i + 1, v)
            is ByteArray -> bindBlob(i + 1, v)
            is Number -> bindLong(i + 1, v.toLong())
            else -> error("can't bind ${v::class.java}")
        }
    }
}
