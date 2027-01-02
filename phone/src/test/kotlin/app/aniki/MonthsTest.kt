package app.aniki

import app.aniki.ui.Lit
import app.aniki.ui.Months
import app.aniki.ui.Moved
import app.aniki.ui.Sizes
import app.aniki.ui.Stretch
import app.aniki.ui.bytes
import app.aniki.ui.months
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR
private const val MB = 1_000_000L

/** S15, R18: what the page says of Android's own totals. A date is the number of its day here. */
class MonthsTest {
    /** A stretch from day [from] on, with so many minutes a day. */
    private fun stretch(from: Long, minutes: Long, days: Long = 30) = Stretch(from * DAY, (from + days) * DAY, listOf("Chat" to minutes * MIN * days * 2 / 3, "Maps" to minutes * MIN * days / 3))
    private fun told(vararg all: Stretch, years: List<Stretch> = emptyList(), data: List<Moved> = emptyList()): Months = months(all.toList(), years, data) { "day ${it / DAY}" }!!

    @Test
    fun theSentenceComparesTheLastTwoStretches() {
        assertEquals("3 h a day in the 30 days from day 30, 30 min less than in the stretch before.", told(stretch(0, 210), stretch(30, 180)).says)
        assertEquals("3 h a day in the 30 days from day 30, 1 h more than in the stretch before.", told(stretch(0, 120), stretch(30, 180)).says)
        assertEquals("3 h a day in the 30 days from day 30, about as much as in the stretch before.", told(stretch(0, 183), stretch(30, 180)).says)
        assertEquals("3 h a day in the 30 days from day 30.", told(stretch(30, 180)).says)
        assertNull(months(emptyList(), listOf(stretch(0, 100, 365)), emptyList()) { "" })
    }

    @Test
    fun aStretchThatWasCutShortIsDividedByItsOwnDays() {
        val told = told(stretch(0, 180), stretch(30, 180, days = 12))
        assertEquals("3 h a day in the 12 days from day 30, about as much as in the stretch before.", told.says)
        assertEquals(listOf(1.0, 1.0), told.columns.all)
        assertEquals("day 30 to day 41", told.span)
    }

    @Test
    fun thereAreSixColumnsAtMostAndTheAppsAreThoseOfTheNewest() {
        val told = told(*(0L until 8).map { stretch(it * 30, 60 + it) }.reversed().toTypedArray())
        assertEquals((2..7).map { "day ${it * 30}" }, told.columns.names.map { it.second })
        assertEquals(listOf("Chat", "Maps"), told.apps.map { it.first })
        assertEquals(1.0, told.columns.all.last()!!, 0.0)
    }

    @Test
    fun whatIsntKnownIsntThere() {
        val bare = told(stretch(400, 100))
        assertTrue(bare.data.isEmpty() && bare.back.isEmpty())
        val years = listOf(stretch(-330, 90, days = 365), stretch(35, 120, days = 365), stretch(400, 100, days = 365))
        assertEquals("a year that begins with the first column says nothing new", listOf("365 days from day 35" to "2 h a day", "365 days from day -330" to "1 h 30 min a day"), told(stretch(400, 100), years = years).back)
    }

    /** 72.6: what an app holds by itself counts only from one look to another that is 28 days older, and an app that is new hasn't grown. */
    @Test
    fun theAppsThatGrewAreNamed() {
        fun grown(vararg some: Sizes) = months(emptyList(), emptyList(), emptyList(), sizes = some.toList(), called = { it.replaceFirstChar(Char::uppercase) }) { "day ${it / DAY}" }?.grown.orEmpty().map { Triple(it.title, it.about, it.end) }
        val first = Sizes(0, mapOf("chat" to 400 * MB, "maps" to 900 * MB, "game" to 50 * MB))
        // A look names only what has changed since the one before.
        val later = listOf(Sizes(7 * DAY, mapOf("maps" to 1_000 * MB)), Sizes(14 * DAY, emptyMap()), Sizes(28 * DAY, mapOf("chat" to 500 * MB, "maps" to 1_240 * MB, "game" to 20 * MB, "new" to 3_000 * MB)))
        assertEquals(listOf(Triple("Maps", "now 1.2 GB", "340 MB more"), Triple("Chat", "now 500 MB", "100 MB more")), grown(first, *later.toTypedArray()))
        assertEquals("with no look 28 days older nothing is said", emptyList<Any>(), grown(*later.toTypedArray()))
        assertEquals("the older look is the last one by then", listOf(Triple("Maps", "now 1.2 GB", "240 MB more")), grown(first, later[0], Sizes(35 * DAY, mapOf("maps" to 1_240 * MB))))
        assertEquals(emptyList<Any>(), grown(first))
        assertEquals("a year's growth isn't that of four weeks", emptyList<Any>(), grown(first, Sizes(365 * DAY, mapOf("maps" to 5_000 * MB))))
    }

    @Test
    fun theScreenHasTwoLinesOfItsOwn() {
        fun lines(vararg some: Lit) = months(listOf(stretch(30, 180)), emptyList(), emptyList(), some.toList()) { "day ${it / DAY}" }!!.screen.map { Triple(it.title, it.about, it.end) }
        fun lit(from: Long, hours: Long?, times: Long?, days: Long = 30) = Lit(from * DAY, (from + days) * DAY, hours?.let { it * HOUR * days }, times?.let { it * days })
        assertEquals("only the newest stretch counts", listOf(Triple("The screen was on", "", "4 h a day"), Triple("You unlocked the phone", "", "63 times a day")), lines(lit(0, 5, 70), lit(30, 4, 63)))
        assertEquals("another stretch than that of the apps says so", listOf(Triple("You unlocked the phone", "day 20 to day 31", "once a day")), lines(lit(20, null, 1, days = 12)))
        assertTrue("what Android has no total of has no line", lines(lit(30, null, null)).isEmpty() && lines().isEmpty())
    }

    @Test
    fun theScreenDoesWithoutTheApps() {
        fun told(vararg some: Lit) = months(emptyList(), emptyList(), emptyList(), some.toList()) { "day ${it / DAY}" }
        val one = told(Lit(0, 30 * DAY, 60 * HOUR, 10))!!
        assertTrue(one.columns.all.isEmpty() && one.apps.isEmpty())
        assertEquals(listOf("day 0 to day 29" to "2 h a day", "day 0 to day 29" to "less than once a day"), one.screen.map { it.about to it.end })
        assertEquals("0 times a day", told(Lit(0, 30 * DAY, null, 0))!!.screen.single().end)
        assertNull(told())
        assertNull(told(Lit(0, 30 * DAY, null, null)))
    }

    @Test
    fun theDataSayWhatStandsOut() {
        val told = told(
            stretch(0, 100),
            data = listOf(
                Moved("Video", false, 1_150 * MB, 50 * MB), Moved("Photos", false, 100 * MB, 200 * MB), Moved("Photos", true, 0, 100 * MB),
                Moved("Maps", true, 60 * MB, 10 * MB), Moved("Notes", true, 1 * MB, 9 * MB), Moved("A", false, 5 * MB, 0), Moved("B", false, 4 * MB, 0), Moved("C", false, 0, 0),
            ),
        )
        assertEquals(listOf("Video", "Photos", "Maps", "Notes", "A"), told.data.map { it.app })
        assertEquals(listOf("", "sent 300 MB", "on mobile data", "sent 9 MB, on mobile data", ""), told.data.map { it.about })
        assertEquals(listOf("1.2 GB", "400 MB"), told.data.take(2).map { bytes(it.bytes) })
    }
}
