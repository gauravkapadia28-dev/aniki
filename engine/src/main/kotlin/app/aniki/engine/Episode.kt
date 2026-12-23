package app.aniki.engine

/** What an episode can be. */
enum class Kind { SLEEP, STAY, TRIP, WALK, WORKOUT, CALL, MEETING, SESSION }

/**
 * A stretch of time that has a name: a sleep, a stay, a trip. [certainty] says how likely it is that this is what
 * happened, from 0 to 1. [entries] are the numbers of the entries it rests on.
 */
class Episode(
    val kind: Kind,
    val from: Long,
    val to: Long,
    val certainty: Double,
    val what: String? = null,
    val detail: Map<String, Any?> = emptyMap(),
    val entries: List<Long> = emptyList(),
) {
    val length get() = to - from

    override fun toString() = "$kind ${what.orEmpty()} $from+${length / 60_000}min %.2f".format(certainty)
}

/** A stretch of time and nothing more. */
data class Span(val from: Long, val to: Long) {
    val length get() = to - from
    fun touches(other: Span) = from < other.to && other.from < to
    fun shared(other: Span) = (minOf(to, other.to) - maxOf(from, other.from)).coerceAtLeast(0)
}

/** Puts together what overlaps or lies no further apart than [gap]. */
fun List<Span>.merged(gap: Long = 0): List<Span> {
    val out = ArrayList<Span>()
    for (s in sortedBy { it.from }) {
        val last = out.lastOrNull()
        if (last != null && s.from - last.to <= gap) out[out.size - 1] = Span(last.from, maxOf(last.to, s.to)) else out += s
    }
    return out
}
