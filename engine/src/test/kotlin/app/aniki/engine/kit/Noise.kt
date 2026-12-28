package app.aniki.engine.kit

import app.aniki.engine.find.Draws

fun noise(seed: Int, n: Int): DoubleArray {
    val draws = Draws(seed.toLong())
    return DoubleArray(n) { draws.bell() }
}

fun sticky(seed: Int, n: Int, c: Double): DoubleArray {
    val draws = Draws(seed.toLong())
    val out = DoubleArray(n)
    var last = 0.0
    for (i in 0 until n) {
        last = c * last + draws.bell()
        out[i] = last
    }
    return out
}
