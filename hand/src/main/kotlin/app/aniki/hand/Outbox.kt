package app.aniki.hand

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.aniki.core.Door
import app.aniki.core.Entry
import app.aniki.core.Parcel
import java.util.UUID

/**
 * What was heard and not fetched yet. Entries lie in the order in which they were made; a row without a stream closes
 * those before it and says from when to when was listened. What Aniki has stored is taken out when it asks for more.
 *
 * An entry that may still change lies here as well, under its door's name with ".open" behind it and under its key. It is
 * never handed over, never closed and never trimmed until it is finished.
 */
class Outbox(context: Context) : SQLiteOpenHelper(context, "outbox.db", null, 1) {
    /** A box that was made anew counts from one again. By its name Aniki knows that. */
    val name: String by lazy { readableDatabase.rawQuery("SELECT name FROM box", null).use { it.moveToFirst(); it.getString(0) } }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE box(name TEXT NOT NULL)")
        db.execSQL("INSERT INTO box(name) VALUES(?)", arrayOf(UUID.randomUUID().toString().take(8)))
        db.execSQL(
            """CREATE TABLE item(id INTEGER PRIMARY KEY AUTOINCREMENT, door TEXT NOT NULL, stream TEXT, t0 INTEGER NOT NULL, t1 INTEGER NOT NULL,
                zone INTEGER NOT NULL, n INTEGER NOT NULL, enc INTEGER NOT NULL, body BLOB, key TEXT)""",
        )
        db.execSQL("CREATE INDEX item_by_door ON item(door, id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, before: Int, now: Int) = Unit

    fun put(door: Door, entries: List<Entry>) {
        for (e in entries) insert(door.id, e.stream, e.t0, e.t1, e.zone, e.n, e.enc, e.body, e.key)
    }

    /** Everything that [work] writes, or nothing of it. */
    fun <T> together(work: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            return work().also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    /** [entries] are the open form of [key], in place of the one before. */
    fun open(door: Door, key: String, entries: List<Entry>) = together {
        dropOpen(door, key)
        for (e in entries) insert(door.id + OPEN, e.stream, e.t0, e.t1, e.zone, e.n, e.enc, e.body, key)
    }

    fun dropOpen(door: Door, key: String) = writableDatabase.execSQL("DELETE FROM item WHERE door = ? AND key = ?", arrayOf(door.id + OPEN, key))

    /**
     * Makes what is open finished, and closes it. It gets new numbers, because Aniki may have asked past the old ones.
     */
    fun finish(door: Door) = together {
        mend(door)
        val open = arrayOf(door.id + OPEN)
        writableDatabase.execSQL(
            "INSERT INTO item(door, stream, t0, t1, zone, n, enc, body, key) SELECT '${door.id}', stream, t0, t1, zone, n, enc, body, key FROM item WHERE door = ? ORDER BY id",
            open,
        )
        writableDatabase.execSQL("DELETE FROM item WHERE door = ?", open)
        mend(door)
    }

    /** Closes what came before: it was heard between [from] and [to], out of [seen] in all. */
    fun close(door: Door, from: Long, to: Long, seen: Int) {
        insert(door.id, null, from, to, 0, seen, 0, null, null)
        // An app gone mad must not fill the phone while nobody fetches. Rows are counted, not numbers: an open entry
        // that is written again and again uses up numbers.
        writableDatabase.execSQL("DELETE FROM item WHERE id <= (SELECT id FROM item ORDER BY id DESC LIMIT 1 OFFSET $MOST) AND door NOT LIKE '%$OPEN'")
    }

    private fun insert(door: String, vararg rest: Any?) =
        writableDatabase.execSQL("INSERT INTO item(door, stream, t0, t1, zone, n, enc, body, key) VALUES(?,?,?,?,?,?,?,?,?)", arrayOf(door, *rest))

    /** Closes what an app that was ended has left open. */
    fun mend(door: Door) {
        val open = writableDatabase.rawQuery(
            "SELECT min(t0), max(t0), count(*) FROM item WHERE door = ?1 AND stream IS NOT NULL AND id > coalesce((SELECT max(id) FROM item WHERE door = ?1 AND stream IS NULL), 0)",
            arrayOf(door.id),
        ).use { it.moveToFirst(); if (it.getInt(2) == 0) null else Triple(it.getLong(0), it.getLong(1), it.getInt(2)) } ?: return
        close(door, open.first, open.second, open.third)
    }

    /** Aniki has stored everything up to [upTo], so it is taken out. */
    fun drop(door: Door, upTo: Long) = writableDatabase.execSQL("DELETE FROM item WHERE door = ? AND id <= ?", arrayOf(door.id, upTo))

    fun beyond(door: Door, after: Long, limit: Int): List<Parcel.Row> =
        readableDatabase.rawQuery("SELECT id, stream, t0, t1, zone, n, enc, body, key FROM item WHERE door = ? AND id > ? ORDER BY id LIMIT ?", arrayOf(door.id, "$after", "$limit")).use {
            val rows = ArrayList<Parcel.Row>(it.count)
            while (it.moveToNext()) {
                rows += if (it.isNull(1)) {
                    Parcel.Row(it.getLong(0), null, it.getLong(2), it.getLong(3), it.getInt(5))
                } else {
                    Parcel.Row(it.getLong(0), Entry(it.getString(1), it.getLong(2), it.getLong(3), it.getInt(4), it.getInt(5), it.getInt(6), it.getBlob(7), it.getString(8)))
                }
            }
            rows
        }

    private companion object {
        const val MOST = 50_000
        const val OPEN = ".open"
    }
}

/** Counts what comes in through [door], and puts what is worth keeping into the outbox. */
class Tally(private val outbox: Outbox, private val door: Door) {
    private var from = 0L
    private var to = 0L
    private var seen = 0
    private var open = false

    /** The door was open, whether or not anything is heard through it. */
    @Synchronized
    fun looked(now: Long = System.currentTimeMillis()) {
        if (open && now - from !in 0 until HOUR) close()
        if (!open) from = now
        open = true
        to = now
    }

    @Synchronized
    fun heard(entries: List<Entry>, now: Long = System.currentTimeMillis()) {
        looked(now)
        seen++
        outbox.put(door, entries)
    }

    /** [entries] are what [key] holds so far. They stay here until [finish]. */
    @Synchronized
    fun open(key: String, entries: List<Entry>) = outbox.open(door, key, entries)

    /** [key] is done: [entries] take the place of its open form, and are handed over like anything heard. */
    @Synchronized
    fun finish(key: String, entries: List<Entry>, now: Long = System.currentTimeMillis()) = outbox.together {
        outbox.dropOpen(door, key)
        if (entries.isNotEmpty()) heard(entries, now)
    }

    /** Nothing of [key] is kept. */
    @Synchronized
    fun drop(key: String) = outbox.dropOpen(door, key)

    /** Finishes all that is open, as it stands. */
    @Synchronized
    fun finishOpen() {
        close()
        outbox.finish(door)
    }

    @Synchronized
    fun close() {
        if (open) outbox.close(door, from, to, seen)
        open = false
        seen = 0
    }

    private companion object {
        const val HOUR = 60 * 60_000L
    }
}
