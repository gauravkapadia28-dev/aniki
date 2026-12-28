package app.aniki.core

/** Letters of one line. */
const val LONGEST = 2000

/** Short lines that differ only in their digits, such as the clock of a video. */
const val ALIKE = 20

/** Letters of one visit. */
const val FULL = 60000

private val SPACES = Regex("(?U)\\s+")

fun tidy(text: String): String = text.trim().split(SPACES).joinToString(" ").take(LONGEST)

fun shape(line: String): String = line.map { if (it.isDigit()) '0' else it }.joinToString("")

/** What was read during one visit to one window: each line once, with the second at which it first stood there. */
class Sheet {
    val lines = mutableListOf<Pair<Int, String>>()
    val known = mutableSetOf<String>()
    val alike = mutableMapOf<String, Int>()
    var letters = 0

    /** Returns how many lines are new. A sheet that is full takes no more. */
    fun see(texts: Iterable<String>, second: Int): Int {
        var new = 0
        for (text in texts) {
            val line = tidy(text)
            if (line.isEmpty() || line in known) continue
            if (letters + line.length > FULL) break
            if (line.length <= 24 && line.any { it.isDigit() }) {
                val n = alike.getOrDefault(shape(line), 0)
                if (n >= ALIKE) continue
                alike[shape(line)] = n + 1
            }
            known.add(line)
            lines.add(second to line)
            letters += line.length
            new++
        }
        return new
    }
}
