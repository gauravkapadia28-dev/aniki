package app.aniki.core

/**
 * Gathers samples of one stream and hands them over as records.
 *
 * Not safe across threads; each recorder keeps to one thread. [add] returns a finished record when the
 * buffer is full, when it spans [maxSpanMs], or when the clock or the time zone moved in between, so a
 * record never mixes two time zones.
 */
class SeriesBuffer(
    private val spec: StreamSpec,
    private val zone: (Long) -> Int,
    private val maxCount: Int = 4096,
    private val maxSpanMs: Long = 15 * 60_000L,
) {
    private var times = LongArray(256)
    private var values = Array(spec.columns.size) { DoubleArray(256) }
    private var count = 0
    private var at = 0

    init {
        require(spec.columns.isNotEmpty()) { "${spec.name} has no columns" }
    }

    val size get() = count

    fun add(t: Long, vararg v: Double): Entry? {
        require(v.size == spec.columns.size) { "${spec.name} takes ${spec.columns.size} values, got ${v.size}" }
        val here = zone(t)
        val full = count > 0 &&
            (count >= maxCount || t - times[0] > maxSpanMs || t < times[count - 1] - BACKWARDS || here != at)
        val done = if (full) flush() else null
        if (count == 0) at = here
        if (count == times.size) grow()
        times[count] = t
        for (c in v.indices) values[c][count] = v[c]
        count++
        return done
    }

    fun flush(): Entry? {
        if (count == 0) return null
        val series = Series(times.copyOf(count), Array(values.size) { values[it].copyOf(count) })
        val body = SeriesCodec.encode(series, IntArray(spec.columns.size) { spec.columns[it].decimals })
        val entry = Entry(spec.name, series.times[0], series.times.max(), at, count, Enc.SERIES, body)
        count = 0
        return entry
    }

    private fun grow() {
        times = times.copyOf(count * 2)
        values = Array(values.size) { values[it].copyOf(count * 2) }
    }

    private companion object {
        /** Batches from the sensor hub can overlap by a few samples; more than this is a clock change. */
        const val BACKWARDS = 5_000L
    }
}
