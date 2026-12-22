package app.aniki.core

/**
 * The test report, meant to be passed on.
 *
 * It is about the devices: what they have, what kept running and what it cost. It holds no places, names,
 * app use or readings of the body.
 */
object Report {
    fun text(title: String, about: List<Pair<String, String>>, checks: List<Check>, sections: List<Pair<String, List<String>>>): String =
        buildString {
            appendLine("# $title")
            appendLine()
            about.forEach { (name, value) -> appendLine("$name: $value") }
            for (c in checks) {
                appendLine()
                appendLine("## ${c.question}")
                appendLine("${c.verdict.name.lowercase()}: ${c.finding}")
                c.details.forEach { appendLine("- $it") }
            }
            for ((name, lines) in sections) {
                if (lines.isEmpty()) continue
                appendLine()
                appendLine("## $name")
                lines.forEach { appendLine("- $it") }
            }
        }
}
