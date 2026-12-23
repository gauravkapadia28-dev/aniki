package app.aniki.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/**
 * Finds the sleeps, and how sure each of them is.
 *
 * Time is cut into steps of five minutes, and in each its owner is in one of four states: awake with the phone at hand,
 * awake with the phone aside for a while, awake and away from it for hours, or asleep. Each source says something of a
 * step that fits one state better than another: the watch that saw a sleep, a phone in use, steps, a bright room. From
 * all of it together, and from how people pass from one state to the next, follows how likely each state was at every
 * moment (a hidden Markov model, worked out forwards and backwards). A source that is missing says nothing, and the
 * others count for more. Where none was listening, no sleep is claimed.
 *
 * Two things decide how easily somebody falls asleep: the time of day, which is learned from their own days, and how
 * long they have been up. The second follows the two-process model of sleep (Borbély 1982; Daan, Beersma and Borbély
 * 1984): the need for sleep grows while awake with a time constant of 18.2 hours and wears off asleep with one of 4.2.
 */
class Sleeps private constructor(private val book: Book, private val from: Long, private val to: Long, private val zones: Zones, private val looks: Looks) {
    private val n = ((to - from + STEP - 1) / STEP).toInt()
    private fun step(t: Long) = ((t - from) / STEP).toInt()
    private fun inside(t: Long) = t in from until to
    private fun start(i: Int) = from + i * STEP

    /** For each step and state, the logarithm of how well it fits what was seen. */
    private val fit = Array(4) { DoubleArray(n) }

    private fun says(i: Int, at: Double, aside: Double, away: Double, asleep: Double, weight: Double = 1.0) {
        fit[AT][i] += ln(at) * weight
        fit[ASIDE][i] += ln(aside) * weight
        fit[AWAY][i] += ln(away) * weight
        fit[ASLEEP][i] += ln(asleep) * weight
    }

    /** Moments at which somebody was awake for certain, or as good as. They sharpen the ends of a sleep. */
    private val signs = java.util.TreeSet<Long>()
    private val watched = ArrayList<Page>()

    /** The entries of the ledger that tell of a charger plugged in or out. */
    private val chargers = java.util.TreeMap<Long, Long>()

    /** Where some source was listening that would have noticed somebody awake or asleep. */
    private val heard = BooleanArray(n)

    private fun listen() {
        phone()
        feet()
        wrist()
        room()
    }

    private fun phone() {
        val used = LongArray(n)
        val lit = BooleanArray(n)
        for (look in looks.all) {
            if (look.to <= from || look.from >= to) continue
            val a = max(look.from, from)
            val b = min(look.to, to - 1)
            for (i in step(a)..step(b)) if (look.used) used[i] += min(b, start(i + 1)) - max(a, start(i)) else lit[i] = true
            if (look.used) {
                signs += look.from
                signs += look.to
            }
        }
        val known = BooleanArray(n)
        for (k in looks.known) for (i in max(0, step(max(k.from, from)))..min(n - 1, step(min(k.to, to - 1)))) known[i] = true
        for (i in 0 until n) if (known[i] || used[i] > 0) heard[i] = true
        for (i in 0 until n) when {
            used[i] > 60_000 -> says(i, 0.36, 0.010, 0.001, 0.0008)
            used[i] > 0 -> says(i, 0.24, 0.030, 0.004, 0.004)
            !known[i] -> Unit
            lit[i] -> says(i, 0.05, 0.05, 0.03, 0.02)
            else -> says(i, 0.35, 0.91, 0.965, 0.975)
        }
        for (page in book.read("phone.power", from, to)) {
            if (page.yes("charger") == null || !inside(page.t0)) continue
            // Nobody plugs in a phone in their sleep. That it is said at all tells something only when it is.
            says(step(page.t0), 0.02, 0.02, 0.005, 0.0015)
            signs += page.t0
            chargers[page.t0] = page.id
        }
    }

    private fun feet() {
        val steps = DoubleArray(n)
        val known = BooleanArray(n)
        for (page in book.read("phone.steps", from, to)) {
            val s = page.series
            for (k in 1 until s.size) {
                val more = s.channels[0][k] - s.channels[0][k - 1]
                val since = s.times[k] - s.times[k - 1]
                // The counter begins anew when the phone does. Steps that came in over a long time can't be placed.
                if (more <= 0 || since > 15 * MIN || !inside(s.times[k])) {
                    if (more > 0 && inside(s.times[k])) steps[step(s.times[k])] += min(more, 150.0)
                    continue
                }
                steps[step(s.times[k])] += more
            }
        }
        for (k in book.listening("steps", from, to)) for (i in step(k.from)..step(min(k.to, to - 1))) known[i] = true
        for (page in book.read("health.steps", from, to)) {
            val count = page.long("count") ?: continue
            if (page.t1 - page.t0 > 20 * MIN || !inside(page.t1)) continue
            steps[step(max(page.t0, from))] = max(steps[step(max(page.t0, from))], count.toDouble())
        }
        for (i in 0 until n) when {
            steps[i] >= 6 -> {
                says(i, 0.16, 0.16, 0.03, 0.0015)
                signs += start(i)
                signs += start(i + 1) - 1
            }
            known[i] -> says(i, 0.84, 0.84, 0.97, 0.9985)
        }
        for (page in book.read("phone.moves", from, to)) if (page.text("sign") == "movement" && inside(page.t0)) says(step(page.t0), 0.02, 0.012, 0.004, 0.001)
    }

    private fun wrist() {
        val sleeps = book.read("health.sleep", from, to)
        // One night can come from several apps, or twice from the same one. They all go back to the same watch.
        val seen = ByteArray(n) { UNKNOWN }
        val beats = book.read("health.heart_rate", from, to)
        for (page in beats) {
            var before = Long.MIN_VALUE / 2
            for (row in page.rows("samples")) {
                val t = page.t0 + (row[0] as Number).toLong()
                if (!inside(t)) continue
                val a = if (t - before <= 30 * MIN) before else t
                for (i in step(max(a, from))..step(t)) seen[i] = WORN
                before = t
            }
        }
        for (page in sleeps) {
            watched += page
            for (i in max(0, step(page.t0 - 40 * MIN))..min(n - 1, step(min(page.t1 + 40 * MIN, to - 1)))) if (seen[i] == UNKNOWN) seen[i] = WORN
        }
        for (page in sleeps) {
            for (i in max(0, step(page.t0))..min(n - 1, step(min(page.t1, to - 1)))) if (page.t0 < start(i + 1) - STEP / 2 && page.t1 > start(i) + STEP / 2) seen[i] = SLEPT
            for (stage in page.rows("stages")) {
                if ((stage[2] as Number).toInt() !in AWAKE) continue
                val a = page.t0 + (stage[0] as Number).toLong()
                val b = page.t0 + (stage[1] as Number).toLong()
                if (inside(a)) for (i in step(a)..min(n - 1, step(b))) if (a < start(i) + STEP / 2 && b > start(i) + STEP / 2) seen[i] = STIRRED
            }
        }
        for (i in 0 until n) if (seen[i] != UNKNOWN) heard[i] = true
        for (i in 0 until n) when (seen[i]) {
            SLEPT -> says(i, 0.02, 0.03, 0.03, 0.90)
            STIRRED -> says(i, 0.55, 0.45, 0.45, 0.25)
            WORN -> says(i, 0.95, 0.94, 0.94, 0.12)
        }
    }

    private fun room() {
        val covered = java.util.TreeMap<Long, Boolean>()
        for (page in book.read("phone.near", from, to)) page.series.run { for (k in 0 until size) covered[times[k]] = channels[0][k] < 1 }
        val last = LongArray(3) { Long.MIN_VALUE / 2 }
        for (page in book.read("phone.light", from, to)) page.series.run {
            for (k in 0 until size) {
                val t = times[k]
                if (!inside(t)) continue
                val hidden = covered.floorEntry(t + 30_000)?.takeIf { t - it.key < 20 * MIN }?.value ?: false
                if (hidden) continue
                val kind = if (channels[0][k] < 2) 0 else if (channels[0][k] < 15) 1 else 2
                // A room that was bright an hour ago still is. Saying it again tells little.
                val weight = if (t - last[kind] < 3 * HOUR) 0.35 else 1.0
                last[kind] = t
                val day = zones.hour(t) in 7.0..19.0
                when (kind) {
                    0 -> if (day) says(step(t), 0.25, 0.30, 0.30, 0.50, weight) else says(step(t), 0.25, 0.30, 0.30, 0.80, weight)
                    1 -> if (day) says(step(t), 0.27, 0.27, 0.27, 0.27, weight) else says(step(t), 0.30, 0.30, 0.30, 0.15, weight)
                    else -> if (day) says(step(t), 0.48, 0.43, 0.43, 0.23, weight) else says(step(t), 0.45, 0.40, 0.40, 0.05, weight)
                }
            }
        }
    }

    /** How likely somebody is to fall asleep and to wake within a step, and to be asleep, by the half hour of the day. */
    private class Habit(val asleep: DoubleArray, val awake: DoubleArray, val sleeping: DoubleArray)

    private fun usual() = Habit(
        DoubleArray(48) { 0.055 * near(it / 2.0 + 0.25, 23.8, 1.6) + 0.02 * near(it / 2.0 + 0.25, 14.5, 1.7) + 0.003 },
        DoubleArray(48) { 0.055 * near(it / 2.0 + 0.25, 7.4, 1.5) + 0.03 * near(it / 2.0 + 0.25, 14.0, 4.0) + 0.004 },
        DoubleArray(48) { 0.94 * near(it / 2.0 + 0.25, 3.4, 2.6).let { x -> min(1.0, x * 1.7) } + 0.03 },
    )

    private fun near(hour: Double, peak: Double, spread: Double): Double {
        val off = abs(hour - peak).let { min(it, 24 - it) }
        return exp(-off * off / (2 * spread * spread))
    }

    /** How much more or less likely than usual somebody is to fall asleep in each step, and to wake, by how long they have been up. */
    private val sleepy = DoubleArray(n) { 1.0 }
    private val rested = DoubleArray(n) { 1.0 }

    private fun need(p: DoubleArray) {
        var s = 0.35
        val grows = exp(-STEP / (18.2 * HOUR))
        val fades = exp(-STEP / (4.2 * HOUR))
        for (i in 0 until n) {
            sleepy[i] = exp(PULL * (s - 0.6))
            rested[i] = exp(-4 * (s - 0.12)).coerceAtMost(1.3)
            s = (1 - p[i]) * (1 - (1 - s) * grows) + p[i] * s * fades
        }
    }

    private val half = IntArray(n) { (zones.hour(start(it) + STEP / 2) * 2).toInt().coerceIn(0, 47) }

    /** How likely each step was slept through. */
    private fun posterior(habit: Habit, learned: ((Habit) -> Unit)?): DoubleArray {
        val a = Array(4) { DoubleArray(4) }
        fun row(from: Int, asleep: Double, at: Double, aside: Double, away: Double) {
            val rest = (1 - asleep) / (at + aside + away)
            a[from][ASLEEP] = asleep
            a[from][AT] = at * rest
            a[from][ASIDE] = aside * rest
            a[from][AWAY] = away * rest
        }
        fun passes(i: Int): Array<DoubleArray> {
            val s = (habit.asleep[half[i]] * sleepy[i]).coerceIn(0.00005, 0.4)
            val w = (habit.awake[half[i]] * rested[i]).coerceIn(0.0002, 0.4)
            // Hours without the phone belong to the time at which somebody is usually up.
            val leave = 0.003 * (1 - habit.sleeping[half[i]])
            row(AT, s, 0.90, 0.10 - leave / 3, leave / 3)
            row(ASIDE, 0.8 * s, 0.12, 0.88 - leave, leave)
            row(AWAY, 0.4 * s, 0.012, 0.003, 0.985)
            a[ASLEEP][AT] = 0.65 * w
            a[ASLEEP][ASIDE] = 0.33 * w
            a[ASLEEP][AWAY] = 0.02 * w
            a[ASLEEP][ASLEEP] = 1 - w
            return a
        }
        val seen = Array(n) { i ->
            val top = (0..3).maxOf { fit[it][i] }
            DoubleArray(4) { exp(fit[it][i] - top) }
        }
        val forth = Array(n) { DoubleArray(4) }
        for (s in 0..3) forth[0][s] = seen[0][s] / 4
        scale(forth[0])
        for (i in 1 until n) {
            val p = passes(i)
            for (s in 0..3) forth[i][s] = seen[i][s] * (0..3).sumOf { forth[i - 1][it] * p[it][s] }
            scale(forth[i])
        }
        val out = DoubleArray(n)
        var back = DoubleArray(4) { 1.0 }
        out[n - 1] = forth[n - 1][ASLEEP]
        val fell = DoubleArray(48)
        val up = DoubleArray(48)
        val rose = DoubleArray(48)
        val down = DoubleArray(48)
        val time = DoubleArray(48)
        val slept = DoubleArray(48)
        for (i in n - 1 downTo 1) {
            val p = passes(i)
            if (learned != null) {
                var all = 0.0
                var falls = 0.0
                var rises = 0.0
                var awake = 0.0
                for (s in 0..3) for (t in 0..3) {
                    val x = forth[i - 1][s] * p[s][t] * seen[i][t] * back[t]
                    all += x
                    if (s != ASLEEP) awake += x
                    if (s != ASLEEP && t == ASLEEP) falls += x
                    if (s == ASLEEP && t != ASLEEP) rises += x
                }
                fell[half[i]] += falls / all
                rose[half[i]] += rises / all
                up[half[i]] += awake / all * sleepy[i]
                down[half[i]] += (1 - awake / all) * rested[i]
                time[half[i]] += 1.0
                slept[half[i]] += 1 - awake / all
            }
            val next = back
            back = DoubleArray(4) { s -> (0..3).sumOf { p[s][it] * seen[i][it] * next[it] } }
            scale(back)
            val both = DoubleArray(4) { forth[i - 1][it] * back[it] }
            scale(both)
            out[i - 1] = both[ASLEEP]
        }
        if (learned != null) {
            val base = usual()
            fun blend(events: DoubleArray, chances: DoubleArray, base: DoubleArray) = DoubleArray(48) { h ->
                val e = events[h] * 2 + events[(h + 1) % 48] + events[(h + 47) % 48]
                val c = chances[h] * 2 + chances[(h + 1) % 48] + chances[(h + 47) % 48]
                ((e + base[h] * DOUBT) / (c + DOUBT)).coerceIn(0.0003, 0.25)
            }
            learned(Habit(blend(fell, up, base.asleep), blend(rose, down, base.awake), DoubleArray(48) { h -> (slept[h] + base.sleeping[h] * DOUBT / 4) / (time[h] + DOUBT / 4) }))
        }
        return out
    }

    private fun scale(v: DoubleArray) {
        val sum = v.sum()
        if (sum > 0) for (i in v.indices) v[i] /= sum
    }

    private fun find(): List<Episode> {
        if (n < 12) return emptyList()
        listen()
        var habit = usual()
        repeat(4) { need(posterior(habit) { habit = it }) }
        val p = posterior(habit, null)

        val runs = ArrayList<IntArray>()
        var i = 0
        while (i < n) {
            if (p[i] <= 0.5) {
                i++
                continue
            }
            var j = i
            while (j + 1 < n && p[j + 1] > 0.5) j++
            runs += intArrayOf(i, j)
            i = j + 1
        }
        // A night with somebody up in the middle of it is one night.
        val nights = ArrayList<ArrayList<IntArray>>()
        for (run in runs) {
            val before = nights.lastOrNull()
            val gap = before?.let { (run[0] - it.last()[1] - 1) * STEP }
            val long = before != null && max((before.last()[1] - before.first()[0]) * STEP, (run[1] - run[0]) * STEP) > 3 * HOUR
            if (gap != null && long && gap <= UP_AT_NIGHT) before += run else nights += arrayListOf(run)
        }
        return nights.mapNotNull { night(it, p) }
    }

    private fun night(parts: List<IntArray>, p: DoubleArray): Episode? {
        val first = parts.first()[0]
        val last = parts.last()[1]
        val a = begin(first)
        val b = end(last)
        val slept = parts.sumOf { (it[1] - it[0] + 1) * STEP }
        if (slept < SHORTEST || b - a < SHORTEST) return null
        if ((first..last).count { heard[it] } * 3 < last - first + 1) return null
        val sure = parts.sumOf { part -> (part[0]..part[1]).sumOf { p[it] } } / parts.sumOf { it[1] - it[0] + 1 }
        val up = parts.zipWithNext { x, y -> listOf(start(x[1] + 1), start(y[0])) }
        val seen = watched.filter { it.t0 < b && it.t1 > a }
        // What it rests on besides: the last look at the phone before it and the first after it, and the charger.
        val before = looks.all.lastOrNull { it.used && it.to <= a + 10 * MIN }?.entries.orEmpty()
        val after = looks.all.firstOrNull { it.used && it.from >= b - 10 * MIN }?.entries.orEmpty()
        val plugged = chargers.subMap(a - HOUR, a + HOUR).values + chargers.subMap(b - HOUR, b + HOUR).values
        return Episode(
            Kind.SLEEP, a, b, sure.coerceAtMost(0.99),
            detail = mapOf("asleep_min" to (b - a - up.sumOf { it[1] - it[0] }) / MIN, "up" to up, "watch" to seen.isNotEmpty()) + stages(seen, Span(a, b)),
            entries = (seen.map { it.id } + before + plugged + after).distinct(),
        )
    }

    /** How long it was deep, how long there were dreams, and how long somebody lay awake in between, where a watch tells them apart. Of several that wrote about the same night the one with the most to say is heard. */
    private fun stages(seen: List<Page>, night: Span): Map<String, Long> {
        val told = seen.groupBy { it.text("app") }.values.map { some ->
            some.flatMap { page -> page.rows("stages").map { (it[2] as Number).toInt() to Span(page.t0 + (it[0] as Number).toLong(), page.t0 + (it[1] as Number).toLong()).shared(night) } }.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
        }.filter { LIGHT in it || DEEP in it || REM in it }.maxByOrNull { it.values.sum() } ?: return emptyMap()
        val awake = mapOf("awake_min" to AWAKE.sumOf { told[it] ?: 0 } / MIN)
        return if (DEEP in told || REM in told) awake + mapOf("deep_min" to (told[DEEP] ?: 0) / MIN, "rem_min" to (told[REM] ?: 0) / MIN) else awake
    }

    /** The watch says when it began, if it was there. Otherwise it was some minutes after the last sign of somebody awake. */
    private fun begin(i: Int): Long {
        val sign = signs.floor(start(i) + STEP - 1)?.takeIf { start(i) - it < 25 * MIN }
        val watch = watched.map { it.t0 }.filter { abs(it - start(i)) < 25 * MIN && (sign == null || it > sign - 2 * MIN) }.minByOrNull { abs(it - start(i)) }
        return max(from, watch ?: sign?.let { min(it + 8 * MIN, start(i) + STEP) } ?: start(i))
    }

    private fun end(i: Int): Long {
        val over = start(i + 1)
        val sign = signs.ceiling(over - STEP)?.takeIf { it - over < 25 * MIN }
        val watch = watched.map { it.t1 }.filter { abs(it - over) < 25 * MIN && (sign == null || it < sign + 2 * MIN) }.minByOrNull { abs(it - over) }
        return min(to, watch ?: sign?.let { max(it - 5 * MIN, over - STEP) } ?: over)
    }

    companion object {
        private const val STEP = 5 * MIN
        private const val AT = 0
        private const val ASIDE = 1
        private const val AWAY = 2
        private const val ASLEEP = 3
        private const val UNKNOWN: Byte = -1
        private const val WORN: Byte = 0
        private const val SLEPT: Byte = 1
        private const val STIRRED: Byte = 2

        /** Health Connect's numbers for awake, out of bed, and awake in bed. */
        private val AWAKE = setOf(1, 3, 7)
        private const val LIGHT = 4
        private const val DEEP = 5
        private const val REM = 6
        private const val SHORTEST = 15 * MIN
        private const val UP_AT_NIGHT = 80 * MIN

        /** How strongly the need for sleep pulls. After a usual day it leaves the time of day to decide. */
        private const val PULL = 10.0

        /** What is usual counts as much as this many steps of one's own. */
        private const val DOUBT = 160.0

        fun find(book: Book, from: Long, to: Long, zones: Zones = Zones.of(book, from, to), looks: Looks = Looks.of(book, from, to)): List<Episode> =
            Sleeps(book, from, to, zones, looks).find()
    }
}
