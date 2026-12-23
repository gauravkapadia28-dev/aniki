package app.aniki.core

import java.io.Reader

/** Reads comma-separated text row by row: with quotes, doubled quotes, and line breaks inside quotes. */
class Csv(private val from: Reader) {
    private var next = from.read().let { if (it == BOM) from.read() else it }

    /** The fields of the next row, or null at the end. */
    fun row(): List<String>? {
        if (next < 0) return null
        val fields = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        while (true) {
            val c = next
            if (c < 0) break
            next = from.read()
            when {
                quoted && c == QUOTE && next == QUOTE -> {
                    field.append('"')
                    next = from.read()
                }
                quoted && c == QUOTE -> quoted = false
                quoted -> field.append(c.toChar())
                c == QUOTE && field.isEmpty() -> quoted = true
                c == ','.code -> {
                    fields += field.toString()
                    field.clear()
                }
                c == '\n'.code -> break
                c != '\r'.code -> field.append(c.toChar())
            }
        }
        fields += field.toString()
        return fields
    }

    private companion object {
        const val BOM = 0xFEFF
        const val QUOTE = '"'.code
    }
}
