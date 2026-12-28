package app.aniki.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.sqrt

/**
 * What the body does when something is coming: the pulse at night goes up and stays up, and other signs go with it. None
 * of this names an illness (P3), because drink, training or a journey look the same from the wrist.
 */
object Signs {
    /**
     * What is usual is the middle of so many nights. An illness hardly moves it, but a new level, as from training, becomes
     * usual in half that time. It has to: with all nights there ever were, a pulse that has moved for good would count as
     * raised for years.
     */
    private const val NIGHTS = 90

    /** As in the study, the middle holds after seven nights. */
    private const val LEAST = 7

    /** Spells that lie closer together than this are one. */
    private const val APART = 7

    /** The days before a spell that say what was usual, and how many of them have to be known. */
    private const val BEFORE = 28
    private const val KNOWN = 14

    /** So many days in a row have to be as before until it counts as over, taken together. */
    private const val ROW = 3

    /** A week counts with so many days, as in the study. */
    private const val WEEK = 4

    /** A night, the pulse in it above the middle of the nights up to it, and whether that is a raised one: far above, for the second time in a row. */
    class Night(val day: Long, val usual: Double, val above: Double, val far: Boolean, val raised: Boolean)

    /** Nights with a raised pulse that belong together, from the first that lay far above. */
    class Spell(val from: Long, val to: Long)

    val computes = mapOf(
        /** Whether the pulse was far above its middle in two nights in a row. The yardstick has the `far` of the study, and `with` after how many such nights it lasts. */
        "raised" to Computation { work ->
            val nights = nights(work)
            val last = nights.last()
            fresh(work, last.day)
            // The row that is still going on, and the spell around it, in which a quieter night may lie.
            val raised = nights.takeLastWhile { it.raised }
            val before = nights.getOrNull(nights.size - raised.size - 1)
            val row = raised.firstOrNull()?.let { first -> if (before?.far == true) before.day else first.day }
            val spell = if (row == null) null else spells(nights).last()
            val high = spell?.let { s -> nights.count { it.far && it.day in s.from..s.to } } ?: 0
            val to = date(last.day)
            linkedMapOf(
                "in_words" to when {
                    row != null -> "Your pulse at night has been raised since the night to ${date(row)}, last by ${say(last.above)} beats a minute. " +
                        "Most who fell ill in the study had this by the day they felt it. But others had it on about ${say(100 - number(work, "quiet_in_100"))} of 100 days, so often nothing comes of it"
                    last.far -> "In the night to $to your pulse was ${say(last.above)} beats above your usual. One such night says little, a second in a row says more"
                    else -> "In the night to $to your pulse was not raised"
                },
                "lasts" to if (spell != null && high >= work.method.number("long", 7.0)) "It was that high in $high of the last ${spell.to - spell.from + 1} nights." else null,
                "mind_that" to "Drink, stress, hard training, poor sleep, a journey, great heights and a vaccination raise it as well",
                "usual" to last.usual, "above_usual" to last.above, "nights_in_a_row" to (row?.let { last.day - it + 1 } ?: 0L).toInt(), "raised_nights" to nights.count { it.raised }, "nights" to nights.size,
            ).filterValues { it != null }
        },

        /** How long it took after the last spell until each of the `signs` was as before, on the side on which it had left: above (1), below (-1) or either (0). */
        "back" to Computation { work ->
            val spells = spells(nights(work))
            val now = work.first.last().day
            val known = signs(work).mapNotNull { (name, side) ->
                val some = Usual.like(also(work, name))
                // The last spell that has enough days before it to say what was usual.
                spells.lastOrNull()?.let { s -> some.filter { it.day in s.from - BEFORE until s.from }.takeIf { it.size >= KNOWN }?.let { Triple(name, s, back(some, it, s, side)) } }
            }
            val spell = spells.lastOrNull()
            val told = known.map { (name, _, days) -> "${TITLES[name] ?: name} ${when (days) { null -> "not yet"; 0 -> "all the time"; 1 -> "after a day"; else -> "after $days days" }}" }
            linkedMapOf<String, Any?>(
                "in_words" to when {
                    spell == null -> "Your pulse at night hasn't been raised for two nights in a row, so there is nothing to come back from"
                    told.isEmpty() -> "Too few days before the last spell are known to say what was usual"
                    else -> "Since the spell that began in the night to ${date(spell.from)}, this was as before: ${told.joinToString(", ")}"
                },
                "days_since" to spell?.let { now - it.from },
            ).also { out -> for ((name, _, days) in known) out["days_$name"] = days }.filterValues { it != null }
        },

        /** Weeks with a higher pulse than usual that short nights don't explain. It reads the pulse and the sleep, and the yardstick has the shares of a standard deviation. */
        "weeks" to Computation { work ->
            val (pulse, sleep) = work.inputs.map { some -> Usual.like(some).also { if (it.size < work.method.days) throw NotYet(work.method.days - it.size) }.let(work::only) }
            val limit = number(work, "spreads")
            fun weeks(some: List<Figure>): Map<Long, Double> {
                val values = some.map { it.value!! }
                val (usual, spread) = values.average() to spread(values)
                return some.groupBy { monday(it.day) }.filterValues { it.size >= WEEK }.mapValues { (_, w) -> if (spread > 0) (w.map { it.value!! }.average() - usual) / spread else 0.0 }
            }
            val slept = weeks(sleep)
            // The week that is still going on may change its mind.
            val both = weeks(pulse).filter { (week, _) -> week in slept && week + 6 <= work.first.last().day }.toSortedMap()
            if (both.isEmpty()) throw NotYet(WEEK)
            fun out(week: Long) = both.getValue(week) > limit && slept.getValue(week) >= -limit
            val last = both.lastKey()
            linkedMapOf(
                "in_words" to "In the week from ${date(last)} your pulse at night was " + when {
                    out(last) -> "higher than usual, and short nights don't explain it"
                    both.getValue(last) > limit -> "higher than usual, but your nights were short, which can do that by itself"
                    else -> "not higher than usual"
                },
                "such_weeks" to both.keys.count(::out), "weeks" to both.size, "such_weeks_in_100" to 100.0 * both.keys.count(::out) / both.size, "in_100_of_others" to number(work, "in_100"),
            )
        },

        /** Whether several `signs` lie `far` spreads out in the same night, each on its bad side: above (1) or below (-1). */
        "together" to Computation { work ->
            val limit = work.method.number("far", 2.0)
            val all = signs(work).associateWith { (name, _) -> also(work, name) }.mapValues { (_, some) -> some.associateBy { it.day } }
            val before = all.values.map { Growing() to it.values.sortedBy(Figure::day) }
            val added = IntArray(before.size)
            /** The signs that could be told in the night to [day], and those of them that were far out. The nights are asked in their order. */
            fun told(day: Long): Pair<List<String>, List<String>> {
                val seen = all.entries.withIndex().mapNotNull { (i, entry) ->
                    val (sign, some) = entry
                    val (usual, days) = before[i]
                    // The last week is left out, or what builds up slowly would hide itself.
                    while (added[i] < days.size && days[added[i]].day < day - APART) usual.add(days[added[i]++])
                    val one = some[day] ?: return@mapNotNull null
                    if (!usual.enough(one)) return@mapNotNull null
                    sign.first to ((usual.far(one) ?: 0.0) * sign.second >= limit)
                }
                return seen.map { it.first } to seen.filter { it.second }.map { it.first }
            }
            val nights = work.first.map { it.day }.associateWith { work.go(); told(it) }.filterValues { it.first.size >= 2 }
            if (nights.isEmpty()) throw NotYet(1)
            val (day, last) = nights.entries.last()
            fresh(work, day)
            val (seen, out) = last
            fun names(some: List<String>) = some.map { TITLES[it] ?: it }.let { if (it.size < 2) it.joinToString() else "${it.dropLast(1).joinToString(", ")} and ${it.last()}" }
            linkedMapOf(
                "in_words" to "In the night to ${date(day)} " + when (out.size) {
                    0 -> "none of the ${seen.size} signs that were seen was far from usual"
                    1 -> "only ${names(out)} was far from usual. One sign alone says little"
                    else -> "${names(out)} were far from usual together, which says more than one alone"
                },
                "mind_that" to if (out.size > 1) "Drink, a hot night, hard training and a watch that sat badly can do this as well" else null,
                "signs_seen" to seen.size, "signs_far_out" to out.size, "such_nights" to nights.values.count { it.second.size >= 2 }, "nights" to nights.size,
            ).filterValues { it != null }
        },
    )

    private val TITLES = mapOf(
        "night_pulse" to "your pulse", "night_breathing" to "your breathing", "night_skin_temperature" to "the warmth of your skin", "night_variability" to "the variability of your heartbeat",
        "night_oxygen" to "the oxygen in your blood", "steps" to "your steps", "sleep_hours" to "your sleep",
    )

    private fun number(work: Work, name: String) = requireNotNull(work.method.yardstick?.numbers?.get(name)) { "its yardstick has no \"$name\"" }

    /** The measures that an entry names under `signs`, each with its side. */
    private fun signs(work: Work): List<Pair<String, Int>> =
        requireNotNull(work.method.with["signs"] as? Map<*, *>) { "it names no signs" }.map { (name, side) -> "$name" to (side as Number).toInt() }

    /** A measure that helps if it is there. The method also works without it, so it isn't among those that it has to read. */
    private fun also(work: Work, name: String) = work.only(work.inputs.firstOrNull { it.firstOrNull()?.measure == name } ?: work.known.figures(name).filter { it.valid })

    /** A night from long ago says nothing about how somebody is now. One night can be missing, as in the study, and the newest may still be on its way. */
    private fun fresh(work: Work, last: Long) {
        if (work.today - last > 2) throw NotYet(1)
    }

    private fun nights(work: Work): List<Night> = work.only(Usual.like(work.first)).let { some ->
        if (some.size < work.method.days) throw NotYet(work.method.days - some.size)
        nights(some, work.method.yardstick?.numbers?.get("far") ?: work.method.number("far", 4.0))
    }

    /**
     * The nights of [some], by the rule of the study: raised when it is the second in a row that lies [far] or more above the
     * middle of all nights up to it. A single night that is missing counts as the mean of its neighbours. Two missing ones end a row.
     */
    internal fun nights(some: List<Figure>, far: Double): List<Night> {
        val out = ArrayList<Night>()
        for ((i, one) in some.withIndex()) {
            val value = one.value!!
            val usual = some.subList(maxOf(0, i + 1 - NIGHTS), i + 1).map { it.value!! }.median()
            val before = some.getOrNull(i - 1)
            val row = when (before?.let { one.day - it.day }) {
                1L -> out.last().far
                2L -> (value + before.value!!) / 2 - usual >= far
                else -> false
            }
            // A middle of a few nights is none.
            val high = i >= LEAST && value - usual >= far
            out += Night(one.day, usual, value - usual, high, high && row)
        }
        return out
    }

    internal fun spells(nights: List<Night>): List<Spell> {
        val out = ArrayList<Spell>()
        for ((i, night) in nights.withIndex()) {
            if (!night.raised) continue
            val last = out.lastOrNull()
            if (last != null && night.day - last.to <= APART) out[out.size - 1] = Spell(last.from, night.day)
            else out += Spell(if (nights[i - 1].far) nights[i - 1].day else night.day, night.day)
        }
        return out
    }

    /** Days from the beginning of [spell] to the first of three in a row whose mean lies within a standard deviation of the days [before], or null when that hasn't come yet. Each of the three by itself would often lie outside without a reason. */
    private fun back(some: List<Figure>, before: List<Figure>, spell: Spell, side: Int): Int? {
        val values = before.map { it.value!! }
        val (middle, spread) = values.average() to spread(values)
        fun well(row: List<Figure>) = (row.map { it.value!! }.average() - middle).let { off -> if (side == 0) off in -spread..spread else off * side <= spread }
        val after = some.filter { it.day >= spell.from }
        return (0..after.size - ROW).firstOrNull { i -> after.subList(i, i + ROW).let { row -> well(row) && row.last().day - row.first().day < APART } }?.let { (after[it].day - spell.from).toInt() }
    }

    private fun spread(values: List<Double>) = values.average().let { mean -> sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)) }

    private fun monday(day: Long) = LocalDate.ofEpochDay(day).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
    private fun date(day: Long) = LocalDate.ofEpochDay(day).format(DAY)
    private fun say(x: Double) = String.format(Locale.ROOT, "%.0f", x)
    private val DAY = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)
}
