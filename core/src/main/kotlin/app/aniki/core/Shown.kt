package app.aniki.core

/** Writes entries out for someone to read, word for word: nothing is left out, summed up or reworded. */
object Shown {
    /** The fields of a JSON object, one a line. Lists and objects inside it stay as they are. Text that is no object stays whole. */
    fun json(text: String): List<String> {
        if (!text.startsWith("{") || !text.endsWith("}")) return listOf(text)
        val out = ArrayList<String>()
        var from = 1
        var depth = 0
        var quoted = false
        var i = 1
        while (i < text.length) {
            val c = text[i]
            when {
                quoted -> if (c == '\\') i++ else if (c == '"') quoted = false
                c == '"' -> quoted = true
                c == '{' || c == '[' -> depth++
                (c == ',' && depth == 0) || i == text.length - 1 -> {
                    if (i > from) out += field(text.substring(from, i))
                    from = i + 1
                }
                c == '}' || c == ']' -> depth--
            }
            i++
        }
        return out
    }

    private fun field(raw: String): String {
        var end = 1
        while (end < raw.length && raw[end] != '"') end += if (raw[end] == '\\') 2 else 1
        val value = raw.substring(minOf(end + 2, raw.length))
        return "${plain(raw.substring(0, minOf(end + 1, raw.length)))}: ${plain(value)}"
    }

    /** A JSON string without its quotes and escapes; anything else as it is. */
    private fun plain(raw: String): String {
        if (raw.length < 2 || raw[0] != '"') return raw
        val out = StringBuilder()
        var i = 1
        while (i < raw.length - 1) {
            val c = raw[i++]
            if (c != '\\' || i >= raw.length - 1) {
                out.append(c)
                continue
            }
            when (val e = raw[i++]) {
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                'u' -> if (i + 4 <= raw.length) {
                    out.append(raw.substring(i, i + 4).toInt(16).toChar())
                    i += 4
                }
                else -> out.append(e)
            }
        }
        return out.toString()
    }

    /** One line for each reading of a series, with its time and units. */
    fun series(stream: String, s: Series, clock: (Long) -> String): List<String> {
        val columns = Streams.describe(stream).columns
        return List(s.size) { i ->
            val values = s.channels.withIndex().mapNotNull { (c, v) ->
                val column = columns.getOrNull(c)
                v[i].takeUnless(Double::isNaN)?.let { "${column?.name ?: "value"} ${number(it, column?.decimals ?: 6)}" + (column?.unit?.takeIf { u -> u.length <= 4 && u != "count" }?.let { u -> " $u" } ?: "") }
            }
            "${clock(s.times[i])}  ${values.joinToString(", ")}"
        }
    }

    private fun number(v: Double, decimals: Int): String = "%.${decimals}f".format(java.util.Locale.ROOT, v)
}
