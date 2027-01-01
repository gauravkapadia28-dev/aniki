package app.aniki.record.sources

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import app.aniki.core.ChatExport
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Redact
import app.aniki.core.Streams
import app.aniki.core.Table
import app.aniki.core.Times
import app.aniki.record.Group
import app.aniki.record.Looks
import app.aniki.record.Part
import app.aniki.record.Prefs
import app.aniki.record.Source
import app.aniki.record.Way
import app.aniki.store.Ledger
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.time.ZoneId
import java.util.TimeZone
import java.util.zip.ZipInputStream

/** Files that the owner adds one by one (Y2, Y3). Nothing is read of itself. */
class OwnFiles : Source(
    "files", "Your own files", "A table with times in it, such as a bank statement, or a conversation that a chat app wrote out. You add them here, or share them with Aniki.", Group.ENTERED, Way.KEPT,
)

/** How a kind of table is read: what the owner calls it, which column has the time and which one, if any, the end. */
class Reading(val name: String, val time: Int, val end: Int?) {
    val stream get() = Streams.FILE + name.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "_").trim('_').ifEmpty { "table" }
}

/** A file as it was read, before anything of it is stored: a table or a conversation. */
class Opened(val name: String, val table: Table?, val times: Map<Int, Times>, val chat: ChatExport?, val title: String?)

/** One line of a table, as it will be stored. */
class Row(val from: Long, val to: Long, val fields: List<Pair<String, Any>>, val print: String)

/** What came of adding it: how many are [new], how many the ledger had already, and how many had no time or are from somebody who is left out. */
class Outcome(val new: Int, val known: Int, val left: Int)

/** Reads a file that the owner picked, and stores its rows, each of them once. */
class Added(private val files: ContentResolver, private val ledger: Ledger, private val looks: Looks, private val prefs: Prefs, private val zone: ZoneId = ZoneId.systemDefault(), private val namesakes: Namesakes = Namesakes(prefs, ledger)) {
    /** Reads [uri]. Stores nothing, but the log has it. */
    fun open(uri: Uri): Opened {
        check(prefs.recording) { "Aniki is paused, and reads nothing" }
        check(prefs.isOn(Doors.FILES.source)) { "\"Your own files\" is switched off" }
        val name = files.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"
        return looks.look(Doors.FILES) { look ->
            val bytes = try {
                (files.openInputStream(uri) ?: error("the file can't be opened")).use { it.first(MOST + 1) }
            } catch (e: SecurityException) {
                error("Android doesn't let Aniki open it. Share it once more, or choose it here")
            }
            check(bytes.size <= MOST) { "the file is larger than ${MOST / 1_000_000} MB" }
            val text = text(bytes) ?: error("this isn't a text file")
            look.saw(1)
            read(name, text)
        }
    }

    internal fun read(name: String, text: String): Opened {
        val title = ChatExport.title(name)
        ChatExport.read(text, zone)?.let { return Opened(name, null, emptyMap(), it, title) }
        val table = Table.read(text) ?: error("there is no table and no conversation in it. A spreadsheet has to be saved as CSV first")
        val times = table.times().toMap()
        check(times.isNotEmpty()) { "no column of it has times that Aniki can read" }
        return Opened(name, table, times, null, null)
    }

    /** Those of [uris] that may be text. A conversation can come with all its pictures. */
    fun texts(uris: List<Uri>): List<Uri> = uris.filter { uri -> files.getType(uri)?.let { type -> SHOWN.none(type::startsWith) } != false }

    /** What the owner chose the last time a file with the same columns came. */
    fun known(opened: Opened): Reading? = opened.table?.let { t -> prefs.reading(t.sign)?.takeIf { it.time in opened.times && (it.end == null || it.end in opened.times) } }

    /** The one in a conversation who is known to be the owner. */
    fun self(chat: ChatExport, title: String?): String? =
        chat.people.firstOrNull { it in prefs.selves } ?: if (chat.people.size == 2 && title in chat.people) chat.people.first { it != title } else null

    /** The rows of a table that have a time. */
    fun rows(opened: Opened, how: Reading): List<Row> {
        val table = checkNotNull(opened.table)
        val time = opened.times.getValue(how.time)
        val columns = table.header.indices.filter { it != how.time && it != how.end && !table.secret(it) }
        val seen = HashMap<String, Int>()
        return table.rows.mapNotNull { row ->
            val told = time.read(row[how.time], zone) ?: return@mapNotNull null
            val end = how.end?.let { opened.times.getValue(it).read(row[it], zone)?.to }?.takeIf { it >= told.from } ?: told.to
            // The same row twice in one file means two things that happened. In a later file it is still the same two.
            // Read by another column, it is another entry: the first choice may have been a mistake.
            val print = print("${table.header[how.time]}\u001f${how.end?.let(table.header::get)}\u001f${row.joinToString("\u001f")}")
            Row(told.from, end, columns.filter { row[it].isNotBlank() }.map { table.header[it] to table.value(row, it) }, "$print#${seen.merge(print, 1, Int::plus)}")
        }
    }

    /** Stores the rows of a table. */
    fun store(opened: Opened, how: Reading): Outcome {
        val table = checkNotNull(opened.table)
        check(how.stream !in OURS) { "Aniki uses that name itself. Choose another one" }
        prefs.remember(table.sign, how)
        val rows = rows(opened, how)
        return keep(rows.map { Entry.packed(how.stream, it.from, it.to, zone(it.from), 1, Json.obj(*it.fields.toTypedArray()), it.print) }).let { Outcome(it.new, it.known, table.rows.size - rows.size) }
    }

    /**
     * Stores a conversation. [self] is how the owner is called in it, and [title] what the conversation is called. Nobody
     * whom the owner has left out comes in this way either (T5).
     */
    fun store(chat: ChatExport, self: String, title: String?): Outcome {
        prefs.selves += self
        val others = chat.people - self
        val group = if (others.size > 1) title ?: others.take(3).joinToString(", ") else null
        val out = namesakes.leftOut()
        val here = if (group in out || group == null && others.any { it in out }) emptyList() else chat.messages.filter { it.who !in out }
        val seen = HashMap<String, Int>()
        val entries = here.flatMap { m ->
            val print = print("${group ?: others.firstOrNull()}\u001f${m.at}\u001f${m.who}\u001f${m.text}")
            val key = "$print#${seen.merge(print, 1, Int::plus)}"
            val own = m.who == self
            val who = Json.obj("chat" to group, "with" to others.firstOrNull().takeIf { group == null }, "from" to m.who.takeIf { !own }, "own" to true.takeIf { own }, "length" to m.text.length)
            listOf(
                Entry.packed("file.chat", m.at, m.at, zone(m.at), 1, who, key),
                Entry.packed("file.chat_words", m.at, m.at, zone(m.at), 1, Json.obj("of" to key, "text" to Redact.clean(m.text).take(4_000)), key),
            )
        }
        return keep(entries).let { Outcome(it.new / 2, it.known / 2, chat.messages.size - here.size) }
    }

    private fun keep(entries: List<Entry>): Outcome {
        val new = looks.look(Doors.FILES) { look ->
            look.saw(entries.size)
            entries.chunked(500).sumOf { look.keep(it) }
        }
        return Outcome(new, entries.size - new, 0)
    }

    private fun zone(t: Long) = TimeZone.getTimeZone(zone).getOffset(t) / 60_000

    private fun print(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(10).joinToString("") { "%02x".format(it) }

    private fun InputStream.first(most: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val some = ByteArray(64 * 1024)
        while (out.size() < most) {
            val n = read(some, 0, minOf(some.size, most - out.size()))
            if (n < 0) break
            out.write(some, 0, n)
        }
        return out.toByteArray()
    }

    /** The text of a file, or of the first text in an archive, as chat apps make one when there are pictures as well. */
    private fun text(bytes: ByteArray): String? {
        if (bytes.size > 3 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            ZipInputStream(bytes.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: return null
                    if (entry.name.endsWith(".txt") || entry.name.endsWith(".csv")) return zip.first(MOST).toString(Charsets.UTF_8)
                }
            }
        }
        if (bytes.take(2_000).any { it.toInt() == 0 }) return if (bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) bytes.toString(Charsets.UTF_16) else null
        return bytes.toString(Charsets.UTF_8)
    }

    private companion object {
        const val MOST = 60_000_000
        val OURS = setOf("file.chat", "file.chat_words")
        val SHOWN = listOf("image/", "video/", "audio/")
    }
}
