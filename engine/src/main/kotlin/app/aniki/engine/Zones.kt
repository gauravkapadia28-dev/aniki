package app.aniki.engine

import java.util.TreeMap

private const val MIN = 60_000L
private const val DAY = 24 * 60 * MIN

/** What the clock on the wall said. Every entry carries the offset of its place, so the changes are all in the ledger. */
class Zones private constructor(private val changes: TreeMap<Long, Int>) {
    /** Minutes east of UTC at [t]. */
    fun at(t: Long): Int = (changes.floorEntry(t) ?: changes.firstEntry()).value

    /** Hours after midnight at [t], from 0 to 24. */
    fun hour(t: Long): Double = Math.floorMod(t + at(t) * MIN, DAY) / (60.0 * MIN)

    /** The number of the local day at [t], counted from 1970. */
    fun day(t: Long): Long = Math.floorDiv(t + at(t) * MIN, DAY)

    /** When the clock showed [hour] on local day [day]. */
    fun time(day: Long, hour: Double): Long {
        val local = day * DAY + (hour * 60 * MIN).toLong()
        return local - at(local - at(local) * MIN) * MIN
    }

    companion object {
        /** Read off the streams that come in all day long. */
        fun of(book: Book, from: Long, to: Long): Zones {
            val seen = TreeMap<Long, Int>()
            for (stream in listOf("phone.screen", "phone.apps", "phone.light", "phone.network")) for (page in book.read(stream, from, to)) seen[page.t0] = page.entry.zone
            val changes = TreeMap<Long, Int>()
            for ((t, zone) in seen) if (changes.isEmpty() || changes.lastEntry().value != zone) changes[t] = zone
            if (changes.isEmpty()) changes[from] = 0
            return Zones(changes)
        }
    }
}
