package app.aniki.core

/** One unbroken life of the recorder on one device. [alive] is the last time it was known to be running. */
class Life(val started: Long, val alive: Long, val reason: String = "", val ended: String? = null)

/** A stretch in which the recorder was not running. [why] is what Android said about the end, if anything. */
class Gap(val from: Long, val to: Long, val why: String?) {
    val length get() = to - from
}

/** How much of the time between [from] and [to] the recorder was running. */
class Coverage(val from: Long, val to: Long, val covered: Long, val gaps: List<Gap>, val lives: Int) {
    val share: Double get() = if (to > from) covered.toDouble() / (to - from) else 0.0
    val longest: Gap? get() = gaps.maxByOrNull { it.length }

    companion object {
        /**
         * Reads coverage off the recorder's lives. A gap shorter than [slack] is a restart, not a loss:
         * an update or a reboot takes a moment. The time before the first life doesn't count.
         */
        fun of(lives: List<Life>, from: Long, to: Long, slack: Long = 60_000L): Coverage {
            val inside = lives.filter { it.alive >= from && it.started <= to }.sortedBy { it.started }
            if (inside.isEmpty()) return Coverage(from, to, 0, listOf(Gap(from, to, null)), 0)
            val start = maxOf(from, if (inside.first() === lives.minBy { it.started }) inside.first().started else from)
            val gaps = mutableListOf<Gap>()
            var covered = 0L
            var reached = start
            var why: String? = lives.filter { it.alive < from }.maxByOrNull { it.alive }?.ended
            for (life in inside) {
                val a = maxOf(life.started, reached)
                val b = minOf(maxOf(life.alive, a), to)
                if (a - reached > slack) gaps += Gap(reached, a, why) else covered += a - reached
                covered += b - a
                if (b >= reached) {
                    reached = b
                    why = life.ended
                }
            }
            if (to - reached > slack) gaps += Gap(reached, to, why) else covered += to - reached
            return Coverage(start, to, covered, gaps, inside.size)
        }
    }
}
