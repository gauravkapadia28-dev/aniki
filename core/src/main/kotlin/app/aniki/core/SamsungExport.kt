package app.aniki.core

import java.io.Reader
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Samsung Health's own export, "Download personal data".
 *
 * It is a folder with one CSV file for each kind of data, `<kind>.<timecode>.csv`. The first line of a file names
 * the kind again, the second the columns. A row may name JSON files with the finer detail, minute by minute, which
 * lie under `jsons/<kind>/<first sign of the name>/`. Times are text in UTC with the local offset in a column
 * beside them.
 *
 * Rows are kept as they stand. Nothing here knows what a column means, apart from times and identity, so a kind
 * that Samsung adds later is kept as well. The layout was learned from samsung-health-export and
 * samsung-health-to-apple-health, see docs/borrowed.md.
 */
object SamsungExport {
    /** Streams from an export are named after Samsung's kinds, with this in front. */
    const val PREFIX = "samsung."
    private const val DAY = 24 * 60 * 60_000L

    /** Older times than this are blanks: Samsung writes 1970 where it knows none. */
    private const val EARLIEST = 946_684_800_000L

    private val TABLE = Regex("""(com\.samsung\..+?)\.(\d{8,})\.csv""")
    private val OFFSET = Regex("""(?:UTC|GMT)([+-])(\d{1,2}):?(\d{2})?""")
    private val CLOCK = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm[:ss][.SSS]")

    /** The kind of data in a file of this name, or null when it is no table. */
    fun kind(file: String): String? = TABLE.matchEntire(file)?.groupValues?.get(1)

    fun stream(kind: String): String = PREFIX + kind.removePrefix("com.samsung.")

    /** [columns] holds the fields that are not empty, under Samsung's own names. */
    class Row(val key: String, val t0: Long, val t1: Long, val zone: Int, val columns: Map<String, String>) {
        /** The files with finer detail, by the column that names them. */
        val details: Map<String, String> get() = columns.filterValues { it.endsWith(".json") }
    }

    /**
     * The rows of one table, read as they are asked for. [made] is when the export was made, for rows without
     * any time; [zoneAt] is the phone's own offset, for rows without one.
     */
    fun rows(table: Reader, made: Long, zoneAt: (Long) -> Int): Sequence<Row> = sequence {
        val csv = Csv(table)
        csv.row() ?: return@sequence
        val names = csv.row() ?: return@sequence
        while (true) {
            val fields = csv.row() ?: break
            val columns = names.zip(fields).filter { (name, field) -> name.isNotEmpty() && field.isNotEmpty() }.toMap()
            if (columns.isNotEmpty()) yield(row(columns, made, zoneAt))
        }
    }

    private fun row(columns: Map<String, String>, made: Long, zoneAt: (Long) -> Int): Row {
        // Some tables put their own name before each column.
        val short = columns.mapKeys { it.key.substringAfterLast('.') }
        fun at(name: String) = short[name]?.let(::time)?.takeIf { it > EARLIEST }

        val start = at("start_time")
        val day = at("day_time")
        val plain = start ?: day ?: at("create_time") ?: at("update_time") ?: made
        val zone = short["time_offset"]?.let(::offset) ?: zoneAt(plain)
        // A day is written as its midnight, with the local date but as if it were UTC.
        val t0 = if (start == null && day != null) day - zone * 60_000L else plain
        val t1 = when {
            start != null -> maxOf(start, at("end_time") ?: start)
            day != null -> t0 + DAY - 1
            else -> t0
        }
        // A row that Samsung changes later comes with a new time of change, and is stored beside the old one.
        val key = short["datauuid"]?.let { "$it@${short["update_time"].orEmpty()}" } ?: print(columns)
        return Row(key, t0, t1, zone, columns)
    }

    private fun print(columns: Map<String, String>): String =
        MessageDigest.getInstance("SHA-256").digest(columns.entries.joinToString("\n") { "${it.key}=${it.value}" }.toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }

    /** Text such as 2026-12-22 03:00:00.000, or plain milliseconds. */
    internal fun time(text: String): Long? {
        val s = text.trim()
        if (s.length >= 12 && s.all(Char::isDigit)) return s.toLongOrNull()
        return try {
            LocalDateTime.parse(s, CLOCK).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (e: DateTimeParseException) {
            null
        }
    }

    /** Minutes east of UTC in text such as UTC+0930. */
    internal fun offset(text: String): Int? {
        val (sign, hours, minutes) = OFFSET.matchEntire(text.trim())?.destructured ?: return null
        val m = hours.toInt() * 60 + (minutes.toIntOrNull() ?: 0)
        return if (sign == "-") -m else m
    }

    /** [details] holds the text of the files a row names, by column. What is missing is left out. */
    fun entry(kind: String, row: Row, details: Map<String, String>): Entry =
        Entry.packed(stream(kind), row.t0, row.t1, row.zone, 1, Json.obj("columns" to row.columns, "detail" to details.ifEmpty { null }), row.key)
}
