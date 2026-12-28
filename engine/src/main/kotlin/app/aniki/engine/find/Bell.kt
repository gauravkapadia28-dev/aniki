package app.aniki.engine.find

import app.aniki.engine.Statements
import kotlin.math.abs
import kotlin.math.atanh
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

const val SHARE = 0.05
const val REVIEW = 28
const val PAIRS = 28
const val LAGS = 3
const val CASES = 56
const val MOST = 1.2816

/** The bell curve, and how likely chance alone would give what was seen. */
object Bell {
    fun weekday(date: Long): Int = Math.floorMod(date + 3, 7L).toInt()

    fun quantile(p: Double): Double {
        if (p > 0.5) return -quantile(1 - p)
        val t = sqrt(-2 * ln(p))
        return (2.515517 + 0.802853 * t + 0.010328 * t * t) / (1 + 1.432788 * t + 0.189269 * t * t + 0.001308 * t * t * t) - t
    }

    fun tails(z: Double): Double {
        val x = abs(z) / sqrt(2.0)
        val t = 1.0 / (1 + 0.5 * x)
        var s = 0.0
        for (c in doubleArrayOf(0.17087277, -0.82215223, 1.48851587, -1.13520398, 0.27886807, -0.18628806, 0.09678418, 0.37409196, 1.00002368)) {
            s = t * (s + c)
        }
        return t * exp(-x * x - 1.26551223 + s)
    }

    fun below(z: Double): Double = if (z >= 0) 1 - tails(z) / 2 else tails(z) / 2

    fun chance(r: Double, n: Int): Double {
        val r2 = max(-0.999999, min(0.999999, r))
        return tails(atanh(r2) * sqrt((n - 3).toDouble()))
    }

    fun passing(sortedChances: List<Double>, share: Double): Int {
        var k = 0
        for (i in sortedChances.indices) {
            if (sortedChances[i] <= share * (i + 1) / sortedChances.size) k = i + 1
        }
        return k
    }

    fun part(ordered: List<Double>, q: Double): Double {
        val at = q * (ordered.size - 1)
        val i = at.toInt()
        if (i + 1 >= ordered.size) return ordered[i]
        return ordered[i] + (at - i) * (ordered[i + 1] - ordered[i])
    }

    fun fair(ordered: List<Double>, q: Double): Double {
        val at = q * (ordered.size + 1) - 1
        if (at <= 0) return ordered[0]
        if (at >= ordered.size - 1) return ordered.last()
        val i = at.toInt()
        return ordered[i] + (at - i) * (ordered[i + 1] - ordered[i])
    }

    fun betaShare(a: Double, b: Double, x: Double): Double {
        if (x <= 0) return 0.0
        if (x >= 1) return 1.0
        if (x >= (a + 1) / (a + b + 2)) return 1 - betaShare(b, a, 1 - x)
        val front = exp(Statements.gamma(a + b) - Statements.gamma(a) - Statements.gamma(b) + a * ln(x) + b * ln(1 - x))
        var c = 1.0
        var d = 1.0 / (1 - (a + b) * x / (a + 1))
        var h = d
        for (m in 1..300) {
            var n = m * (b - m) * x / ((a - 1 + 2 * m) * (a + 2 * m))
            d = 1.0 / (1 + n * d)
            c = 1 + n / c
            h = h * d * c
            n = -(a + m) * (a + b + m) * x / ((a + 2 * m) * (a + 1 + 2 * m))
            d = 1.0 / (1 + n * d)
            c = 1 + n / c
            h = h * d * c
            if (abs(d * c - 1) < 1e-12) break
        }
        return front * h / a
    }

    fun student(t: Double, free: Double): Double = betaShare(free / 2, 0.5, free / (free + t * t))
}
