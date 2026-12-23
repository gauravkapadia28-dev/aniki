package app.aniki.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

/**
 * How the times in a file are written. Whether 3/4 is in March or in April can't be told from one of them, so [of] looks
 * at all: a 13 in one place settles it, and otherwise the order in which they stand.
 */
class Times private constructor(private val dayFirst: Boolean, private val names: Map<String, Int>) {
    /** A time, or a whole day where a file has only dates. */
    class Told(val from: Long, val to: Long)

    /** What [text] says, or null when it isn't a time. Without a zone of its own it is meant as in [zone]. */
    fun read(text: String, zone: ZoneId): Told? {
        val s = text.trim().trim('\u200e', '\u200f', '[', ']').replace('\u202f', ' ').replace('\u00a0', ' ')
        EPOCH.matchEntire(s)?.let { m ->
            val whole = m.groupValues[1]
            val ms = if (whole.length > 11) whole.toLong() else ((whole + m.groupValues[2]).toDouble() * 1000).toLong()
            return Told(ms, ms)
        }
        val (date, rest) = date(s) ?: return null
        val left = rest.trimStart(',', 'T', ' ')
        if (left.isEmpty()) {
            val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
            return Told(from, date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1)
        }
        val m = TIME.matchEntire(left) ?: return null
        val (h, min, sec, part, half, offset) = m.destructured
        var hour = h.toInt()
        if (half.isNotEmpty()) hour = hour % 12 + if (half.lowercase().startsWith("p")) 12 else 0
        if (hour > 23 || min.toInt() > 59) return null
        val time = LocalTime.of(hour, min.toInt(), (sec.toIntOrNull() ?: 0).coerceAtMost(59), (part + "000000000").take(9).toIntOrNull() ?: 0)
        val local = LocalDateTime.of(date, time)
        val at = when {
            offset.isEmpty() -> local.atZone(zone).toInstant()
            offset == "Z" || offset == "UTC" || offset == "GMT" -> local.toInstant(ZoneOffset.UTC)
            else -> local.toInstant(ZoneOffset.of(if (':' in offset || offset.length < 4) offset else offset.dropLast(2) + ":" + offset.takeLast(2)))
        }.toEpochMilli()
        return Told(at, at)
    }

    private fun date(s: String): Pair<LocalDate, String>? {
        NUMBERS.matchAt(s, 0)?.let { m ->
            val (a, b, c) = m.destructured
            val (year, month, day) = when {
                a.length == 4 -> Triple(a.toInt(), b.toInt(), c.toInt())
                c.length == 3 || b.length > 2 -> return null
                dayFirst -> Triple(year(c), b.toInt(), a.toInt())
                else -> Triple(year(c), a.toInt(), b.toInt())
            }
            return make(year, month, day)?.let { it to s.substring(m.range.last + 1) }
        }
        DAY_FIRST.matchAt(s, 0)?.let { m ->
            val (d, name, y) = m.destructured
            return month(name)?.let { make(year(y), it, d.toInt()) }?.let { it to s.substring(m.range.last + 1) }
        }
        MONTH_FIRST.matchAt(s, 0)?.let { m ->
            val (name, d, y) = m.destructured
            return month(name)?.let { make(year(y), it, d.toInt()) }?.let { it to s.substring(m.range.last + 1) }
        }
        return null
    }

    private fun make(year: Int, month: Int, day: Int): LocalDate? = if (year in 1900..2200) runCatching { LocalDate.of(year, month, day) }.getOrNull() else null
    private fun year(text: String) = text.toInt().let { if (text.length <= 2) 2000 + it else it }
    private fun month(name: String): Int? = names[name.trimEnd('.').lowercase()]

    companion object {
        private val EPOCH = Regex("""(\d{9,14})(\.\d+)?""")
        private val NUMBERS = Regex("""(\d{1,4})[./-](\d{1,2})[./-](\d{2,4})(?!\d)""")
        private val DOTS = Regex("""\d{1,2}\.\d{1,2}\.\d{2}""")
        private val DAY_FIRST = Regex("""(\d{1,2})\.?[ -](\p{L}{3,}\.?)[ -](\d{2,4})(?!\d)""")
        private val MONTH_FIRST = Regex("""(\p{L}{3,}\.?) (\d{1,2}),? (\d{2,4})(?!\d)""")
        private val TIME = Regex("""(\d{1,2})[:.](\d{2})(?:[:.](\d{2})(?:[.,](\d{1,9}))?)? ?([AaPp]\.?[Mm]\.?)? ?(Z|UTC|GMT|[+-]\d{2}:?\d{2}|[+-]\d{2})?""")

        /**
         * The way in which most of [some] are written, or null when they aren't times. [here] is how the phone's owner
         * writes, which is only asked when nothing else can tell.
         */
        fun of(some: List<String>, here: Locale = Locale.getDefault()): Times? {
            val all = some.filter { it.isNotBlank() }
            if (all.isEmpty()) return null
            val names = HashMap<String, Int>()
            for (locale in setOf(Locale.ENGLISH, here)) for (month in Month.entries) for (style in listOf(TextStyle.FULL, TextStyle.SHORT, TextStyle.FULL_STANDALONE)) {
                names.putIfAbsent(month.getDisplayName(style, locale).trimEnd('.').lowercase(), month.value)
            }
            class Tried(val times: Times, val read: Int, val back: Int)
            val both = listOf(true, false).map { Times(it, names) }.map { times ->
                val told = all.map { times.read(it, ZoneOffset.UTC)?.from }
                val there = told.filterNotNull()
                // Files go forwards or backwards in time, and don't jump about.
                val steps = there.zipWithNext { a, b -> b.compareTo(a) }.filter { it != 0 }
                Tried(times, there.size, minOf(steps.count { it < 0 }, steps.count { it > 0 }))
            }
            // Nobody puts the month first and dots in between.
            val before = DOTS.matchAt(all[0].trim(), 0) != null || dayFirst(here)
            val best = both.sortedWith(compareByDescending<Tried> { it.read }.thenBy { it.back }.thenByDescending { it.times.dayFirst == before }).first()
            return best.times.takeIf { best.read * 10 >= all.size * 9 }
        }

        private fun dayFirst(here: Locale): Boolean = here.country !in setOf("US", "PH", "FM", "MH", "PW")
    }
}
