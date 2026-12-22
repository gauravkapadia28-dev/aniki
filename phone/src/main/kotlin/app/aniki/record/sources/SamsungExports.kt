package app.aniki.record.sources

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.SamsungExport
import app.aniki.record.Group
import app.aniki.record.PhoneNeed
import app.aniki.record.Prefs
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.Way
import app.aniki.store.Ledger
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * The export that the owner makes in Samsung Health: Settings, Download personal data.
 *
 * The watch measures the night in detail, and Samsung Health shares only a part of that with other apps. The rest
 * is in this export, so reading it costs the watch nothing. A new one is found and read by itself, while the phone
 * charges.
 */
class SamsungExports : Source(
    "export", "Samsung Health's export", "Heartbeat variability, breathing, skin temperature, stress and more. You make the export in Samsung Health, about once a month.",
    Group.BODY, Way.KEPT,
) {
    override val needs get() = listOf(PhoneNeed.EXPORT)
    override val every get() = 0L
    override val heavy get() = true
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "export").apply { isDaemon = true } }
    private var running: Future<*>? = null
    @Volatile private var trouble: Exception? = null

    override fun visit(r: Recording) {
        trouble?.let {
            trouble = null
            throw it
        }
        val folder = Prefs(r.context).exportFolder ?: return
        if (running?.isDone == false) return
        val sleep = r.awake(this, 10 * 60_000L)
        running = worker.submit {
            try {
                ExportReader(r.ledger, OwnersFolder(r.context.contentResolver, folder), r::zone, r.now()).all()
            } catch (e: Exception) {
                // The name of the folder holds the name of the Samsung account, and this text reaches the report.
                trouble = IllegalStateException("${e.javaClass.simpleName}: ${e.message}".replace(Regex("samsunghealth_[^/%:\\s]*"), "samsunghealth_…"))
            }
            sleep()
        }
    }

    override fun stop(r: Recording) {
        running?.cancel(true)
    }
}

/** Folders and files, by whatever names their keeper gives them. */
interface Files {
    class Item(val id: String, val name: String, val isFolder: Boolean, val changed: Long)

    /** The folder everything else lies in. */
    val top: String

    fun inside(folder: String): List<Item>

    fun open(file: String): InputStream
}

/** A folder that the owner has opened to the app. */
class OwnersFolder(private val resolver: ContentResolver, private val tree: Uri) : Files {
    override val top: String get() = DocumentsContract.getTreeDocumentId(tree)

    override fun inside(folder: String): List<Files.Item> {
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        return resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder), columns, null, null, null).rows("the folder with the export") {
            Files.Item(getString(0), text(1).orEmpty(), getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, long(3) ?: 0)
        }
    }

    override fun open(file: String): InputStream =
        resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, file)) ?: error("a file of the export can't be opened")
}

/** Brings the exports in a folder to the ledger, each of them once, and of each table only the rows that are new. */
class ExportReader(private val ledger: Ledger, private val files: Files, private val zone: (Long) -> Int, private val now: Long) {
    private var from = Long.MAX_VALUE
    private var to = Long.MIN_VALUE

    /** Returns how many rows were new. */
    fun all(): Int {
        val here = files.inside(files.top)
        // The owner may have chosen the folder of a single export instead of the one that holds them all.
        if (here.any { SamsungExport.kind(it.name) != null }) return one(files.top.substringAfterLast('/').substringAfterLast(':'), files.top, here.maxOf { it.changed })
        return here.filter { it.isFolder && it.name.startsWith("samsunghealth_") }.sortedBy { it.name.substringAfterLast('_') }.sumOf { one(it.name, it.id, it.changed) }
    }

    private fun one(name: String, folder: String, changed: Long): Int {
        val mark = "export.$name"
        if (ledger.mark(mark) != null) return 0
        val made = made(name) ?: changed.takeIf { it > 0 } ?: now
        val inside = files.inside(folder)
        val details = inside.firstOrNull { it.isFolder && it.name == "jsons" }?.let { files.inside(it.id) }.orEmpty().associate { it.name to it.id }
        val rows = sortedMapOf<String, Int>()
        val new = sortedMapOf<String, Int>()
        val unread = ArrayList<String>()
        from = Long.MAX_VALUE
        to = Long.MIN_VALUE
        for (item in inside.sortedBy { it.name }) {
            val kind = SamsungExport.kind(item.name)
            when {
                item.name == "jsons" -> Unit
                kind == null -> unread += item.name
                else -> try {
                    val (all, fresh) = table(kind, item.id, made, Shelf(details[kind]))
                    rows[kind] = all
                    new[kind] = fresh
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Exception) {
                    unread += "${item.name}: ${e.message ?: e.javaClass.simpleName}"
                }
            }
        }
        // It may still be on its way: Samsung Health writes the files one after the other.
        if (now - changed in 0 until STILL_WRITING) return new.values.sum()
        val found = Json.obj(
            "made" to made, "from" to from.takeIf { it < to }, "to" to to.takeIf { it > from },
            "rows" to rows, "new" to new.filterValues { it > 0 }, "unread" to unread.ifEmpty { null },
        )
        ledger.appendAndMark(listOf(Entry.packed("samsung.export", made, maxOf(made, now), zone(made), rows.values.sum(), found, "$name@$now")), mark, "$now")
        return new.values.sum()
    }

    /** Reads one table. Returns how many rows it has and how many of them were new. */
    private fun table(kind: String, file: String, made: Long, shelf: Shelf): Pair<Int, Int> {
        var all = 0
        var fresh = 0
        files.open(file).bufferedReader().use { text ->
            for (some in SamsungExport.rows(text, made, zone).chunked(200)) {
                if (Thread.interrupted()) throw InterruptedException()
                val known = ledger.known(SamsungExport.stream(kind), some.map { it.key })
                fresh += ledger.append(some.filter { it.key !in known }.map { row -> SamsungExport.entry(kind, row, shelf.texts(row)) })
                all += some.size
                if (kind in DAILY) {
                    from = minOf(from, some.minOf { it.t0 })
                    to = maxOf(to, some.maxOf { it.t1 })
                }
            }
        }
        return all to fresh
    }

    /** The files with finer detail for one table, sorted into folders by the first sign of their names. */
    private inner class Shelf(private val folder: String?) {
        private val boards by lazy { folder?.let { files.inside(it) }.orEmpty().associateBy { it.name } }
        private val names = HashMap<String, Map<String, String>>()

        fun texts(row: SamsungExport.Row): Map<String, String> = row.details.mapNotNull { (column, name) ->
            find(name)?.let { id -> column to files.open(id).bufferedReader().use { it.readText() }.removePrefix("\uFEFF") }
        }.toMap()

        private fun find(name: String): String? {
            boards[name]?.let { return it.id }
            val board = boards[name.take(1)] ?: return null
            return names.getOrPut(board.name) { files.inside(board.id).associate { it.name to it.id } }[name]
        }
    }

    /** The names end in the local time of the export, such as 20261222070000. */
    private fun made(name: String): Long? = runCatching {
        val local = LocalDateTime.parse(name.substringAfterLast('_').take(12), DateTimeFormatter.ofPattern("uuuuMMddHHmm")).toInstant(ZoneOffset.UTC).toEpochMilli()
        local - zone(local) * 60_000L
    }.getOrNull()

    private companion object {
        /** What a watch that is worn writes every day. It tells which days an export covers. */
        val DAILY = setOf("com.samsung.shealth.tracker.heart_rate", "com.samsung.health.hrv", "com.samsung.shealth.sleep")
        const val STILL_WRITING = 3 * 60_000L
    }
}
