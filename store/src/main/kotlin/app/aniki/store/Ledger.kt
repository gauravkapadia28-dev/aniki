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
import java.io.File
import java.util.UUID

/** Totals of one stream over some days. [last] is the time of the newest record, or when it came in if it tells of something still to come. */
class Total(val stream: String, val records: Long, val samples: Long, val bytes: Long, val last: Long)

/** The record numbered [id] is a new version of an entry that had one from [from] to [to]. */
class Move(val id: Long, val from: Long, val to: Long)

/** A record as stored. [seen] is when, [read] the look that brought it, or null for the recorder's words about itself. */
class Stored(val id: Long, val entry: Entry, val seen: Long, val read: Long? = null)

/**
 * A line of the log of reads: one look through a door, or an hour of what arrived there by itself. [seen] is how much
 * was looked at, [kept] how much of it was stored, [first] and [last] the records between which it lies.
 */
class Read(
    val id: Long,
    val source: String,
    val door: String,
    val rights: String?,
    val about: String?,
    val from: Long,
    val to: Long,
    val seen: Long,
    val kept: Long,
    val first: Long?,
    val last: Long?,
    val trouble: String?,
)

/** How far a file of the backup reaches: the last record in it, and the last line of the log of reads that is complete. */
class Reach(val records: Long, val reads: Long)

/** A device that records, as the ledger knows it. [uid] is made up on first use and says nothing about the hardware. */
class Device(val uid: String, val kind: String, val label: String)

/** The one store on a device. Records go in and are never changed; see [Schema]. All methods may be called from any thread. */
class Ledger(
    context: Context,
    private val kind: String,
    private val label: String,
    private val app: String,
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

    val device: Device by lazy { Device(meta("uid") { UUID.randomUUID().toString() }, kind, label) }

    /** Ledgers that turned out to be damaged. They are left as they were, for repair or for the backups to fill in. */
    val damaged: List<File> get() = folder?.listFiles { f -> f.name.contains(DAMAGED) && f.name.endsWith(".db") }.orEmpty().sorted()

    override fun onCreate(db: SQLiteDatabase) {
        // Also reached when a damaged ledger was set aside in mid-run: what was remembered belongs to the old file.
        synchronized(streams) { streams.clear() }
        synchronized(devices) { devices.clear() }
        Schema.tables.forEach(db::execSQL)
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = error("no upgrade from $old to $new")

    // Records

    /**
     * Stores [entries] together, as brought by the look numbered [read]. Returns how many were new; an import seen
     * before is skipped.
     */
    fun append(entries: List<Entry>, read: Long? = null): Int = entries.filterNot(::gone).let { some -> if (some.isEmpty()) 0 else store(some, read) }

    /** Whether the owner has erased this import. It was read then, and isn't to come back. */
    private fun gone(e: Entry): Boolean {
        val key = e.key ?: return false
        val some = anyGone ?: (DatabaseUtils.longForQuery(db, "SELECT count(*) FROM (SELECT 1 FROM mark WHERE name >= ? AND name < ? LIMIT 1)", arrayOf(Erased.MARK, Erased.MARK + "g")) > 0).also { anyGone = it }
        return some && mark(Erased.MARK + Erased.print(e.stream, key)) != null
    }

    @Volatile private var anyGone: Boolean? = null

    /** [anew] is false for what only goes back in, and was counted when it came. */
    private fun store(entries: List<Entry>, read: Long?, anew: Boolean = true): Int = db.atomically {
        val device = deviceId(device)
        var stored = 0
        var samples = 0L
        var first: Long? = null
        var last: Long? = null
        compileStatement(
            "INSERT OR IGNORE INTO record(device, stream, t0, t1, zone, n, enc, body, key, seen, read) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
        ).use { insert ->
            for (e in entries) {
                val stream = streamId(e.stream)
                val id = insert.bind(arrayOf(device, stream, e.t0, e.t1, e.zone, e.n, e.enc, e.body, e.key, now(), read)).executeInsert()
                if (id == -1L) continue
                stored++
                samples += e.n
                if (first == null) first = id
                last = id
                tally(this, device, stream, e)
            }
        }
        if (read != null && stored > 0) execSQL("UPDATE read SET kept = kept + ?, first = coalesce(first, ?), last = ? WHERE id = ?", arrayOf(if (anew) samples else 0, first, last, read))
        stored
    }

    /** Everything that [work] stores, or nothing of it. */
    fun <T> together(work: () -> T): T = db.atomically { work() }

    // The log of reads

    /** Begins a line of the log: [source] looks through [door] at [at]. Returns its number. */
    fun opened(source: String, door: String, rights: String?, about: String?, at: Long): Long = db.compileStatement(
        "INSERT INTO read(device, source, door, rights, about, t0, t1, seen, kept) VALUES(?,?,?,?,?,?,?,0,0)",
    ).use { it.bind(arrayOf(deviceId(device), source, door, rights, about, at, at)).executeInsert() }

    /** Counts [seen] more for a line of the log, up to [at]. False when this ledger has no such line. */
    fun counted(read: Long, at: Long, seen: Int, trouble: String? = null): Boolean = db.compileStatement(
        "UPDATE read SET t1 = max(t1, ?), seen = seen + ?, trouble = coalesce(trouble, ?) WHERE id = ?",
    ).use { it.bind(arrayOf(at, seen, trouble, read)).executeUpdateDelete() } > 0

    /** The log of reads before line [before], newest first: all of it, or that of one [source]. */
    fun reads(source: String? = null, before: Long = Long.MAX_VALUE, limit: Int = 50): List<Read> = db.rawQuery(
        "$READS WHERE ${if (source == null) "" else "source = ? AND "}id < ? ORDER BY id DESC LIMIT ?",
        listOfNotNull(source, "$before", "$limit").toTypedArray(),
    ).map { read() }

    /** One line of the log by its number. */
    fun look(id: Long): Read? = db.rawQuery("$READS WHERE id = ?", arrayOf("$id")).map { read() }.firstOrNull()

    /** What the look [read] brought, newest first. */
    fun brought(read: Read, limit: Int = 50): List<Stored> = if (read.first == null || read.last == null) emptyList() else db.rawQuery(
        "$RECORDS WHERE r.id BETWEEN ? AND ? AND r.read = ? ORDER BY r.id DESC LIMIT ?", arrayOf("${read.first}", "${read.last}", "${read.id}", "$limit"),
    ).map { stored() }

    /** One record by its number. */
    fun record(id: Long): Stored? = db.rawQuery("$RECORDS WHERE r.id = ?", arrayOf("$id")).map { stored() }.firstOrNull()

    private fun tally(db: SQLiteDatabase, device: Long, stream: Long, e: Entry) {
        val day = Math.floorDiv(e.t0 + e.zone * 60_000L, DAY)
        val values = arrayOf<Any>(e.n, e.body.size, minOf(e.t1, now()), device, stream, day)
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
            "$RECORDS WHERE r.stream = ? AND r.t0 BETWEEN ? AND ? AND r.t1 >= ? ORDER BY r.t0 LIMIT ?",
            arrayOf("$id", "${from - DAY}", "$to", "$from", "$limit"),
        ).map { stored() }
    }

    /** As [read], but without the entries of which a later version lies anywhere, for streams whose keys end in `@` and a version. */
    fun current(stream: String, from: Long, to: Long): List<Stored> {
        val id = streams()[stream] ?: return emptyList()
        return db.rawQuery(
            "$RECORDS WHERE r.stream = ? AND r.t0 BETWEEN ? AND ? AND r.t1 >= ? AND NOT EXISTS" +
                "(SELECT 1 FROM record l WHERE l.stream = r.stream AND ${sameEntry("l", "r")} AND ${version("l")} > ${version("r")}) ORDER BY r.t0",
            arrayOf("$id", "${from - DAY}", "$to", "$from"),
        ).map { stored() }
    }

    /** That [a] is a version of the same entry as [b]: a range of keys, which the index finds. `A` comes right after `@`. */
    private fun sameEntry(a: String, b: String) = "$a.key >= substr($b.key, 1, instr($b.key, '@')) AND $a.key < substr($b.key, 1, instr($b.key, '@') - 1) || 'A'"

    private fun version(of: String) = "CAST(substr($of.key, instr($of.key, '@') + 1) AS INTEGER)"

    /** The newest record of [stream], or null. */
    fun newest(stream: String): Stored? {
        val id = streams()[stream] ?: return null
        return db.rawQuery("$RECORDS WHERE r.stream = ? ORDER BY r.t0 DESC LIMIT 1", arrayOf("$id")).map { stored() }.firstOrNull()
    }

    /** The names of all streams that have ever got something. */
    fun names(): Set<String> = streams().keys

    /** The numbers of all records of [stream]. */
    fun numbers(stream: String): List<Long> = streams()[stream]?.let { id -> db.rawQuery("SELECT id FROM record WHERE stream = ?", arrayOf("$id")).map { getLong(0) } }.orEmpty()

    /** The numbers of the records of [stream] that the ledger took in at [seen] or later. */
    fun numbersSeen(stream: String, seen: Long): List<Long> = streams()[stream]?.let { id -> db.rawQuery("SELECT id FROM record WHERE stream = ? AND seen >= ?", arrayOf("$id", "$seen")).map { getLong(0) } }.orEmpty()

    /** When the first of the records with these [numbers] begins, or came in if it tells of something still to come, leaving out the streams whose names begin with [but]. */
    fun firstOf(numbers: Collection<Long>, but: String): Long? = numbers.chunked(500).mapNotNull { some ->
        db.rawQuery("SELECT min(min(r.t0, r.seen)) FROM record r JOIN stream s ON s.id = r.stream WHERE r.id IN (${some.joinToString(",")}) AND substr(s.name, 1, ${but.length}) <> ?", arrayOf(but))
            .map { if (isNull(0)) null else getLong(0) }.firstOrNull()
    }.minOrNull()

    /** The number of the record of [stream] that was stored last, or 0. */
    fun lastOf(stream: String): Long = streams()[stream]?.let { DatabaseUtils.longForQuery(db, "SELECT coalesce(max(id), 0) FROM record WHERE stream = ?", arrayOf("$it")) } ?: 0

    /** The newest record of [stream] for each thing it tells of, which is what its keys begin with, up to the first `@`. */
    fun newestOfEach(stream: String): List<Stored> {
        val id = streams()[stream] ?: return emptyList()
        return db.rawQuery("$RECORDS WHERE r.id IN (SELECT max(id) FROM record WHERE stream = ? GROUP BY substr(key, 1, instr(key, '@') - 1))", arrayOf("$id")).map { stored() }
    }

    /**
     * Where the last record of [stream] ends that lies between [from] and [to], or null. A record that seems to come
     * from the future was made while the clock was wrong, so [newest] is not what an import should go on from.
     */
    fun until(stream: String, from: Long, to: Long): Long? {
        val id = streams()[stream] ?: return null
        return db.rawQuery("SELECT max(t1) FROM record WHERE stream = ? AND t0 >= ? AND t0 <= ? AND t1 <= ?", arrayOf("$id", "$from", "$to", "$to"))
            .map { if (isNull(0)) null else getLong(0) }.firstOrNull()
    }

    /**
     * For each record of [streams] later than number [after], where the earlier versions of its entry lie: all of them
     * through the index of the streams when [after] is 0, and else only what is new gets looked at.
     */
    fun moves(streams: Collection<String>, after: Long): List<Move> {
        val ids = streams.mapNotNull { streams()[it] }.joinToString(",")
        if (ids.isEmpty()) return emptyList()
        // The plus keeps SQLite on the numbers of the records. They are written in, because a bound one is text to it then.
        val which = if (after == 0L) "n.stream IN ($ids)" else "n.id > $after AND +n.stream IN ($ids)"
        return db.rawQuery(
            "SELECT n.id, o.t0, o.t1 FROM record n CROSS JOIN record o ON o.stream = n.stream AND ${sameEntry("o", "n")} AND ${version("o")} < ${version("n")} WHERE $which",
            null,
        ).map { Move(getLong(0), getLong(1), getLong(2)) }
    }

    /** Whether any of [streams] got a record later than number [after] that touches the time from [from] to [to]. */
    fun touched(streams: Collection<String>, from: Long, to: Long, after: Long = 0): Boolean = streams.any { name ->
        val id = streams()[name] ?: return@any false
        db.rawQuery("SELECT 1 FROM record WHERE stream = ? AND t0 BETWEEN ? AND ? AND t1 >= ? AND id > ? LIMIT 1", arrayOf("$id", "${from - DAY}", "$to", "$from", "$after")).map { true }.isNotEmpty()
    }

    /** When the first record of [streams] begins, apart from those that are from before [since]. */
    fun earliest(streams: Collection<String>, since: Long): Long? = streams.mapNotNull { name ->
        val id = streams()[name] ?: return@mapNotNull null
        db.rawQuery("SELECT min(t0) FROM record WHERE stream = ? AND t0 >= ?", arrayOf("$id", "$since")).map { if (isNull(0)) null else getLong(0) }.firstOrNull()
    }.minOrNull()

    /** Which of [keys] the ledger already holds for [stream]. */
    fun known(stream: String, keys: Collection<String>): Set<String> {
        val id = streams()[stream] ?: return emptySet()
        return keys.chunked(500).flatMapTo(HashSet()) { some ->
            db.rawQuery("SELECT key FROM record WHERE stream = ? AND key IN (${some.joinToString(",") { "?" }})", arrayOf("$id", *some.toTypedArray())).map { getString(0) }
        }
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

    /**
     * Takes the entries with the numbers [picked] out for good, which nothing else can do (L6). Of an entry that is only
     * meant in part, the rest goes back in: [instead] has it, each with the look that brought the entry. [files] are the
     * backups that still hold what was erased. All that stays is a note, see [Erased].
     */
    fun erase(picked: Set<Long>, instead: List<Pair<Entry, Long?>>, files: List<String>, at: Long, zone: Int): Erased {
        val never = Schema.tables.first { "record_never_deleted" in it }
        val note = db.atomically {
            // What is deleted is written over, and not only forgotten.
            rawQuery("PRAGMA secure_delete = ON", null).use { it.moveToFirst() }
            val prints = HashSet<String>()
            val less = HashMap<List<Long>, LongArray>()
            val stays = instead.mapNotNull { (e, _) -> e.key?.let { e.stream to it } }.toSet()
            var count = 0
            execSQL("DROP TRIGGER record_never_deleted")
            for (some in picked.chunked(500)) {
                val which = some.joinToString(",")
                rawQuery("SELECT r.device, r.stream, r.t0, r.zone, r.n, length(r.body), r.key, s.name FROM record r JOIN stream s ON s.id = r.stream WHERE r.id IN ($which)", null).use {
                    while (it.moveToNext()) {
                        count++
                        // What the owner adds by hand can come in again, because only they can do that. And what Aniki expects, it may work out anew,
                        // but not a review, which would then no longer be what was gathered at the time.
                        if (!it.isNull(6) && !it.getString(7).startsWith(Streams.FILE) && (!it.getString(7).startsWith(Streams.MADE) || it.getString(7) == "made.review") && (it.getString(7) to it.getString(6)) !in stays) prints += Erased.print(it.getString(7), it.getString(6))
                        val sums = less.getOrPut(listOf(it.getLong(0), it.getLong(1), Math.floorDiv(it.getLong(2) + it.getLong(3) * 60_000L, DAY))) { LongArray(3) }
                        sums[0] += 1L
                        sums[1] += it.getLong(4)
                        sums[2] += it.getLong(5)
                    }
                }
                execSQL("DELETE FROM record WHERE id IN ($which)")
            }
            execSQL(never)
            for ((day, sums) in less) {
                execSQL("UPDATE tally SET records = records - ?, samples = samples - ?, bytes = bytes - ? WHERE device = ? AND stream = ? AND day = ?", arrayOf<Any>(sums[0], sums[1], sums[2], day[0], day[1], day[2]))
                execSQL("DELETE FROM tally WHERE device = ? AND stream = ? AND day = ? AND records <= 0", arrayOf<Any>(day[0], day[1], day[2]))
            }
            for ((entry, read) in instead) store(listOf(entry), read, anew = false)
            for (print in prints) mark(Erased.MARK + print, "")
            Erased(count, Erased.ranges(picked), prints, files).also { store(it.entries(at, zone), null) }
        }
        anyGone = null
        // The file beside the ledger still has the old pages in it, until it is emptied.
        db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        return note
    }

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

    // Marks: how far an import has read

    fun mark(name: String): String? = db.rawQuery("SELECT value FROM mark WHERE name = ?", arrayOf(name)).map { getString(0) }.firstOrNull()

    fun marks(): Map<String, String> = db.rawQuery("SELECT name, value FROM mark", null).map { getString(0) to getString(1) }.toMap()

    fun mark(name: String, value: String) = db.execSQL("INSERT OR REPLACE INTO mark(name, value) VALUES(?,?)", arrayOf(name, value))

    /** Stores [entries] and moves the mark in one step, so a crash can neither lose nor repeat them. */
    fun appendAndMark(entries: List<Entry>, name: String, value: String, read: Long? = null): Int = db.atomically {
        append(entries, read).also { mark(name, value) }
    }

    // Backup

    /**
     * Writes everything beyond [after] into a new, self-contained SQLite file. Returns how far it reaches, or null
     * when there is nothing new. Devices, streams and lives go along whole, so any piece can be read without the
     * others. A line of the log of reads that may still be counting goes along again next time.
     */
    fun copyTo(file: File, after: Reach): Reach? {
        val top = newestId
        if (top <= after.records) return null
        val log = DatabaseUtils.longForQuery(db, "SELECT coalesce(max(id), 0) FROM read", null)
        val counting = DatabaseUtils.longForQuery(db, "SELECT coalesce(min(id), ${log + 1}) FROM read WHERE id > ? AND t1 >= ?", arrayOf("${after.reads}", "${now() - COUNTING}"))
        SQLiteDatabase.deleteDatabase(file)
        val out = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            out.atomically {
                Schema.tables.filterNot { it.startsWith("CREATE TRIGGER") }.forEach(::execSQL)
                execSQL("PRAGMA user_version = ${Schema.VERSION}")
                for (table in listOf("meta", "device", "stream", "life", "tally")) copy(db, this, table, null, null)
                copy(db, this, "read", "id > ? AND id <= ?", arrayOf("${after.reads}", "$log"))
                copy(db, this, "record", "id > ? AND id <= ?", arrayOf("${after.records}", "$top"))
            }
        } finally {
            out.close()
        }
        return Reach(top, counting - 1)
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

        /** The longest that a line of the log of reads may still count up. An hour ends sooner; a long import may not. */
        const val COUNTING = 3 * 60 * 60_000L
        const val RECORDS = "SELECT r.id, r.t0, r.t1, r.zone, r.n, r.enc, r.body, r.key, r.seen, r.read, s.name FROM record r JOIN stream s ON s.id = r.stream"
        const val READS = "SELECT id, source, door, rights, about, t0, t1, seen, kept, first, last, trouble FROM read"
    }
}

private fun Cursor.stored() = Stored(
    getLong(0), Entry(getString(10), getLong(1), getLong(2), getInt(3), getInt(4), getInt(5), getBlob(6), getString(7)), getLong(8), number(9),
)

private fun Cursor.read() = Read(
    getLong(0), getString(1), getString(2), getString(3), getString(4), getLong(5), getLong(6), getLong(7), getLong(8), number(9), number(10), getString(11),
)

private fun Cursor.number(i: Int): Long? = if (isNull(i)) null else getLong(i)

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
