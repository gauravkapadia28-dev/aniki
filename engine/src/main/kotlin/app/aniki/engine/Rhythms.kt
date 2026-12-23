package app.aniki.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** What shape the days have. */
object Rhythms {
    val computes = mapOf(
        "timing" to Computation { work ->
            val over = work.method.number("over", 14.0).toInt()
            // Two weeks are two weeks. Older days don't fill the gaps.
            val some = work.first.last().day.let { last -> work.only(work.first.filter { it.day > last - over }) }
            if (some.size < work.method.days) throw NotYet(work.method.days - some.size)
            val (middle, spread) = clock(some.map { checkNotNull(it.value) })
            val others = work.method.yardstick?.numbers.orEmpty()
            mapOf("middle" to middle, "spread" to spread, "days" to some.size, "nearest" to others.minByOrNull { abs(it.value - spread) }?.key)
        },
    )

    /** The middle of some hours of the clock and their standard deviation in hours. Shortly before midnight and shortly after are close to each other. */
    fun clock(hours: List<Double>): Pair<Double, Double> {
        val x = hours.sumOf { cos(it * PI / 12) } / hours.size
        val y = hours.sumOf { sin(it * PI / 12) } / hours.size
        val length = hypot(x, y).coerceIn(1e-9, 1.0)
        return (atan2(y, x) * 12 / PI).let { if (it < 0) it + 24 else it } to sqrt(-2 * ln(length)) * 12 / PI
    }
}
