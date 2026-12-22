package app.aniki.core

import java.util.Locale

enum class Verdict { PASSED, FAILED, WAITING, INFO }

/** The answer to one question the test build has to settle. */
class Check(val question: String, val verdict: Verdict, val finding: String, val details: List<String> = emptyList())

/** The questions of the test build, with their pass marks. See docs/test-build.md. */
object Checks {
    const val DAYS = 7.0
    const val COVERED = 0.95
    const val LONGEST_GAP = 60 * 60_000L
    const val NIGHTS = 3
    const val BEATS = 0.80
    const val NIGHT_HOURS = 5.0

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

    fun nights(nights: List<Night>, clock: (Long) -> String, kit: String?): Check {
        val question = "Does the watch give raw beats all night?"
        val full = nights.filter { it.hours >= NIGHT_HOURS }
        if (full.isEmpty()) {
            return Check(question, Verdict.WAITING, kit ?: if (nights.isEmpty()) "No night recorded yet" else "No night of $NIGHT_HOURS hours yet")
        }
        val good = full.count { it.share >= BEATS }
        val verdict = when {
            full.size < NIGHTS -> Verdict.WAITING
            good >= NIGHTS -> Verdict.PASSED
            else -> Verdict.FAILED
        }
        val details = nights.sortedByDescending { it.from }.take(7).map {
            val power = if (it.levelAtStart != null && it.levelAtEnd != null) {
                ", battery ${one(it.levelAtStart)}% to ${one(it.levelAtEnd)}%"
            } else {
                ""
            }
            "${clock(it.from)}: ${percent(it.share)} of ${it.beats} beats usable over ${one(it.hours)} h$power"
        }
        return Check(question, verdict, "$good of ${full.size} nights had ${percent(BEATS)} usable beats", details)
    }

    fun sensors(rates: List<Rate>): Check {
        val question = "Which sensors keep reporting with the screen off?"
        val known = rates.filter { it.off != null }
        if (known.isEmpty()) return Check(question, Verdict.WAITING, "Not enough time with the screen off yet")
        val quiet = known.filter { goesQuiet(it) }
        val finding = if (quiet.isEmpty()) "All ${known.size} do" else "${known.size - quiet.size} of ${known.size} do"
        val details = rates.map {
            "${it.sensor}: ${rate(it.on)} on, ${rate(it.off)} off" + if (goesQuiet(it)) ", goes quiet" else ""
        }
        return Check(question, Verdict.INFO, finding, details)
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
    fun cost(quiet: Drain, all: Drain, bytesPerDay: Map<String, Double>): Check {
        val question = "What does a day cost?"
        val mb = bytesPerDay.values.sum() / 1e6
        val off = quiet.perHour
        if (off == null && bytesPerDay.isEmpty()) return Check(question, Verdict.WAITING, "Not enough time yet")
        val finding = listOfNotNull(
            off?.let { "Battery falls ${one(it)}% an hour with the screen off" },
            if (bytesPerDay.isNotEmpty()) "${one(mb)} MB a day" else null,
        ).joinToString(", ")
        val details = listOfNotNull(all.perHour?.let { "Battery off the charger, screen on or off: ${one(it)}% an hour over ${one(all.hours)} h" }) +
            bytesPerDay.entries.sortedByDescending { it.value }.take(10).map { "${it.key}: ${size(it.value)} a day" }
        return Check(question, Verdict.INFO, finding, details)
    }

    private fun goesQuiet(r: Rate): Boolean = r.off != null && r.on != null && r.on > 6 && r.off < r.on * 0.1

    private fun rate(v: Double?): String = if (v == null) "?" else "${v.toLong()} an hour"

    private const val DAY = 24 * 60 * 60_000.0

    fun percent(share: Double): String = String.format(Locale.ROOT, if (share in 0.99..0.9999) "%.1f%%" else "%.0f%%", share * 100)

    fun one(v: Double): String = String.format(Locale.ROOT, "%.1f", v).removeSuffix(".0")

    fun size(bytes: Double): String = when {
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
