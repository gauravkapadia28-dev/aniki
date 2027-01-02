package app.aniki.engine

import app.aniki.core.Json
import app.aniki.engine.find.Draws
import app.aniki.engine.kit.Honest
import app.aniki.engine.kit.Point
import app.aniki.engine.kit.honest

/** What came of the chances that a method gave, as steps that only go up, and whether its second version [joins] the contest. */
class CameTrue(val honest: Honest, val joins: Boolean)

/**
 * Whether 70% means 70% (95.5). It counts what became of each chance that a method gave, to the percent, and fits the steps that only go up and lie closest to
 * what happened. Where they lie too far from what was said, and farther than luck takes them, the method has a second version of its chances, taken from the
 * steps. It competes with the first like any other rival, under the same choice of days with [MARK] behind it. Once it has begun it goes on, or it would fall
 * silent as soon as the method gets better, and lose a lead that it has earned.
 */
class Chances {
    /** How many came true and how many there were, by the percent that was said. */
    private val counts = HashMap<String, IntArray>()

    /** Those whose second version has been scored. */
    private val begun = HashSet<String>()

    /** Takes one that has come. A week of which as many days lay on one side as on the other says nothing. */
    fun add(one: Scored) {
        val p = one.yes ?: return
        val name = name(one.side, one.view, one.method, one.version, plain(one.choice))
        if (one.choice.endsWith(MARK)) {
            begun += name
            return
        }
        val came = one.came?.takeIf { it != 0.5 } ?: return
        val some = counts.getOrPut(name) { IntArray(2 * SAID) }
        val at = Math.round(100 * p).toInt().coerceIn(0, 100)
        if (came > 0.5) some[at]++
        some[SAID + at]++
    }

    /** What came of each method that gave enough chances, by the names of [name]. */
    fun steps(): Map<String, CameTrue> = counts.filterValues { it.drop(SAID).sum() >= ENOUGH }.mapValues { (name, some) ->
        val all = honest((0 until SAID).flatMap { p -> List(some[SAID + p]) { p / 100.0 to (it < some[p]) } })
        CameTrue(all, name in begun || all.off > OFF && all.off > luck(name, some))
    }

    /** How far off the steps of a method lie in 19 of 20 cases, if it gave the same chances and all of them were right. With few of them that is a good deal. */
    private fun luck(name: String, some: IntArray): Double {
        val draws = Draws(name.hashCode().toLong())
        return List(TRIES) { honest((0 until SAID).flatMap { p -> List(some[SAID + p]) { p / 100.0 to (draws.next() < p / 100.0) } }).off }.sorted()[TRIES * 19 / 20 - 1]
    }

    companion object {
        const val MARK = "~"
        private const val SAID = 101
        private const val TRIES = 100

        /** Under which name the steps are kept. */
        const val KEPT = "chances"
        const val ENOUGH = 60

        /** How far the steps lie from what was said, on average, before they take its place. */
        const val OFF = 0.1

        fun name(side: Side, view: String, method: String, version: Int, choice: String) = "${side.name} $view $method@$version/$choice"

        /** The choice of days itself, without the mark. */
        fun plain(choice: String) = choice.removeSuffix(MARK)

        fun write(steps: Map<String, CameTrue>): String = Json.write(steps.mapValues { (_, it) -> mapOf("joins" to it.joins, "off" to it.honest.off, "steps" to it.honest.steps.map { p -> listOf(p.t, p.value) }) })

        fun read(text: String): Map<String, CameTrue> = Json.fields(text).mapValues { (_, it) ->
            val one = it as Map<*, *>
            CameTrue(Honest((one["steps"] as List<*>).map { p -> (p as List<*>).let { (x, y) -> Point((x as Number).toDouble(), (y as Number).toDouble()) } }, (one["off"] as Number).toDouble()), one["joins"] as Boolean)
        }

        /** The second version of those [rows] that have one. */
        fun rows(side: Side, view: String, rows: List<Forecast>, steps: Map<String, CameTrue>): List<Forecast> = rows.mapNotNull { row ->
            val p = row.yes ?: return@mapNotNull null
            val some = steps[name(side, view, row.method ?: return@mapNotNull null, row.version ?: return@mapNotNull null, row.choice ?: return@mapNotNull null)]?.takeIf { it.joins } ?: return@mapNotNull null
            Forecast(row.fields + mapOf("yes" to at(some.honest.steps, p), "choice" to row.choice + MARK))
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
