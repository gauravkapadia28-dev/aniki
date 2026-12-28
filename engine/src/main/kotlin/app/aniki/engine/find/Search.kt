package app.aniki.engine.find

import kotlin.math.max
import kotlin.math.sqrt

class Candidate(val x: String, val y: String, val lag: Int, val sign: Int, val at: Int)

private class Ask(
    val x: String,
    val y: String,
    val lag: Int,
    val xs: DoubleArray,
    val ys: DoubleArray,
)

private class Row(val p: Double, val lag: Int, val x: String, val y: String, val i: Int)

/**
 * series: id -> cleaned values by position. family: id -> family. named: pairs that are asked anyway, as sorted (id, id).
 * Returns the candidates (x, y, lag, sign, position) in the order in which they were named.
 */
fun search(
    series: Map<String, DoubleArray>,
    first: Long,
    family: Map<String, String>,
    named: Set<Pair<String, String>>,
    go: () -> Unit = {},
): List<Candidate> {
    val ids = series.keys.sorted()
    val size = if (ids.isEmpty()) 0 else series.getValue(ids[0]).size
    val asked = mutableListOf<Ask>()
    for (lag in 0..LAGS) {
        for (x in ids) {
            for (y in ids) {
                if (x == y) continue
                if (lag == 0 && (x > y || family[x] == family[y])) continue
                asked.add(Ask(x, y, lag, series.getValue(x), series.getValue(y)))
            }
        }
    }
    val n = IntArray(asked.size)
    val xx = DoubleArray(asked.size)
    val yy = DoubleArray(asked.size)
    val xy = DoubleArray(asked.size)
    val taken = named.toMutableSet()
    val found = mutableListOf<Candidate>()
    var done = 0
    for (t in 0 until size) {
        if (Math.floorMod(first + t, REVIEW.toLong()) != 0L) continue
        go()
        for ((i, ask) in asked.withIndex()) {
            for (d in max(done, ask.lag) until t + 1) {
                val a = ask.xs[d - ask.lag]
                val b = ask.ys[d]
                if (a.isNaN() || b.isNaN()) continue
                n[i] += 1
                xx[i] += a * a
                yy[i] += b * b
                xy[i] += a * b
            }
        }
        done = t + 1
        val rows = mutableListOf<Row>()
        for ((i, ask) in asked.withIndex()) {
            if (n[i] >= PAIRS && xx[i] > 0 && yy[i] > 0) {
                rows.add(Row(Bell.chance(xy[i] / sqrt(xx[i] * yy[i]), n[i]), ask.lag, ask.x, ask.y, i))
            }
        }
        rows.sortWith(compareBy({ it.p }, { it.lag }, { it.x }, { it.y }, { it.i }))
        for (row in rows.take(Bell.passing(rows.map { it.p }, SHARE))) {
            val pair = minOf(row.x, row.y) to maxOf(row.x, row.y)
            if (pair in taken) continue
            taken.add(pair)
            found.add(Candidate(row.x, row.y, row.lag, if (xy[row.i] > 0) 1 else -1, t))
        }
    }
    return found
}
