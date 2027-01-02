package app.aniki.engine.find

import app.aniki.engine.Phases
import app.aniki.engine.Result
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.engine.kit.CaseTrail
import app.aniki.engine.kit.middle

/** A question of your own, and the date [on] which you saved it. */
class Saved(val x: String, val y: String, val lag: Int, val sign: Int, val on: Long)

/** Below this a link or a condition is too unsure to be looked at more closely. */
private const val WORTH = 0.1

private const val PHASES_SURE = 0.7
private const val CHECKED = 84

private class Asking(
    val x: String, val y: String, val lag: Int, val sign: Int, val origin: Origin,
    val named: Long?, val course: Course,
) {
    var yours = origin == Origin.YOURS
}

object Findings {
    const val FINDINGS = 2

    /**
     * Everything that is found in one version, worked out afresh from the days. Nothing that was found before goes in,
     * but for the weekly [check] (E22). [go] throws when the time is up.
     */
    fun of(
        table: Table,
        side: Side,
        phases: Result?,
        questions: List<Question>,
        saved: List<Saved>,
        events: List<Event>,
        check: Check?,
        go: () -> Unit = {},
        cases: List<CaseAsked> = emptyList(),
    ): Found {
        val series = table.finished()
        val open = table.searched()
        val first = table.first
        val size = (table.last - first).toInt()
        val kinds = kinds(phases, first, size)
        val weekly = weekly(open, table, side, size, check, go)

        val asking = mutableListOf<Asking>()
        val trails = mutableListOf<Trail>()
        val named = HashSet<Pair<String, String>>()
        var idle = 0
        for (q in questions) {
            val xs = series[q.x]
            val ys = series[q.y]
            if (xs == null || ys == null) {
                idle += 1
                continue
            }
            val trail = Trail(xs, ys, q.lag, q.sign, 0, kinds)
            trails.add(trail)
            asking.add(Asking(q.x, q.y, q.lag, q.sign, Origin.ADVANCE, null, trail.course))
            named.add(minOf(q.x, q.y) to maxOf(q.x, q.y))
        }

        for (c in search(open, first, table.families, named, go)) {
            go()
            val course = follow(series.getValue(c.x), series.getValue(c.y), c.lag, c.sign, c.at + 1, kinds)
            asking.add(Asking(c.x, c.y, c.lag, c.sign, Origin.SEARCH, first + c.at, course))
        }

        for (s in saved) {
            val xs = series[s.x] ?: continue
            val ys = series[s.y] ?: continue
            // On the same day, which of the two is named first says nothing.
            val there = asking.firstOrNull {
                it.lag == s.lag && (it.x == s.x && it.y == s.y || s.lag == 0 && it.x == s.y && it.y == s.x)
            }
            if (there != null) {
                there.yours = true
                continue
            }
            val trail = Trail(xs, ys, s.lag, s.sign, (s.on - first + 1).toInt(), kinds)
            trails.add(trail)
            asking.add(Asking(s.x, s.y, s.lag, s.sign, Origin.YOURS, s.on, trail.course))
        }
        go()
        followAll(trails, size, idle)

        val since = weekly?.since
        val links = asking.map { one ->
            go()
            val course = one.course
            val stood = course.moves.firstOrNull { it.to == Stand.STANDS }?.at
            val sure = course.belief.sure()
            val looked = course.state != Stand.TRIAL || sure >= WORTH
            val xs = series.getValue(one.x)
            val ys = series.getValue(one.y)
            val conditional = if (course.state == Stand.STANDS && stood != null) {
                conditions(series, first, one.x, one.y, one.lag, stood, go)
                    .filter { it.value.course.belief.sure() >= WORTH }
                    .map { (z, c) ->
                        FoundCondition(z, c.direction == one.sign, c.course.state, c.course.belief.sure(), first + c.named)
                    }
            } else {
                emptyList()
            }
            FoundLink(
                one.x, one.y, one.lag, one.sign, one.origin, one.yours,
                one.origin == Origin.SEARCH && since != null && stood != null && first + stood >= since,
                one.named, course.state, course.belief.small, course.belief.large, course.days,
                course.moves.map { first + it.at to it.to },
                if (looked) together(xs, ys, one.lag) else null,
                if (looked) thirds(xs, ys, table.raw.getValue(one.y).copyOf(size), one.lag) else null,
                if (looked) rival(series, one.x, one.y, one.lag) else null,
                conditional,
            )
        }
        val order = listOf(Stand.STANDS, Stand.TRIAL, Stand.FADED)
        val about = cases.mapNotNull { one ->
            go()
            one.scores?.let { case(one, it, first, size) }
        }.sortedWith(compareBy<FoundCase> { order.indexOf(it.state) }.thenByDescending { it.sure }.thenBy { it.id })
        val sorted = links.sortedWith(compareBy<FoundLink> { order.indexOf(it.state) }.thenByDescending { it.sure }.thenBy { it.id })
        return Found(first, first + size - 1, sorted, events, weekly, trails.size + idle, about)
    }

    /** One question about cases by itself. It stands as soon as it is sure enough. */
    private fun case(one: CaseAsked, scores: Map<Int, Double>, first: Long, size: Int): FoundCase {
        val trail = CaseTrail(scores, one.sign)
        for (t in 0 until size) if (trail.day(t)) trail.judge(t, true)
        val course = trail.course
        return FoundCase(
            one.id, one.case.title, one.case.measure, one.sign, course.state, course.belief.small, course.belief.large, course.days,
            course.moves.map { first + it.at to it.to }, scores.values.toList().ifEmpty { null }?.let(::middle),
        )
    }

    /** The kind of phase by position, or -1. Null unless it is sure enough that there are phases. */
    private fun kinds(phases: Result?, first: Long, size: Int): IntArray? {
        if (phases == null || phases.standing != Standing.RUNS) return null
        val says = phases.says
        if (says["says"] != Phases.PHASES || ((says["sure"] as? Number)?.toDouble() ?: 0.0) < PHASES_SURE) return null
        val began = (says["began"] as? List<*>)?.map { row -> (row as List<*>).map { (it as Number).toLong() } } ?: return null
        return IntArray(size) { t -> began.lastOrNull { it[0] <= first + t }?.get(1)?.toInt() ?: -1 }
    }

    /** The check of this week, on the days before it began. It is kept until the next Monday. */
    private fun weekly(
        series: Map<String, DoubleArray>,
        table: Table,
        side: Side,
        size: Int,
        before: Check?,
        go: () -> Unit,
    ): Check? {
        val week = Math.floorDiv(table.first + size + 3, 7L)
        if (before != null && before.week == week) return before
        val monday = week * 7 - 3
        val days = (monday - table.first).toInt()
        if (days < CHECKED) return null
        val wrong = check(series.mapValues { it.value.copyOf(days) }, table.first, table.families, week * 10 + side.ordinal, go)
        return Check(week, wrong, if (wrong >= WRONG) before?.since ?: monday else null)
    }
}
