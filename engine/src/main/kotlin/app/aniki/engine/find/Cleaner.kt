package app.aniki.engine.find

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

const val NEAR = 28
const val LEAST = 14
const val SCALED = 7
const val CLIP = 3.0

/** The last days of a measure, with weekday, slow drift and the measure's own memory taken out. */
class Cleaner {
    val ordered = mutableListOf<Double>()               // all values so far, the smallest first
    var level = mutableListOf<Double>()                 // the last 28 scores without their weekday
    var squares = mutableListOf<Double>()               // the last 28 squared surprises
    val weekSum = DoubleArray(7)
    val weekN = IntArray(7)
    var a = 0.0
    var b = 0.0
    var lastDate: Long? = null                          // the last day that had an offset, and the offset
    var lastOffset = 0.0
    var count = 0                                       // how many cleaned values it gave

    fun weekly(k: Int): Double = weekSum[k] / (weekN[k] + 4)

    fun memory(): Double = if (b > 0) min(0.9, max(-0.5, a / b)) else 0.0

    fun middle(): Double = level.sum() / level.size

    fun spread(): Double = sqrt(squares.sum() / squares.size)

    fun add(date: Long, value: Double): Double? {
        val less = lower(ordered, value)
        val equal = upper(ordered, value) - less
        val score = Bell.quantile((less + 0.5 * equal + 0.5) / (ordered.size + 1))
        ordered.add(less, value)
        val k = Bell.weekday(date)
        val w = weekly(k)                               // before today changes it
        var cleaned: Double? = null
        if (level.size >= LEAST) {
            val m = middle()
            val offset = score - m - w
            val follows = lastDate != null && lastDate == date - 1
            val surprise = if (follows) offset - memory() * lastOffset else offset
            if (squares.size >= SCALED) {
                val s = spread()
                cleaned = if (s > 0) max(-CLIP, min(CLIP, surprise / s)) else 0.0
            }
            if (follows) {
                a += offset * lastOffset
                b += lastOffset * lastOffset
            }
            lastDate = date
            lastOffset = offset
            squares = (squares + listOf(surprise * surprise)).takeLast(NEAR).toMutableList()
            weekSum[k] += score - m
            weekN[k] += 1
        }
        level = (level + listOf(score - w)).takeLast(NEAR).toMutableList()
        if (cleaned != null) count += 1
        return cleaned
    }

    private fun lower(a: List<Double>, value: Double): Int {
        var lo = 0
        var hi = a.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (a[mid] < value) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun upper(a: List<Double>, value: Double): Int {
        var lo = 0
        var hi = a.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (a[mid] <= value) lo = mid + 1 else hi = mid
        }
        return lo
    }
}

class Cleaned(val values: DoubleArray, val cleaner: Cleaner?)

/**
 * days: (date, value, recorded) of the valid days in the order of their dates. recorded says how it was recorded.
 * Returns the cleaned values by position, and the cleaner of the way in which the last day was recorded.
 */
fun clean(days: List<Triple<Long, Double, String>>, first: Long, size: Int): Cleaned {
    val out = DoubleArray(size) { Double.NaN }
    val cleaners = HashMap<String, Cleaner>()
    var last: Cleaner? = null
    for ((date, value, recorded) in days) {
        if (recorded !in cleaners) cleaners[recorded] = Cleaner()
        last = cleaners.getValue(recorded)
        val cleaned = cleaners.getValue(recorded).add(date, value)
        if (cleaned != null) out[(date - first).toInt()] = cleaned
    }
    return Cleaned(out, last)
}
