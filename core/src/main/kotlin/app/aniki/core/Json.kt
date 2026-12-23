package app.aniki.core

/**
 * Writes JSON, and reads what it wrote.
 *
 * A field without a value is left out: in this app a missing field means "not known", never zero.
 */
object Json {
    /** Objects come back as maps, lists as lists, whole numbers as Long and all others as Double. */
    fun read(text: String): Any? = Parser(text).run {
        val value = value()
        space()
        require(done) { "more than one value" }
        value
    }

    @Suppress("UNCHECKED_CAST")
    fun fields(text: String): Map<String, Any?> = read(text) as? Map<String, Any?> ?: throw IllegalArgumentException("no object")

    private class Parser(private val s: String) {
        private var i = 0
        val done get() = i == s.length

        fun space() {
            while (i < s.length && s[i] <= ' ') i++
        }

        private fun next(): Char {
            require(i < s.length) { "it ends too early" }
            return s[i]
        }

        private fun take(c: Char) {
            space()
            require(next() == c) { "'$c' expected at $i" }
            i++
        }

        private fun word(word: String, value: Any?): Any? {
            require(s.startsWith(word, i)) { "nothing known at $i" }
            i += word.length
            return value
        }

        fun value(): Any? {
            space()
            return when (next()) {
                '{' -> LinkedHashMap<String, Any?>().also { map -> many('}') { val name = text(); take(':'); map[name] = value() } }
                '[' -> ArrayList<Any?>().also { list -> many(']') { list += value() } }
                '"' -> text()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> number()
            }
        }

        private inline fun many(end: Char, one: () -> Unit) {
            i++
            space()
            if (next() == end) {
                i++
                return
            }
            while (true) {
                space()
                one()
                space()
                val c = next()
                i++
                if (c == end) return
                require(c == ',') { "',' expected at ${i - 1}" }
            }
        }

        private fun text(): String {
            take('"')
            val from = i
            while (next() != '"' && s[i] != '\\') i++
            if (s[i] == '"') return s.substring(from, i++)
            val out = StringBuilder(s.substring(from, i))
            while (true) {
                when (val c = next().also { i++ }) {
                    '"' -> return out.toString()
                    '\\' -> when (val e = next().also { i++ }) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000c')
                        'u' -> {
                            require(i + 4 <= s.length) { "it ends too early" }
                            out.append(s.substring(i, i + 4).toInt(16).toChar())
                            i += 4
                        }
                        else -> out.append(e)
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun number(): Number {
            val from = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            val digits = s.substring(from, i)
            return digits.toLongOrNull() ?: digits.toDoubleOrNull() ?: throw IllegalArgumentException("nothing known at $from")
        }
    }

    /** Text that is JSON already, and is taken over as it is. */
    class Raw(val text: String)

    fun obj(vararg fields: Pair<String, Any?>): String = write(fields.toMap())

    fun write(value: Any?): String = StringBuilder().also { put(it, value) }.toString()

    private fun put(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is Boolean -> out.append(value)
            is Double -> if (value.isFinite()) number(out, value) else out.append("null")
            is Float -> put(out, value.toDouble())
            is Number -> out.append(value.toString())
            is Raw -> out.append(value.text)
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((name, v) in value) {
                    if (v == null || (v is Double && !v.isFinite()) || (v is Float && !v.isFinite())) continue
                    if (!first) out.append(',')
                    first = false
                    text(out, name.toString())
                    out.append(':')
                    put(out, v)
                }
                out.append('}')
            }
            is Iterable<*> -> list(out, value.iterator())
            is Array<*> -> list(out, value.iterator())
            is IntArray -> list(out, value.iterator())
            is LongArray -> list(out, value.iterator())
            is DoubleArray -> list(out, value.iterator())
            else -> text(out, value.toString())
        }
    }

    private fun list(out: StringBuilder, items: Iterator<Any?>) {
        out.append('[')
        var first = true
        for (item in items) {
            if (!first) out.append(',')
            first = false
            put(out, item)
        }
        out.append(']')
    }

    /** Whole numbers without ".0"; a sensor's float that became 21.299999237 keeps its short form, 21.3. */
    private fun number(out: StringBuilder, value: Double) {
        val float = value.toFloat()
        when {
            value == Math.rint(value) && Math.abs(value) < 1e15 -> out.append(value.toLong())
            float.toDouble() == value -> out.append(float)
            else -> out.append(value)
        }
    }

    private fun text(out: StringBuilder, s: String) {
        out.append('"')
        for (c in s) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' || c == '\u2028' || c == '\u2029' || c.isSurrogate() -> out.append("\\u%04x".format(c.code))
                else -> out.append(c)
            }
        }
        out.append('"')
    }
}
