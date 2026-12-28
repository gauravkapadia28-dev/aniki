package app.aniki.reader

import app.aniki.core.Entry
import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** R21, L1, L8, T5: windows become visits. On an invented clock, with invented screens. */
class VisitTest {
    private val visits = Visits { 60 }
    private val notes = mutableListOf<Note>()

    private fun at(ms: Long) = At(ms, START + ms)

    private fun page(
        vararg lines: String, title: String? = "Sample", named: Boolean = true, address: String? = null, whole: Boolean = true, pad: Boolean = false,
    ) = Read(lines.toList(), title, address, emptyList(), pad, whole, 0, 0, named && title != null)

    private fun read(ms: Long, read: Read, window: Int = 1, app: String = APP) {
        notes += visits.front(setOf(window) + listOfNotNull(1, 2).filter { visits[it] != null }, at(ms))
        notes += visits.read(window, app, read, at(ms))
    }

    private fun front(ms: Long, vararg windows: Int) {
        notes += visits.front(windows.toSet(), at(ms))
    }

    private fun finish(ms: Long) {
        notes += visits.endAll(at(ms))
    }

    private fun done(stream: String = "screen.pages"): List<Pair<Entry, Map<String, Any?>>> =
        notes.filterIsInstance<Done>().flatMap { it.entries }.filter { it.stream == stream }.map { it to Json.fields(Entry.text(it.enc, it.body)) }

    private fun words(): List<List<Any?>> = done("screen.text").map { (_, o) -> (o["lines"] as List<*>).map { (it as List<*>)[1] } }

    private fun name(i: Int) = "row ${'a' + i / 26}${'a' + i % 26}"

    @Test
    fun aScrollThroughFortyScreensGivesEachLineOnce() {
        for (screen in 0 until 40) read(screen * 2000L, page(*Array(10) { name(screen + it) }))
        finish(80_000)
        assertEquals(listOf(List(49) { name(it) }), words())
        val (pages, fields) = done().single()
        assertEquals(49L, fields["lines"])
        assertEquals(40L, fields["readings"])
        assertEquals(true, fields["whole"])
        assertEquals(START, pages.t0)
        assertEquals(START + 80_000, pages.t1)
        assertEquals(60, pages.zone)
        val (text, said) = done("screen.text").single()
        assertEquals("$APP|$START", text.key)
        assertEquals(pages.key, text.key)
        assertEquals(START, said["of"])
        assertEquals(pages.t0, text.t0)
        assertEquals(pages.t1, text.t1)
        assertEquals("the second at which a line first stood there", listOf(78L, name(48)), (said["lines"] as List<*>).last())
    }

    @Test
    fun aClockThatCountsUpForAnHourGivesTwentyLinesAVisit() {
        for (second in 0 until 3600 step 2) read(second * 1000L, page("%02d:%02d".format(second / 60, second % 60)))
        finish(3_600_000)
        assertEquals(listOf(20, 20), words().map { it.size })
        assertEquals(listOf(START to START + 1_800_000, START + 1_800_000 to START + 3_600_000), done().map { it.first.t0 to it.first.t1 })
    }

    @Test
    fun aChatOpenedTwiceGivesTwoEntriesThatStandByThemselves() {
        val chat = page("See you at the pond", "Bring the kite", title = "Robin")
        read(0, chat)
        front(10_000)
        front(16_000)
        read(60_000, chat)
        finish(70_000)
        assertEquals(List(2) { listOf("See you at the pond", "Bring the kite") }, words())
        assertNotEquals(done()[0].first.key, done()[1].first.key)
        assertEquals(START + 10_000, done()[0].first.t1)
    }

    @Test
    fun aBreakOfMoreThanFiveSecondsEndsAVisit() {
        read(0, page("one"))
        front(10_000, 9)
        assertEquals(15_001L, visits.due())
        front(15_000, 1)
        assertTrue("five seconds are no more than five", done().isEmpty())
        front(20_000)
        front(25_001)
        assertEquals(START + 20_000, done().single().first.t1)
        assertNull(visits[1])
    }

    @Test
    fun aVisitThatComesBackLateIsAnotherOne() {
        read(0, page("one"))
        front(10_000)
        read(20_000, page("one"))
        assertEquals(START + 10_000, done().single().first.t1)
        assertEquals(START + 20_000, visits[1]!!.begin)
    }

    @Test
    fun scrollingPastHeadingsStaysOneVisit() {
        read(0, page("Ducks", "a", title = "Ducks", named = false))
        read(2000, page("Geese", "b", title = "Geese", named = false))
        read(4000, page("c", title = null))
        finish(5000)
        assertEquals("Ducks", done().single().second["title"])
    }

    @Test
    fun anotherTitleOfTheWindowIsAnotherVisit() {
        read(0, page("a", title = "Heading", named = false))
        read(2000, page("a", title = "Robin"))
        read(4000, page("a", title = null))
        read(6000, page("a", title = "Heading", named = false))
        assertTrue(done().isEmpty())
        read(8000, page("b", title = "Kim"))
        finish(20_000)
        assertEquals(listOf("Robin", "Kim"), done().map { it.second["title"] })
    }

    @Test
    fun aNewAddressIsANewVisit() {
        read(0, page("a", title = null))
        read(2000, page("b", title = null, address = "example.com/ducks"))
        read(4000, page("c", title = null))
        assertTrue(done().isEmpty())
        read(6000, page("d", title = null, address = "example.com/geese"))
        finish(20_000)
        assertEquals(listOf("example.com/ducks", "example.com/geese"), done().map { it.second["address"] })
        assertEquals(listOf(listOf("a", "b", "c"), listOf("d")), words())
    }

    @Test
    fun anotherAppInTheSameWindowIsAnotherVisit() {
        read(0, page("a"))
        read(3000, page("b"), app = "com.example.other")
        finish(6000)
        assertEquals(listOf(APP, "com.example.other"), done().map { it.second["app"] })
    }

    @Test
    fun aFullSheetBeginsAVisitAtOnceThatTakesTheWholeReading() {
        fun long(i: Int) = name(i) + " " + "x".repeat(1990)
        read(0, page(*Array(20) { long(it) }))
        read(2000, page(*Array(20) { long(20 + it) }))
        finish(9000)
        assertEquals(listOf(30, 20), words().map { it.size })
        assertEquals(long(20), words()[1][0])
    }

    @Test
    fun whatHardlyWasThereAndShowedNothingIsNotKept() {
        read(0, page(title = "Empty"))
        finish(1999)
        assertTrue(done().isEmpty())
        read(10_000, page(title = "Empty", whole = false))
        finish(12_000)
        assertEquals(false, done().single().second["whole"])
        assertTrue(done("screen.text").isEmpty())
        read(20_000, page("a line"))
        finish(20_001)
        assertEquals(1, done("screen.text").size)
    }

    @Test
    fun anOpenVisitIsWrittenOnceAMinuteAndOnlyIfSomethingChanged() {
        read(0, page("a"))
        assertEquals(60_000L, visits.due())
        front(59_999, 1)
        assertTrue(notes.isEmpty())
        front(60_000, 1)
        assertEquals(1, notes.filterIsInstance<Open>().size)
        read(70_000, page("a"))
        front(130_000, 1)
        assertEquals("nothing new", 1, notes.size)
        assertEquals(30 * 60_000L, visits.due())
        read(140_000, page("b"))
        assertTrue("due at once, a minute having passed", visits.due()!! <= 140_000)
        front(140_000, 1)
        assertEquals(2, notes.filterIsInstance<Open>().size)
    }

    @Test
    fun anAppThatIsLeftOutLeavesNothing() {
        read(0, page("a"))
        read(1000, page("b"), window = 2, app = "com.example.other")
        assertEquals(listOf("$APP|$START"), visits.drop(setOf(APP)).map { (it as Drop).key })
        assertNull(visits[1])
        assertTrue(visits.refuse(2, "com.example.other", true, at(2000)).single() is Drop)
        read(3000, page("c"))
        assertTrue("what was there before another app came is kept", visits.refuse(1, "com.example.bank", true, at(9000)).single() is Done)
    }

    @Test
    fun twoWindowsSideBySideAreTwoVisitsWithKeysOfTheirOwn() {
        read(0, page("a"), window = 1)
        read(0, page("b"), window = 2)
        finish(10_000)
        assertEquals(listOf("$APP|$START", "$APP|${START + 1}"), done().map { it.first.key })
        assertEquals(listOf(listOf("a"), listOf("b")), words())
    }

    @Test
    fun tenAnnouncementsWithinOneSwipeAreOneScroll() {
        read(0, page("a"))
        for (i in 0 until 10) visits.scroll(1, i * 100L)
        assertEquals(1, visits[1]!!.scrolls)
        visits.scroll(1, 1_500)
        assertEquals(2, visits[1]!!.scrolls)
        visits.scroll(1, 1_700)
        assertEquals(2, visits[1]!!.scrolls)
        finish(3_000)
        assertEquals(2L, done().single().second["scrolls"])
    }

    @Test
    fun clicksOnANumberPadArentCounted() {
        read(0, page("1 2 3", pad = true))
        visits.tap(1, false)
        visits.tap(1, true)
        read(2000, page("4 5 6", pad = true))
        visits.tap(1, false)
        assertEquals(0, visits[1]!!.taps)
        read(4000, page("done"))
        visits.tap(1, false)
        finish(5000)
        val fields = done().single().second
        assertEquals(1L, fields["taps"])
        assertEquals(0L, fields["long_taps"])
    }

    @Test
    fun tapsAreCountedInAnOpenWindowAndNowhereElse() {
        visits.tap(1, false)
        read(0, page("a"))
        visits.tap(1, false)
        visits.tap(1, true)
        read(2000, page("b"))
        visits.tap(2, false)
        finish(3000)
        val fields = done().single().second
        assertEquals(1L, fields["taps"])
        assertEquals(1L, fields["long_taps"])
    }

    private companion object {
        const val APP = "com.example.notes"
        const val START = 1_700_000_000_000L
    }

    /** What is taken out of a title may change with the lines around it. That is no other window. */
    @Test
    fun theTitleAsItStandsDecidesAndNotTheCleanedOne() {
        notes += visits.read(1, APP, page("One", title = "Room 482913"), at(0), "Room 482913")
        notes += visits.read(1, APP, page("One", "Your code"), at(2_000), "Room 482913")
        finish(4_000)
        assertEquals(1, done().size)
    }
}
