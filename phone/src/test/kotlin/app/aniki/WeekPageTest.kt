package app.aniki

import app.aniki.engine.Figure
import app.aniki.engine.Known
import app.aniki.engine.Register
import app.aniki.engine.find.Event
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Stand
import app.aniki.engine.find.What
import app.aniki.ui.LinkWords
import app.aniki.ui.WeekStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.DayOfWeek
import java.time.LocalDate

/** S23: a page for each week that is over. */
class WeekPageTest {
    private val words = LinkWords(Register.own, { "day $it" }) { x, _ -> "${x.toInt()}" }
    private val monday = LocalDate.of(2026, 3, 2).toEpochDay()
    private val week = WeekStory.number(monday)
    private val measures = listOf("steps", "pickups").map { Register.own.measure(it)!! }

    private fun known(vararg figures: Figure): Known = object : Known by nobody() {
        override fun figures(measure: String) = figures.filter { it.measure == measure }.sortedBy { it.day }
    }

    /** Knows nothing, and nothing of it is asked but the figures. */
    private fun nobody() = Proxy.newProxyInstance(Known::class.java.classLoader, arrayOf(Known::class.java)) { _, method, _ -> error("${method.name} isn't needed") } as Known

    private fun figure(measure: String, day: Long, value: Double) = Figure(measure, day, value, "phone", 1.0, emptyMap())
    private fun usual(until: Long, days: Int = 60) = (1..days).map { figure("steps", until - it, 5_000.0 + it % 5 * 300) }.toTypedArray()
    private fun link(y: String, held: Boolean = false, vararg moves: Pair<Long, Stand>) = FoundLink("steps", y, 1, 1, Origin.SEARCH, false, held, 0, moves.lastOrNull()?.second ?: Stand.TRIAL, 0.96, 0.0, 90, moves.toList(), null, null, null, emptyList())
    private fun found(links: List<FoundLink>, events: List<Event> = emptyList()) = Found(0, monday + 30, links, events, null, 20)
    private fun of(known: Known, found: Found? = null, left: Set<String> = emptySet()) = WeekStory.of(week, known, found, left, measures, words)

    @Test
    fun aWeekGoesFromMondayToSundayAndIsListedOnceItIsOver() {
        assertEquals(DayOfWeek.MONDAY, LocalDate.ofEpochDay(WeekStory.dates(week).first).dayOfWeek)
        assertEquals(monday..monday + 6, WeekStory.dates(week))
        assertEquals(week, WeekStory.number(monday + 6))
        val known = known(figure("steps", monday - 1, 1.0), figure("steps", monday + 6, 1.0), figure("steps", monday + 7, 1.0))
        assertEquals("on Sunday it still goes on", listOf(week - 1), WeekStory.weeks(known, measures, monday + 6))
        assertEquals("on Monday it is there", listOf(week, week - 1), WeekStory.weeks(known, measures, monday + 7))
        val year = LocalDate.of(2025, 1, 1).toEpochDay()
        assertTrue(WeekStory.weeks(known(*(0L until 365).map { figure("steps", year + it, 1.0) }.toTypedArray()), measures, year + 400).size in 52..53)
    }

    @Test
    fun whatCameToStandAndWhatFadedStandInTheirWeek() {
        val links = listOf(
            link("sleep_hours", moves = arrayOf(monday + 6 to Stand.STANDS)), link("pickups", moves = arrayOf(monday - 40 to Stand.STANDS, monday to Stand.FADED)),
            link("screen_hours", moves = arrayOf(monday + 7 to Stand.STANDS)), link("woke", held = true, moves = arrayOf(monday to Stand.STANDS)), link("fell_asleep", moves = arrayOf(monday to Stand.STANDS)),
        )
        val events = listOf(Event(What.TRIP, monday - 3, monday + 1, emptyList(), emptyMap()), Event(What.HOME, monday - 9, monday - 8, emptyList(), emptyMap()))
        val told = of(known(*usual(monday + 7)), found(links, events), setOf("link:steps>fell_asleep>1"))
        assertEquals("day $monday to day ${monday + 6}", told.title)
        assertEquals(listOf("finding:steps>sleep_hours>1", "event:TRIP:${monday - 3}"), told.fresh.map { it.page })
        assertEquals(listOf("finding:steps>pickups>1" to "Faded"), told.changed.map { it.page to it.about })
        assertNull(told.quiet)
    }

    @Test
    fun aQuietWeekAndAnEmptyOneSaySo() {
        assertEquals("A week like most others.", of(known(*usual(monday + 7))).quiet)
        assertEquals("Nothing was recorded in this week.", of(known(*usual(monday))).quiet)
    }

    @Test
    fun atMostSixUnusualDaysTheFarthestFirst() {
        val wild = (0L until 7).map { figure("steps", monday + it, 40_000.0 + it * 1_000) }
        val told = of(known(*usual(monday), *wild.toTypedArray()))
        val title = Register.own.measure("steps")!!.title
        assertEquals(6, told.unusual.size)
        assertEquals("Sunday: $title, 46000" to "figure:steps:${monday + 6}", told.unusual.first().let { it.title to it.page })
        assertTrue(told.unusual.none { it.title.startsWith("Monday") })
    }
}
