package app.aniki.made

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteStatement
import app.aniki.core.Json
import app.aniki.engine.Atlas
import app.aniki.engine.Bond
import app.aniki.engine.Chapter
import app.aniki.engine.Chronicle
import app.aniki.engine.Contest
import app.aniki.engine.Day
import app.aniki.engine.Episode
import app.aniki.engine.Facts
import app.aniki.engine.Figure
import app.aniki.engine.Fit
import app.aniki.engine.Forecasts
import app.aniki.engine.Gathers
import app.aniki.engine.Hours
import app.aniki.engine.Kind
import app.aniki.engine.Less
import app.aniki.engine.Mark
import app.aniki.engine.Night
import app.aniki.engine.Packed
import app.aniki.engine.Part
import app.aniki.engine.Place
import app.aniki.engine.Question
import app.aniki.engine.Result
import app.aniki.engine.Rival
import app.aniki.engine.Role
import app.aniki.engine.Side
import app.aniki.engine.Sighted
import app.aniki.engine.Standing
import app.aniki.engine.Stands
import app.aniki.engine.Tie
import app.aniki.engine.Touch
import app.aniki.engine.Zones
import app.aniki.engine.find.Found
import java.nio.ByteBuffer
import java.util.TreeMap

/** An episode as it is kept here. [id] is good until the chapter is written anew. */
class Kept(val id: Long, val chapter: Long, val episode: Episode)

/** A chapter that is written: from when to when, whether it is finished, the newest record of the ledger it knows, and by which [measures] its figures are. */
class Written(val number: Long, val from: Long, val to: Long, val settled: Boolean, val through: Long, val measures: String)

/** A person, a group, an app or a device by the [name] that some chapters give it, over a time. [first] and [last] are dates. */
class Known(val tie: Tie, val name: String, val days: Int, val often: Long, val long: Long, val first: Long, val last: Long)

/** How often somebody stayed at a place of one chapter, and when last. */
class Visits(val chapter: Long, val place: Int, val times: Int, val last: Long)

/** Whether [source] by itself [known]s a measure in a chapter, and whether the measure is [lost] without it (S20). */
class Lone(val source: String, val measure: String, val chapter: Long, val known: Boolean, val lost: Boolean)

/** How it stands with one of them in one chapter. */
class Bound(val chapter: Long, val bond: Bond)

/**
 * One version of what the engine has made of the ledger, see [Both]. None of it is a reading: the whole file can be thrown
 * away and is made anew from the ledger, with the same result (E1). That is also what happens when a new version would
 * make something else.
 */
class Made(context: Context, name: String?, val side: Side) : SQLiteOpenHelper(context, name, null, Chronicle.VERSION * 100 + SHAPE) {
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

    fun chapters(): List<Written> = readableDatabase.rawQuery("SELECT chapter, t0, t1, settled, through, measures FROM chapter ORDER BY chapter", null)
        .map { Written(getLong(0), getLong(1), getLong(2), getInt(3) == 1, getLong(4), getString(5)) }

    /** Puts [chapter] in the place of an earlier version of it. Its figures follow the register whose [measures] have this print. */
    fun put(chapter: Chapter, through: Long, measures: String) = writableDatabase.atomically {
        val number = chapter.number
        for (table in BY_CHAPTER) execSQL("DELETE FROM $table WHERE chapter = ?", arrayOf(number))
        changed()
        execSQL("INSERT INTO chapter(chapter, t0, t1, settled, through, measures, stamp) VALUES(?,?,?,?,?,?,(SELECT value FROM note WHERE name = 'changes'))", arrayOf(number, chapter.from, chapter.to, if (chapter.settled) 1 else 0, through, measures))
        compileStatement("INSERT INTO episode(chapter, kind, t0, t1, certainty, what, detail, entries, wrong) VALUES(?,?,?,?,?,?,?,?,?)").use { insert ->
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
                insert.bindLong(9, if (chapter.wrong.holds(e)) 1 else 0)
                insert.executeInsert()
            }
        }
        // Two chapters agree on where one ends and the other begins, but one of them can be older than the other for a while.
        for (d in chapter.days) execSQL("INSERT OR REPLACE INTO day(number, chapter, t0, t1, woke) VALUES(?,?,?,?,?)", arrayOf(d.number, number, d.from, d.to, if (d.woke) 1 else 0))
        for (p in chapter.places) {
            val role = chapter.roles[p.id]
            execSQL(
                "INSERT INTO place(chapter, id, latitude, longitude, routers, visits, role, sure) VALUES(?,?,?,?,?,?,?,?)",
                arrayOf(number, p.id, p.latitude, p.longitude, p.routers.sorted().joinToString(" "), p.visits, role?.first?.name, role?.second),
            )
        }
        for ((t, minutes) in chapter.zones) execSQL("INSERT INTO zone(chapter, t0, minutes) VALUES(?,?,?)", arrayOf(number, t, minutes))
        compileStatement("INSERT OR REPLACE INTO figure(measure, day, chapter, value, way, share, seen, marks, sure, rests) VALUES(?,?,?,?,?,?,?,?,?,?)").use { insert -> for (f in chapter.figures) insert.figure(f, number) }
        for (p in chapter.parts) execSQL("INSERT OR REPLACE INTO part(measure, day, chapter, says) VALUES(?,?,?,?)", arrayOf(p.measure, p.day, number, p.values.joinToString(" ")))
        for (h in chapter.hours) {
            val says = ByteBuffer.allocate(h.values.size * 4).apply { h.values.forEach { putFloat(it.toFloat()) } }.array()
            execSQL("INSERT OR REPLACE INTO hours(name, day, chapter, says) VALUES(?,?,?,?)", arrayOf<Any>(h.name, h.day, number, says))
        }
        for (r in chapter.rows) execSQL("INSERT OR REPLACE INTO rows(name, day, chapter, whole, says) VALUES(?,?,?,?,?)", arrayOf<Any>(r.name, r.day, number, if (r.whole) 1 else 0, r.says))
        for ((n, name) in chapter.names) execSQL("INSERT OR REPLACE INTO alias(chapter, number, name) VALUES(?,?,?)", arrayOf(number, n, name))
        compileStatement("INSERT INTO touch(chapter, tie, name, day, t0, t1, often, long) VALUES(?,?,?,?,?,?,?,?)").use { insert ->
            for (b in chapter.bonds) {
                execSQL(
                    "INSERT INTO bond(chapter, tie, name, hours, places, ways) VALUES(?,?,?,?,?,?)",
                    arrayOf(number, b.tie.ordinal, b.name, b.hours.joinToString(" "), Json.obj(*b.places.map { it.key to it.value }.toTypedArray()), Json.obj(*b.ways.map { it.key to it.value }.toTypedArray())),
                )
                for (t in b.days) {
                    insert.bindLong(1, number)
                    insert.bindLong(2, b.tie.ordinal.toLong())
                    insert.bindString(3, b.name)
                    insert.bindLong(4, t.day)
                    insert.bindLong(5, t.from)
                    insert.bindLong(6, t.to)
                    insert.bindLong(7, t.often.toLong())
                    insert.bindLong(8, t.long)
                    insert.executeInsert()
                }
            }
        }
    }

    private fun SQLiteStatement.figure(f: Figure, chapter: Long, source: String? = null) {
        clearBindings()
        bindString(1, f.measure)
        bindLong(2, f.day)
        bindLong(3, chapter)
        f.value?.let { bindDouble(4, it) }
        f.way?.let { bindString(5, it) }
        bindDouble(6, f.share)
        bindString(7, Json.write(f.seen))
        bindLong(8, f.marks.sumOf { 1L shl it.ordinal })
        bindDouble(9, f.sure)
        bindString(10, Json.write(f.rests))
        source?.let { bindString(11, it) }
        executeInsert()
    }

    fun remove(chapter: Long) = writableDatabase.atomically {
        for (table in BY_CHAPTER) execSQL("DELETE FROM $table WHERE chapter = ?", arrayOf(chapter))
        changed()
    }

    private fun SQLiteDatabase.changed() = execSQL("INSERT OR REPLACE INTO note(name, value) VALUES('changes', ifnull((SELECT value FROM note WHERE name = 'changes'), 0) + 1)")

    /** Goes up with every chapter that is written or removed. */
    fun changes(): Long = readableDatabase.rawQuery("SELECT value FROM note WHERE name = 'changes'", null).map { getLong(0) }.firstOrNull() ?: 0

    // Figures and results

    /** The figures of a measure, the oldest first, also those that are blank. */
    fun figures(measure: String, from: Long = Long.MIN_VALUE, to: Long = Long.MAX_VALUE): List<Figure> = readableDatabase.rawQuery(
        "SELECT $FIGURE FROM figure WHERE measure = ?1 AND day BETWEEN ?2 AND ?3 UNION ALL SELECT $FIGURE FROM derived WHERE measure = ?1 AND day BETWEEN ?2 AND ?3 ORDER BY day", arrayOf(measure, "$from", "$to"),
    ).map { figure() }

    /** All figures of one date. */
    fun figures(date: Long): List<Figure> =
        readableDatabase.rawQuery("SELECT $FIGURE FROM figure WHERE day = ?1 UNION ALL SELECT $FIGURE FROM derived WHERE day = ?1 ORDER BY measure", arrayOf("$date")).map { figure() }

    /** How far a measure had come by some hours, on each finished day of which that is known, the oldest first. */
    fun parts(measure: String): List<Part> = readableDatabase.rawQuery("SELECT day, says FROM part WHERE measure = ? ORDER BY day", arrayOf(measure))
        .map { Part(measure, getLong(0), getString(1).split(' ').map { it.toDouble() }.toDoubleArray()) }

    /** The course of each date for which [name] is known, see [Hours]. */
    fun hours(name: String): Map<Long, DoubleArray> = readableDatabase.rawQuery("SELECT day, says FROM hours WHERE name = ? ORDER BY day", arrayOf(name))
        .map { getLong(0) to ByteBuffer.wrap(getBlob(1)).let { b -> DoubleArray(b.remaining() / 4) { b.float.toDouble() } } }.toMap()

    /** The rows of a gathering, one date after another, still put up small. */
    fun rows(name: String): List<Packed> = readableDatabase.rawQuery("SELECT day, whole, says FROM rows WHERE name = ?1 UNION ALL SELECT day, 1, says FROM listed WHERE name = ?1 ORDER BY day", arrayOf(name))
        .map { Packed(name, getLong(0), getInt(1) == 1, getBlob(2)) }

    // What is made of other numbers (E4). It isn't written with the chapters, and stays when one of them is written anew, until the next night.

    /** All chapters, each with a stamp that is another once it was written anew. */
    fun stands(): List<Stands> = readableDatabase.rawQuery(
        "SELECT ifnull((SELECT min(number) FROM day WHERE day.chapter = chapter.chapter), t0 / 86400000), stamp, settled FROM chapter ORDER BY 1", null,
    ).map { Stands(getLong(0), "${getLong(1)}", getInt(2) == 0) }

    /** What each of them was worked out from. */
    fun derived(): Map<String, String> = readableDatabase.rawQuery("SELECT name, stamp FROM derives", null).map { getString(0) to getString(1) }.toMap()

    /** Puts [figures] or [rows] in the place of all that [name] had [from] a date on. A number and a listing can have the same name behind `rows:`. */
    fun derive(name: String, from: Long, figures: List<Figure>, rows: List<Packed>, stamp: String) = writableDatabase.atomically {
        drop(name, from)
        compileStatement("INSERT INTO derived(measure, day, chapter, value, way, share, seen, marks, sure, rests) VALUES(?,?,?,?,?,?,?,?,?,?)").use { insert -> for (f in figures) insert.figure(f, 0) }
        for (r in rows) execSQL("INSERT INTO listed(name, day, says) VALUES(?,?,?)", arrayOf<Any>(r.name, r.day, r.says))
        execSQL("INSERT OR REPLACE INTO derives(name, stamp) VALUES(?,?)", arrayOf(name, stamp))
        changed()
    }

    private fun SQLiteDatabase.drop(name: String, from: Long) =
        if (name.startsWith(Gathers.ROWS)) execSQL("DELETE FROM listed WHERE name = ? AND day >= ?", arrayOf(name.removePrefix(Gathers.ROWS), from))
        else execSQL("DELETE FROM derived WHERE measure = ? AND day >= ?", arrayOf(name, from))

    /** Drops all of them but [names]. */
    fun keepDerived(names: Set<String>) {
        for (gone in derived().keys - names) writableDatabase.atomically {
            drop(gone, Long.MIN_VALUE)
            execSQL("DELETE FROM derives WHERE name = ?", arrayOf(gone))
            changed()
        }
    }

    // The same with one source taken out (E9). Only what differs is kept, and it goes when its chapter is written anew.

    /** The last finished chapters for which that wasn't worked out yet, the newest first. */
    fun whole(): List<Long> = chapters().filter { it.settled }.takeLast(Less.CHAPTERS).map { it.number }.minus(readableDatabase.rawQuery("SELECT chapter FROM lesser", null).map { getLong(0) }.toSet()).reversed()

    /** Whether it was worked out for any chapter. */
    fun lessened(): Boolean = readableDatabase.rawQuery("SELECT 1 FROM lesser LIMIT 1", null).map { true }.isNotEmpty()

    /** The figures of one chapter. */
    fun within(chapter: Long): List<Figure> = readableDatabase.rawQuery("SELECT $FIGURE FROM figure WHERE chapter = ? ORDER BY measure, day", arrayOf("$chapter")).map { figure() }

    /** Keeps what is different in [chapter] without each of some sources, and lets go of chapters that are too long ago. */
    fun lessen(chapter: Long, differing: Map<String, List<Figure>>) = writableDatabase.atomically {
        compileStatement("INSERT OR REPLACE INTO removed(measure, day, chapter, value, way, share, seen, marks, sure, rests, source) VALUES(?,?,?,?,?,?,?,?,?,?,?)").use { insert ->
            for ((source, some) in differing) for (f in some) insert.figure(f, chapter, source)
        }
        execSQL("INSERT OR REPLACE INTO lesser(chapter) VALUES(?)", arrayOf(chapter))
        val first = chapters().filter { it.settled }.takeLast(Less.CHAPTERS).firstOrNull()?.number ?: chapter
        for (table in listOf("removed", "lesser")) execSQL("DELETE FROM $table WHERE chapter < ?", arrayOf(first))
        changed()
    }

    /** The figures of a [measure] as they would be without [source], in the chapters for which that was worked out. */
    fun without(source: String, measure: String): List<Figure> {
        val less = readableDatabase.rawQuery("SELECT $FIGURE FROM removed WHERE source = ? AND measure = ?", arrayOf(source, measure)).map { figure() }.associateBy { it.day }
        val all = readableDatabase.rawQuery("SELECT $FIGURE FROM figure WHERE measure = ? AND chapter IN (SELECT chapter FROM lesser)", arrayOf(measure)).map { figure() }.associateBy { it.day }
        return (all + less).values.sortedBy { it.day }
    }

    /** The figures of one [chapter] as they are without [source]. It has to be among those for which that was worked out. */
    fun less(source: String, chapter: Long): List<Figure> {
        val differing = readableDatabase.rawQuery("SELECT $FIGURE FROM removed WHERE source = ? AND chapter = ?", arrayOf(source, "$chapter")).map { figure() }
        return (within(chapter) + differing).associateBy { it.measure to it.day }.values.toList()
    }

    // What each source tells by itself (S20), for one chapter only.

    /** The newest finished chapter for which it was worked out what is different without each source. */
    fun newestLessened(): Long? = readableDatabase.rawQuery("SELECT max(chapter) FROM chapter WHERE settled = 1 AND chapter IN (SELECT chapter FROM lesser)", null)
        .map { if (isNull(0)) null else getLong(0) }.first()

    fun alone(): List<Lone> = readableDatabase.rawQuery("SELECT source, measure, chapter, known, lost FROM alone ORDER BY source, measure", null)
        .map { Lone(getString(0), getString(1), getLong(2), getInt(3) == 1, getInt(4) == 1) }

    /** The first and the last date of the chapter that [alone] is about. */
    fun aloneSpan(): LongRange? = readableDatabase.rawQuery("SELECT min(number), max(number) FROM day WHERE chapter IN (SELECT chapter FROM alone)", null)
        .map { if (isNull(0)) null else getLong(0)..getLong(1) }.first()

    /** Adds [rows] of [chapter] and lets go of those of any other one. */
    fun alone(chapter: Long, rows: List<Lone>) = writableDatabase.atomically {
        execSQL("DELETE FROM alone WHERE chapter != ?", arrayOf(chapter))
        for (r in rows) execSQL("INSERT OR REPLACE INTO alone(source, measure, chapter, known, lost) VALUES(?,?,?,?,?)", arrayOf(r.source, r.measure, chapter, if (r.known) 1 else 0, if (r.lost) 1 else 0))
        changed()
    }

    private fun Cursor.figure() = Figure(
        getString(0), getLong(1), if (isNull(2)) null else getDouble(2), if (isNull(3)) null else getString(3), getDouble(4), Json.fields(getString(5)).mapValues { (it.value as Number).toDouble() },
        Mark.entries.filter { getInt(6) and (1 shl it.ordinal) != 0 }.toSet(), getDouble(7), Json.fields(getString(8)).mapValues { (it.value as Number).toDouble() },
    )

    /**
     * What came of the methods, by their names, each with the choice of days that leads (E31), and in the version that does (E34). Those that were never begun
     * are missing.
     */
    fun results(): Map<String, Result> {
        val lead = readableDatabase.rawQuery("SELECT method, name, choice FROM lead", null).map { Triple(getString(0), getString(1), getString(2)) }
        if (lead.isEmpty()) return all()
        val some = lead.map { it.third }.distinct().associateWith(::named)
        // A choice can have nothing tonight, and then that version speaks of all days.
        val every = named(Forecasts.ALL)
        return all() + lead.mapNotNull { (method, name, choice) -> (some.getValue(choice)[name] ?: every[name])?.let { method to it } }
    }

    /** The same over all days, whatever leads. */
    fun all(method: String? = null): Map<String, Result> =
        readableDatabase.rawQuery("SELECT $RESULT FROM result WHERE " + if (method == null) "name = method" else "name = ?", method?.let { arrayOf(it) }).map { result() }.associateBy { it.method }

    /** What came of the methods with one other choice of days. */
    fun others(choice: String): Map<String, Result> = readableDatabase.rawQuery("SELECT $RESULT FROM other WHERE choice = ? AND name = method", arrayOf(choice)).map { result() }.associateBy { it.method }

    /** What came of every version with one [choice] of days, each under its name: that of the method, and for an old one with the version behind it. */
    fun named(choice: String): Map<String, Result> =
        (if (choice == Forecasts.ALL) readableDatabase.rawQuery("SELECT $RESULT, name FROM result", null) else readableDatabase.rawQuery("SELECT $RESULT, name FROM other WHERE choice = ?", arrayOf(choice)))
            .map { getString(10) to result() }.toMap()

    /** What stands about a [measure] on its page: the id of each tool that has something to say, with its sentence. */
    fun about(measure: String): List<Pair<String, String>> = readableDatabase.rawQuery("SELECT method, says FROM result WHERE name = method || ? ORDER BY method", arrayOf(Facts.on(measure)))
        .map { Json.fields(getString(1))[Facts.LINE]?.let { line -> getString(0) to line as String } }.filterNotNull()

    private fun Cursor.result(): Result {
        @Suppress("UNCHECKED_CAST")
        val used = Json.fields(getString(6)).mapValues { (_, some) -> (some as Map<String, Any?>).mapValues { (it.value as Number).toInt() } }
        return Result(
            getString(0), getInt(1), side, Standing.valueOf(getString(2)), Json.fields(getString(3)), if (isNull(4)) null else getLong(4), if (isNull(5)) null else getLong(5), used, getInt(7),
            getString(8).split(LINE).filter { it.isNotEmpty() }, if (isNull(9)) null else getString(9),
        )
    }

    private fun values(result: Result): Array<Any?> = arrayOf(
        result.method, result.version, result.standing.name, Json.write(result.says), result.from, result.to, Json.write(result.used), result.more, result.lacks.joinToString(LINE), result.trouble,
    )

    /** Keeps the [result] under a [name], with the newest date that there was. */
    fun put(result: Result, stamp: String, name: String = result.method) =
        writableDatabase.execSQL("INSERT OR REPLACE INTO result($RESULT, name, stamp, date) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,(SELECT max(number) FROM day))", arrayOf(*values(result), name, stamp))

    /** Puts what came of a method with one other [choice] of days in the place of what was there, and keeps its [stamp] with the newest date that there was. Null is nothing. */
    fun other(name: String, choice: String, result: Result?, stamp: String) = writableDatabase.atomically {
        execSQL("DELETE FROM other WHERE name = ? AND choice = ?", arrayOf(name, choice))
        if (result != null) execSQL("INSERT INTO other($RESULT, name, choice) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)", arrayOf(*values(result), name, choice))
        execSQL("INSERT OR REPLACE INTO chosen(name, stamp, date) VALUES(?,?,(SELECT max(number) FROM day))", arrayOf(Night.nameOf(name, choice), stamp))
    }

    /** What took long to work out and holds for a while (see `Work.fit`). */
    fun fit(name: String): Fit? = readableDatabase.rawQuery("SELECT date, print, says FROM fit WHERE name = ?", arrayOf(name)).map { Fit(getLong(0), getString(1), getString(2)) }.firstOrNull()
    fun keep(name: String, fit: Fit) = writableDatabase.execSQL("INSERT OR REPLACE INTO fit(name, date, print, says) VALUES(?,?,?,?)", arrayOf<Any>(name, fit.date, fit.print, fit.says))

    /**
     * Keeps who leads each question that more than one answers (E35), and with which choice of days a method is shown where it isn't all of them, in the
     * place of what was kept before.
     */
    fun lead(contests: Forecasts.Contests) = writableDatabase.atomically {
        for (table in listOf("lead", "contest")) execSQL("DELETE FROM $table")
        for (key in contests.choices.keys + contests.versions.keys) if (key.first == side) {
            val name = key.second + contests.versions[key]?.let { "@$it" }.orEmpty()
            execSQL("INSERT INTO lead(method, name, choice) VALUES(?,?,?)", arrayOf(key.second, name, contests.choices[key] ?: Forecasts.ALL))
        }
        for ((question, outcome) in contests.outcomes) {
            if (question.side != side) continue
            if (outcome.rivals.size < 2) continue
            fun told(rival: Rival) = listOf(rival.method, rival.version, rival.choice)
            val says = Json.obj(
                "changes" to outcome.changes.map { listOf(it.date, told(it.from), told(it.to), it.days, it.errors, it.attempts) },
                "rivals" to outcome.rivals.map { (rival, stand) -> listOf(told(rival), stand.days, stand.mean, stand.until) },
            )
            execSQL(
                "INSERT INTO contest(view, measure, form, method, version, choice, says) VALUES(?,?,?,?,?,?,?)",
                arrayOf<Any>(question.view, question.measure, form(question), outcome.leader.method, outcome.leader.version, outcome.leader.choice, says),
            )
        }
    }

    /** The limits of a question, both of which can be missing. */
    private fun form(question: Question) = "${question.below ?: ""} ${question.above ?: ""}"

    /** Who leads what, how it came to that and how the others did. A question that only one answers is missing. */
    fun contests(): Map<Question, Contest.Outcome> = readableDatabase.rawQuery("SELECT view, measure, form, method, version, choice, says FROM contest ORDER BY view, measure, form", null).map {
        fun rival(told: Any?) = (told as List<*>).let { (method, version, choice) -> Rival(method as String, (version as Number).toInt(), choice as String) }
        fun rows(says: Any?) = (says as List<*>).map { it as List<*> }
        val (below, above) = getString(2).split(' ').map { it.toDoubleOrNull() }
        val says = Json.fields(getString(6))
        Question(side, getString(0), getString(1), below, above) to Contest.Outcome(
            Rival(getString(3), getInt(4), getString(5)),
            rows(says["changes"]).map { c -> Contest.Change((c[0] as Number).toLong(), rival(c[1]), rival(c[2]), (c[3] as Number).toInt(), (c[4] as Number).toDouble(), (c[5] as Number).toInt()) },
            rows(says["rivals"]).associate { r -> rival(r[0]) to Contest.Stand((r[1] as Number).toInt(), (r[2] as Number).toDouble(), (r[3] as Number).toLong()) },
        )
    }.toMap()

    /** Whatever leads a question or is shown in the place of a method, each with its version and its choice of days. */
    fun leaders(): Set<Triple<String, Int, String>> = readableDatabase.rawQuery("SELECT method, version, choice FROM contest UNION SELECT r.method, r.version, l.choice FROM result r JOIN lead l ON l.name = r.name", null)
        .map { Triple(getString(0), getInt(1), getString(2)) }.toSet()

    fun stamps(): Map<String, String> = readableDatabase.rawQuery("SELECT name, stamp FROM result UNION ALL SELECT name, stamp FROM chosen", null).map { getString(0) to getString(1) }.toMap()

    /** The newest date there was when each was worked out. */
    fun worked(): Map<String, Long> = readableDatabase.rawQuery("SELECT name, date FROM result WHERE date IS NOT NULL UNION ALL SELECT name, date FROM chosen WHERE date IS NOT NULL", null).map { getString(0) to getLong(1) }.toMap()

    /** Notes how many ways of working something out [had] their turn in the last night, [of] those whose turn it was. */
    fun turns(had: Int, of: Int) = writableDatabase.atomically { for ((name, n) in listOf("turns_had" to had, "turns_of" to of)) execSQL("INSERT OR REPLACE INTO note(name, value) VALUES(?,?)", arrayOf<Any>(name, n)) }

    /** The same two numbers, or null before the first night. */
    fun turns(): Pair<Int, Int>? = readableDatabase.rawQuery("SELECT name, value FROM note WHERE name IN ('turns_had', 'turns_of')", null).map { getString(0) to getInt(1) }.toMap().let { it["turns_had"]?.let { had -> it["turns_of"]?.let { of -> had to of } } }

    /** When each method was last begun, or each that is called like one with a version or a choice of days behind it if it is [old]. */
    fun begun(old: Boolean = false): Map<String, Long> = readableDatabase.rawQuery("SELECT name, turn FROM begun WHERE name ${if (old) "" else "NOT "}LIKE '%@%'", null).map { getString(0) to getLong(1) }.toMap()
    fun begin(name: String) = writableDatabase.execSQL(
        "INSERT OR REPLACE INTO begun(name, turn, tries, told) VALUES(?, ifnull((SELECT max(turn) FROM begun), 0) + 1, ifnull((SELECT tries FROM begun WHERE name = ?), 0) + 1, 0)", arrayOf(name, name),
    )

    /** Notes that it came to its end. */
    fun end(name: String) = writableDatabase.execSQL("UPDATE begun SET tries = 0 WHERE name = ?", arrayOf(name))

    /** Those whose forecasts weren't written since they were last begun. */
    fun untold(): Set<String> = readableDatabase.rawQuery("SELECT name FROM begun WHERE told = 0", null).map { getString(0) }.toSet()
    fun told(names: Collection<String>) = writableDatabase.atomically { for (name in names) execSQL("UPDATE begun SET told = 1 WHERE name = ?", arrayOf(name)) }

    /** How often each was begun since it last came to its end. */
    fun tries(): Map<String, Int> = readableDatabase.rawQuery("SELECT name, tries FROM begun WHERE tries > 0", null).map { getString(0) to getInt(1) }.toMap()

    /** Drops what came of all methods but these. */
    fun keep(methods: Set<String>) {
        for (gone in (stamps().keys + begun().keys + begun(old = true).keys) - methods) for (table in listOf("result", "chosen", "begun", "other", "lead", "fit")) writableDatabase.execSQL("DELETE FROM $table WHERE name = ?", arrayOf(gone))
    }

    // What the search found

    /** What was found last, or null if there is none or its text can't be read. */
    fun found(): Found? = readableDatabase.rawQuery("SELECT says FROM finding WHERE name = 'found'", null).map { getString(0) }.firstOrNull()?.let { says ->
        runCatching { Found.of(says) }.getOrNull()
    }

    /** When what was found was kept. */
    fun foundStamp(): String? = readableDatabase.rawQuery("SELECT stamp FROM finding WHERE name = 'found'", null).map { getString(0) }.firstOrNull()

    /** Replaces what was found, and notes what that set back. */
    fun put(found: Found, stamp: String) {
        val back = SetBack.between(found(), found)
        writableDatabase.atomically {
            fun write(name: String, says: String) = execSQL("INSERT OR REPLACE INTO finding(name, says, stamp) VALUES(?, ?, ?)", arrayOf(name, says, stamp))
            back?.let { write("back", Json.obj("date" to it.date, "ids" to it.ids)) }
            write("found", found.json())
        }
    }

    /** Which findings were set back on trial last, or null. */
    fun setBack(): SetBack? = readableDatabase.rawQuery("SELECT says FROM finding WHERE name = 'back'", null).map { Json.fields(getString(0)) }.firstOrNull()
        ?.let { says -> SetBack((says["date"] as Number).toLong(), (says["ids"] as List<*>).map { "$it" }) }

    /**
     * Notes what the owner is looking at: some sentences by their names. Returns those that are new since the last time they
     * looked, or that said something else then. The first time nothing is new, because everything is.
     */
    fun looked(here: Map<String, String>, now: Long): List<Pair<String, String?>> = writableDatabase.atomically {
        fun note(name: String): Long = rawQuery("SELECT value FROM note WHERE name = ?", arrayOf(name)).map { getLong(0) }.firstOrNull() ?: 0
        fun note(name: String, value: Long) = execSQL("INSERT OR REPLACE INTO note(name, value) VALUES(?,?)", arrayOf(name, value))
        val last = note("looked")
        // Going away for a moment isn't another look.
        if (now - last > AWAY) note("looked_before", last)
        note("looked", now)
        val since = note("looked_before")
        val before = rawQuery("SELECT id, says FROM seen", null).map { getString(0) to getString(1) }.toMap()
        for ((id, says) in here) {
            if (id !in before) execSQL("INSERT INTO seen(id, says, before, at) VALUES(?,?,NULL,?)", arrayOf(id, says, now))
            else if (before[id] != says) execSQL("UPDATE seen SET says = ?, before = ?, at = ? WHERE id = ?", arrayOf(says, before[id], now, id))
        }
        if (since == 0L) emptyList() else rawQuery("SELECT id, before FROM seen WHERE at > ? ORDER BY at DESC, id", arrayOf("$since")).map { getString(0) to if (isNull(1)) null else getString(1) }.filter { it.first in here }
    }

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

    /** All episodes of a [kind], the earliest first, but for those that the owner called wrong. What is worked out further rests on these. */
    fun right(kind: Kind): List<Kept> = readableDatabase.rawQuery("SELECT $EPISODE FROM episode WHERE kind = ? AND wrong = 0 ORDER BY t0", arrayOf("${kind.ordinal}")).map { kept() }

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

    fun visits(): List<Visits> = readableDatabase.rawQuery("SELECT chapter, what, count(*), max(t1) FROM episode WHERE kind = ${Kind.STAY.ordinal} AND what IS NOT NULL GROUP BY chapter, what", null)
        .map { Visits(getLong(0), getString(1).toInt(), getInt(2), getLong(3)) }

    /** How many episodes of a [kind] there are, for how long in all. [what] narrows it down. */
    fun sum(kind: Kind, what: String? = null): Pair<Int, Long> =
        readableDatabase.rawQuery("SELECT count(*), ifnull(sum(t1 - t0), 0) FROM episode WHERE kind = ? AND (? = '' OR what = ?)", arrayOf("${kind.ordinal}", what.orEmpty(), what.orEmpty()))
            .map { getInt(0) to getLong(1) }.first()

    /** The last episodes of a [kind], the newest first. */
    fun last(kind: Kind, what: String? = null, limit: Int = 200): List<Kept> = readableDatabase.rawQuery(
        "SELECT $EPISODE FROM episode WHERE kind = ? AND (? = '' OR what = ?) ORDER BY t0 DESC LIMIT ?", arrayOf("${kind.ordinal}", what.orEmpty(), what.orEmpty(), "$limit"),
    ).map { kept() }

    // Whom and what there was to do with

    /** Everybody and everything from the date [since] on. */
    fun known(since: Long = Long.MIN_VALUE): List<Known> = readableDatabase.rawQuery(
        "SELECT tie, name, count(*), sum(often), sum(long), min(day), max(day) FROM touch WHERE day >= ? GROUP BY tie, name", arrayOf("$since"),
    ).map { Known(Tie.entries[getInt(0)], getString(1), getInt(2), getLong(3), getLong(4), getLong(5), getLong(6)) }

    /** The same on one date. */
    fun on(date: Long): List<Known> = readableDatabase.rawQuery("SELECT tie, name, often, long FROM touch WHERE day = ?", arrayOf("$date"))
        .map { Known(Tie.entries[getInt(0)], getString(1), 1, getLong(2), getLong(3), date, date) }

    /** The days with one of them, who can have several [names], the newest first. */
    fun touches(tie: Tie, names: Collection<String>): List<Touch> = names.flatMap { name ->
        readableDatabase.rawQuery("SELECT day, t0, t1, often, long FROM touch WHERE tie = ? AND name = ?", arrayOf("${tie.ordinal}", name))
            .map { Touch(getLong(0), getLong(1), getLong(2), getInt(3), getLong(4)) }
    }.groupBy { it.day }.map { (day, some) -> Touch(day, some.minOf { it.from }, some.maxOf { it.to }, some.sumOf { it.often }, some.sumOf { it.long }) }.sortedByDescending { it.day }

    /** How it stands with one of them, chapter by chapter, but without the days. */
    fun bonds(tie: Tie, names: Collection<String>): List<Bound> = names.flatMap { name ->
        readableDatabase.rawQuery("SELECT chapter, tie, name, hours, places, ways FROM bond WHERE tie = ? AND name = ?", arrayOf("${tie.ordinal}", name)).map { bound() }
    }

    /** The same for everybody and everything in some [chapters]. */
    fun bonds(chapters: Collection<Long>): List<Bound> =
        readableDatabase.rawQuery("SELECT chapter, tie, name, hours, places, ways FROM bond WHERE chapter IN (${chapters.joinToString(",")})", null).map { bound() }

    /** All of one kind in every chapter, with their days. */
    fun ties(tie: Tie): List<Bond> {
        val days = readableDatabase.rawQuery("SELECT chapter, name, day, t0, t1, often, long FROM touch WHERE tie = ? ORDER BY day", arrayOf("${tie.ordinal}"))
            .map { (getLong(0) to getString(1)) to Touch(getLong(2), getLong(3), getLong(4), getInt(5), getLong(6)) }.groupBy({ it.first }, { it.second })
        return readableDatabase.rawQuery("SELECT chapter, tie, name, hours, places, ways FROM bond WHERE tie = ? ORDER BY chapter, name", arrayOf("${tie.ordinal}")).map { bound() }
            .map { (it.bond).run { Bond(tie, name, days[it.chapter to name].orEmpty(), hours, places, ways) } }
    }

    private fun Cursor.bound() = Bound(
        getLong(0),
        Bond(Tie.entries[getInt(1)], getString(2), emptyList(), getString(3).split(' ').map { it.toLong() }, counts(getString(4)), counts(getString(5))),
    )

    private fun counts(json: String): Map<String, Long> = Json.fields(json).mapValues { (it.value as Number).toLong() }

    /** Which numbers have which names, by chapter, the newest first. */
    fun aliases(): List<Map<String, String>> = readableDatabase.rawQuery("SELECT chapter, number, name FROM alias ORDER BY chapter DESC", null)
        .map { Triple(getLong(0), getString(1), getString(2)) }.groupBy { it.first }.values.map { some -> some.associate { it.second to it.third } }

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
        val BY_CHAPTER = listOf("chapter", "episode", "day", "place", "zone", "bond", "touch", "alias", "figure", "part", "hours", "rows", "removed", "lesser", "alone")
        val ALL = BY_CHAPTER + listOf("result", "other", "chosen", "fit", "lead", "contest", "begun", "note", "seen", "finding", "derived", "listed", "derives")
        const val SHAPE = 16

        /** Somebody who comes back after this long looks anew. */
        const val AWAY = 30 * 60_000L

        /** Between the things that a method lacks. A title has spaces of its own. */
        const val LINE = "\n"
        const val FIGURE = "measure, day, value, way, share, seen, marks, sure, rests"
        const val RESULT = "method, version, standing, says, t0, t1, used, more, lacks, trouble"
        const val EPISODE = "id, chapter, kind, t0, t1, certainty, what, detail, entries"

        /** Nothing here is longer: a stay is cut where a chapter ends. */
        const val LONGEST = 32L * 24 * 60 * 60_000

        val TABLES = listOf(
            "CREATE TABLE seen(id TEXT PRIMARY KEY, says TEXT NOT NULL, before TEXT, at INTEGER NOT NULL) WITHOUT ROWID",
            "CREATE TABLE chapter(chapter INTEGER PRIMARY KEY, t0 INTEGER NOT NULL, t1 INTEGER NOT NULL, settled INTEGER NOT NULL, through INTEGER NOT NULL, measures TEXT NOT NULL, stamp INTEGER NOT NULL)",
            """CREATE TABLE episode(id INTEGER PRIMARY KEY, chapter INTEGER NOT NULL, kind INTEGER NOT NULL, t0 INTEGER NOT NULL, t1 INTEGER NOT NULL,
                certainty REAL NOT NULL, what TEXT, detail TEXT, entries TEXT NOT NULL, wrong INTEGER NOT NULL)""",
            "CREATE INDEX episode_by_time ON episode(t0)",
            "CREATE INDEX episode_by_subject ON episode(kind, what, t0)",
            "CREATE INDEX episode_by_chapter ON episode(chapter)",
            "CREATE TABLE day(number INTEGER PRIMARY KEY, chapter INTEGER NOT NULL, t0 INTEGER NOT NULL, t1 INTEGER NOT NULL, woke INTEGER NOT NULL)",
            "CREATE INDEX day_by_time ON day(t0)",
            "CREATE TABLE place(chapter INTEGER NOT NULL, id INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, routers TEXT NOT NULL, visits INTEGER NOT NULL, role TEXT, sure REAL, PRIMARY KEY(chapter, id)) WITHOUT ROWID",
            "CREATE TABLE zone(chapter INTEGER NOT NULL, t0 INTEGER NOT NULL, minutes INTEGER NOT NULL, PRIMARY KEY(chapter, t0)) WITHOUT ROWID",
            "CREATE TABLE bond(chapter INTEGER NOT NULL, tie INTEGER NOT NULL, name TEXT NOT NULL, hours TEXT NOT NULL, places TEXT NOT NULL, ways TEXT NOT NULL, PRIMARY KEY(tie, name, chapter)) WITHOUT ROWID",
            "CREATE INDEX bond_by_chapter ON bond(chapter)",
            """CREATE TABLE touch(chapter INTEGER NOT NULL, tie INTEGER NOT NULL, name TEXT NOT NULL, day INTEGER NOT NULL, t0 INTEGER NOT NULL, t1 INTEGER NOT NULL,
                often INTEGER NOT NULL, long INTEGER NOT NULL, PRIMARY KEY(tie, name, day, chapter)) WITHOUT ROWID""",
            "CREATE INDEX touch_by_day ON touch(day)",
            "CREATE INDEX touch_by_chapter ON touch(chapter)",
            """CREATE TABLE figure(measure TEXT NOT NULL, day INTEGER NOT NULL, chapter INTEGER NOT NULL, value REAL, way TEXT, share REAL NOT NULL, seen TEXT NOT NULL, marks INTEGER NOT NULL,
                sure REAL NOT NULL, rests TEXT NOT NULL, PRIMARY KEY(measure, day)) WITHOUT ROWID""",
            "CREATE TABLE part(measure TEXT NOT NULL, day INTEGER NOT NULL, chapter INTEGER NOT NULL, says TEXT NOT NULL, PRIMARY KEY(measure, day)) WITHOUT ROWID",
            "CREATE INDEX part_by_chapter ON part(chapter)",
            "CREATE TABLE hours(name TEXT NOT NULL, day INTEGER NOT NULL, chapter INTEGER NOT NULL, says BLOB NOT NULL, PRIMARY KEY(name, day)) WITHOUT ROWID",
            "CREATE INDEX hours_by_chapter ON hours(chapter)",
            // Not WITHOUT ROWID: a busy day of some gatherings takes several kilobytes, which such a table is slow with.
            "CREATE TABLE rows(name TEXT NOT NULL, day INTEGER NOT NULL, chapter INTEGER NOT NULL, whole INTEGER NOT NULL, says BLOB NOT NULL, PRIMARY KEY(name, day))",
            "CREATE INDEX rows_by_chapter ON rows(chapter)",
            """CREATE TABLE removed(source TEXT NOT NULL, measure TEXT NOT NULL, day INTEGER NOT NULL, chapter INTEGER NOT NULL, value REAL, way TEXT, share REAL NOT NULL, seen TEXT NOT NULL,
                marks INTEGER NOT NULL, sure REAL NOT NULL, rests TEXT NOT NULL, PRIMARY KEY(source, measure, day)) WITHOUT ROWID""",
            "CREATE INDEX removed_by_chapter ON removed(chapter)",
            "CREATE TABLE lesser(chapter INTEGER PRIMARY KEY)",
            "CREATE TABLE alone(source TEXT NOT NULL, measure TEXT NOT NULL, chapter INTEGER NOT NULL, known INTEGER NOT NULL, lost INTEGER NOT NULL, PRIMARY KEY(source, measure)) WITHOUT ROWID",
            "CREATE INDEX figure_by_day ON figure(day)",
            """CREATE TABLE derived(measure TEXT NOT NULL, day INTEGER NOT NULL, chapter INTEGER NOT NULL, value REAL, way TEXT, share REAL NOT NULL, seen TEXT NOT NULL, marks INTEGER NOT NULL,
                sure REAL NOT NULL, rests TEXT NOT NULL, PRIMARY KEY(measure, day)) WITHOUT ROWID""",
            "CREATE INDEX derived_by_day ON derived(day)",
            "CREATE TABLE listed(name TEXT NOT NULL, day INTEGER NOT NULL, says BLOB NOT NULL, PRIMARY KEY(name, day))",
            "CREATE TABLE derives(name TEXT PRIMARY KEY, stamp TEXT NOT NULL) WITHOUT ROWID",
            "CREATE INDEX figure_by_chapter ON figure(chapter)",
            """CREATE TABLE result(name TEXT PRIMARY KEY, method TEXT NOT NULL, version INTEGER NOT NULL, standing TEXT NOT NULL, says TEXT NOT NULL, t0 INTEGER, t1 INTEGER, used TEXT NOT NULL, more INTEGER NOT NULL,
                lacks TEXT NOT NULL, trouble TEXT, stamp TEXT NOT NULL, date INTEGER) WITHOUT ROWID""",
            """CREATE TABLE other(name TEXT NOT NULL, method TEXT NOT NULL, choice TEXT NOT NULL, version INTEGER NOT NULL, standing TEXT NOT NULL, says TEXT NOT NULL, t0 INTEGER, t1 INTEGER, used TEXT NOT NULL,
                more INTEGER NOT NULL, lacks TEXT NOT NULL, trouble TEXT, PRIMARY KEY(name, choice)) WITHOUT ROWID""",
            "CREATE TABLE lead(method TEXT PRIMARY KEY, name TEXT NOT NULL, choice TEXT NOT NULL) WITHOUT ROWID",
            """CREATE TABLE contest(view TEXT NOT NULL, measure TEXT NOT NULL, form TEXT NOT NULL, method TEXT NOT NULL, version INTEGER NOT NULL, choice TEXT NOT NULL, says TEXT NOT NULL,
                PRIMARY KEY(view, measure, form)) WITHOUT ROWID""",
            // When each other choice of days was worked out, also where nothing came of it.
            "CREATE TABLE chosen(name TEXT PRIMARY KEY, stamp TEXT NOT NULL, date INTEGER) WITHOUT ROWID",
            "CREATE TABLE fit(name TEXT PRIMARY KEY, date INTEGER NOT NULL, print TEXT NOT NULL, says TEXT NOT NULL) WITHOUT ROWID",
            "CREATE TABLE begun(name TEXT PRIMARY KEY, turn INTEGER NOT NULL, tries INTEGER NOT NULL, told INTEGER NOT NULL) WITHOUT ROWID",
            "CREATE TABLE note(name TEXT PRIMARY KEY, value INTEGER NOT NULL) WITHOUT ROWID",
            "CREATE TABLE alias(chapter INTEGER NOT NULL, number TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY(chapter, number)) WITHOUT ROWID",
            "CREATE TABLE finding(name TEXT PRIMARY KEY, says TEXT NOT NULL, stamp TEXT NOT NULL) WITHOUT ROWID",
        )
    }
}
