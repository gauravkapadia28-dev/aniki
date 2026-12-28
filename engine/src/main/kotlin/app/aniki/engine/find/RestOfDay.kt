package app.aniki.engine.find

import kotlin.math.max

val MARKS = listOf(3, 6, 9, 12, 15, 18)

/** The method of the forecasts for the rest of today. */
const val TONIGHT = "tonight"

class Past(val free: Boolean, val parts: DoubleArray, val total: Double)

class Whole(val low: Double, val middle: Double, val high: Double)

fun until(parts: DoubleArray, total: Double, hours: Double): Double {
    val points = listOf(0 to 0.0) + MARKS.zip(parts.toList()) + listOf(24 to total)
    for (pair in points.zipWithNext()) {
        val (h0, v0) = pair.first
        val (h1, v1) = pair.second
        if (hours <= h1) return v0 + (v1 - v0) * (hours - h0) / (h1 - h0)
    }
    return total
}

fun restOfDay(past: List<Past>, soFar: Double, hours: Double, free: Boolean): Whole? {
    val same = past.filter { it.free == free }
    val some = if (same.size >= 14) same else past
    if (some.size < 14) return null
    val rests = some.map { max(0.0, it.total - until(it.parts, it.total, hours)) }.sorted()
    return Whole(soFar + Bell.fair(rests, 0.1), soFar + Bell.fair(rests, 0.5), soFar + Bell.fair(rests, 0.9))
}
