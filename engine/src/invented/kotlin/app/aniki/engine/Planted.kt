package app.aniki.engine

import app.aniki.engine.find.Draws
import java.util.TreeMap

/**
 * [days] invented days with something hidden in them, or with nothing. The same [seed] always gives the same, as long as the
 * functions are called in the same order.
 */
class Planted(seed: Long, val days: Int = 400) {
    private val draws = Draws(seed)

    fun noise() = DoubleArray(days) { draws.bell() }

    /** Each day keeps the share [c] of the one before. */
    fun sticky(c: Double = 0.3): DoubleArray {
        var last = 0.0
        return DoubleArray(days) { last = c * last + draws.bell(); last }
    }

    /** Something that is done about once in [every] days. Once in seven is once a week, on the same day of it. */
    fun habit(every: Int = 6): Array<Boolean?> = Array(days) { if (every == 7) it % 7 == 6 else draws.next() < 1.0 / every }

    /** [y], moved by [by] times what [x] was [lag] days before. */
    fun after(x: DoubleArray, y: DoubleArray, lag: Int, by: Double) = DoubleArray(y.size) { if (it - lag in x.indices) y[it] + by * x[it - lag] else y[it] }

    /** [y], moved by [by] on the days that lie [lag] days after a yes. */
    fun onDays(yes: Array<Boolean?>, y: DoubleArray, lag: Int, by: Double) = DoubleArray(y.size) { if (yes.getOrNull(it - lag) == true) y[it] + by else y[it] }

    fun gaps(y: DoubleArray, share: Double) = DoubleArray(y.size) { if (draws.next() < share) Double.NaN else y[it] }

    /** What a method can look at, made of [series] by the names of their measures. A NaN is a day without a value. The last day isn't over. */
    fun known(
        series: Map<String, DoubleArray>, first: Long = 19_000, episodes: List<Episode> = emptyList(), stays: Map<Role, List<Episode>> = emptyMap(), places: Map<Int, Place> = emptyMap(),
    ): Known {
        val all = series.mapValues { (measure, values) ->
            values.mapIndexed { i, v ->
                val value = v.takeUnless { it.isNaN() }
                val marks = if (i == days - 1) setOf(Mark.OPEN) else emptySet()
                Figure(measure, first + i, value, "invented".takeIf { value != null }, if (value == null) 0.0 else 1.0, emptyMap(), marks)
            }
        }
        val (kinds, houses) = episodes to places
        return object : Known {
            override val zones = Zones(TreeMap(mapOf(0L to 0)))
            override val days = List(this@Planted.days) { Day(first + it, zones.time(first + it, 7.0), zones.time(first + it + 1, 7.0), true) }
            override fun figures(measure: String) = all[measure].orEmpty()
            override fun episodes(kind: Kind) = kinds.filter { it.kind == kind }
            override fun stays(role: Role) = stays[role].orEmpty()
            override val places = houses
        }
    }
}
