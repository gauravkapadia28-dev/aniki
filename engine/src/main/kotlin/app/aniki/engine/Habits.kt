package app.aniki.engine

import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val MIN = 60_000.0

/**
 * What becomes a habit, and what follows a day without it. A day counts as done when the measure lies `above` a number.
 * Most of these turn the days into other yes or no questions, and leave it to [Statements] to say how sure an answer is
 * and to keep the score. What is said is then about the days in question among those of the next seven dates, such as
 * those after a miss, and the entry names them in `next`.
 */
object Habits {
    val computes = mapOf(
        /** Whether a day after a miss is a done one again. */
        "return" to Computation { work ->
            val above = work.method.number("above", 0.0)
            tell(work, work.method.with) { days ->
                val by = days.associateBy { it.day }
                days.associateWith { f -> f.value.takeIf { by[f.day - 1]?.let { it.value!! <= above } == true } }
            }
        },

        /** How many days after a done one the next follows, `below` a number of them or not. */
        "gap" to Computation { work ->
            val above = work.method.number("above", 0.0)
            tell(work, mapOf("below" to work.method.number("below", 0.0)) + words(work.method)) { days -> gaps(days, above, work.method.number("below", 0.0)) }
        },

        /**
         * Whether the longest episode of a `kind` mostly begins in one part of the day. The yardstick says where the
         * parts begin, and `{part}` in the words becomes the one that is the most common.
         */
        "part_of_day" to Computation { work ->
            val above = work.method.number("above", 0.0)
            val parts = requireNotNull(work.method.yardstick) { "it has no parts of the day" }.numbers.filterKeys { it.endsWith(FROM) }.entries.sortedBy { it.value }
            val spans = work.known.days.associateBy { it.number }
            val all = work.known.episodes(kind(work.method)).groupBy { e -> work.known.days.getOrNull(work.known.days.binarySearch { if (it.to <= e.from) -1 else if (it.from > e.from) 1 else 0 })?.number }
            val part = work.first.filter { it.value!! > above }.mapNotNull { f ->
                val day = spans[f.day] ?: return@mapNotNull null
                val from = all[day.number].orEmpty().maxByOrNull { it.length }?.from ?: return@mapNotNull null
                val hour = Math.floorMod(from + work.known.zones.at(from) * MIN.toLong(), 24 * 60 * MIN.toLong()) / MIN / 60
                f.day to (parts.lastOrNull { it.value <= hour } ?: parts.last()).key.removeSuffix(FROM).replace('_', ' ')
            }.toMap()
            val most = part.entries.sortedBy { it.key }.groupingBy { it.value }.eachCount().maxByOrNull { it.value }?.key ?: throw NotYet(work.method.days)
            tell(work, mapOf("above" to 0.5) + words(work.method).mapValues { it.value.replace("{part}", most) }) { days -> days.associateWith { f -> part[f.day]?.let { if (it == most) 1.0 else 0.0 } } }
        },

        /**
         * Which share of the times at the phone was over within `seconds`, day by day, and whether that is mostly `above`
         * a number. Beside it stands what a study found.
         */
        "brief" to Computation { work ->
            val limit = work.method.number("seconds", 30.0) * 1000
            val days = work.known.days
            val all = work.known.episodes(Kind.SESSION).groupBy { e -> days.getOrNull(days.binarySearch { if (it.to <= e.from) -1 else if (it.from > e.from) 1 else 0 })?.number }
            val some = work.first.flatMap { all[it.day].orEmpty() }
            if (some.isEmpty()) throw NotYet(work.method.days)
            tell(work, mapOf("above" to work.method.number("above", 0.5)) + words(work.method)) { figures ->
                figures.associateWith { f -> all[f.day]?.takeIf { it.size >= FEW }?.let { day -> day.count { it.length < limit } / day.size.toDouble() } }
            } + mapOf("brief_in_100" to (100.0 * some.count { it.length < limit } / some.size).roundToInt(), "in_100_of_the_study" to work.method.yardstick?.numbers?.get("brief")?.times(100)?.roundToInt())
        },

        /**
         * Whether the phone is taken up within `below` minutes of waking. Only nights that the watch has seen will do:
         * without it, waking is told from the phone, and there would always be next to nothing between the two.
         */
        "first_look" to Computation { work ->
            val looks = work.known.episodes(Kind.SESSION).sortedBy { it.from }
            val seen = work.inputs[1].filter { it.share >= Figures.FULL }.map { it.day }.toSet()
            val spans = work.known.days.filter { it.woke && it.number in seen }.associateBy { it.number }
            val waits = work.first.filter { it.way == "watch" }.mapNotNull { f ->
                val day = spans[f.day] ?: return@mapNotNull null
                val at = looks.binarySearch { if (it.to <= day.from) -1 else 1 }.let { -it - 1 }
                f.day to ((minOf(looks.getOrNull(at)?.from ?: day.to, day.to) - day.from) / MIN).coerceAtLeast(0.0)
            }.toMap()
            tell(work, mapOf("below" to work.method.number("below", 15.0)) + words(work.method)) { days -> days.associateWith { waits[it.day] } } +
                ("usual_minutes" to waits.values.toList().median())
        },

        "runs" to Computation(::runs),
    )

    private const val FROM = "_from"

    /** Fewer than this many tell nothing. */
    private const val FEW = 5

    /** Beyond so many spreads it isn't put down to chance, which goes wrong once in twenty times. */
    private const val CHANCE = 1.96

    private fun words(method: Method) = listOf("yes", "no").associateWith { requireNotNull(method.with[it] as? String) { "it has no words for \"$it\"" } }
    private fun kind(method: Method) = requireNotNull(Kind.entries.firstOrNull { it.name.lowercase() == method.with["kind"] }) { "it doesn't say which episodes" }

    /** The days from one done day to the next. Where a day between them is unknown, so is the gap. One that is still open counts once it is too long. */
    private fun gaps(days: List<Figure>, above: Double, below: Double): Map<Figure, Double?> {
        val out = LinkedHashMap<Figure, Double?>()
        var last: Long? = null
        for ((i, f) in days.withIndex()) {
            if (i > 0 && days[i - 1].day != f.day - 1) last = null
            val gap = last?.let { (f.day - it).toDouble() }
            val done = f.value!! > above
            out[f] = gap?.takeIf { done || i == days.size - 1 && it >= below }
            if (done) last = f.day
        }
        return out
    }

    /**
     * Puts another number in the place of each figure, or none where the day is not in question, and has a statement made
     * of them. Without a source, a day keeps its number only if its own figure stays the same: what else a number was made
     * of can't be asked again then.
     */
    private fun tell(work: Work, with: Map<String, Any?>, turn: (List<Figure>) -> Map<Figure, Double?>): Map<String, Any?> {
        val all = turn(work.first)
        val turned = all.map { (f, v) -> f.with(v) }
        val some = turned.filter { it.valid }
        fun wait(more: Int) = NotYet(if (some.isEmpty()) more else ceil(more * work.first.size / some.size.toDouble()).toInt())
        if (some.size < work.method.days) throw wait(work.method.days - some.size)
        val known = object : Known by work.known {
            override fun without(source: String, measure: String): List<Figure> {
                val had = turned.associateBy { it.day }
                val was = work.first.associateBy { it.day }
                return work.known.without(source, measure).map { f -> f.with(had[f.day]?.value?.takeIf { f.valid && f.value == was[f.day]?.value }) }
            }
        }
        // Whoever reads the entry has to know that not every day is one in question.
        val words = with + listOfNotNull(work.method.with["next"]?.let { "next" to it })
        val method = work.method.run { Method(id, chapter, title, question, reads, compute, view, words, days, yardstick, expects, origin, version, print, idea = idea) }
        val inner = Work(method, listOf(some), known) { work.go(); true }
        return try {
            Statements.computes.getValue("tendency").of(inner)
        } catch (e: NotYet) {
            throw wait(e.days)
        }.also { work.only(inner.rests.values.first()) }
    }

    private fun Figure.with(value: Double?) = Figure(measure, day, value, way, share, seen, marks, sure)

    /**
     * Whether done days come in runs. How often one follows another is held against all the orders that the same days
     * could have come in, each day of the week exchanged with its like. That leaves out what the week alone would do, and
     * a mistake that a plain comparison makes: in a short row, a done day is followed by another one less often than
     * there are done days, by chance alone (Miller and Sanjurjo).
     */
    private fun runs(work: Work): Map<String, Any?> {
        val above = work.method.number("above", 0.0)
        val alike = Usual.like(work.first)
        val some = work.only(alike)
        if (some.size < work.method.days) throw NotYet(work.method.days - some.size)
        val done = some.associate { it.day to (it.value!! > above) }
        val pairs = some.map { it.day }.filter { it + 1 in done }
        val words = work.method.with["words"] as? Map<*, *> ?: emptyMap<Any, Any>()
        fun told(side: String, vararg more: Pair<String, Any?>): Map<String, Any?> =
            linkedMapOf<String, Any?>("in_words" to requireNotNull(words[side]) { "it has no words for \"$side\"" }, "days" to some.size, "done" to done.values.count { it }, *more)

        val (after, missed) = pairs.partition { done.getValue(it) }
        if (after.size < FEW || missed.size < FEW) return told("few")
        val share = DoubleArray(7)
        val both = DoubleArray(7)
        for ((weekday, days) in done.entries.groupBy { Rhythms.weekday(it.key) }) {
            val n = days.size.toDouble()
            val k = days.count { it.value }.toDouble()
            share[weekday] = k / n
            both[weekday] = if (n > 1) k * (k - 1) / (n * (n - 1)) else 0.0
        }
        /** How likely all of these days are done ones, in a chance order. */
        fun all(days: Set<Long>) = days.groupBy { Rhythms.weekday(it) }.entries.fold(1.0) { p, (weekday, same) -> p * if (same.size == 1) share[weekday] else both[weekday] }
        // Pairs that share no day depend on each other only by their days of the week, so they are taken together and
        // not one with another, which would be millions after some years. Then those that share a day are put right.
        val begin = pairs.toSet()
        val count = IntArray(7)
        for (a in pairs) count[Rhythms.weekday(a)]++
        fun two(u: Int) = share[u] * share[(u + 1) % 7]
        fun apart(u: Int, v: Int): Double {
            val days = IntArray(7)
            for (d in intArrayOf(u, u + 1, v, v + 1)) days[d % 7]++
            return (0 until 7).fold(1.0) { p, d -> p * if (days[d] == 0) 1.0 else if (days[d] == 1) share[d] else both[d] }
        }
        val expected = (0 until 7).sumOf { count[it] * two(it) }
        var spread = 0.0
        for (u in 0 until 7) for (v in 0 until 7) spread += count[u].toDouble() * count[v] * (apart(u, v) - two(u) * two(v))
        for (a in pairs) {
            work.go()
            val u = Rhythms.weekday(a)
            // With itself, and twice with the one that begins a day later, once from each side.
            spread += two(u) - apart(u, u)
            if (a + 1 in begin) spread += 2 * (all(setOf(a, a + 1, a + 2)) - apart(u, (u + 1) % 7))
        }
        val again = after.count { done.getValue(it + 1) }
        val far = if (spread > 1e-9) (again - expected) / sqrt(spread) else 0.0
        fun hundred(x: Double, of: Int) = (100 * x / of).roundToInt()
        return told(
            if (far > CHANCE) "runs" else if (far < -CHANCE) "turns" else "chance",
            "after_a_done_day_in_100" to hundred(again.toDouble(), after.size), "by_chance_in_100" to hundred(expected, after.size).coerceIn(0, 100),
            "after_a_missed_day_in_100" to hundred(missed.count { done.getValue(it + 1) }.toDouble(), missed.size), "spreads_from_chance" to far,
        )
    }
}
