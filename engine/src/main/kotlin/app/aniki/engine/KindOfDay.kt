package app.aniki.engine

private const val HOUR = 3_600_000L
private const val LAST_WORKING_DAYS = 56
private const val FEWEST_WORKING_DAYS = 10

/** What a day was: a working day, a free one, or a day away from home. */
enum class DayKind { WORK, FREE, AWAY }

/** Works out the kinds of days, and the usual working hours around them. */
object KindOfDay {
    /**
     * Which kind each day was, as far as its readings say. A day without one is left out. As things looked [then], a place of
     * work that was only found later says nothing about a day.
     */
    fun kinds(known: Known, then: Boolean = false): Map<Long, DayKind> {
        val home = byDay(known, "home_hours")
        val screen = byDay(known, "screen_hours")
        val work = byDay(known, "work_hours")
        val meeting = byDay(known, "meeting_hours")
        val found = known.stays(Role.WORK).minOfOrNull { it.from }
        val holidays = known.holidays
        val nights = Nights(known)
        val out = LinkedHashMap<Long, DayKind>()
        for (day in known.days) {
            val date = day.number
            val workPlace = found != null && (!then || found < day.to)
            val away = (home[date] != null && home[date] == 0.0) || nights.away(day) == true
            val kind = when {
                away -> DayKind.AWAY
                (work[date] ?: Double.NEGATIVE_INFINITY) >= 2.0 -> DayKind.WORK
                Rhythms.weekday(date) < 5 && (meeting[date] ?: Double.NEGATIVE_INFINITY) >= 2.0 -> DayKind.WORK
                !workPlace && Rhythms.weekday(date) < 5 && date !in holidays -> DayKind.WORK
                home[date] != null || screen[date] != null -> DayKind.FREE
                else -> null
            }
            if (kind != null) out[date] = kind
        }
        return out
    }

    /**
     * The usual hours of work on [day], as hours of the clock: the median beginning and end of the working days among
     * the 56 before it. Null on a free day, and with fewer than ten such days.
     */
    fun workingHours(known: Known, day: Long): Pair<Double, Double>? {
        val kinds = known.kinds
        if (kinds[day] == DayKind.FREE) return null
        val byDay = workEpisodes(known).groupBy { known.zones.day(it.from) }
        val begins = ArrayList<Double>()
        val ends = ArrayList<Double>()
        for (date in day - LAST_WORKING_DAYS until day) {
            if (kinds[date] != DayKind.WORK) continue
            val some = byDay[date]?.sortedBy { it.from } ?: continue
            begins += known.zones.hour(some.first().from)
            ends += known.zones.hour(some.last().to)
        }
        if (begins.size < FEWEST_WORKING_DAYS) return null
        return begins.median() to ends.median()
    }

    /** The end of the last stay at work or meeting on [day]. Without one, on a working day, the usual end. */
    fun endOfWork(known: Known, day: Long): Long? {
        val some = workEpisodes(known).filter { known.zones.day(it.from) == day }.sortedBy { it.from }
        some.lastOrNull()?.let { return it.to }
        if (known.kinds[day] != DayKind.WORK) return null
        val usual = workingHours(known, day) ?: return null
        return known.zones.time(day, usual.second)
    }

    private fun byDay(known: Known, measure: String): Map<Long, Double> =
        known.figures(measure).filter { it.valid }.associate { it.day to it.value!! }

    private fun workEpisodes(known: Known): List<Episode> = known.stays(Role.WORK) + known.episodes(Kind.MEETING)

    private class Nights(known: Known) {
        private val sleeps = known.episodes(Kind.SLEEP).filter { it.length > 0 }.sortedBy { it.to }
        private val home = known.stays(Role.HOME)
        private val stays = known.episodes(Kind.STAY).filter { it.what != null }

        /** Whether the night with which [day] began was surely spent elsewhere, or surely at home, or unknown. */
        fun away(day: Day): Boolean? {
            val sleep = sleeps.since(day.from - HOUR).takeWhile { it.to <= day.from + HOUR }.maxByOrNull { it.length } ?: return null
            val night = Span(sleep.from, sleep.to)
            fun covered(some: List<Episode>) = some.any { Span(it.from, it.to).shared(night) * 2 > sleep.length }
            return if (covered(home)) false else if (covered(stays)) true else null
        }

        /** Those that ended at [from] or later. */
        private fun List<Episode>.since(from: Long) = subList(binarySearch { if (it.to < from) -1 else 1 }.let { -it - 1 }, size)
    }
}
