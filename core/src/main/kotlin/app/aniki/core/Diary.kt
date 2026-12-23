package app.aniki.core

import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Android's own battery diary, the report it calls batterystats.
 *
 * Android writes it for itself and begins a new one after a full charge. Of all it holds, only this is taken: the
 * screen, the app in front, the charger, sound, camera and torch, word for word with their times, the level of the
 * battery, when the phone was off, and what each app took from the battery.
 */
class Diary(
    /** When Android began it. This names the diary: one that is read again only adds what is new. */
    val began: Long,
    val lines: List<Line>,
    /** What each app took from the battery since then, in mAh, by Android's estimate. */
    val took: Map<String, Double>,
) {
    /** [said] is what the diary says, in its own words: "+screen", or "-top" with the name of an app. */
    class Line(val t: Long, val level: Int?, val said: String)

    /**
     * What was written after [last], the time of the last line that was read before. The lines stand in the order in
     * which things happened, so the place of that line counts and not its time: the clock may have been set back since.
     */
    fun after(last: Long): Diary {
        val at = lines.indexOfLast { it.t == last }
        return Diary(began, if (at < 0) lines.filter { it.t > last } else lines.drop(at + 1), took)
    }

    /** Leaves out some apps, by their package names, as if the diary had not mentioned them. */
    fun without(apps: Set<String>): Diary {
        if (apps.isEmpty()) return this
        fun named(word: String) = word.substringAfter('"', "").substringBefore('"').substringBefore('/') in apps
        val kept = lines.mapNotNull { line ->
            val words = words(line.said)
            val left = words.filterNot(::named)
            when {
                left.size == words.size -> line
                left.isEmpty() -> null
                else -> Line(line.t, line.level, left.joinToString(" "))
            }
        }
        return Diary(began, kept, took - apps)
    }

    companion object {
        private val WANTED = setOf("screen", "screen_doze", "top", "plug", "plugged", "status", "charging", "audio", "video", "camera", "flashlight")

        /** Marks of its own: the phone was switched off or on, or the diary was full and skipped something. */
        private val MARKS = setOf("SHUTDOWN", "START", "*OVERFLOW*")

        private val WORD = Regex("""[^\s"]+(?:"[^"]*")?""")
        private val CLOCK = Regex("""^\s+(\d\d)-(\d\d) (\d\d):(\d\d):(\d\d)\.(\d{3}) (.*)$""")
        private val SPAN = Regex("""^\s+(0|\+[0-9dhms]+)\s+\(\d+\) (.*)$""")
        private val PARTS = Regex("""(\d+)(ms|[dhms])""")
        private val SET = Regex("""TIME: (\d{4})-(\d\d)-(\d\d)-(\d\d)-(\d\d)-(\d\d)""")
        private val TOOK = Regex("""^\s+U(?:id|ID) (\S+): ([0-9.E-]+)""")
        private val FRONT = Regex("""\btop=(u\d+a\d+):"([^"/]+)"""")
        private val OWNER = Regex("""^ {2}(u\d+[a-z]+\d+|\d+):$""")
        private val APK = Regex("""^\s+Apk (\S+):$""")

        /** Less than this says nothing about an app. */
        private const val LITTLE = 0.01

        private fun words(line: String): List<String> = WORD.findAll(line).map { it.value }.toList()

        /**
         * Reads the report. Up to Android 15 each line says how long after the beginning something happened, later
         * ones carry the clock of [zone]. Returns null when it has neither form.
         */
        fun read(report: Sequence<String>, zone: ZoneId): Diary? {
            var began: Long? = null
            var year = 0
            var month = 0
            var base = 0L
            var inHistory = false
            var level: Int? = null
            val lines = ArrayList<Line>()
            val took = LinkedHashMap<String, Double>()
            val names = HashMap<String, MutableSet<String>>()
            var owner: String? = null

            fun wall(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int, ms: Int = 0) =
                LocalDateTime.of(y, mo, d, h % 24, mi, s, ms * 1_000_000).atZone(zone).toInstant().toEpochMilli()

            for (raw in report) {
                if (raw.startsWith("Battery History")) {
                    inHistory = true
                    continue
                }
                if (inHistory && raw.isBlank()) inHistory = false
                if (inHistory) {
                    val clock = CLOCK.matchEntire(raw)
                    val span = if (clock == null) SPAN.matchEntire(raw) else null
                    val rest = clock?.groupValues?.get(7) ?: span?.groupValues?.get(2) ?: continue
                    val since = span?.groupValues?.get(1)?.let(::ms) ?: 0
                    SET.find(rest)?.let {
                        val (y, mo, d, h, mi, s) = it.destructured
                        val at = wall(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), s.toInt())
                        year = y.toInt()
                        month = mo.toInt()
                        base = at - since
                        if (began == null) began = at
                    }
                    if (began == null) continue
                    val t = if (clock != null) {
                        val (mo, d, h, mi, s, ms) = clock.destructured
                        // The lines leave the year out. A smaller month than the last one belongs to the next year.
                        if (mo.toInt() < month) year++
                        month = mo.toInt()
                        wall(year, mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), s.toInt(), ms.toInt())
                    } else {
                        base + since
                    }
                    FRONT.find(rest)?.let { (_, id, app) -> names.getOrPut(id) { LinkedHashSet() } += app }
                    val words = words(rest)
                    val here = words.firstOrNull()?.takeIf { it.length <= 3 }?.toIntOrNull()
                    val kept = words.filter { it in MARKS || it.trimStart('+', '-').substringBefore('=') in WANTED }
                    if (kept.isNotEmpty() || (here != null && here != level)) lines += Line(t, here, kept.joinToString(" "))
                    if (here != null) level = here
                    continue
                }
                TOOK.find(raw)?.let { m -> m.groupValues[2].toDoubleOrNull()?.takeIf { it >= LITTLE }?.let { took[m.groupValues[1]] = it } }
                OWNER.matchEntire(raw)?.let { owner = it.groupValues[1] }
                APK.matchEntire(raw)?.let { m -> owner?.let { names.getOrPut(it) { LinkedHashSet() } += m.groupValues[1] } }
            }
            // An identity that only one app has is that app. Android's own parts share theirs and keep the number.
            val byName = took.mapKeys { (id, _) -> names[id]?.singleOrNull() ?: id }
            return began?.let { Diary(it, lines, byName) }
        }

        /** +1h02m03s004ms in milliseconds. */
        private fun ms(span: String): Long = PARTS.findAll(span).sumOf { (_, n, unit) ->
            n.toLong() * when (unit) {
                "d" -> 24 * 60 * 60_000L
                "h" -> 60 * 60_000L
                "m" -> 60_000L
                "s" -> 1_000L
                else -> 1L
            }
        }

        private operator fun MatchResult.component1() = groupValues[0]
        private operator fun MatchResult.component2() = groupValues[1]
        private operator fun MatchResult.component3() = groupValues[2]
    }
}
