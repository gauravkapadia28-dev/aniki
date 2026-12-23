package app.aniki.core

/** How much the recorder asks of the battery. What arrives by itself is taken at any pace. */
enum class Pace {
    /** Everything it is made for. */
    FULL,

    /** The battery is low, or the phone is saving it. Nothing is measured; what the phone keeps anyway is still read. */
    SPARING,

    /** The battery is almost empty. Only what arrives by itself. */
    BARE,
    ;

    companion object {
        const val LOW = 20.0
        const val EMPTY = 10.0

        /** A battery that hovers at a limit must not change the pace with every reading. */
        private const val MARGIN = 2.0

        /** The pace for a battery at [level] percent, null when the phone doesn't say. On the charger nothing has to be spared. */
        fun of(level: Double?, charging: Boolean, saver: Boolean, before: Pace = FULL): Pace {
            if (charging) return FULL
            fun under(limit: Double, pace: Pace) = level != null && level < limit + if (before >= pace) MARGIN else 0.0
            return when {
                under(EMPTY, BARE) -> BARE
                saver || under(LOW, SPARING) -> SPARING
                else -> FULL
            }
        }
    }
}
