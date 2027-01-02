package app.aniki.engine

import app.aniki.core.Json
import app.aniki.engine.kit.Honest
import app.aniki.engine.kit.Point
import app.aniki.engine.kit.honest

/**
 * Whether 70% means 70% (95.5). It counts what became of each chance that a method gave, to the percent, and fits the steps that only go up and lie closest to
 * what happened. Where they lie too far from what was said, the method has a second version of its chances, taken from the steps. It competes with the first
 * like any other rival, under the same choice of days with [MARK] behind it.
 */
class Chances {
    /** How many came true and how many there were, by the percent that was said. */
    private val counts = HashMap<String, IntArray>()

    /** Takes one that has come. A week of which as many days lay on one side as on the other says nothing. */
    fun add(one: Scored) {
        val p = one.yes ?: return
        val came = one.came?.takeIf { it != 0.5 } ?: return
        if (one.choice.endsWith(MARK)) return
        val some = counts.getOrPut(name(one.side, one.view, one.method, one.version, one.choice)) { IntArray(2 * 101) }
        val at = Math.round(100 * p).toInt().coerceIn(0, 100)
        if (came > 0.5) some[at]++
        some[101 + at]++
    }

    /** The steps of each method that gave enough chances, by the names of [name]. */
    fun steps(): Map<String, Honest> = counts.filterValues { it.drop(101).sum() >= ENOUGH }.mapValues { (_, some) ->
        honest((0..100).flatMap { p -> List(some[101 + p]) { p / 100.0 to (it < some[p]) } })
    }

    companion object {
        const val MARK = "~"

        /** Under which name the steps are kept. */
        const val KEPT = "chances"
        const val ENOUGH = 60

        /** How far the steps lie from what was said, on average, before they take its place. */
        const val OFF = 0.1

        fun name(side: Side, view: String, method: String, version: Int, choice: String) = "${side.name} $view $method@$version/$choice"

        /** The choice of days itself, without the mark. */
        fun plain(choice: String) = choice.removeSuffix(MARK)

        fun write(steps: Map<String, Honest>): String = Json.write(steps.mapValues { (_, it) -> mapOf("off" to it.off, "steps" to it.steps.map { p -> listOf(p.t, p.value) }) })

        fun read(text: String): Map<String, Honest> = Json.fields(text).mapValues { (_, it) ->
            val one = it as Map<*, *>
            Honest((one["steps"] as List<*>).map { p -> (p as List<*>).let { (x, y) -> Point((x as Number).toDouble(), (y as Number).toDouble()) } }, (one["off"] as Number).toDouble())
        }

        /** The second version of those [rows] whose chances have been far off. */
        fun rows(side: Side, view: String, rows: List<Forecast>, steps: Map<String, Honest>): List<Forecast> = rows.mapNotNull { row ->
            val p = row.yes ?: return@mapNotNull null
            val some = steps[name(side, view, row.method ?: return@mapNotNull null, row.version ?: return@mapNotNull null, row.choice ?: return@mapNotNull null)]?.takeIf { it.off > OFF } ?: return@mapNotNull null
            Forecast(row.fields + mapOf("yes" to at(some.steps, p), "choice" to row.choice + MARK))
        }

        /** What came of chances like [p]: straight between two steps, and never quite sure, so that one miss can't sink it. */
        internal fun at(steps: List<Point>, p: Double): Double {
            val above = steps.indexOfFirst { it.t >= p }
            val y = when {
                above == 0 -> steps[0].value
                above < 0 -> steps.last().value
                else -> { val (a, b) = steps[above - 1] to steps[above]; a.value + (p - a.t) / (b.t - a.t) * (b.value - a.value) }
            }
            return y.coerceIn(0.02, 0.98)
        }
    }
}
