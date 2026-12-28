package app.aniki.engine.find

import kotlin.math.sqrt

class Condition(val named: Int, val direction: Int, val course: Course)

/**
 * stood: the position at which the link first stood. Returns condition -> (named, direction, Course).
 * A condition is the id of a measure, or "weekend". If direction equals the sign of the link, the link is stronger
 * while the condition is above usual (on weekends). Otherwise it is stronger while it is not.
 */
fun conditions(
    series: Map<String, DoubleArray>,
    first: Long,
    x: String,
    y: String,
    lag: Int,
    stood: Int,
    go: () -> Unit = {},
): Map<String, Condition> {
    val names = series.keys.filter { it != x && it != y }.sorted() + "weekend"
    val data = Array(names.size) { i -> if (names[i] == "weekend") null else series.getValue(names[i]) }
    val n = IntArray(names.size)
    val xx = DoubleArray(names.size)
    val yy = DoubleArray(names.size)
    val xy = DoubleArray(names.size)
    val found = arrayOfNulls<Condition>(names.size)
    val order = mutableListOf<Int>()
    val xs = series.getValue(x)
    val ys = series.getValue(y)
    var sxy = 0.0
    var sxx = 0.0
    for (t in lag until ys.size) {
        if (t % 100 == 0) go()
        val a = xs[t - lag]
        val b = ys[t]
        if (!a.isNaN() && !b.isNaN()) {
            val rest = b - (if (sxx > 0) sxy / sxx else 0.0) * a
            for (i in names.indices) {
                val c = if (names[i] == "weekend") {
                    if (Bell.weekday(first + t - lag) >= 5) 1.0 else -1.0
                } else {
                    data[i]!![t - lag]
                }
                if (c.isNaN()) continue
                val turned = if (c > 0) a else -a
                val one = found[i]
                if (one != null) {
                    val course = one.course
                    course.belief.step(turned, rest, one.direction)
                    course.days += 1
                    if (course.state != Stand.STANDS && course.belief.sure() >= STANDS) course.state = Stand.STANDS
                    else if (course.state == Stand.STANDS && course.belief.sure() < FADES) course.state = Stand.FADED
                }
                n[i] += 1
                xx[i] += turned * turned
                yy[i] += rest * rest
                xy[i] += turned * rest
            }
            sxy += a * b
            sxx += a * a
        }
        if (t < stood) continue
        val rows = names.indices
            .filter { n[it] >= CASES && xx[it] > 0 && yy[it] > 0 }
            .map { Triple(Bell.chance(xy[it] / sqrt(xx[it] * yy[it]), n[it]), names[it], it) }
            .sortedWith(compareBy({ it.first }, { it.second }))
        val passing = Bell.passing(rows.map { it.first }, SHARE)
        for ((_, _, i) in rows.take(passing)) {
            if (found[i] == null) {
                found[i] = Condition(t, if (xy[i] > 0) 1 else -1, Course())
                order.add(i)
            }
        }
    }
    val out = LinkedHashMap<String, Condition>()
    for (i in order) out[names[i]] = found[i]!!
    return out
}
