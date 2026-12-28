package app.aniki.engine

import app.aniki.engine.find.Bell.weekday
import app.aniki.engine.find.Draws
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** Invented days for the tests of the search for findings. */
object Small {
    /** Eight invented measures of 500 days. m1 follows m0 a day later. */
    fun invented(seed: Long, size: Int = 500, first: Long = 20003): Map<String, DoubleArray> {
        val d = Draws(seed)
        val z = Array(8) { DoubleArray(size) }
        for (i in 0 until 8) for (t in 0 until size) z[i][t] = d.bell()
        for (t in 1 until size) z[1][t] = 0.5 * z[0][t - 1] + sqrt(0.75) * z[1][t]
        val raw = LinkedHashMap<String, DoubleArray>()
        for (i in 0 until 8) {
            var a = 0.0
            val row = DoubleArray(size)
            for (t in 0 until size) {
                a = 0.3 * a + z[i][t]
                val here = d.next() > 0.08
                row[t] = if (here) floor(100 * exp(0.4 * a) + (if (weekday(first + t) >= 5) 20 else 0)).toDouble() else Double.NaN
            }
            raw["m$i"] = row
        }
        return raw
    }

    /** Two series of bell draws. The second follows the first a day later, by r(t). */
    fun two(seed: Long, size: Int, r: (Int) -> Double): Pair<DoubleArray, DoubleArray> {
        val d = Draws(seed)
        val x = DoubleArray(size)
        for (t in 0 until size) x[t] = d.bell()
        val y = DoubleArray(size)
        for (t in 0 until size) y[t] = d.bell()
        for (t in 1 until size) y[t] = r(t) * x[t - 1] + sqrt(1 - r(t).pow(2)) * y[t]
        return x to y
    }

    /** 40 invented measures over 730 days. With r > 0, m00 goes before m01, m04 before m05, up to m36 before m37, a day later. */
    fun person(seed: Long, r: Double, size: Int = 730, measures: Int = 40, first: Long = 20003): Map<String, DoubleArray> {
        val d = Draws(seed)
        val z = Array(measures) { DoubleArray(size) }
        for (i in 0 until measures) for (t in 0 until size) z[i][t] = d.bell()
        if (r > 0) {
            for (i in 0 until measures step 4) {
                for (t in 1 until size) z[i + 1][t] = r * z[i][t - 1] + sqrt(1 - r * r) * z[i + 1][t]
            }
        }
        val raw = LinkedHashMap<String, DoubleArray>()
        for (i in 0 until measures) {
            val memory = 0.6 * i / measures
            val weekend = 0.3 * (i % 3)
            var a = 0.0
            var level = 0.0
            val row = DoubleArray(size)
            for (t in 0 until size) {
                a = memory * a + z[i][t]
                level += 0.03 * d.bell()
                var v = a + level + (if (weekday(first + t) >= 5) weekend else 0.0)
                if (i % 4 == 1) v = exp(0.6 * v)
                if (i % 4 == 2) v = floor(exp(2 + 0.4 * v)).toDouble()
                if (i % 8 == 3) v = max(0.0, v)
                row[t] = if (d.next() >= 0.08) v else Double.NaN
            }
            raw["m%02d".format(i)] = row
        }
        return raw
    }
}
