package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlansTest {
    private val hour = 3_600_000L
    private fun event(id: Int, begin: Long, title: String, calendar: String = "Mine"): Entry {
        val json = Json.obj("title" to title, "calendar" to calendar)
        return Entry.packed("phone.calendar", begin, begin + hour, 0, 1, json, "$id@$begin#${Integer.toHexString(json.hashCode())}")
    }

    private fun said(e: Entry) = Json.fields(Entry.text(e.enc, e.body))

    /** As the ledger does it: what has a key that is there already isn't stored twice. */
    private fun ArrayList<Entry>.look(there: List<Entry>, now: Long, left: Set<String> = emptySet()): List<Entry> {
        val new = Plans.news(this, there, now, now + 336 * hour, left).filter { e -> none { it.key == e.key } }
        this += new
        return new
    }

    @Test
    fun whatIsNoLongerThereIsWrittenDownOnce() {
        val rehearsal = event(1, 10 * hour, "Rehearsal")
        val dinner = event(2, 20 * hour, "Dinner")
        val ledger = ArrayList<Entry>()
        assertEquals(2, ledger.look(listOf(rehearsal, dinner), 0).size)
        assertEquals("nothing new", 0, ledger.look(listOf(rehearsal, dinner), hour).size)
        val gone = ledger.look(listOf(dinner), 2 * hour).single()
        assertTrue(said(gone)["gone"] == true && gone.t0 == rehearsal.t0 && gone.key!!.startsWith("1@"))
        assertEquals("said once", 0, ledger.look(listOf(dinner), 3 * hour).size)
        assertEquals("what comes back is news", "Rehearsal", said(ledger.look(listOf(rehearsal, dinner), 4 * hour).single())["title"])
        assertEquals(0, ledger.look(listOf(rehearsal, dinner), 5 * hour).size)
        assertEquals("and it can go again", 1, ledger.look(listOf(dinner), 6 * hour).size)
    }

    @Test
    fun whatIsOverOrLeftOutIsNotGone() {
        val ledger = arrayListOf(event(1, 10 * hour, "Rehearsal"), event(2, 20 * hour, "Dinner", "Family"))
        assertEquals("it has begun, and the calendar shows no more than a day back", 0, ledger.look(emptyList(), 21 * hour).size)
        assertEquals("a calendar that was left out", 1, ledger.look(emptyList(), 5 * hour, setOf("Family")).size)
        val moved = event(1, 30 * hour, "Rehearsal")
        val again = arrayListOf(event(1, 10 * hour, "Rehearsal"))
        val news = again.look(listOf(moved), 5 * hour)
        assertEquals("a meeting that moved is gone here and there now", listOf(30 * hour, 10 * hour), news.map { it.t0 })
        assertEquals(listOf(null, true), news.map { said(it)["gone"] })
    }
}
