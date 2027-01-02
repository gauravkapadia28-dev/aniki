package app.aniki.engine

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * The days that a method can be worked out from, beside all of them (E31): those of the present phase, and those like
 * now, which are the present phase, earlier stretches of the same kind of phase and the same weeks of earlier years.
 * The phases are those of [METHOD], of the same side. The present one began on [since], [alike] are the earlier ones of
 * its kind, and [today] is the newest day there is.
 */
class Choices private constructor(private val since: Long, private val alike: List<LongRange>, private val today: Long) {
    /** Changes when the phases say something else about which days these are. The season moves with the chapters. */
    val key get() = "$since" + alike.joinToString("") { ",${it.first}-${it.last}" }

    fun has(choice: String, day: Long): Boolean = when (choice) {
        Forecasts.PHASE -> day >= since
        Forecasts.LIKE -> day >= since || kind(day) || season(day)
        else -> true
    }

    private fun kind(day: Long) = alike.any { day in it }

    private fun season(day: Long): Boolean {
        val years = ((today - day) / YEAR).roundToLong()
        return years >= 1 && abs(today - day - years * YEAR) <= AROUND
    }

    /** Which [days] of a choice these are, in words. Only what some of them are there for is named. */
    fun words(choice: String, days: Collection<Long>): String {
        val start = LocalDate.ofEpochDay(since)
        val from = "since " + start.format(if (start.year == LocalDate.ofEpochDay(today).year) DATE else WITH_YEAR)
        if (choice != Forecasts.LIKE) return from
        val more = listOfNotNull(
            "earlier stretches like this one".takeIf { days.any { it < since && kind(it) } },
            "the same weeks of earlier years".takeIf { days.any { it < since && !kind(it) } },
        )
        return if (more.isEmpty()) from else "$from, ${more.dropLast(1).joinToString("") { "$it, " }}and ${more.last()}"
    }

    companion object {
        const val METHOD = "phases_of_life"

        /** Below this it isn't sure enough that there are phases at all. */
        private const val SURE = 0.7

        /** A result that is older than this says too little of which phase it is now. */
        private const val STALE = 14

        /** So many days before and after today's date in an earlier year. */
        private const val AROUND = 45
        private const val YEAR = 365.2425
        private val DATE = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)
        private val WITH_YEAR = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

        /**
         * From the last result of [METHOD], which may be from an earlier night, or null where only all days will do:
         * where there is none that is sure enough of phases, or it doesn't reach near [today].
         */
        fun of(phases: Result?, method: Method?, today: Long?): Choices? {
            if (phases == null || method == null || today == null || phases.standing != Standing.RUNS || phases.version != method.version) return null
            val says = phases.says
            if (says["says"] != Phases.PHASES || ((says["sure"] as? Number)?.toDouble() ?: 0.0) < SURE) return null
            val to = phases.to ?: return null
            if (today - to !in 0..STALE) return null
            val began = (says["began"] as? List<*>)?.map { row -> (row as List<*>).map { (it as Number).toLong() } } ?: return null
            val now = (says["now"] as? Number)?.toLong() ?: return null
            val (since, kind) = began.lastOrNull() ?: return null
            if (kind != now || since > today) return null
            return Choices(since, began.zipWithNext().filter { (a, _) -> a[1] == now }.map { (a, b) -> a[0] until b[0] }, today)
        }
    }
}

/**
 * Two more choices of days that need no phases (E33): the last two to six months, and the last 28 days. They are rivals of all days, and take no day
 * away from anybody else (E30).
 */
internal object Stretches {
    /** So many days a stretch can have. */
    val LENGTHS = listOf(60, 90, 120, 150, 180)

    /** So many days tell which length did best. */
    private const val JUDGED = 28

    /** Only a method that needs no more days than this can be worked out from 28. */
    const val FEW = 14

    /**
     * How many days a stretch of these [figures] has on the date [today]: as many as gave the best ranges of what is usual for the last 28 days before
     * the last Sunday, each from the days before it. Of two that did alike the longer one. It stays until the next Sunday. Null where no length has days enough.
     */
    fun length(figures: List<Figure>, today: Long): Int? {
        val sunday = today - Math.floorMod(today - 3, 7L)
        val alike = Usual.like(figures.filter { it.day < sunday })
        val judged = alike.takeLast(JUDGED)
        if (judged.size < JUDGED) return null
        return LENGTHS.mapNotNull { n ->
            val scores = judged.map { one ->
                val usual = Usual.of(alike.between(one.day - n, one.day)) ?: return@mapNotNull null
                Forecasts.interval(usual.low, usual.high, one.value!!)
            }
            n to scores.average()
        }.minWithOrNull(compareBy({ it.second }, { -it.first }))?.first
    }

    private fun List<Figure>.between(from: Long, until: Long): List<Figure> {
        fun at(day: Long) = binarySearch { if (it.day < day) -1 else 1 }.let { -it - 1 }
        return subList(at(from), at(until))
    }

    /** The date on which the last 28 days begin for which each of these [inputs] has a figure, or null before there are as many. */
    fun last(inputs: List<List<Figure>>): Long? {
        val days = inputs.map { some -> some.map { it.day } }.reduce { a, b -> a.intersect(b.toSet()).toList() }.sorted()
        return if (days.size <= JUDGED) null else days[days.size - JUDGED]
    }

    fun words(length: Int) = "the last ${(length / 30.0).roundToLong()} months"
    const val LAST = "the last $JUDGED days"
}

/** What a method can look at when it takes only the days that [has] lets through. The others are unknown to it. The calendar stays as it is. */
internal class Chosen(private val all: Known, private val has: (Long) -> Boolean) : Known by all {
    override fun figures(measure: String) = all.figures(measure).filter { has(it.day) }
    override fun hours(name: String) = all.hours(name).filterKeys(has)
    override fun rows(name: String) = all.rows(name).let { some -> Dated(some.keys.filter(has), some::getValue) }
    override fun without(source: String, measure: String) = all.without(source, measure).filter { has(it.day) }
    override val foretold get() = all.foretold
}
