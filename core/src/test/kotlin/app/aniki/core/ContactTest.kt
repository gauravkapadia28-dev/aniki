package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P2, T5: which name belongs to which number. The people and the numbers are invented. */
class ContactTest {
    /** Stands in for Android: the last nine digits, or all where there are fewer. */
    private fun same(a: String, b: String): Boolean = listOf(a, b).map { n -> n.filter { it.isDigit() }.trimStart('0').takeLast(9) }.let { (x, y) -> x == y }
    private fun of(vararg rows: Pair<String, String>) = Contact.of(rows.toList(), ::same)
    private fun news(now: List<Contact>, vararg kept: Contact) = Contact.news(now, kept.toList())

    @Test
    fun oneNameHasAllItsNumbersEachOnce() {
        assertEquals(listOf(Contact("Robin", listOf("0555 000 1234", "0555 000 9999")), Contact("Kim", listOf("0555 000 7777"))), of("Robin" to "0555 000 9999", "Robin" to "0555 000 1234", "Kim" to "0555 000 7777", "Robin" to "+99 555 000 1234"))
    }

    @Test
    fun aNumberUnderTwoNamesTiesNobody() {
        val all = of("Robin" to "0555 000 1234", "Kim" to "+99 555 000 1234", "Kim" to "0555 000 7777")
        assertEquals(listOf(Contact("Robin", emptyList(), listOf("0555 000 1234")), Contact("Kim", listOf("0555 000 7777"), listOf("+99 555 000 1234"))), all)
        assertEquals(setOf("Robin"), Contact.alike(setOf("Robin"), all, ::same))
        assertEquals("one who never had a number of their own isn't kept", listOf("Kim"), news(all).map { it.name })
        val anew = news(all, Contact("Robin", listOf("0555 000 1234")))
        assertEquals("one who had is told anew, and of Kim nothing that wasn't known", listOf(Contact("Robin", emptyList(), listOf("0555 000 1234")), Contact("Kim", listOf("0555 000 7777"))), anew)
        assertEquals("what two have now goes with neither", emptySet<String>(), Contact.former(setOf("Robin"), listOf(Contact("Robin", listOf("0555 000 1234"))) + anew, ::same))
    }

    @Test
    fun onlyThoseWhoAreKnownAreMet() {
        val all = of("Robin" to "0555 000 1234", "Kim" to "0555 000 7777", "Lee" to "0555 000 8888")
        assertEquals(listOf("Robin", "Kim"), Contact.met(all, setOf("Kim", "kIm"), listOf("+995550001234", "Example Bank", "12345"), ::same).map { it.name })
        assertTrue("letter for letter", Contact.met(all, setOf("lee", "Le"), emptyList(), ::same).isEmpty())
    }

    @Test
    fun whatHasNotChangedIsNoNews() {
        val robin = Contact("Robin", listOf("0555 000 1234"))
        assertTrue(news(listOf(robin), robin).isEmpty())
        assertEquals(listOf(robin), news(listOf(robin), Contact("Robin", listOf("0555 000 1111"))))
    }

    /** The old name is no longer in the contacts, but it is in the ledger, and both have the same number. */
    @Test
    fun aChangedNameTiesTheOldAndTheNew() {
        val kept = listOf(Contact("Robin", listOf("0555 000 1234")), Contact("Robin Example", listOf("+99 555 000 1234", "0555 000 2222")), Contact("Kim", listOf("0555 000 7777")))
        val all = setOf("Robin", "Robin Example", "0555 000 1234", "+99 555 000 1234", "0555 000 2222")
        assertEquals(all, Contact.alike(setOf("Robin"), kept, ::same))
        assertEquals(all + "00995550002222", Contact.alike(setOf("00995550002222"), kept, ::same))
        assertEquals(setOf("Lee"), Contact.alike(setOf("Lee"), kept, ::same))
    }

    /** L6 */
    @Test
    fun aNumberSomebodyUsedToHaveIsTheirsUntilItIsAnothers() {
        val first = Contact("Robin", listOf("0555 000 1234", "0555 000 2222"))
        val seen = listOf(first, Contact("Kim", listOf("0555 000 7777")), Contact("Robin", listOf("0555 000 9999")))
        assertEquals(setOf("0555 000 1234", "0555 000 2222", "0555 000 9999"), Contact.former(setOf("Robin"), seen, ::same))
        assertEquals(setOf("0555 000 1234", "0555 000 9999"), Contact.former(setOf("Robin"), seen + Contact("Lee", listOf("+99 555 000 2222")), ::same))
        assertEquals("one that came back is theirs again", setOf("0555 000 1234", "0555 000 2222"), Contact.former(setOf("Robin"), listOf(Contact("Lee", listOf("0555 000 2222")), first), ::same))
    }

    /** L6: a page of a person names every number they ever had. */
    @Test
    fun aNumberThatWentToSomebodyElseDoesNotTieThem() {
        val now = listOf(Contact("Robin", listOf("0555 000 2222")), Contact("Kim", listOf("0555 000 1234", "0555 000 7777")))
        assertEquals(setOf("Robin", "0555 000 2222"), Contact.alike(setOf("Robin", "+99 555 000 1234"), now, ::same))
        assertEquals("the number alone is Kim's", setOf("0555 000 1234", "Kim", "0555 000 7777"), Contact.alike(setOf("0555 000 1234"), now, ::same))
        val both = listOf(Contact("Robin", emptyList(), listOf("0555 000 1234")), Contact("Kim", listOf("0555 000 7777")))
        assertEquals("nor does a line that two share now", setOf("Robin"), Contact.alike(setOf("Robin", "0555 000 1234"), both, ::same))
    }

    @Test
    fun whoeverIsLeftOutIsSoHoweverTheNumberIsWritten() {
        val out = LeftOut(setOf("Robin", "0555 000 1234", "321"), ::same)
        assertTrue("Robin" in out && "0555 000 1234" in out && "+995550001234" in out && "321" in out)
        assertFalse("Kim" in out || "0555 000 1235" in out || "00321" in out || null in out || "" in out)
    }

    /** R11, T5: a messages app that knows no name shows the number, in a way of its own. */
    @Test
    fun aNotificationWithTheNumberOfSomebodyLeftOutIsNotKept() {
        val notices = Notices(::same) { 0 }.apply { withoutPeople = setOf("Robin", "0555 000 1234") }
        fun post(title: String, id: String) = notices.posted(Posted(id, "com.example.chat", 1_000, kind = "msg", title = title, text = "Hello"))
        assertTrue(post("+99 555 000 1234", "a").isEmpty() && post("Robin", "b").isEmpty())
        assertEquals(2, post("0555 000 7777", "c").size)
    }
}
