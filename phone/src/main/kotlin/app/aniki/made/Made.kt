package app.aniki.made

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.aniki.core.Json
import app.aniki.engine.Atlas
import app.aniki.engine.Chapter
import app.aniki.engine.Chronicle
import app.aniki.engine.Day
import app.aniki.engine.Episode
import app.aniki.engine.Kind
import app.aniki.engine.Place
import app.aniki.engine.Role
import app.aniki.engine.Sighted
import app.aniki.engine.Zones
import java.util.TreeMap

/** An episode as it is kept here. [id] is good until the chapter is written anew. */
class Kept(val id: Long, val chapter: Long, val episode: Episode)

/** A chapter that is written: from when to when, whether it is finished, and the newest record of the ledger it knows. */
class Written(val number: Long, val from: Long, val to: Long, val settled: Boolean, val through: Long)

/**
 * What the engine has made of the ledger. None of it is a reading: the whole file can be thrown away and is made anew
 * from the ledger, with the same result (E1). That is also what happens when a new version would make something else.
 */
class Made(context: Context, name: String? = "made.db") : SQLiteOpenHelper(context, name, null, Chronicle.VERSION * 100 + SHAPE) {
    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) = TABLES.forEach(db::execSQL)
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = anew(db)
    override fun onDowngrade(db: SQLiteDatabase, old: Int, new: Int) = anew(db)

    private fun anew(db: SQLiteDatabase) {
        for (table in ALL) db.execSQL("DROP TABLE IF EXISTS $table")
        onCreate(db)
    }

    fun clear() = writableDatabase.atomically { for (table in ALL) execSQL("DELETE FROM $table") }

    fun chapters(): List<Written> = readableDatabase.rawQuery("SELECT chapter, t0, t1, settled, through FROM chapter ORDER BY chapter", null)
        .map { Written(getLong(0), getLong(1), getLong(2), getInt(3) == 1, getLong(4)) }

    /** Puts [chapter] in the place of an earlier version of it. */
    fun put(chapter: Chapter, through: Long) = writableDatabase.atomically {
        val number = chapter.number
        for (table in ALL) execSQL("DELETE FROM $table WHERE chapter = ?", arrayOf(number))
        execSQL("INSERT INTO chapter(chapter, t0, t1, settled, through) VALUES(?,?,?,?,?)", arrayOf(number, chapter.from, chapter.to, if (chapter.settled) 1 else 0, through))
        compileStatement("INSERT INTO episode(chapter, kind, t0, t1, certainty, what, detail, entries) VALUES(?,?,?,?,?,?,?,?)").use { insert ->
            for (e in chapter.episodes) {
                insert.clearBindings()
                insert.bindLong(1, number)
                insert.bindLong(2, e.kind.ordinal.toLong())
                insert.bindLong(3, e.from)
                insert.bindLong(4, e.to)
                insert.bindDouble(5, e.certainty)
                e.what?.let { insert.bindString(6, it) }
                if (e.detail.isNotEmpty()) insert.bindString(7, Json.obj(*e.detail.map { (k, v) -> k to v }.toTypedArray()))
                insert.bindString(8, e.entries.joinToString(" "))
                insert.executeInsert()
            }
        }
        // Two chapters agree on where one ends and the other begins, but an unfinished one can reach into the next.
        for (d in chapter.days) execSQL("INSERT OR REPLACE INTO day(number, chapter, t0, t1, woke) VALUES(?,?,?,?,?)", arrayOf(d.number, number, d.from, d.to, if (d.woke) 1 else 0))
        for (p in chapter.places) {
            val role = chapter.roles[p.id]
            execSQL(
                "INSERT INTO place(chapter, id, latitude, longitude, routers, visits, role, sure) VALUES(?,?,?,?,?,?,?,?)",
                arrayOf(number, p.id, p.latitude, p.longitude, p.routers.sorted().joinToString(" "), p.visits, role?.first?.name, role?.second),
            )
        }
        for ((t, minutes) in chapter.zones) execSQL("INSERT INTO zone(chapter, t0, minutes) VALUES(?,?,?)", arrayOf(number, t, minutes))
    }

    fun remove(chapter: Long) = writableDatabase.atomically { for (table in ALL) execSQL("DELETE FROM $table WHERE chapter = ?", arrayOf(chapter)) }

    /** What the clock on the wall said, through all chapters. */
    fun zones(): Zones = Zones(readableDatabase.rawQuery("SELECT t0, minutes FROM zone ORDER BY t0", null).map { getLong(0) to getInt(1) }.toMap(TreeMap()))

    /** What some places are to their owner, by chapter and the place's number in it, with how sure that is. */
    fun roles(): Map<Pair<Long, Int>, Pair<Role, Double>> = readableDatabase.rawQuery("SELECT chapter, id, role, sure FROM place WHERE role IS NOT NULL", null)
        .map { (getLong(0) to getInt(1)) to (Role.valueOf(getString(2)) to getDouble(3)) }.toMap()

    /** The episodes that touch the time from [from] to [to], the earliest first. */
    fun episodes(from: Long, to: Long, kinds: Collection<Kind> = Kind.entries): List<Kept> = readableDatabase.rawQuery(
        "SELECT $EPISODE FROM episode WHERE t0 < ? AND t1 > ? AND t0 > ? AND kind IN (${kinds.joinToString(",") { "${it.ordinal}" }}) ORDER BY t0, kind", arrayOf("$to", "$from", "${from - LONGEST}"),
    ).map { kept() }

    /** The last episodes of a [kind] that are about [what], the newest first. */
    fun about(kind: Kind, what: String, limit: Int = 200): List<Kept> =
        readableDatabase.rawQuery("SELECT $EPISODE FROM episode WHERE kind = ? AND what = ? ORDER BY t0 DESC LIMIT ?", arrayOf("${kind.ordinal}", what, "$limit")).map { kept() }

    fun days(from: Long, to: Long): List<Day> =
        readableDatabase.rawQuery("SELECT number, t0, t1, woke FROM day WHERE t0 < ? AND t1 > ? ORDER BY t0", arrayOf("$to", "$from")).map { day() }

    /** The day of the date [number], or the nearest before it. */
    fun day(number: Long): Day? = readableDatabase.rawQuery("SELECT number, t0, t1, woke FROM day WHERE number <= ? ORDER BY number DESC LIMIT 1", arrayOf("$number")).map { day() }.firstOrNull()

    /** The first and the last date there is. */
    fun dates(): LongRange? = readableDatabase.rawQuery("SELECT min(number), max(number) FROM day", null).map { if (isNull(0)) null else getLong(0)..getLong(1) }.firstOrNull()

    /** Every place of every chapter. */
    fun places(): List<Pair<Long, Int>> = readableDatabase.rawQuery("SELECT chapter, id FROM place", null).map { getLong(0) to getInt(1) }

    /** The stays of one chapter at one of its places. */
    fun stays(chapter: Long, place: Int): List<Kept> =
        readableDatabase.rawQuery("SELECT $EPISODE FROM episode WHERE chapter = ? AND kind = ${Kind.STAY.ordinal} AND what = ? ORDER BY t0", arrayOf("$chapter", "$place")).map { kept() }

    /** Which places of different chapters are the same. */
    fun atlas(): Atlas {
        val stays = readableDatabase.rawQuery("SELECT chapter, what, count(*) FROM episode WHERE kind = ${Kind.STAY.ordinal} AND what IS NOT NULL GROUP BY chapter, what", null)
            .map { Triple(getLong(0), getString(1).toInt(), getInt(2)) }.groupBy { it.first }
        val places = readableDatabase.rawQuery("SELECT chapter, id, latitude, longitude, routers, visits FROM place ORDER BY chapter, id", null)
            .map { getLong(0) to Place(getInt(1), getDouble(2), getDouble(3), getString(4).split(' ').filter { it.isNotEmpty() }.toSet(), getInt(5)) }.groupBy({ it.first }, { it.second })
        return Atlas(places.map { (chapter, some) -> Sighted(chapter, some, stays[chapter].orEmpty().associate { it.second to it.third }) })
    }

    private fun Cursor.day() = Day(getLong(0), getLong(1), getLong(2), getInt(3) == 1)

    private fun Cursor.kept() = Kept(
        getLong(0), getLong(1),
        Episode(
            Kind.entries[getInt(2)], getLong(3), getLong(4), getDouble(5), if (isNull(6)) null else getString(6),
            if (isNull(7)) emptyMap() else Json.fields(getString(7)), getString(8).split(' ').filter { it.isNotEmpty() }.map { it.toLong() },
        ),
    )

    private fun <T> SQLiteDatabase.atomically(work: SQLiteDatabase.() -> T): T {
        beginTransactionNonExclusive()
        try {
            return work().also { setTransactionSuccessful() }
        } finally {
            endTransaction()
        }
    }

    private fun <T> Cursor.map(read: Cursor.() -> T): List<T> = use { ArrayList<T>(count).apply { while (moveToNext()) add(read()) } }

    /** The episode of a [kind] about [what] that begins at [from]. Its number changes when its chapter is written anew, its beginning rarely does. */
    fun at(kind: Kind, from: Long, what: String?): Kept? =
        readableDatabase.rawQuery("SELECT $EPISODE FROM episode WHERE kind = ? AND t0 = ? ORDER BY ifnull(what, '') = ? DESC LIMIT 1", arrayOf("${kind.ordinal}", "$from", what.orEmpty())).map { kept() }.firstOrNull()

    private companion object {
        val ALL = listOf("chapter", "episode", "day", "place", "zone")
        const val SHAPE = 1
        const val EPISODE = "id, chapter, kind, t0, t1, certainty, what, detail, entries"

        /** Nothing here is longer: a stay is cut where a chapter ends. */
        const val LONGEST = 32L * 24 * 60 * 60_000

        val TABLES = listOf(
            "CREATE TABLE chapter(chapter INTEGER PRIMARY KEY, t0 INTEGER NOT NULL, t1 INTEGER NOT NULL, settled INTEGER NOT NULL, through INTEGER NOT NULL)",
            """CREATE TABLE episode(id INTEGER PRIMARY KEY, chapter INTEGER NOT NULL, kind INTEGER NOT NULL, t0 INTEGER NOT NULL, t1 INTEGER NOT NULL,
                certainty REAL NOT NULL, what TEXT, detail TEXT, entries TEXT NOT NULL)""",
            "CREATE INDEX episode_by_time ON episode(t0)",
            "CREATE INDEX episode_by_subject ON episode(kind, what, t0)",
            "CREATE INDEX episode_by_chapter ON episode(chapter)",
            "CREATE TABLE day(number INTEGER PRIMARY KEY, chapter INTEGER NOT NULL, t0 INTEGER NOT NULL, t1 INTEGER NOT NULL, woke INTEGER NOT NULL)",
            "CREATE INDEX day_by_time ON day(t0)",
            "CREATE TABLE place(chapter INTEGER NOT NULL, id INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, routers TEXT NOT NULL, visits INTEGER NOT NULL, role TEXT, sure REAL, PRIMARY KEY(chapter, id)) WITHOUT ROWID",
            "CREATE TABLE zone(chapter INTEGER NOT NULL, t0 INTEGER NOT NULL, minutes INTEGER NOT NULL, PRIMARY KEY(chapter, t0)) WITHOUT ROWID",
        )
    }
}
