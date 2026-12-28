package app.aniki.record.sources

import android.os.Build
import app.aniki.core.Door
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Look
import app.aniki.record.Part
import app.aniki.record.Recording

/** Asks the system for the one report that a door names. Nothing else in the app can ask it for any. */
object SystemReport {
    /** Starts the report from the words of a call. A test puts an invented answer here. */
    internal var start: (List<String>) -> Process = { words ->
        ProcessBuilder(words).redirectErrorStream(true).start()
    }

    fun <T> read(door: Door, use: (Sequence<String>) -> T): T {
        val process = start(listOf("dumpsys", checkNotNull(door.report)) + door.words)
        try {
            return process.inputStream.bufferedReader().useLines { lines ->
                val iterator = lines.iterator()
                val head = ArrayList<String>()
                while (iterator.hasNext()) {
                    val line = iterator.next()
                    head += line
                    if (line.isNotBlank()) {
                        if ("Permission Denial" in line) throw SecurityException("Android gave no answer: the right for this report is missing")
                        break
                    }
                }
                use(head.asSequence() + iterator.asSequence())
            }
        } finally {
            process.destroy()
        }
    }

    /**
     * Reads a report with [read], which gives null for a form it doesn't know. One copy of each such form is kept
     * under [stream], unless apps are left out, and then it throws.
     */
    fun <T : Any> known(r: Recording, look: Look, door: Door, stream: String, read: (Sequence<String>) -> T?): T {
        val without = r.without(Part.APP)
        val copy = StringBuilder()
        val answer = SystemReport.read(door) { lines ->
            val iterator = lines.onEach {
                look.saw(1)
                if (copy.length < ENOUGH) copy.append(it).append('\n')
            }.iterator()
            val result = read(iterator.asSequence())
            if (result == null) while (iterator.hasNext()) iterator.next()
            result
        }
        if (answer != null) return answer
        // One copy of each new form is kept, so that a later version can learn it. It can't be cleared of what was left out, so then there is none.
        val form = Build.DISPLAY
        val mark = "${door.id}.unread"
        if (without.isEmpty() && r.ledger.mark(mark) != form) {
            val t = r.now()
            look.keep(listOf(Entry.packed(stream, t, t, r.zone(t), 1, Json.obj("unread" to copy.toString()))), mark, form)
        }
        error("${door.title} has a form that this version of Aniki can't read")
    }

    /** Characters of a report that can't be read. */
    private const val ENOUGH = 500_000
}
