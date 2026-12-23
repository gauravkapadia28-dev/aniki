package app.aniki.core

/**
 * Writes JSON. Reading is left to each platform's own parser.
 *
 * A field without a value is left out: in this app a missing field means "not known", never zero.
 */
object Json {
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
