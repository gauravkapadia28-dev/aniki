package app.aniki.engine.kit

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

class AroundClock(val mean: Double, val r: Double, val spread: Double?)

/** The mean hour, how tightly the hours lie (1 is all at once, 0 is evenly) and their spread in hours. */
fun aroundClock(hours: List<Double>): AroundClock {
    val x = hours.sumOf { cos(2 * PI * it / 24) } / hours.size
    val y = hours.sumOf { sin(2 * PI * it / 24) } / hours.size
    val r = minOf(1.0, sqrt(x * x + y * y))
    val mean = (atan2(y, x) * 24 / (2 * PI)).mod(24.0)
    val spread = if (r > 0) 24 / (2 * PI) * sqrt(-2 * ln(r)) else null
    return AroundClock(mean, r, spread)
}

/** From b to a by the short way round, in hours, from -12 to 12. */
fun apart(a: Double, b: Double): Double = (a - b + 12).mod(24.0) - 12
