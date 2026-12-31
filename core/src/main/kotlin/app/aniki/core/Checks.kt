package app.aniki.core

import java.util.Locale

enum class Verdict { PASSED, FAILED, WAITING, INFO }

/** The answer to one question the test build has to settle. */
class Check(val question: String, val verdict: Verdict, val finding: String, val details: List<String> = emptyList())

/** The questions of the first build, with their pass marks. See docs/test-build.md. */
object Checks {
    const val DAYS = 7.0
    const val COVERED = 0.95
    const val LONGEST_GAP = 2 * 60 * 60_000L
    const val STORAGE = 2_000_000.0

    /** What Samsung's export is wanted for. Without the first two, a fifth of what this build is for has nothing to work on. */
    private val WANTED = linkedMapOf(
        "samsung.health.hrv" to "heartbeat variability",
        "samsung.health.respiratory_rate" to "breathing rate",
        "samsung.health.skin_temperature" to "skin temperature",
        "samsung.shealth.tracker.oxygen_saturation" to "blood oxygen",
        "samsung.shealth.stress" to "stress",
        "samsung.shealth.tracker.heart_rate" to "heart rate",
        "samsung.health.movement" to "movement",
        "samsung.health.sleep_stage" to "sleep stages",
    )

    fun recording(coverage: Coverage, clock: (Long) -> String): Check {
        val question = "Does recording keep going?"
        val days = (coverage.to - coverage.from) / DAY
        if (coverage.lives == 0) return Check(question, Verdict.WAITING, "Nothing recorded yet")
        val longest = coverage.longest
        val finding = "${percent(coverage.share)} of ${span(coverage.to - coverage.from)} covered" +
            (longest?.let { ", longest gap ${span(it.length)}" } ?: ", no gaps")
        val verdict = when {
            longest != null && longest.length > LONGEST_GAP -> Verdict.FAILED
            days >= 1 && coverage.share < COVERED -> Verdict.FAILED
            days < DAYS -> Verdict.WAITING
            else -> Verdict.PASSED
        }
        val details = coverage.gaps.sortedByDescending { it.length }.take(8).map {
            "${clock(it.from)}: ${span(it.length)}" + (it.why?.let { why -> ", $why" } ?: "")
        }
        return Check(question, verdict, finding, details)
    }

    /** [rows] is how many rows of each kind have come from exports, by stream. */
    fun export(rows: Map<String, Long>, waiting: String?): Check {
        val question = "What does Samsung Health's export hold?"
        if (rows.isEmpty()) return Check(question, Verdict.WAITING, waiting ?: "No export read yet")
        val (there, gone) = WANTED.entries.partition { (rows[it.key] ?: 0) > 0 }
        val finding = (if (there.isEmpty()) "None of what is wanted" else there.joinToString { it.value }.replaceFirstChar(Char::uppercase)) +
            if (gone.isEmpty()) "" else ". Not in it: " + gone.joinToString { it.value }
        val verdict = if (WANTED.keys.take(2).all { (rows[it] ?: 0) > 0 }) Verdict.PASSED else Verdict.FAILED
        return Check(question, verdict, finding, rows.toSortedMap().map { (stream, n) -> "${stream.removePrefix(SamsungExport.PREFIX)}: $n" })
    }

    /**
     * [days] is the recorder's own estimate, and [android] what Android's diary says, in percent a day. Where there is
     * one, it decides. [more] is what else there is to say.
     */
    fun battery(days: List<DayCost>, name: (String) -> String, more: List<String> = emptyList(), android: Double? = null): Check {
        val question = "What does Aniki take from the battery?"
        val whole = days.filter { it.hours >= 20 }
        if (whole.isEmpty()) return Check(question, Verdict.WAITING, "Needs a whole day first", more)
        val own = whole.sumOf { it.total } / whole.size
        val mean = android ?: own
        val bySource = whole.flatMap { it.bySource.entries }.groupBy({ it.key }, { it.value }).mapValues { it.value.sum() / whole.size }
            .entries.sortedByDescending { it.value }
        val verdict = when {
            mean > Budget.LIMIT -> Verdict.FAILED
            whole.size < DAYS -> Verdict.WAITING
            else -> Verdict.PASSED
        }
        val finding = (if (android == null) "About ${two(own)}% a day" else "${two(android)}% a day by Android's own count, ${two(own)}% by Aniki's") + (bySource.firstOrNull()?.let { ", most of it for ${name(it.key).lowercase()}" } ?: "")
        return Check(question, verdict, finding, bySource.map { "${name(it.key)}: ${two(it.value)}% a day" } + more)
    }

    /** [writers] maps each Health Connect record type to the apps that wrote it and how many records each has. */
    fun health(writers: Map<String, Map<String, Int>>, unavailable: String?): Check {
        val question = "Who writes what to Health Connect?"
        if (writers.isEmpty()) return Check(question, Verdict.WAITING, unavailable ?: "Nothing read yet")
        val apps = writers.values.flatMap { it.keys }.distinct()
        val details = writers.toSortedMap().map { (type, by) ->
            "$type: " + by.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" }
        }
        return Check(question, Verdict.INFO, "${writers.size} kinds of record from ${apps.size} ${if (apps.size == 1) "app" else "apps"}", details)
    }

    /** [bytesPerDay] is per stream. */
    fun storage(bytesPerDay: Map<String, Double>): Check {
        val question = "How much storage does a day take?"
        if (bytesPerDay.isEmpty()) return Check(question, Verdict.WAITING, "Needs a whole day first")
        val sum = bytesPerDay.values.sum()
        val details = bytesPerDay.entries.sortedByDescending { it.value }.take(10).map { "${it.key}: ${size(it.value)} a day" }
        return Check(question, if (sum <= STORAGE) Verdict.PASSED else Verdict.FAILED, "${size(sum)} a day", details)
    }

    private const val DAY = 24 * 60 * 60_000.0

    fun percent(share: Double): String = String.format(Locale.ROOT, if (share in 0.99..0.9999) "%.1f%%" else "%.0f%%", share * 100)

    fun one(v: Double): String = String.format(Locale.ROOT, "%.1f", v).removeSuffix(".0")

    fun two(v: Double): String = String.format(Locale.ROOT, "%.2f", v)

    fun size(bytes: Double): String = when {
        bytes >= 1e9 -> "${one(bytes / 1e9)} GB"
        bytes >= 1e6 -> "${one(bytes / 1e6)} MB"
        bytes >= 1e3 -> "${one(bytes / 1e3)} KB"
        else -> "${bytes.toLong()} bytes"
    }

    fun span(ms: Long): String {
        val minutes = (ms + 30_000) / 60_000
        val hours = minutes / 60
        return when {
            ms < 60_000 -> "${ms / 1000} s"
            minutes < 60 -> "$minutes min"
            hours < 48 -> if (minutes % 60 == 0L) "$hours h" else "$hours h ${minutes % 60} min"
            else -> if (hours % 24 == 0L) "${hours / 24} days" else "${hours / 24} days ${hours % 24} h"
        }
    }
}
