package app.aniki.engine.kit

import app.aniki.engine.find.Bell
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class Pace(val median: Double, val ninetyFive: Double, val unevenness: Double)

class TakenBack(val added: Int, val back: Int, val swaps: Int)

class ByTheHour(val mean: Double, val curve: DoubleArray, val shift: Map<Int, Double>)

/** changes: (ms, added, removed), in order. Cuts them where more than `pause` ms went by. */
fun stretches(changes: List<DoubleArray>, pause: Double): List<List<DoubleArray>> {
    val out = mutableListOf<MutableList<DoubleArray>>()
    for (c in changes) {
        if (out.isNotEmpty() && c[0] - out.last().last()[0] <= pause) out.last().add(c)
        else out.add(mutableListOf(c))
    }
    return out
}

/** The pauses between single letters: median, 95th percentile and unevenness, or null with fewer than 20. */
fun pace(stretch: List<DoubleArray>): Pace? {
    var p = mutableListOf<Double>()
    for (i in 0 until stretch.size - 1) {
        val a = stretch[i]
        val b = stretch[i + 1]
        if (b[1] + b[2] == 1.0 && a[1] + a[2] == 1.0) p.add(b[0] - a[0])
    }
    p = p.filter { 50 <= it && it <= 5000 }.toMutableList()
    if (p.size < 20) return null
    val m = middle(p)
    return Pace(m, Bell.part(p.sorted(), 0.95), middle(p.map { abs(it - m) }) / m)
}

/** Letters added, letters taken away one after another, words swapped by the keyboard. */
fun takenBack(changes: List<DoubleArray>): TakenBack {
    val added = changes.filter { it[2] == 0.0 }.sumOf { it[1] }
    val back = changes.filter { it[1] == 0.0 && it[2] <= 20.0 }.sumOf { it[2] }
    val swaps = changes.count { it[1] > 0.0 && it[2] > 0.0 }
    return TakenBack(added.toInt(), back.toInt(), swaps)
}

/** points: (date, hour, value). A curve of 24 and 12 hours: its mean and four numbers, and what each date adds to it. */
fun byTheHour(points: List<DoubleArray>): ByTheHour {
    val rows = points.map { row ->
        val h = row[1]
        doubleArrayOf(
            cos(2 * PI * h / 24.0), sin(2 * PI * h / 24.0),
            cos(2 * PI * h / 12.0), sin(2 * PI * h / 12.0),
        )
    }
    var shift = points.associate { it[0].toInt() to 0.0 }
    var fit: Fit? = null
    for (turn in 0 until 20) {
        val f = ridge(rows, DoubleArray(points.size) { points[it][2] - shift.getValue(points[it][0].toInt()) }, 1.0)!!
        fit = f
        val rest = mutableMapOf<Int, MutableList<Double>>()
        for (i in rows.indices) {
            val d = points[i][0].toInt()
            rest.getOrPut(d) { mutableListOf() }.add(points[i][2] - line(f, rows[i]))
        }
        shift = rest.mapValues { (_, r) -> r.sum() / r.size * r.size / (r.size + 5.0) }
    }
    val last = fit!!
    return ByTheHour(last.level, last.weights, shift)
}
