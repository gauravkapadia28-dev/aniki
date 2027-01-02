package app.aniki.engine

import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR
private const val FIRST = 19_000L

/** 6a.21: what kind of day it was, and the usual working hours. */
class KindOfDayTest {
    private fun gaps(days: Int = 400) = DoubleArray(days) { Double.NaN }

    private fun weekday(day: Long) = Math.floorMod(day + 3, 7L)

    private fun at(day: Long) = (day - FIRST).toInt()

    @Test
    fun eachKindAndADayWithoutOne() {
        val one = Planted(101)
        val home = gaps()
        val screen = gaps()
        val work = gaps()
        val meeting = gaps()
        val used = HashSet<Long>()
        fun pick(onWeekday: Boolean): Long {
            var day = FIRST + 5
            while (day < FIRST + one.days - 2) {
                if (day !in used && (weekday(day) < 5) == onWeekday) {
                    used += day
                    return day
                }
                day++
            }
            error("no day left")
        }
        val workDay = pick(true)
        work[at(workDay)] = 8.0
        home[at(workDay)] = 12.0
        screen[at(workDay)] = 2.0
        val meetingDay = pick(true)
        meeting[at(meetingDay)] = 2.0
        home[at(meetingDay)] = 12.0
        val freeDay = pick(false)
        home[at(freeDay)] = 12.0
        screen[at(freeDay)] = 4.0
        val awayDay = pick(false)
        home[at(awayDay)] = 0.0
        val noKind = pick(false)
        val known = one.known(mapOf("home_hours" to home, "screen_hours" to screen, "work_hours" to work, "meeting_hours" to meeting))
        val kinds = known.kinds
        assertEquals(DayKind.WORK, kinds[workDay])
        assertEquals(DayKind.WORK, kinds[meetingDay])
        assertEquals(DayKind.FREE, kinds[freeDay])
        assertEquals(DayKind.AWAY, kinds[awayDay])
        assertFalse("a day without readings has no kind", kinds.containsKey(noKind))
    }

    @Test
    fun weekdaysAreWorkWithoutAWorkPlaceUnlessHoliday() {
        val one = Planted(102)
        val home = gaps()
        val weekdays = (FIRST + 5 until FIRST + one.days - 2).filter { weekday(it) < 5 }
        val notHoliday = weekdays[0]
        val holiday = weekdays[1]
        val freeHoliday = weekdays[2]
        home[at(freeHoliday)] = 12.0
        val base = one.known(mapOf("home_hours" to home))
        val known = object : Known by base {
            override val holidays: Set<Long> = setOf(holiday, freeHoliday)
            override val kinds get() = KindOfDay.kinds(this)
        }
        val kinds = known.kinds
        assertEquals(DayKind.WORK, kinds[notHoliday])
        assertFalse("a holiday without readings has no kind", kinds.containsKey(holiday))
        assertEquals(DayKind.FREE, kinds[freeHoliday])
    }

    @Test
    fun aWeekAbroadIsAway() {
        val one = Planted(103)
        val home = DoubleArray(one.days) { 12.0 }
        val start = FIRST + 60
        val week = (0 until 7).map { start + it }
        val sleeps = ArrayList<Episode>()
        val stays = ArrayList<Episode>()
        for (date in week) {
            val woke = date * DAY + 7 * HOUR
            sleeps += Episode(Kind.SLEEP, woke - 8 * HOUR, woke, 1.0)
            stays += Episode(Kind.STAY, woke - 9 * HOUR, woke + HOUR, 1.0, "2")
        }
        val known = one.known(mapOf("home_hours" to home), episodes = sleeps + stays)
        val kinds = known.kinds
        for (date in week) assertEquals("day $date", DayKind.AWAY, kinds[date])
        assertNotEquals("the day after is at home again", DayKind.AWAY, kinds[week.last() + 1])
    }

    private fun workLife(seed: Long, count: Int, target: Long, free: Long? = null): Known {
        val one = Planted(seed)
        val work = gaps()
        val home = gaps()
        val stays = ArrayList<Episode>()
        val dates = (target - 50 until target - 40).take(count).toList()
        for ((i, date) in dates.withIndex()) {
            work[at(date)] = 8.0
            val start = 9 + if (i < 5) 0 else 1
            val end = 17 + if (i < 5) 0 else 1
            stays += Episode(Kind.STAY, date * DAY + start * HOUR, date * DAY + end * HOUR, 1.0, "1")
        }
        work[at(target)] = 8.0
        if (free != null) home[at(free)] = 12.0
        return one.known(
            mapOf("work_hours" to work, "home_hours" to home, "any" to DoubleArray(one.days) { 1.0 }),
            episodes = stays, stays = mapOf(Role.WORK to stays),
        )
    }

    @Test
    fun workingHoursNeedTenWorkingDays() {
        val target = FIRST + 120
        val nine = workLife(104, 9, target)
        assertNull("nine days are too few", nine.workingHours(target))
        val free = target + 1
        val ten = workLife(105, 10, target, free)
        assertEquals(DayKind.WORK, ten.kinds[target])
        assertEquals(DayKind.FREE, ten.kinds[free])
        assertEquals(9.5 to 17.5, ten.workingHours(target))
        assertNull("a free day has no working hours", ten.workingHours(free))
        assertEquals((target * DAY + (17.5 * HOUR).toLong()), ten.endOfWork(target))
        assertNull(ten.endOfWork(free))
    }

    @Test
    fun endOfWorkTakesTheLastStayOrMeeting() {
        val one = Planted(106)
        val date = FIRST + 80
        val work = gaps()
        work[at(date)] = 8.0
        val stay = Episode(Kind.STAY, date * DAY + 9 * HOUR, date * DAY + 15 * HOUR, 1.0, "1")
        val meeting = Episode(Kind.MEETING, date * DAY + 16 * HOUR, date * DAY + 17 * HOUR, 1.0)
        val known = one.known(mapOf("work_hours" to work), episodes = listOf(stay, meeting), stays = mapOf(Role.WORK to listOf(stay)))
        assertEquals(date * DAY + 17 * HOUR, known.endOfWork(date))
    }

    private class OneKnown(private val known: Known) : Results {
        var done: Result? = null
        override fun known(side: Side) = known
        override fun stamp(side: Side) = "one"
        override fun stamps(): Map<Pair<String, Side>, String> = emptyMap()
        override fun begun(): Map<Pair<String, Side>, Long> = emptyMap()
        override fun begin(method: String, side: Side) {}
        override fun put(result: Result, stamp: String) {
            done = result
        }
        override fun last(method: String, side: Side): Result? = done
        override fun other(method: String, side: Side, choice: String, result: Result?, stamp: String) {}
        override fun keep(methods: Set<String>) {}
    }

    private fun register(compute: String): Register {
        val measure = mapOf(
            "id" to "any", "title" to "Any", "unit" to "number", "high" to "much of it", "low" to "little of it",
            "ways" to listOf(mapOf("id" to "one", "title" to "one", "from" to "steps", "take" to "sum", "seen" to listOf(mapOf("source" to "steps")))),
        )
        val method = mapOf(
            "id" to "probe", "title" to "Probe", "question" to "?", "reads" to listOf("any"), "compute" to compute,
            "view" to "day", "days" to 1, "expects" to "something", "origin" to "a test",
        )
        return Register.of(mapOf("body" to Json.write(mapOf("measures" to listOf(measure), "methods" to listOf(method)))), setOf(compute)).also {
            assertEquals(emptyList<Refused>(), it.refused)
        }
    }

    private fun throughNight(known: Known, date: Long): Result {
        val computations = mapOf(
            "probe" to Computation { work ->
                val k = work.known
                mapOf(
                    "kind" to k.kinds[date]?.name,
                    "hours" to k.workingHours(date)?.let { listOf(it.first, it.second) },
                    "end" to k.endOfWork(date),
                    "holidays" to k.holidays.toList(),
                )
            },
        )
        val results = OneKnown(known)
        assertEquals(0, Night(register("probe"), results, computations).work())
        return checkNotNull(results.done)
    }

    @Test
    fun theNewMembersPassThroughNight() {
        val target = FIRST + 120
        val known = workLife(107, 10, target, target + 1)
        val result = throughNight(known, target)
        assertEquals(Standing.RUNS, result.standing)
        assertEquals("WORK", result.says["kind"])
        assertEquals(listOf(9.5, 17.5), result.says["hours"])
        assertEquals(target * DAY + (17.5 * HOUR).toLong(), result.says["end"])
        assertEquals(emptyList<Long>(), result.says["holidays"])
    }

    @Test
    fun chosenPassesTheNewMembersOn() {
        val target = FIRST + 120
        val known = workLife(108, 10, target, target + 1)
        val chosen = Chosen(known) { true }
        assertEquals(known.kinds, chosen.kinds)
        assertEquals(known.holidays, chosen.holidays)
        assertEquals(known.workingHours(target), chosen.workingHours(target))
        assertEquals(known.endOfWork(target), chosen.endOfWork(target))
    }
}
