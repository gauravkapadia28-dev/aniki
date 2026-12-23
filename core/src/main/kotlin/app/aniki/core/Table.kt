package app.aniki.core

/** A table from a text file. Between the columns stands a comma, a semicolon, a tab or a bar, and values can be in quotes. */
class Table(val header: List<String>, val rows: List<List<String>>) {
    /** Tells the table again when a newer file of the same kind comes. */
    val sign: String get() = header.joinToString("|") { it.trim().lowercase() }

    /** The column whose values are all times, the one that is called so first, and how it writes them. */
    fun times(): List<Pair<Int, Times>> = header.indices.mapNotNull { c -> Times.of(rows.take(400).map { it[c] })?.let { c to it } }
        .sortedByDescending { (c, _) -> NAMED.any { it in header[c].lowercase() } }

    private val figures by lazy { Figures.of(rows.take(400).flatten()) }
    private val numbers by lazy {
        header.indices.map { c -> rows.take(400).map { it[c] }.filter { it.isNotBlank() }.let { some -> some.isNotEmpty() && some.count { figures.read(it) != null } * 10 >= some.size * 8 } }
    }

    /** What stands in [row] under the header [c]: a number where the column holds numbers, and else its words, without the number of a card. */
    fun value(row: List<String>, c: Int): Any = (if (numbers[c]) figures.read(row[c]) else null) ?: Redact.cards(row[c].trim())

    /** A column of passwords and the like. It isn't stored. */
    fun secret(c: Int): Boolean = SECRET.containsMatchIn(header[c])

    companion object {
        private val NAMED = listOf("time", "date", "when", "start", "begin")
        private val SECRET = Regex("""(?i)(?<![a-z])(pass ?(word|wort|code|phrase)|pwd|pin|cv[vc]2?|otp)(?![a-z])""")
        private const val MARKS = ",;\t|"

        fun read(text: String): Table? {
            val plain = text.removePrefix("\uFEFF")
            val mark = MARKS.maxByOrNull { m -> steady(plain, m) }!!
            if (steady(plain, mark) == 0) return null
            val all = split(plain, mark).filter { row -> row.any { it.isNotBlank() } }
            if (all.size < 2) return null
            val wide = all.groupingBy { it.size }.eachCount().maxBy { it.value }.key
            val even = all.filter { it.size == wide }
            // A file that begins with its values has no names for them.
            val named = even[0].none { it.trim().toDoubleOrNull() != null || Times.of(listOf(it)) != null } && even[0].distinct().size == wide
            val header = if (named) even[0].map { it.trim() } else List(wide) { "column ${it + 1}" }
            return Table(header, if (named) even.drop(1) else even)
        }

        /** How many of the first lines have the same number of columns, more than one, if [mark] stands between them. */
        private fun steady(text: String, mark: Char): Int {
            val some = split(text.lineSequence().take(40).joinToString("\n"), mark).map { it.size }
            return some.groupingBy { it }.eachCount().filterKeys { it > 1 }.maxOfOrNull { it.value } ?: 0
        }

        private fun split(text: String, mark: Char): List<List<String>> {
            val rows = ArrayList<List<String>>()
            var row = ArrayList<String>()
            val cell = StringBuilder()
            var quoted = false
            var i = 0
            fun end() {
                row += cell.toString()
                cell.setLength(0)
            }
            while (i < text.length) {
                val c = text[i]
                when {
                    quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                        cell.append('"')
                        i++
                    }
                    c == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
                    quoted -> cell.append(c)
                    c == mark -> end()
                    c == '\n' || c == '\r' -> {
                        if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                        end()
                        rows += row
                        row = ArrayList()
                    }
                    else -> cell.append(c)
                }
                i++
            }
            if (cell.isNotEmpty() || row.isNotEmpty()) {
                end()
                rows += row
            }
            return rows
        }
    }
}
