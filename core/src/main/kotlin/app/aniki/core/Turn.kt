package app.aniki.core

/** When a window is read again, and how long to wait between readings as the day goes on. */
object Turn {
    const val QUIET = 400L

    val STEPS = listOf(2000L, 4000L, 8000L)

    /**
     * When the window is read again, in ms. [first] and [last]: the first and the last change that isn't read yet.
     * [before]: the last reading. [gap]: at least so long between two readings.
     */
    fun nextRead(first: Long, last: Long, before: Long, gap: Long): Long =
        maxOf(before + gap, minOf(last + QUIET, first + gap))

    /** [spent] and [allowed]: work in ms since midnight. null: titles alone for the rest of the day. */
    fun gapOf(spent: Long, allowed: Long): Long? {
        val share = spent.toDouble() / allowed
        return when {
            share < 0.5 -> STEPS[0]
            share < 0.75 -> STEPS[1]
            share < 1.0 -> STEPS[2]
            else -> null
        }
    }
}
