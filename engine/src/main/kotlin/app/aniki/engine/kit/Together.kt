package app.aniki.engine.kit

import app.aniki.engine.find.Draws
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class Cover(val m: DoubleArray, val s: List<DoubleArray>)

class FarOut(val far: Double, val pair: List<Int>)

class Direction(val size: Double, val direction: DoubleArray)

class Themes(val w: List<DoubleArray>, val h: List<DoubleArray>)

/** The covariances of the columns, over the days on which both are known, mixed with their own diagonal by the share `own`. */
fun cover(rows: List<DoubleArray>, own: Double): Cover {
    val k = rows[0].size
    val m = DoubleArray(k)
    for (i in 0 until k) {
        val v = rows.map { it[i] }.filter { !it.isNaN() }
        m[i] = v.sum() / v.size
    }
    val s = List(k) { DoubleArray(k) }
    for (i in 0 until k) {
        for (j in 0 until k) {
            val some = rows.filter { !it[i].isNaN() && !it[j].isNaN() }
                .map { (it[i] - m[i]) * (it[j] - m[j]) }
            s[i][j] = some.sum() / maxOf(1, some.size) * (if (i == j) 1.0 else 1 - own)
        }
    }
    return Cover(m, s)
}

/** The squared distance along the ways in which the numbers usually move together, and the pair that does the most. */
fun farOut(day: DoubleArray, m: DoubleArray, s: List<DoubleArray>): FarOut? {
    val d = DoubleArray(day.size) { day[it] - m[it] }
    val w = solve(s, d) ?: return null
    val share = DoubleArray(day.size) { d[it] * w[it] }
    val order = day.indices.sortedWith(compareBy({ -share[it] }, { it }))
    return FarOut(share.sum(), order.take(2))
}

/** The main directions of a symmetric table, by Jacobi's turns: the largest first, the entry with the largest size above 0. */
fun directions(s: List<DoubleArray>): List<Direction> {
    val n = s.size
    val a = s.map { it.copyOf() }.toMutableList()
    val v = List(n) { i -> DoubleArray(n) { j -> if (i == j) 1.0 else 0.0 } }
    for (sweep in 0 until 60) {
        var off = 0.0
        for (i in 0 until n) for (j in 0 until n) if (i != j) off += a[i][j] * a[i][j]
        if (off < 1e-20) break
        for (p in 0 until n - 1) {
            for (q in p + 1 until n) {
                if (abs(a[p][q]) < 1e-15) continue
                val th = (a[q][q] - a[p][p]) / (2 * a[p][q])
                val t = (if (th >= 0) 1.0 else -1.0) / (abs(th) + sqrt(th * th + 1))
                val c = 1 / sqrt(t * t + 1)
                val r = t * c
                for (i in 0 until n) {
                    val ap = a[i][p]
                    val aq = a[i][q]
                    a[i][p] = c * ap - r * aq
                    a[i][q] = r * ap + c * aq
                }
                for (i in 0 until n) {
                    val ap = a[p][i]
                    val aq = a[q][i]
                    a[p][i] = c * ap - r * aq
                    a[q][i] = r * ap + c * aq
                }
                for (i in 0 until n) {
                    val vp = v[i][p]
                    val vq = v[i][q]
                    v[i][p] = c * vp - r * vq
                    v[i][q] = r * vp + c * vq
                }
            }
        }
    }
    val out = mutableListOf<Direction>()
    for (j in 0 until n) {
        val d = DoubleArray(n) { v[it][j] }
        var top = 0
        for (i in 1 until n) {
            val ri = Math.rint(abs(d[i]) * 1e9) / 1e9
            val rt = Math.rint(abs(d[top]) * 1e9) / 1e9
            if (ri > rt) top = i
        }
        out.add(Direction(a[j][j], if (d[top] > 0) d else DoubleArray(n) { -d[it] }))
    }
    return out.sortedWith(compareByDescending { it.size })
}

/** Varimax: turns the kept directions so that each number hangs on one of them. loads[i][j]: number i, direction j. */
fun turned(loads: List<DoubleArray>): List<DoubleArray> {
    val l = loads.map { it.copyOf() }.toMutableList()
    val n = l.size
    val k = l[0].size
    for (sweep in 0 until 100) {
        var movedBy = 0.0
        for (p in 0 until k - 1) {
            for (q in p + 1 until k) {
                val u = l.map { it[p] * it[p] - it[q] * it[q] }
                val w = l.map { 2 * it[p] * it[q] }
                val num = 2 * (u.indices.sumOf { u[it] * w[it] } - u.sum() * w.sum() / n)
                val den = u.indices.sumOf { u[it] * u[it] - w[it] * w[it] } -
                    (u.sum() * u.sum() - w.sum() * w.sum()) / n
                val g = atan2(num, den) / 4
                movedBy = maxOf(movedBy, abs(g))
                val c = cos(g)
                val s = sin(g)
                for (row in l) {
                    val rp = row[p]
                    val rq = row[q]
                    row[p] = c * rp + s * rq
                    row[q] = -s * rp + c * rq
                }
            }
        }
        if (movedBy < 1e-9) break
    }
    return l
}

/** The distance of two days over the numbers that both have. Null with fewer than `least` of them. */
fun alike(a: DoubleArray, b: DoubleArray, least: Int = 12): Double? {
    val some = a.indices.filter { !a[it].isNaN() && !b[it].isNaN() }.map { (a[it] - b[it]) * (a[it] - b[it]) }
    return if (some.size >= least) sqrt(some.sum() / some.size) else null
}

/** near[i][j]: how alike two things are. Joins the two groups with the highest mean likeness while it is at least `least`. */
fun joinedGroups(near: List<DoubleArray>, least: Double): List<List<Int>> {
    val g = (near.indices).map { mutableListOf(it) }.toMutableList()
    while (g.size > 1) {
        var bestM = 0.0
        var bestA = 0
        var bestB = 0
        var have = false
        for (a in 0 until g.size - 1) {
            for (b in a + 1 until g.size) {
                var sum = 0.0
                for (i in g[a]) for (j in g[b]) sum += near[i][j]
                val m = sum / (g[a].size * g[b].size)
                if (!have || m > bestM + 1e-12) {
                    bestM = m
                    bestA = a
                    bestB = b
                    have = true
                }
            }
        }
        if (bestM < least) break
        g[bestA] = (g[bestA] + g[bestB]).sorted().toMutableList()
        g.removeAt(bestB)
    }
    return g.map { it.toList() }
}

/** 100 trees over days x numbers. Returns the score of today: near 1 is odd, about 0.5 is ordinary. */
fun oddMixtures(days: List<DoubleArray>, today: DoubleArray, draws: Draws): Double {
    val m = minOf(64, days.size)
    val c = 2 * (ln((m - 1).toDouble()) + 0.5772156649) - 2 * (m - 1).toDouble() / m
    fun usual(n: Int): Double =
        if (n <= 1) 0.0 else if (n == 2) 1.0 else 2 * (ln((n - 1).toDouble()) + 0.5772156649) - 2 * (n - 1).toDouble() / n
    fun steps(rows: List<DoubleArray>, depth: Int): Double {
        if (depth >= 6 || rows.size <= 1) return depth + usual(rows.size)
        val open = today.indices.filter { i ->
            !today[i].isNaN() &&
                rows.map { it[i] }.filter { !it.isNaN() }.distinct().size > 1
        }
        if (open.isEmpty()) return depth + usual(rows.size)
        val i = open[draws.pick(open.size)]
        val v = rows.map { it[i] }.filter { !it.isNaN() }
        val cut = v.min() + draws.next() * (v.max() - v.min())
        return steps(rows.filter { it[i].isNaN() || (it[i] < cut) == (today[i] < cut) }, depth + 1)
    }
    var total = 0.0
    for (tree in 0 until 100) {
        val pool = (0 until days.size).toMutableList()
        for (i in 0 until m) {
            val j = i + draws.pick(pool.size - i)
            val swap = pool[i]
            pool[i] = pool[j]
            pool[j] = swap
        }
        total += steps(pool.take(m).map { days[it] }, 0)
    }
    return 2.0.pow(-total / 100 / c)
}

/** table: one row of word weights for each note, none below 0. Splits it into k themes by factors that are never below 0. */
fun themes(table: List<DoubleArray>, k: Int, draws: Draws, turns: Int = 200): Themes {
    val n = table.size
    val m = table[0].size
    var w = List(n) { DoubleArray(k) { 0.1 + draws.next() } }
    var h = List(k) { DoubleArray(m) { 0.1 + draws.next() } }
    for (t in 0 until turns) {
        val ww = List(k) { a -> DoubleArray(k) { b -> (0 until n).sumOf { i -> w[i][a] * w[i][b] } } }
        val newH = List(k) { a ->
            DoubleArray(m) { j ->
                h[a][j] * (0 until n).sumOf { i -> w[i][a] * table[i][j] } /
                    maxOf(1e-12, (0 until k).sumOf { b -> ww[a][b] * h[b][j] })
            }
        }
        h = newH
        val hh = List(k) { a -> DoubleArray(k) { b -> (0 until m).sumOf { j -> h[a][j] * h[b][j] } } }
        val newW = List(n) { i ->
            DoubleArray(k) { a ->
                w[i][a] * (0 until m).sumOf { j -> table[i][j] * h[a][j] } /
                    maxOf(1e-12, (0 until k).sumOf { b -> w[i][b] * hh[b][a] })
            }
        }
        w = newW
    }
    return Themes(w, h)
}

/** Two numbers whose link is known. Returns the share of earlier days whose joint distance is smaller than today's. */
fun pairOff(a: DoubleArray, b: DoubleArray, todayA: Double, todayB: Double): Double {
    val rows = a.indices.filter { !a[it].isNaN() && !b[it].isNaN() }.map { doubleArrayOf(a[it], b[it]) }
    val cov = cover(rows, 0.1)
    val far = rows.map { farOut(it, cov.m, cov.s)!!.far }
    val now = farOut(doubleArrayOf(todayA, todayB), cov.m, cov.s)!!.far
    return far.count { it < now }.toDouble() / far.size
}

/** The value of each mover that fits the day's known numbers best. loads[i][j]: number i, mover j. before: what is expected after yesterday. */
fun movers(day: DoubleArray, loads: List<DoubleArray>, ownNoise: DoubleArray, before: DoubleArray): DoubleArray? {
    val k = loads[0].size
    val a = List(k) { i ->
        DoubleArray(k) { j ->
            (if (i == j) 1.0 else 0.0) +
                (0 until day.size).filter { !day[it].isNaN() }
                    .sumOf { n -> loads[n][i] * loads[n][j] / ownNoise[n] }
        }
    }
    val b = DoubleArray(k) { i ->
        before[i] + (0 until day.size).filter { !day[it].isNaN() }
            .sumOf { n -> loads[n][i] * day[n] / ownNoise[n] }
    }
    return solve(a, b)
}
