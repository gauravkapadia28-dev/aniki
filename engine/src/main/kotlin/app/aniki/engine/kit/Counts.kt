package app.aniki.engine.kit

import app.aniki.engine.Statements
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

class YearlyRate(val rate: Double, val low: Double, val high: Double)

class ShareRange(val p: Double, val low: Double, val high: Double)

class Agreement(val seen: Double, val beyond: Double?)

/** The share of the chi-square curve with k degrees of freedom below x. */
fun chiBelow(x: Double, k: Int): Double {
    if (x <= 0) return 0.0
    val a = k / 2.0
    val h = x / 2
    if (h < a + 1) {
        var term = 1 / a
        var total = 1 / a
        var n = a
        while (abs(term) > abs(total) * 1e-14) {
            n += 1
            term *= h / n
            total += term
        }
        return total * exp(-h + a * ln(h) - Statements.gamma(a))
    }
    var b = h + 1 - a
    var c = 1e300
    var d = 1 / b
    var f = d
    for (i in 1 until 500) {
        val m = -i * (i - a)
        b += 2
        d = 1 / (m * d + b)
        c = b + m / c
        f *= d * c
        if (abs(d * c - 1) < 1e-14) break
    }
    return 1 - f * exp(-h + a * ln(h) - Statements.gamma(a))
}

fun chiPoint(q: Double, k: Int): Double {
    var low = 0.0
    var high = 10.0 * k + 100
    for (i in 0 until 100) {
        val m = (low + high) / 2
        if (chiBelow(m, k) < q) low = m
        else high = m
    }
    return (low + high) / 2
}

/** Events a year with the exact range that holds 8 times in 10. */
fun yearlyRate(count: Int, days: Int): YearlyRate {
    val f = 365.0 / days
    return YearlyRate(
        count * f,
        if (count > 0) chiPoint(0.1, 2 * count) / 2 * f else 0.0,
        chiPoint(0.9, 2 * count + 2) / 2 * f,
    )
}

/** A share with its range that holds 8 times in 10 (Wilson). */
fun shareRange(yes: Int, allOf: Int): ShareRange {
    val p = yes.toDouble() / allOf
    val z = 1.2816
    val m = (p + z * z / (2 * allOf)) / (1 + z * z / allOf)
    val o = z * sqrt(p * (1 - p) / allOf + z * z / (4.0 * allOf * allOf)) / (1 + z * z / allOf)
    return ShareRange(p, m - o, m + o)
}

/** Fisher's exact chance, one side: a or more yes among a + b, when a + c of all are yes. */
fun exact(a: Int, b: Int, c: Int, d: Int): Double {
    val n = a + b + c + d
    val k = a + c
    val m = a + b
    fun f(x: Int): Double = exp(
        Statements.gamma(k + 1.0) - Statements.gamma(x + 1.0) - Statements.gamma(k - x + 1.0)
            + Statements.gamma(n - k + 1.0) - Statements.gamma(m - x + 1.0) - Statements.gamma(n - k - m + x + 1.0)
            - Statements.gamma(n + 1.0) + Statements.gamma(m + 1.0) + Statements.gamma(n - m + 1.0),
    )
    return minOf(1.0, (a..minOf(k, m)).sumOf { f(it) })
}

/** As if so many parts were equally large. */
fun evenness(parts: List<Double>): Double {
    val s = parts.sum()
    return exp(-parts.filter { it > 0 }.sumOf { p -> p / s * ln(p / s) })
}

/** Kendall: 1 if every later value is higher, -1 if every one is lower. */
fun tau(x: List<Double>): Double {
    val n = x.size
    var s = 0
    for (i in 0 until n) {
        for (j in i + 1 until n) {
            s += if (x[j] > x[i]) 1 else if (x[j] < x[i]) -1 else 0
        }
    }
    return s / (n * (n - 1) / 2.0)
}

/** table[i][j]: days on which you said i and Aniki j. Agreement, and agreement beyond chance. */
fun agreement(table: List<DoubleArray>): Agreement {
    val n = table.sumOf { row -> row.sum() }
    val seen = table.indices.sumOf { i -> table[i][i] } / n
    val luck = table.indices.sumOf { i -> table[i].sum() * table.sumOf { row -> row[i] } } / (n * n)
    return Agreement(seen, if (luck < 1) (seen - luck) / (1 - luck) else null)
}
