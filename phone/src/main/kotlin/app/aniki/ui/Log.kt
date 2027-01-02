package app.aniki.ui

import app.aniki.Aniki
import app.aniki.core.Door
import app.aniki.core.Doors
import app.aniki.core.Enc
import app.aniki.core.Entry
import app.aniki.core.Plain
import app.aniki.core.SeriesCodec
import app.aniki.core.Shown
import app.aniki.core.Streams
import app.aniki.record.Part
import app.aniki.record.sources.CalendarEvents
import app.aniki.store.Read
import app.aniki.store.Stored
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/** Looks that were made together, such as one for each kind of health record. */
class Looked(val reads: List<Read>) {
    val newest get() = reads.first()
    val door: Door? get() = Doors.find(newest.door)
    val from = reads.minOf { it.from }
    val to = reads.maxOf { it.to }
    val seen = reads.sumOf { it.seen }
    val kept = reads.sumOf { it.kept }
    val trouble = reads.firstNotNullOfOrNull { it.trouble }
}

/** An entry, written out. [lines] says it in plain words where the stored form is numbers; [raw] is what is stored. */
class Told(val stored: Stored, val title: String, val lines: List<String>, val raw: List<String>, val writer: String?, val read: Read?, val backedUp: Boolean, /** What the message said, where it is known. */ val words: String? = null) {
    val kind: String get() = Streams.describe(stored.entry.stream).title
}

/** Something that can be left out. [key] is how the sources name it. */
class Choice(val key: String, val title: String, val about: String?, val out: Boolean)

/** Answers what was read, through which door, and what came of it. Everything here comes from the ledger's own log. */
class Log(private val app: Aniki) {
    private val ledger get() = app.ledger
    private val plain = Plain(::clock, app.labels::of)

    /** The newest looks first: all of them, or those of one source. */
    suspend fun looks(source: String?, limit: Int): List<Looked> = withContext(Dispatchers.IO) {
        val groups = ArrayList<MutableList<Read>>()
        for (read in ledger.reads(source, limit = limit)) {
            val last = groups.lastOrNull()
            val together = last != null && last[0].door == read.door && Doors.find(read.door)?.looked == true && last.last().from - read.from < TOGETHER
            if (together) last!! += read else groups += mutableListOf(read)
        }
        groups.map(::Looked)
    }

    suspend fun look(id: Long): Read? = withContext(Dispatchers.IO) { ledger.look(id) }

    /** What one look brought. */
    suspend fun brought(read: Read, limit: Int = 100): List<Told> = withContext(Dispatchers.IO) { ledger.brought(read, limit).map { told(it, read) } }

    /** What a source brought last. */
    suspend fun newest(source: String, limit: Int = 20): List<Told> = withContext(Dispatchers.IO) {
        val out = ArrayList<Told>()
        for (read in ledger.reads(source, limit = 200)) {
            if (out.size >= limit) break
            if (read.kept > 0) out += ledger.brought(read, limit - out.size).map { told(it, read) }
        }
        out
    }

    /** The entries of [streams], with commas between them, from one moment to another, the first ones first. */
    suspend fun between(streams: String, from: Long, to: Long, limit: Int = 300): List<Told> = withContext(Dispatchers.IO) {
        val all = streams.split(',')
        all.flatMap { ledger.read(it, from, to, limit) }.let { some -> if (all.size > 1) some.filter { it.entry.t0 >= from }.sortedBy { it.entry.t0 } else some }.take(limit).map { told(it, it.read?.let(ledger::look)) }
    }

    suspend fun these(ids: List<Long>): List<Told> = withContext(Dispatchers.IO) { ids.mapNotNull(ledger::record).map { told(it, it.read?.let(ledger::look)) } }

    /** One entry. The words of a message come with it only here, so that nobody meets them in passing. */
    suspend fun entry(id: Long): Told? = withContext(Dispatchers.IO) { ledger.record(id)?.let { s -> told(s, s.read?.let(ledger::look)).let { Told(it.stored, it.title, it.lines, it.raw, it.writer, it.read, it.backedUp, words(s)) } } }

    private fun words(s: Stored): String? {
        val stream = SAID[s.entry.stream] ?: return null
        val names = setOfNotNull(s.entry.key, runCatching { JSONObject(Entry.text(s.entry.enc, s.entry.body)).text("id") }.getOrNull())
        return ledger.read(stream, s.entry.t0, s.entry.t0, Int.MAX_VALUE).map { JSONObject(Entry.text(it.entry.enc, it.entry.body)) }.lastOrNull { it.text("of") in names }?.let { o -> listOfNotNull(o.optString("title").ifBlank { null }, o.optString("text").ifBlank { null }).joinToString("\n") }?.ifEmpty { null }
    }

    private fun told(stored: Stored, read: Read?): Told {
        val e = stored.entry
        val said = plain.of(e)
        val inBackup = (app.backup.last?.through?.records ?: 0) >= stored.id
        if (e.enc == Enc.SERIES) {
            val rows = Shown.series(e.stream, SeriesCodec.decode(e.body, e.t0), ::clock)
            return Told(stored, said.title, rows, rows, null, read, inBackup)
        }
        val text = Entry.text(e.enc, e.body)
        val raw = Shown.json(text)
        val content = runCatching { JSONObject(text) }.getOrNull()
        val lines = when (e.stream) {
            "phone.apps" -> content?.let { apps(it, e.t0) }
            "phone.diary" -> content?.let { diary(it, e.t0) }
            else -> null
        }
        val writer = when {
            e.stream.startsWith(Streams.HEALTH) -> content?.let { listOfNotNull(it.text("app"), it.text("device")).joinToString(", ") }
            e.stream.startsWith(Streams.SAID) -> "you, here in the app"
            e.stream.startsWith(Streams.FILE) -> "a file that you added"
            else -> null
        }
        return Told(stored, said.title, lines ?: said.lines, raw, writer?.ifEmpty { null }, read, inBackup)
    }

    private fun apps(content: JSONObject, t0: Long): List<String> {
        val names = content.getJSONArray("names")
        return content.getJSONArray("rows").rows().map { row -> 
            val name = app.labels.of(names.getString(row.getInt(2)).substringBefore('/'))
            "${clock(t0 + row.getLong(0))}  ${SEEN[row.getInt(1)] ?: "$name ${USED[row.getInt(1)] ?: "did something that Android calls event ${row.getInt(1)}"}"}"
        }
    }

    private fun diary(content: JSONObject, t0: Long): List<String>? {
        val rows = content.optJSONArray("rows") ?: return null
        val took = content.optJSONObject("took")
        return rows.rows().map { row -> "${clock(t0 + row.getLong(0))}  ${if (row.isNull(1)) "" else "${row.getInt(1)}%  "}${row.getString(2)}".trimEnd() } +
            took?.keys()?.asSequence()?.map { "$it took ${took.getDouble(it)} mAh" }.orEmpty()
    }

    /**
     * What the owner can choose from for [part], by name. It comes from the ledger, except for the names of the
     * calendars, which are asked for. Whatever is [shown] already stays on the list. That is a look like any other, so there is none while the calendar is off.
     */
    suspend fun choices(part: Part, shown: List<Choice> = emptyList()): List<Choice> = withContext(Dispatchers.IO) {
        val out = app.prefs.without(part)
        // Whoever is left out by name is left out by number too.
        val people = if (part == Part.PERSON) app.namesakes.leftOut() else null
        val there: List<Triple<String, String, String?>> = when (part) {
            Part.APP -> {
                // Of the many parts of the system, only those that have been used.
                val used = seen("phone.apps").flatMapTo(HashSet()) { o -> o.getJSONArray("names").let { names -> List(names.length()) { names.getString(it).substringBefore('/') } } }
                seen("phone.installed", since = 0).asReversed().distinctBy { it.text("app") }.filter { !it.optBoolean("system") || it.getString("app") in used }
                    .map { Triple(it.getString("app"), it.text("name") ?: it.getString("app"), it.text("app")) }
            }
            Part.CALENDAR -> if (app.recording && app.prefs.isOn(Doors.CALENDAR.source)) {
                CalendarEvents.named(app, app.recorder.looks).map { Triple(it.key, it.name, it.key.substringAfter('|').ifEmpty { null }) }
            } else {
                emptyList()
            }
            // One that is paired and hasn't connected for long is kept as well, so it can be left out too. Each stands there under its newest name.
            Part.DEVICE -> (seen("phone.paired", since = 0).flatMap { o -> o.getJSONArray("devices").let { all -> List(all.length()) { all.getJSONObject(it) } } } + seen("phone.bluetooth"))
                .asReversed().distinctBy { it.text("address") }.mapNotNull { o -> o.text("address")?.let { Triple("$it|${o.text("name").orEmpty()}", o.text("name") ?: it, it) } }
            Part.WIFI -> seen("phone.network").mapNotNull { it.text("wifi") }.map { Triple(it, it, null) }
            Part.PERSON -> people()
            Part.PLACE -> error("the places come from the story")
        }
        // What was left out before stays on the list, also when it is no longer there to be seen.
        val gone = (out - there.map { it.first }.toSet()).map { Triple(it, it.substringAfter('|').ifEmpty { it }, null) }
        (there + gone + shown.map { Triple(it.key, it.title, it.about) }).distinctBy { it.first }.sortedBy { it.second.lowercase() }.map { (key, title, about) -> Choice(key, title, about, key in out || people != null && key in people) }
    }

    /** Whoever wrote, texted or called, and conversations by their names, each with where it was seen. */
    private fun people(): List<Triple<String, String, String?>> {
        val heard = seen("phone.notices").flatMap { o -> listOfNotNull(o.text("from"), o.text("chat")).map { it to "writes in ${o.text("app")}" } } +
            seen("phone.texts").mapNotNull { o -> o.text("number")?.let { it to "texts" } } +
            seen("phone.calls").flatMap { o -> listOfNotNull(o.text("name"), o.text("number")).map { it to "calls" } }
        return heard.groupBy({ it.first }, { it.second }).map { (name, how) -> Triple(name, name, how.distinct().take(3).joinToString(", ")) }
    }

    /** The entries of the last months, to learn from the ledger what there is to leave out. */
    private fun seen(stream: String, since: Long = System.currentTimeMillis() - MONTHS): List<JSONObject> {
        return ledger.read(stream, since, System.currentTimeMillis(), limit = 100_000).mapNotNull { runCatching { JSONObject(Entry.text(it.entry.enc, it.entry.body)) }.getOrNull() }
    }

    companion object {
        private const val TOGETHER = 2 * 60_000L
        private const val MONTHS = 90 * 24 * 60 * 60_000L

        /** The words for Android's numbers in its log of app use, first those that are about the whole phone. */
        private val SEEN = mapOf(
            5 to "The settings of the screen changed", 15 to "The screen went on", 16 to "The screen went off", 17 to "The phone was locked", 18 to "The phone was unlocked", 26 to "The phone was switched off", 27 to "The phone started",
        )
        private val USED = mapOf(
            1 to "came to the front", 2 to "left the front", 7 to "was touched", 8 to "was opened by a shortcut",
            11 to "was put into another class of use",
            19 to "began to work in the background", 20 to "stopped working in the background", 23 to "was closed",
        )

        /** Where the words of a message are kept, by where the rest of it is. */
        private val SAID = mapOf("phone.notices" to "phone.notice_words", "phone.texts" to "phone.text_words", "file.chat" to "file.chat_words")

        /** Which source fills [stream]. */
        fun sourceOf(stream: String): String? =
            Doors.all.firstOrNull { door -> door.brings.any { it == stream || (it.endsWith(".*") && stream.startsWith(it.dropLast(1))) } }?.source

        /** To the second, in the phone's own way of writing times. */
        fun clock(t: Long): String = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(t))

        private fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)
        private fun JSONArray.rows(): List<JSONArray> = List(length()) { getJSONArray(it) }
    }
}
