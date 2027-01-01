package app.aniki.ui

import android.net.Uri
import android.text.format.DateUtils
import app.aniki.Aniki
import app.aniki.core.Streams
import app.aniki.record.sources.Added
import app.aniki.record.sources.Opened
import app.aniki.record.sources.Outcome
import app.aniki.record.sources.Reading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.TimeZone

/** What is in a file, before it is added: how many [rows] have a time and how many are [left], and the first ones as they will be stored. */
class Glance(val rows: Int, val left: Int, val from: String, val to: String, val first: List<String>)

/** One kind of file that was added, with its last rows. */
class FileKind(val stream: String, val title: String, val facts: List<Pair<String, String>>, val last: List<Told>)

/** Brings in what the owner adds from files (Y2, Y3). */
class Adding(private val app: Aniki, private val log: Log) {
    private val added get() = Added(app.contentResolver, app.ledger, app.recorder.looks, app.prefs, namesakes = app.namesakes)

    fun texts(uris: List<Uri>): List<Uri> = added.texts(uris)

    suspend fun open(uri: String): Result<Opened> = withContext(Dispatchers.IO) { runCatching { added.open(Uri.parse(uri)) } }

    /** How a table is read: as the last one with the same columns, or else as it looks. */
    fun guess(opened: Opened): Reading = added.known(opened) ?: opened.times.keys.first().let { time ->
        val end = opened.times.keys.firstOrNull { it != time && END.containsMatchIn(opened.table!!.header[it]) }
        Reading(opened.name.substringBeforeLast('.').replace(OTHER, " ").trim().take(30).trim().ifEmpty { "Table" }, time, end)
    }

    fun self(opened: Opened): String? = opened.chat?.let { added.self(it, opened.title) }

    suspend fun glance(opened: Opened, how: Reading): Glance = withContext(Dispatchers.Default) {
        val chat = opened.chat
        if (chat != null) {
            val said = chat.messages
            return@withContext Glance(said.size, 0, date(said.minOf { it.at }), date(said.maxOf { it.at }), said.take(FEW).map { "${at(it.at)}  ${it.who}: ${it.text.take(LONG)}" })
        }
        val rows = added.rows(opened, how)
        val first = rows.take(FEW).map { r -> (if (r.to - r.from >= WHOLE) date(r.from) else at(r.from) + if (r.to - r.from >= 60_000) " to ${at(r.to)}" else "") + "  " + r.fields.joinToString(", ") { (name, value) -> "$name ${said(value)}" }.take(2 * LONG) }
        Glance(rows.size, opened.table!!.rows.size - rows.size, rows.minOfOrNull { it.from }?.let(::date).orEmpty(), rows.maxOfOrNull { it.from }?.let(::date).orEmpty(), first)
    }

    suspend fun store(opened: Opened, how: Reading, self: String?): Result<Outcome> = withContext(Dispatchers.IO) {
        runCatching { opened.chat?.let { added.store(it, checkNotNull(self), opened.title) } ?: added.store(opened, how) }.also {
            // People come out of the chapters, and whoever has just added a conversation will look for it.
            if (opened.chat != null) Thread({ app.scribe.write() }, "scribe").start()
        }
    }

    /** What was added so far, kind by kind. */
    suspend fun kinds(): List<Hit> = withContext(Dispatchers.IO) {
        app.ledger.totals("phone").filter { it.stream.startsWith(Streams.FILE) && it.stream != WORDS }.map { Hit(Page.table(it.stream), Streams.describe(it.stream).title, "${String.format("%,d", it.records)} rows, the last from ${date(it.last)}") }
    }

    suspend fun kind(stream: String): FileKind? = withContext(Dispatchers.IO) {
        val last = app.ledger.newest(stream)?.entry?.t0 ?: return@withContext null
        val first = app.ledger.earliest(listOf(stream), Long.MIN_VALUE) ?: last
        // The last rows can lie close together or years apart.
        var back = 7 * DAY
        var some = app.ledger.read(stream, last - back, last, MANY)
        while (some.size < SHOWN && last - back > first) {
            back *= 4
            some = app.ledger.read(stream, last - back, last, MANY)
        }
        FileKind(
            stream, Streams.describe(stream).title, listOf("Rows" to String.format("%,d", app.ledger.numbers(stream).size), "First" to date(first), "Last" to date(last)),
            some.takeLast(SHOWN).reversed().mapNotNull { log.entry(it.id) },
        )
    }

    private fun date(t: Long): String = DateUtils.formatDateTime(app, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_ALL)
    private fun at(t: Long): String = DateUtils.formatDateTime(app, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)

    companion object {
        private const val DAY = 24 * 60 * 60_000L
        private const val FEW = 3
        private const val LONG = 80
        private const val MANY = 100_000
        private const val SHOWN = 40
        private val END = Regex("""(?i)(?<![a-z])(end|ends|ended|stop|until|finish|to)(?![a-z])""")
        private val OTHER = Regex("""[^\p{L}]+""")

        /** A row this long is a date without an hour. */
        internal const val WHOLE = 23 * 60 * 60_000L
        internal const val WORDS = "file.chat_words"

        /** A number as people write it. */
        internal fun said(value: Any?): String = if (value is Number) java.text.NumberFormat.getInstance().apply { maximumFractionDigits = 6 }.format(value) else "$value"

        /** Minutes east of UTC on this phone at [t]. */
        internal fun zone(t: Long) = TimeZone.getDefault().getOffset(t) / 60_000
    }
}
