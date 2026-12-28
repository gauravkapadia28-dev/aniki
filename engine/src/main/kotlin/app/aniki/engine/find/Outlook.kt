package app.aniki.engine.find

import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.Side
import kotlin.math.max
import kotlin.math.sqrt

const val RUNS = 1000
const val DRIFT = 0.08
const val AHEAD = 7

fun back(z: Double, ordered: List<Double>): Double {
    val at = Bell.below(z) * (ordered.size + 1) - 1
    if (at <= 0) return ordered[0]
    if (at >= ordered.size - 1) return ordered[ordered.size - 1]
    val i = at.toInt()
    return ordered[i] + (at - i) * (ordered[i + 1] - ordered[i])
}

/** A standing link into one measure, a day or more later. */
class Push(val x: String, val lag: Int, val sign: Int, val belief: Belief)

/**
 * today: the date of the last position. That day is not over yet, so some measures may have no value for it.
 * pushes: id -> list of Push. Every id in cleaners has at least 28 values and 7 cleaned ones.
 * Returns id -> for each of 1000 runs the values of the 7 days after today.
 */
fun outlook(
    series: Map<String, DoubleArray>,
    cleaners: Map<String, Cleaner>,
    pushes: Map<String, List<Push>>,
    today: Long,
    draws: Draws,
    go: () -> Unit = {},
): Map<String, Array<DoubleArray>> {
    val ids = cleaners.keys.sorted()
    val size = series.getValue(ids[0]).size
    val dates = (0 until size).filter { t -> ids.any { !series.getValue(it)[t].isNaN() } }
    val own = ids.associateWith { m -> series.getValue(m).filter { !it.isNaN() } }
    val spreads = ids.associateWith { cleaners.getValue(it).spread() }
    val memories = ids.associateWith { cleaners.getValue(it).memory() }
    val weekly = ids.associateWith { m -> DoubleArray(7) { k -> cleaners.getValue(m).weekly(k) } }
    val kept = ids.associateWith { m -> pushes[m].orEmpty().filter { it.x in cleaners.keys } }
    val out = ids.associateWith { mutableListOf<DoubleArray>() }
    for (run in 0 until RUNS) {
        if (run % 10 == 0) go()
        val level = HashMap<String, Double>()
        val week = HashMap<String, DoubleArray>()
        val offset = HashMap<String, Double>()
        val strength = HashMap<String, DoubleArray>()
        val surprise = HashMap<String, MutableList<Double>>()
        val days = HashMap<String, MutableList<Double>>()
        for (m in ids) {
            val c = cleaners.getValue(m)
            val s = spreads.getValue(m)
            val phi = memories.getValue(m)
            level[m] = c.middle() + draws.bell() * s * sqrt((1 + phi) / (1 - phi) / c.level.size)
            week[m] = DoubleArray(7) { k ->
                weekly.getValue(m)[k] + draws.bell() * s / sqrt((c.weekN[k] + 4).toDouble())
            }
            val ld = c.lastDate
            offset[m] = if (ld != null && ld >= today - 1) c.lastOffset else 0.0
            val ps = kept.getValue(m)
            strength[m] = DoubleArray(ps.size) { i ->
                val p = ps[i]
                val u = draws.next()
                p.sign * (if (u < p.belief.small) SIZES[0] else if (u < p.belief.small + p.belief.large) SIZES[1] else 0.0)
            }
            surprise[m] = mutableListOf()
            days[m] = mutableListOf()
        }
        for (d in 0..AHEAD) {                               // 0 is today
            val t = dates[draws.pick(dates.size)]
            val fresh = HashMap<String, Double>()
            for (m in ids) {
                val v = series.getValue(m)[t]
                fresh[m] = if (!v.isNaN()) v else own.getValue(m)[draws.pick(own.getValue(m).size)]
            }
            for (m in ids) {
                if (d == 0 && !series.getValue(m)[size - 1].isNaN()) {
                    surprise.getValue(m).add(series.getValue(m)[size - 1])
                    continue
                }
                var pushed = 0.0
                var squares = 0.0
                val ps = kept.getValue(m)
                val gs = strength.getValue(m)
                for (i in ps.indices) {
                    val p = ps[i]
                    val g = gs[i]
                    var came = if (d - p.lag >= 0) surprise.getValue(p.x)[d - p.lag]
                               else series.getValue(p.x)[size - 1 + d - p.lag]
                    if (came.isNaN()) came = 0.0        // a gap pushes nothing
                    pushed += g * came
                    squares += g * g
                }
                surprise.getValue(m).add(pushed + sqrt(max(0.2, 1 - squares)) * fresh.getValue(m))
            }
            for (m in ids) {
                val c = cleaners.getValue(m)
                if (d == 0 && !series.getValue(m)[size - 1].isNaN()) continue
                level[m] = level.getValue(m) + DRIFT * draws.bell()
                offset[m] = memories.getValue(m) * offset.getValue(m) + spreads.getValue(m) * surprise.getValue(m)[d]
                if (d > 0) {
                    days.getValue(m).add(
                        back(level.getValue(m) + week.getValue(m)[Bell.weekday(today + d)] + offset.getValue(m), c.ordered),
                    )
                }
            }
        }
        for (m in ids) out.getValue(m).add(days.getValue(m).toDoubleArray())
    }
    return ids.associateWith { out.getValue(it).toTypedArray() }
}

const val OUTLOOK = "outlook"

/** A week's row from fewer valid days, or fewer earlier weeks, would come out too narrow. */
const val WEEK_DAYS = 84
const val EARLIER_WEEKS = 12

/**
 * The rows that one version's [table] and [links] give for the dates after its last one (E27). The runs are only played
 * once a row needs them. [go] throws when the time is up.
 */
class Played(private val table: Table, links: List<FoundLink>, private val side: Side, private val go: () -> Unit = {}) {
    private val pushing = links
        .filter { it.state == Stand.STANDS && !it.held && it.lag in 1..LAGS && it.x in table.cleaners && it.y in table.cleaners }
        .groupBy { it.y }

    private val runs by lazy {
        val pushes = pushing.mapValues { (_, some) ->
            some.map { link ->
                Push(link.x, link.lag, link.sign, Belief().apply {
                    small = link.small
                    large = link.large
                    none = 1 - link.small - link.large
                })
            }
        }
        outlook(table.clean, table.cleaners, pushes, table.last, Draws(table.last * 10 + side.ordinal), go)
    }

    /** The rows for a [view], but for those whose [Forecasts.key] is [there] already. */
    fun rows(view: String, there: Set<String> = emptySet()): List<Forecast> = table.cleaners.keys.sorted().mapNotNull { measure ->
        val fields = linkedMapOf<String, Any?>("method" to OUTLOOK, "version" to 1, "choice" to Forecasts.ALL, "measure" to measure)
        if (Forecasts.key(Forecast(fields)) in there) return@mapNotNull null
        val week = view == Forecasts.WEEK
        val before = (if (week) weeks(measure) else table.cleaners.getValue(measure).ordered) ?: return@mapNotNull null
        val played = runs.getValue(measure).map { if (week) it.average() else it[0] }.sorted()
        fields["low"] = Bell.part(played, 0.1)
        fields["high"] = Bell.part(played, 0.9)
        fields["base"] = listOf(Bell.fair(before, 0.1), Bell.fair(before, 0.9))
        pushing[measure]?.let { some -> fields["moved"] = some.map { it.id } }
        Forecast(fields)
    }

    /** The means of earlier stretches of seven dates, the smallest first, or null where there is too little. */
    private fun weeks(measure: String): List<Double>? {
        // The last position is the day that is still going on.
        val finished = (table.last - table.first).toInt()
        val raw = table.raw.getValue(measure)
        val recorded = table.recorded.getValue(measure)
        if ((0 until finished).count { !raw[it].isNaN() } < WEEK_DAYS) return null
        val newest = recorded.last { it != null }
        val means = (finished - 1 downTo 0 step AHEAD).mapNotNull { end ->
            val some = (maxOf(0, end - AHEAD + 1)..end).filter { recorded[it] == newest }.map { raw[it] }
            if (some.size >= 5) some.average() else null
        }
        return if (means.size < EARLIER_WEEKS) null else means.sorted()
    }
}
