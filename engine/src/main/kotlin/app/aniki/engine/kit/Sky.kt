package app.aniki.engine.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

class Sun(val rise: Double?, val set: Double?, val noon: Double, val height: Double)

/** Minutes of UTC: rise, set and noon, and the sun's height at that hour of the clock in UTC, in degrees (NOAA). */
fun sun(dayOfYear: Int, latitude: Double, longitude: Double, hour: Double = 12.0): Sun {
    val g = 2 * PI / 365 * (dayOfYear - 1 + (hour - 12) / 24)
    val e = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
    val d = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) - 0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
    val b = Math.toRadians(latitude)
    val noon = 720 - 4 * longitude - e
    val c = cos(Math.toRadians(90.833)) / (cos(b) * cos(d)) - tan(b) * tan(d)
    val turn = Math.toRadians((60 * hour - noon) / 4)
    val height = Math.toDegrees(asin(sin(b) * sin(d) + cos(b) * cos(d) * cos(turn)))
    if (abs(c) > 1) return Sun(null, null, noon, height)
    val h = Math.toDegrees(acos(c))
    return Sun(noon - 4 * h, noon + 4 * h, noon, height)
}

fun damp(high: Double, dew: Double): Double {
    return 100 * exp(17.62 * dew / (243.12 + dew)) / exp(17.62 * high / (243.12 + high))
}

/** How warm it felt, in °C, from the highest warmth and the dew point (the American weather service). */
fun feelsLike(high: Double, dew: Double): Double {
    val r = damp(high, dew)
    val t = high * 9 / 5 + 32
    var f = (0.5 * (t + 61 + (t - 68) * 1.2 + r * 0.094) + t) / 2
    if (f >= 80) {
        f = (-42.379 + 2.04901523 * t + 10.14333127 * r - 0.22475541 * t * r - 0.00683783 * t * t - 0.05481717 * r * r
            + 0.00122874 * t * t * r + 0.00085282 * t * r * r - 0.00000199 * t * t * r * r)
        if (r < 13 && 80 <= t && t <= 112) f -= (13 - r) / 4 * sqrt((17 - abs(t - 95)) / 17)
        if (r > 85 && 80 <= t && t <= 87) f += (r - 85) / 10 * (87 - t) / 5
    }
    return (f - 32) * 5 / 9
}

fun wetBulb(t: Double, r: Double): Double {
    return (t * atan(0.151977 * sqrt(r + 8.313659)) + atan(t + r) - atan(r - 1.676331)
        + 0.00391838 * r.pow(1.5) * atan(0.023101 * r) - 4.686035)
}

fun airWord(pm: Double): String {
    for ((limit, word) in listOf(
        (9.0 to "good"), (35.4 to "moderate"), (55.4 to "unhealthy for sensitive people"),
        (125.4 to "unhealthy"), (225.4 to "very unhealthy"),
    )) {
        if (pm <= limit) return word
    }
    return "hazardous"
}

/** Days since the new moon, for noon UTC of that date. */
fun moonAge(daysSince1970: Long): Double {
    return (daysSince1970 + 0.5 - (10962 + (18 + 14.0 / 60) / 24)).mod(29.530588)
}
