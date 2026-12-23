package app.aniki.core

/**
 * How a file writes its numbers. Whether 1,234 is more than a thousand or a little more than one can't be told from one
 * of them, so [of] looks at all.
 */
class Figures private constructor(private val comma: Boolean) {
    /** The number that [text] stands for, or null when it is something else, such as a date, a version or a long reference. */
    fun read(text: String): Double? {
        var s = text.trim().replace(APART, "").replace(SIGN, "").replace('\u2212', '-')
        // Accountants put what was paid out in brackets.
        if (s.length > 2 && s.startsWith("(") && s.endsWith(")")) s = "-" + s.substring(1, s.length - 1)
        if (!(if (comma) COMMA else POINT).matches(s) || ZEROS.containsMatchIn(s) || s.count(Char::isDigit) > MOST) return null
        return (if (comma) s.replace(".", "").replace(',', '.') else s.replace(",", "")).toDoubleOrNull()
    }

    companion object {
        /** Between the thousands there may be a mark or, in some countries, one after the first three and then after each two. */
        private val POINT = Regex("""[+-]?(\d{1,3}(,\d{2,3})*,\d{3}|\d+)(\.\d+)?""")
        private val COMMA = Regex("""[+-]?(\d{1,3}(\.\d{3})+|\d+)(,\d+)?""")

        /** Something that begins with zeros is the name of something. */
        private val ZEROS = Regex("""^[+-]?0\d""")
        private val APART = Regex("""(?<=\d)[ '’\u00a0\u202f](?=\d{3}(?!\d))""")
        private val SIGN = Regex("""^(?:\p{Sc}|[A-Z]{3} )\s*|\s*(?:\p{Sc}| [A-Z]{3})$""")
        private const val MOST = 15

        /** The way in which most of [some] can be read. When both do as well, a point begins the fraction. */
        fun of(some: List<String>): Figures {
            val both = listOf(Figures(false), Figures(true))
            return both.maxBy { way -> some.count { way.read(it) != null } }
        }
    }
}
