package app.aniki.core

import java.time.ZoneId

/** One message of a conversation that an app has written out. */
class Said(val at: Long, val who: String, val text: String)

/**
 * A conversation as chat apps write it out: a line for each message, which begins with the time and the name, and
 * further lines for the rest of a long one. What the app itself says in between has no name, and is left out.
 */
class ChatExport(val messages: List<Said>) {
    /** Everybody who wrote, the busiest first. */
    val people: List<String> = messages.groupingBy { it.who }.eachCount().entries.sortedByDescending { it.value }.map { it.key }

    companion object {
        /** Time, then a dash or a bracket, then the name up to a colon. */
        private val HEAD = Regex("""^[\u200e\u200f]*\[?(\d{1,4}[./-]\d{1,2}[./-]\d{2,4},? [^\]\-–]{4,14}?)(?:]| [-–]) (.*)$""")
        private val NAMED = Regex("""^[\u200e\u200f~\s]*([^:]{1,80}): (.*)$""", RegexOption.DOT_MATCHES_ALL)

        /** The conversation in [text], or null when it isn't one. */
        fun read(text: String, zone: ZoneId): ChatExport? {
            class Line(val time: String, val rest: StringBuilder)
            val lines = ArrayList<Line>()
            for (line in text.removePrefix("\uFEFF").lineSequence()) {
                val head = HEAD.matchEntire(line.replace('\u202f', ' ').replace('\u00a0', ' '))
                if (head != null) lines += Line(head.groupValues[1], StringBuilder(head.groupValues[2])) else if (lines.isEmpty()) { if (line.isNotBlank()) return null } else lines.last().rest.append('\n').append(line)
            }
            if (lines.size < 2) return null
            val times = Times.of(lines.map { it.time }) ?: return null
            val said = lines.mapNotNull { line ->
                val at = times.read(line.time, zone)?.from ?: return@mapNotNull null
                NAMED.matchEntire(line.rest.toString())?.let { Said(at, it.groupValues[1].trim(), it.groupValues[2].trimEnd()) }
            }
            return if (said.size < 2) null else ChatExport(said)
        }

        /** The name of the conversation, from what the file is called. */
        fun title(file: String): String? = Regex("""(?i)^whatsapp[ -]chat (?:with|-) (.+?)(?:\(\d+\))?\.(?:txt|zip)$""").matchEntire(file.trim())?.groupValues?.get(1)?.trim()
    }
}
