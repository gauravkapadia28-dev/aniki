package app.aniki.engine.find

import java.util.Random

/** Numbers that look random and are always the same for one seed. */
class Draws(seed: Long) {
    private val random = Random(seed)

    fun next(): Double = random.nextDouble()

    fun bell(): Double = Bell.quantile(minOf(1 - 1e-12, maxOf(1e-12, next())))

    fun pick(n: Int): Int = (next() * n).toInt()
}
