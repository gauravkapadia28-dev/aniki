package app.aniki.core

import kotlin.math.abs

/**
 * Decides which samples of a jittery signal are worth keeping.
 *
 * A sample is kept when it differs from the last kept one by at least [step] or by [share] of it, but
 * not more often than every [minGapMs]; and at least every [maxGapMs], so silence can be told from a
 * steady signal. Many sensors only speak up when something changes. A change that came too soon is
 * therefore held back rather than dropped, and kept as soon as it turns out to have lasted.
 */
class Thinner(
    private val step: Double,
    private val share: Double,
    private val minGapMs: Long,
    private val maxGapMs: Long,
) {
    private var last = Double.NaN
    private var lastAt = Long.MIN_VALUE
    private var held = Double.NaN
    private var heldAt = 0L

    fun offer(t: Long, v: Double, keep: (Long, Double) -> Unit) {
        if (!held.isNaN() && (t - heldAt >= minGapMs || t < heldAt)) settle(keep)
        val gap = if (lastAt == Long.MIN_VALUE || t < lastAt) Long.MAX_VALUE else t - lastAt
        val moved = abs(v - last)
        val differs = moved > 0 && (moved >= step || moved >= share * abs(last))
        when {
            last.isNaN() || gap >= maxGapMs || (differs && gap >= minGapMs) -> {
                last = v
                lastAt = t
                held = Double.NaN
                keep(t, v)
            }
            differs -> {
                held = v
                heldAt = t
            }
            else -> held = Double.NaN
        }
    }

    /** Hands over a change that is still held back. */
    fun settle(keep: (Long, Double) -> Unit) {
        if (held.isNaN()) return
        last = held
        lastAt = heldAt
        held = Double.NaN
        keep(lastAt, last)
    }
}
