package app.aniki.engine.kit

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

class SmoothDeaths(val a: Double, val b: Double, val c: Double)

class LifeTable(val chances: DoubleArray, val years: Double)

class RisksTogether(val shrunk: Double, val plain: Double)

/** h = A · e^(b · age) + C, fitted on the logarithm. ages: the first age of each step of five years. */
fun smoothDeaths(ages: List<Double>, fiveYear: List<Double>): SmoothDeaths {
    val rate = ages.indices
        .filter { 30.0 <= ages[it] && ages[it] <= 80.0 }
        .map { doubleArrayOf(ages[it] + 2.5, -ln(1 - fiveYear[it]) / 5) }
    val low = rate.minOf { it[1] }
    var best: SmoothDeaths? = null
    var bestLeft = 0.0
    for (i in 0 until 20) {
        val c = low * i / 20
        val fit = ridge(rate.map { doubleArrayOf(it[0]) }, DoubleArray(rate.size) { ln(rate[it][1] - c) }, 0.0)!!
        val A = exp(fit.level)
        val b = fit.weights[0]
        var left = 0.0
        for (pair in rate) {
            val e = ln(A * exp(b * pair[0]) + c) - ln(pair[1])
            left += e * e
        }
        if (best == null || left < bestLeft) {
            best = SmoothDeaths(A, b, c)
            bestLeft = left
        }
    }
    return best!!
}

/** The chances to be alive at each age from `age` on, and the years left on average. */
fun lifeTable(curve: SmoothDeaths, age: Int, ratio: Double = 1.0, better: Double = 0.0, last: Int = 110): LifeTable {
    val A = curve.a
    val b = curve.b
    val c = curve.c
    var alive = 1.0
    val out = mutableListOf(1.0)
    for (x in age until last) {
        val h = A * exp(b * (x + 0.5)) + c
        val r = ratio.pow(maxOf(0.0, 1 - maxOf(0, x - 60) / 60.0))
        val q = minOf(1.0, (1 - exp(-h * r)) * (1 - better).pow(x - age))
        alive *= 1 - q
        out.add(alive)
    }
    return LifeTable(out.toDoubleArray(), out.sum() - 0.5)
}

fun yearsOlder(ratio: Double, b: Double): Double = ln(ratio) / b

/** One list of ratios for each group. Returns the shrunk product and the plain product. */
fun risksTogether(groupsOfRatios: List<List<Double>>): RisksTogether {
    val far = groupsOfRatios
        .map { g -> g.maxByOrNull { abs(ln(it)) }!! }
        .sortedWith(compareBy({ -abs(ln(it)) }))
    var shrunk = 1.0
    var plain = 1.0
    val powers = listOf(1.0, 0.7, 0.5)
    for (i in 0 until minOf(far.size, powers.size)) shrunk *= far[i].pow(powers[i])
    for (g in groupsOfRatios) {
        for (r in g) plain *= r
    }
    return RisksTogether(shrunk, plain)
}

fun yearsNeeded(spread: Double, change: Double, stick: Double = 0.0): Double {
    val s = spread * sqrt((1 + stick) / (1 - stick))
    return (2.8 * s / change).pow(2.0 / 3)
}
