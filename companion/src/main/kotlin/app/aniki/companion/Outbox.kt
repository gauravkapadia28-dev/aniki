package app.aniki.companion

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
        for (e in entries) insert(door, e.stream, e.t0, e.t1, e.zone, e.n, e.enc, e.body, e.key)
    }

    /** Closes what came before: it was heard between [from] and [to], out of [seen] in all. */
    fun close(door: Door, from: Long, to: Long, seen: Int) {
        insert(door, null, from, to, 0, seen, 0, null, null)
        // An app gone mad must not fill the phone while nobody fetches.
        writableDatabase.execSQL("DELETE FROM item WHERE id <= (SELECT max(id) FROM item) - $MOST")
    }

    private fun insert(door: Door, vararg rest: Any?) =
        writableDatabase.execSQL("INSERT INTO item(door, stream, t0, t1, zone, n, enc, body, key) VALUES(?,?,?,?,?,?,?,?,?)", arrayOf(door.id, *rest))

    /** Closes what a companion that was ended has left open. */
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
    }
}

/** Counts what comes in through [door], and puts what is worth keeping into the outbox. */
class Tally(private val outbox: Outbox, private val door: Door) {
    private var from = 0L
    private var to = 0L
    private var seen = 0

    @Synchronized
    fun heard(entries: List<Entry>, now: Long = System.currentTimeMillis()) {
        if (seen > 0 && now - from !in 0 until HOUR) close()
        if (seen == 0) from = now
        to = now
        seen++
        outbox.put(door, entries)
    }

    @Synchronized
    fun close() {
        if (seen > 0) outbox.close(door, from, to, seen)
        seen = 0
    }

    private companion object {
        const val HOUR = 60 * 60_000L
    }
}
