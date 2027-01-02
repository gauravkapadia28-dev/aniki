package app.aniki.engine

private const val MIN = 60_000L
private const val HALF = 30 * MIN
private const val DAY = 48 * HALF

/** How long somebody's source has to have run for nothing in a half hour to be a zero. */
private const val ENOUGH = 20 * MIN

/**
 * The course of a date: a value for each half hour from its midnight on, by the clock on the wall. NaN is a gap. Half
 * hours that the clock skipped are gaps, and those it showed twice are put together.
 */
class Hours(val name: String, val day: Long, val values: DoubleArray) {
    companion object {
        const val PULSE = "pulse"
        const val STEPS = "steps"
        const val SCREEN = "screen"
        const val LIGHT = "light"
        const val ASLEEP = "asleep"

        val NAMES = setOf(PULSE, STEPS, SCREEN, LIGHT, ASLEEP)

        /** What each of them rests on. */
        internal val STREAMS: Map<String, Set<String>> by lazy {
            mapOf(
                PULSE to setOf("health.heart_rate"), STEPS to setOf("phone.steps", "health.steps", "health.heart_rate"), SCREEN to Chronicle.USES.getValue(Kind.SESSION),
                LIGHT to setOf("phone.light", "phone.near"), ASLEEP to Chronicle.USES.getValue(Kind.SLEEP),
            )
        }

        internal val ADD = setOf(STEPS, SCREEN, ASLEEP)

        /** Those of [dates] of which anything is known. [last] gives the pages of a stream, each in its last version. */
        internal fun of(dates: LongRange, zones: Zones, last: (String) -> List<Page>, steps: Steps, looks: Looks, sleeps: List<Episode>, sessions: List<Episode>): List<Hours> {
            if (dates.isEmpty()) return emptyList()
            val grid = Grid(dates, zones)
            val beats = grid.byApp(last("health.heart_rate"), { it.rows("samples").size }) { page ->
                page.rows("samples").mapNotNull { row -> (row[1] as? Number)?.let { (page.t0 + (row[0] as Number).toLong()) to it.toDouble() } }
            }
            val pulse = grid.gather(beats) { it.average() }

            val covered = covered(last("phone.near"))
            val lux = last("phone.light").flatMap { page -> page.series.run { (0 until size).mapNotNull { i -> (times[i] to channels[0][i]).takeIf { it.second.isFinite() && !covered(it.first) } } } }
            val light = grid.gather(lux) { it.median() }

            // The watch is worn where it counts beats.
            val worn = beats.map { Span(it.first - 10 * MIN, it.first + 10 * MIN) }.merged()

            val phone = grid.sums { a, b -> steps.count(a, b) ?: 0.0 }
            val watch = DoubleArray(grid.size)
            val counting = HashSet<Long>()
            // What was counted over a long time can't be placed.
            val counts = last("health.steps").filter { it.t1 - it.t0 <= 20 * MIN && it.long("count") != null }
            for (page in grid.byApp(counts, { 1 }) { listOf(it.t0 to it) }.map { it.second }) {
                val count = page.long("count")!!.toDouble()
                counting += zones.day(page.t0)
                if (page.t1 == page.t0) grid.slot(page.t0)?.let { watch[it] += count }
                else grid.cut(page.t0, page.t1) { i, a, b -> watch[i] += count * (b - a) / (page.t1 - page.t0) }
            }
            val counter = grid.overlap(steps.known)
            val wrist = grid.overlap(worn)
            val walked = grid.zeros(DoubleArray(grid.size) { maxOf(phone[it], watch[it]) }) { i -> maxOf(counter[i], if (grid.date(i) in counting) wrist[i] else 0L) }

            val known = grid.overlap(looks.known)
            val screen = grid.zeros(grid.overlap(sessions.map { Span(it.from, it.to) }.merged()).minutes()) { known[it] }

            val either = grid.overlap((looks.known + worn).merged())
            val asleep = grid.zeros(grid.overlap(sleeps.flatMap(::slept).merged()).minutes()) { either[it] }

            val all = listOf(PULSE to pulse, STEPS to walked, SCREEN to screen, LIGHT to light, ASLEEP to asleep)
            return dates.flatMap { date ->
                all.mapNotNull { (name, some) ->
                    val from = ((date - dates.first) * 48).toInt()
                    // As exact as it is kept, so that it reads the same from memory and from the file.
                    val values = DoubleArray(48) { some[from + it].toFloat().toDouble() }
                    if (values.all { it.isNaN() }) null else Hours(name, date, values)
                }
            }
        }

        private fun LongArray.minutes() = DoubleArray(size) { this[it] / MIN.toDouble() }

        /** The time of a sleep without the times somebody was up in it. */
        private fun slept(sleep: Episode): List<Span> {
            val out = ArrayList<Span>()
            var from = sleep.from
            for (up in sleep.detail["up"] as? List<*> ?: emptyList<Any>()) {
                val (a, b) = (up as List<*>).map { (it as Number).toLong() }
                if (a > from) out += Span(from, a)
                from = maxOf(from, b)
            }
            if (sleep.to > from) out += Span(from, sleep.to)
            return out
        }
    }

    /** The half hours of [dates], one after another. */
    private class Grid(private val dates: LongRange, private val zones: Zones) {
        val size = ((dates.last - dates.first + 1) * 48).toInt()

        /** How much real time each took: nothing where the clock was set forward, an hour where it was set back. */
        private val length = LongArray(size).also { all -> cut((dates.first - 1) * DAY, (dates.last + 2) * DAY) { i, a, b -> all[i] += b - a } }

        fun date(i: Int) = dates.first + i / 48

        fun slot(t: Long): Int? {
            val local = t + zones.at(t) * MIN
            val date = Math.floorDiv(local, DAY)
            return if (date in dates) ((date - dates.first) * 48 + Math.floorMod(local, DAY) / HALF).toInt() else null
        }

        /** Cuts the time from [from] to [to] where a half hour ends on the clock, and where the clock is moved. */
        fun cut(from: Long, to: Long, each: (Int, Long, Long) -> Unit) {
            var t = from
            while (t < to) {
                val local = t + zones.at(t) * MIN
                var next = minOf(to, t + HALF - Math.floorMod(local, HALF))
                zones.next(t)?.let { next = minOf(next, it) }
                slot(t)?.let { each(it, t, next) }
                t = next
            }
        }

        fun sums(of: (Long, Long) -> Double) = DoubleArray(size).also { all -> cut((dates.first - 1) * DAY, (dates.last + 2) * DAY) { i, a, b -> all[i] += of(a, b) } }

        /** How much of each was within [spans], which don't overlap. */
        fun overlap(spans: List<Span>): LongArray {
            val out = LongArray(size)
            val whole = Span((dates.first - 1) * DAY, (dates.last + 2) * DAY)
            for (s in spans) if (s.touches(whole)) cut(maxOf(s.from, whole.from), minOf(s.to, whole.to)) { i, a, b -> out[i] += b - a }
            return out
        }

        /** Nothing is a zero only where enough of the half hour was seen. */
        fun zeros(values: DoubleArray, seen: (Int) -> Long) =
            DoubleArray(size) { if (values[it] > 0) values[it] else if (seen(it) >= maxOf(ENOUGH, length[it] * 2 / 3)) 0.0 else Double.NaN }

        fun gather(readings: List<Pair<Long, Double>>, of: (List<Double>) -> Double): DoubleArray {
            val some = arrayOfNulls<ArrayList<Double>>(size)
            for ((t, v) in readings) slot(t)?.let { i -> (some[i] ?: ArrayList<Double>().also { some[i] = it }).add(v) }
            return DoubleArray(size) { i -> some[i]?.let(of) ?: Double.NaN }
        }

        /** Several apps can write the same. On each date the one with the most to say is heard, and only that one. */
        fun <T> byApp(pages: List<Page>, much: (Page) -> Int, what: (Page) -> List<Pair<Long, T>>): List<Pair<Long, T>> =
            pages.groupBy { zones.day(it.t0) }.values.flatMap { some ->
                val by = some.groupBy { it.text("app").orEmpty() }.entries.sortedBy { it.key }.maxByOrNull { e -> e.value.sumOf(much) }!!
                by.value.flatMap(what)
            }
    }
}

/** Whether something was close to the screen at a moment, by the pages of `phone.near`: then the light sensor saw a pocket or a table. */
internal fun covered(near: List<Page>): (Long) -> Boolean {
    val said = java.util.TreeMap<Long, Boolean>()
    for (page in near) page.series.run { for (k in 0 until size) said[times[k]] = channels[0][k] < 1 }
    return { t -> said.floorEntry(t + 30_000)?.takeIf { t - it.key < 20 * MIN }?.value ?: false }
}

/** The 48 half hours of a course as 24 hours. Counts and minutes are added, and one unknown half leaves the hour unknown. The others are the mean of what is known. */
fun List<Double>.byHour(name: String): List<Double> = chunked(2) { (a, b) ->
    if (name in Hours.ADD) a + b else if (a.isNaN()) b else if (b.isNaN()) a else (a + b) / 2
}
