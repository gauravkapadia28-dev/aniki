package app.aniki.engine

import java.util.TreeMap
import kotlin.math.max
import kotlin.math.roundToInt

private const val MIN = 60_000L
private const val DAY = 24 * 60 * MIN

/**
 * Whether the phone is at home, from sources that each read their own stream and learn by themselves where home is (E23).
 * It is only shown and changes no number.
 *
 * Home is, for each source, what it read on most of the nights it saw lately. How sure it is comes from how often the
 * sources agree on one moment a day, at an hour that only the date sets. A source that wasn't listening says nothing.
 */
class AtHome private constructor(private val sources: List<Source>, private val now: Long, val learnt: Learnt?) {
    /** What a source read at a moment, as the places it saw: none of its own where it saw none, and null when it can't tell. */
    private class Source(val name: String, val title: String, val at: (Long) -> Set<String>?) {
        lateinit var seen: List<Pair<Long, Set<String>>>

        /** Its home at [t]: from the latest nights it saw until then, or its first ones when there weren't enough yet. */
        fun home(t: Long): Set<String> {
            val until = seen.binarySearch { if (it.first <= t) -1 else 1 }.let { -it - 1 }
            val some = seen.subList(max(0, until - WINDOW), until.coerceAtLeast(minOf(WINDOW, seen.size)))
            if (some.size < NIGHTS) return emptySet()
            return some.flatMap { it.second }.groupingBy { it }.eachCount().filterValues { it * 2 > some.size }.keys
        }

        /**
         * Whether two of the last three nights until [t] were both at one other place. That may be a move or a while away,
         * which can't be told apart, and until the nights have settled it, home isn't known.
         */
        fun unsettled(t: Long): Boolean {
            val home = home(t).ifEmpty { return false }
            val elsewhere = seen.filter { it.first <= t }.takeLast(NIGHTS).map { it.second }.filter { night -> night.none(home::contains) }
            return elsewhere.flatten().groupingBy { it }.eachCount().any { it.value > 1 }
        }

        fun says(t: Long): Boolean? {
            if (unsettled(t)) return null
            val home = home(t).ifEmpty { return null }
            return at(t)?.let { some -> some.any(home::contains) }
        }
    }

    /**
     * What each source [says] at a moment, how [sure] it is that the phone is at home, if that can be told yet, and how
     * often each source has been [right] as far as their agreement shows.
     */
    class Guess(val says: Map<String, Boolean?>, val sure: Double?, val right: Map<String, Double>, private val titles: Map<String, String>) {
        /** Who says what, in one sentence. */
        val line: String
            get() {
                // By day a phone is mostly not plugged in, at home too, so that alone isn't told as being away.
                val told = says.mapValues { (name, yes) -> if (name == CHARGER && yes == false) null else yes }
                val parts = told.entries.groupBy({ it.value }, { it.key }).map { (yes, names) ->
                    val who = listed(names.map(titles::getValue))
                    val one = names.size == 1 && names[0] != CELLS
                    "$who " + when (yes) {
                        true -> "${if (one) "says" else "say"} home"
                        false -> "${if (one) "says" else "say"} away"
                        null -> "can't tell"
                    }
                }
                return parts.joinToString(", ").replaceFirstChar(Char::uppercase) + "."
            }

        /** How sure that makes it, and how far each source can be relied on. */
        val about: String
            get() {
                val first = "This is about the phone, not about you."
                if (says.values.all { it == null }) return first
                val p = sure ?: return "Aniki can't say yet how sure it is. $first"
                val percent = (max(p, 1 - p) * 100).roundToInt().coerceIn(50, 99)
                val relied = listed(right.entries.map { (name, share) -> "${titles.getValue(name)} ${(share * 100).roundToInt()}" })
                return "Aniki is $percent% sure that the phone is ${if (p >= 0.5) "" else "not "}at home. By how they agree, so many times in 100 each is right: $relied. $first"
            }

        private fun listed(some: List<String>) = if (some.size < 2) some.joinToString() else some.dropLast(1).joinToString(", ") + " and " + some.last()
    }

    /** How it stands at [t], or null when no source knows yet where home is. */
    fun guess(t: Long = now): Guess? {
        if (sources.all { it.home(t).isEmpty() }) return null
        val says = sources.associate { it.name to it.says(t) }
        val heard = says.mapNotNull { (name, yes) -> yes?.let { name to it } }.toMap()
        val used = learnt?.witnesses?.associateBy { it.id }.orEmpty()
        // A new home may not show in every source, so while one is unsure of home nothing is weighed.
        val sure = learnt?.takeIf { heard.keys.any(used::containsKey) && sources.none { it.unsettled(t) } }?.sure(heard)
        val right = if (sure == null) emptyMap() else sources.mapNotNull { s -> used[s.name]?.record?.run { s.name to (hits + quiet) / (hits + misses + falseAlarms + quiet) } }.toMap()
        return Guess(says, sure, right, sources.associate { it.name to it.title })
    }

    companion object {
        /** A source has seen this many nights before it says where home is. */
        const val NIGHTS = 3

        /** A source has answered on this many days before it is weighed, and this many are enough to weigh. */
        const val LEAST = 14

        /** So many of the latest nights say where home is, so that a move shows within weeks. */
        private const val WINDOW = 14

        /** Older days are left out: a new phone or a move makes them say little about the sources of today. */
        private const val HISTORY = 200 * DAY

        private const val WIFI = "wifi"
        private const val CELLS = "cells"
        private const val CHARGER = "charger"
        private val RESTS = mapOf(WIFI to setOf("phone.network"), CELLS to setOf("phone.cells"), CHARGER to setOf("phone.power"))

        /** What the router of a Wi-Fi with none reads, which only happens where a place is left out. */
        private const val HIDDEN = "hidden"

        /** [sleeps] are those that weren't called wrong. They say when the nights were, and nothing about where. */
        fun of(book: Book, zones: Zones, sleeps: List<Episode>, now: Long): AtHome {
            val from = now - HISTORY
            val nights = sleeps.filter { it.kind == Kind.SLEEP && it.length > 3 * 60 * MIN && it.from >= from }.map { Span(it.from, it.to) }.sortedBy { it.to }
            // What holds in a book can reach past now, when asked about a later moment.
            val to = now + HISTORY
            fun pages(stream: String) = book.read(stream, from - 30 * DAY, to)
            fun listened(source: String) = book.listening(source, from - 30 * DAY, to)
            val connections = pages("phone.network")
            val network = held(connections, listened("network")) { page ->
                when (page.text("over")) {
                    "wifi" -> page.text("router")?.let { setOf(it) } ?: setOf(HIDDEN)
                    "mobile" -> emptySet()
                    else -> null
                }
            }
            val wifiSaid = TreeMap<Long, Boolean>()
            for (page in connections) if (page.text("over") == "wifi") wifiSaid[page.t0] = page.text("router") == null
            val cells = held(pages("phone.cells"), listened("cells")) { page ->
                (page.said["cells"] as? List<*>)?.mapNotNull { it as? Map<*, *> }?.filter { it["registered"] == true && it["cell"] != null }
                    ?.map { "${it["kind"]} ${it["area"]} ${it["cell"]}" }?.toSet()?.ifEmpty { null }
            }
            // Other things are told in the same stream, and they say nothing about the charger.
            val power = held(pages("phone.power").filter { it.yes("charger") != null }, listened("battery")) { if (it.yes("charger") == true) setOf(CHARGER) else emptySet() }
            val sources = listOf(
                Source(WIFI, "the Wi-Fi") { t -> network(t)?.takeIf { HIDDEN !in it } },
                // Where a place is left out, no cells are written, so what came before doesn't hold there.
                Source(CELLS, "the mobile cells") { t -> if (wifiSaid.floorEntry(t)?.value == true) null else cells(t) },
                Source(CHARGER, "the charger", power),
            )
            for (s in sources) s.seen = nights.filter { it.to <= now }.mapNotNull { night -> during(night, s.at)?.let { night.to to it } }
            return AtHome(sources, now, learn(sources, zones, from, now))
        }

        private fun learn(sources: List<Source>, zones: Zones, from: Long, now: Long): Learnt? {
            val first = sources.mapNotNull { it.seen.firstOrNull()?.first }.minOrNull() ?: return null
            val days = (zones.day(max(from, first - DAY * NIGHTS))..zones.day(now)).mapNotNull { date ->
                // Spread over the whole day, and the same whenever it is worked out.
                val t = zones.time(date, ((date * -7046029254386353131L) ushr 40).mod(24 * 60L) / 60.0)
                if (t >= now) null else sources.mapNotNull { s -> s.says(t)?.let { s.name to it } }.toMap().ifEmpty { null }
            }
            val enough = RESTS.filterKeys { name -> days.count { name in it } >= LEAST }
            return Witnesses.learn(days, enough, LEAST)
        }

        /** What a source read on a night: every place it saw then, or null when it saw less than half of the night. */
        private fun during(night: Span, at: (Long) -> Set<String>?): Set<String>? {
            val moments = generateSequence(night.from + 15 * MIN) { it + 30 * MIN }.takeWhile { it < night.to }.toList()
            val some = moments.mapNotNull(at)
            return if (some.size * 2 < moments.size) null else some.flatten().toSet()
        }

        /** What was said last, at each moment at which its source was listening and had said something. */
        private fun held(pages: List<Page>, listening: List<Span>, read: (Page) -> Set<String>?): (Long) -> Set<String>? {
            val states = TreeMap<Long, Set<String>?>()
            var next = 0
            for (span in listening) {
                states[span.from - 1_000] = null
                while (next < pages.size && pages[next].t0 < span.from - 1_000) next++
                while (next < pages.size && pages[next].t0 <= span.to) pages[next++].let { states[it.t0] = read(it) }
                states[span.to + 1] = null
            }
            return { t -> states.floorEntry(t)?.value }
        }
    }
}
