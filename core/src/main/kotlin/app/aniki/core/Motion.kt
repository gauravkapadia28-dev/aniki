package app.aniki.core

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Sums up the accelerometer in steps of [binMs].
 *
 * Raw motion is some 30 MB a day from the phone and more from the watch, so it is kept as one line per
 * ten seconds: the mean of each axis (which way the device lies), the spread of the total acceleration
 * and the summed change from sample to sample (how much it moved), and the number of samples.
 */
class MotionBinner(private val binMs: Long = 10_000L, private val emit: (Long, DoubleArray) -> Unit) {
    private var bin = Long.MIN_VALUE
    private var n = 0
    private var sx = 0.0
    private var sy = 0.0
    private var sz = 0.0
    private var sm = 0.0
    private var smm = 0.0
    private var change = 0.0
    private var before = Double.NaN
    private var beforeAt = 0L

    /** [x], [y] and [z] in m/s². */
    fun add(t: Long, x: Double, y: Double, z: Double) {
        val here = Math.floorDiv(t, binMs)
        if (here != bin) {
            close()
            bin = here
        }
        val m = sqrt(x * x + y * y + z * z)
        n++
        sx += x
        sy += y
        sz += z
        sm += m
        smm += m * m
        if (!before.isNaN() && t - beforeAt in 0..MAX_STEP) change += abs(m - before)
        before = m
        beforeAt = t
    }

    /** Hands over the line that is still open. */
    fun close() {
        if (n > 0) {
            val mean = sm / n
            val spread = sqrt((smm / n - mean * mean).coerceAtLeast(0.0))
            emit(bin * binMs, doubleArrayOf(sx / n, sy / n, sz / n, spread, change, n.toDouble()))
        }
        n = 0
        sx = 0.0
        sy = 0.0
        sz = 0.0
        sm = 0.0
        smm = 0.0
        change = 0.0
    }

    private companion object {
        /** Samples further apart than this are not neighbours. */
        const val MAX_STEP = 1_000L
    }
}
