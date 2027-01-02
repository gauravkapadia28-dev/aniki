package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** R11 and R13, with invented apps and people. */
class NoticesTest {
    private val noon = 1_797_908_400_000L
    private val minute = 60_000L
    private val notices = Notices { 570 }

    private fun List<Entry>.of(stream: String) = filter { it.stream == stream }.map { Entry.text(it.enc, it.body) }

    private fun message(at: Long, vararg lines: Pair<String?, String>) = Posted(
        "0|com.example.chat|1|sam|10100", "com.example.chat", at, kind = "msg", channel = "messages", title = "Sam", text = lines.last().second, loud = true,
        lines = lines.mapIndexed { i, (who, text) -> Posted.Line(who, text, noon + i * minute) },
    )

    @Test
    fun keepsWhoAndWhenApartFromTheWords() {
        val made = notices.posted(Posted("k1", "com.example.mail", noon, kind = "email", title = "Robin", text = "The minutes of the meeting"))
        assertEquals(listOf("""{"id":"k1@$noon","app":"com.example.mail","kind":"email","from":"Robin"}"""), made.of("phone.notices"))
        assertEquals(listOf("""{"of":"k1@$noon","text":"The minutes of the meeting"}"""), made.of("phone.notice_words"))
        assertTrue(made.all { it.t0 == noon && it.zone == 570 && it.key == "k1@$noon" })
        val parcel = notices.posted(Posted("k2", "com.example.shop", noon, title = "Your parcel is here", text = "Left with a neighbour"))
        assertTrue("what isn't from a person has a headline, not a sender", """"from"""" !in parcel.of("phone.notices").single() && "parcel" in parcel.of("phone.notice_words").single())
    }

    @Test
    fun aConversationGivesEachMessageOnce() {
        assertEquals(1, notices.posted(message(noon, "Sam" to "Are you there?")).of("phone.notices").size)
        assertEquals("shown again without news", 0, notices.posted(message(noon + 1, "Sam" to "Are you there?")).size)
        val more = notices.posted(message(noon + 3 * minute, "Sam" to "Are you there?", null to "Yes", "Sam" to "Good"))
        assertEquals(listOf("Yes", "Good"), more.of("phone.notice_words").map { Regex(""""text":"(\w+)"""").find(it)!!.groupValues[1] })
        assertEquals("the owner's own answer is marked", listOf(true, false), more.of("phone.notices").map { """"own":true""" in it })
        assertEquals("each at its own time", listOf(noon + minute, noon + 2 * minute), more.filter { it.stream == "phone.notices" }.map { it.t0 })
        // It was dismissed, and the next message brings the old ones along. They carry the same key, so the ledger has them only once.
        notices.removed("0|com.example.chat|1|sam|10100", "com.example.chat", 2, noon + 4 * minute)
        val again = notices.posted(message(noon + 5 * minute, "Sam" to "Are you there?", null to "Yes"))
        assertEquals(more.first().key, again.last().key)
    }

    @Test
    fun whatStaysOnTheScreenIsKeptNowAndThen() {
        var kept = 0
        for (s in 0 until 1_200) kept += notices.posted(Posted("timer", "com.example.timer", noon + s * 1_000L, title = "Timer", text = "$s", lasting = true)).of("phone.notices").size
        assertEquals("twenty minutes, once in five", 4, kept)
        assertEquals("another headline is news", 1, notices.posted(Posted("timer", "com.example.timer", noon + 1_200_000, title = "Done", text = "", lasting = true)).of("phone.notices").size)
        assertEquals("a summary only repeats", 0, notices.posted(Posted("s", "com.example.chat", noon, title = "2 messages", stands = true)).size)
        // The clock is set back by a day. That is no reason to say nothing for a day.
        val back = noon - 24 * 60 * minute
        assertEquals(2, notices.posted(Posted("timer", "com.example.timer", back, title = "Done", text = "again", lasting = true)).size)
        assertEquals(0, notices.posted(Posted("timer", "com.example.timer", back + minute, title = "Done", text = "and again", lasting = true)).size)
    }

    @Test
    fun saysHowItWentAway() {
        notices.posted(Posted("k1", "com.example.mail", noon, title = "Robin"))
        assertEquals(listOf("""{"id":"k1","app":"com.example.mail","how":"opened","after_s":90}"""), notices.removed("k1", "com.example.mail", 1, noon + 90_000).of("phone.notices_gone"))
        assertEquals("only once", 0, notices.removed("k1", "com.example.mail", 2, noon + 91_000).size)
        assertEquals("of what was never kept it says nothing", 0, notices.removed("k9", "com.example.mail", 2, noon).size)
    }

    @Test
    fun whoeverIsLeftOutLeavesNoTrace() {
        notices.withoutApps = setOf("com.example.private")
        notices.withoutPeople = setOf("Sam", "Reading circle")
        assertEquals(0, notices.posted(Posted("p", "com.example.private", noon, title = "Secret")).size)
        assertEquals(0, notices.removed("p", "com.example.private", 2, noon).size)
        assertEquals(0, notices.posted(message(noon, "Sam" to "Are you there?")).size)
        assertEquals(0, notices.posted(Posted("m", "com.example.mail", noon, kind = "email", title = "Sam", text = "Hello")).size)
        assertEquals(0, notices.posted(Posted("c", "com.example.chat", noon, kind = "msg", title = "Robin", chat = "Reading circle", text = "Hello")).size)
        assertEquals("a headline isn't a person", 2, notices.posted(Posted("n", "com.example.news", noon, title = "Sam", text = "is a name")).size)
    }

    @Test
    fun secretsAreGoneBeforeAnythingIsStored() {
        val made = notices.posted(Posted("k", "com.example.bank", noon, kind = "msg", title = "482913 is your code", text = "One-time password. Never share it. Card 4111 1111 1111 1111"))
        val all = made.joinToString { Entry.text(it.enc, it.body) }
        assertTrue(all, "482913" !in all && "4111" !in all && "[code]" in all && "[card]" in all)
    }

    @Test
    fun aTextMessageIsTwoEntriesWithoutSecrets() {
        val made = TextMessages.entries(Texted(7, noon, out = false, number = "EXAMPLE", text = "Your one-time password is 482913. EUR 25.00 at the bookshop."), 570)
        assertEquals(listOf("""{"way":"in","number":"EXAMPLE","length":60}"""), made.of("phone.texts"))
        assertEquals(listOf("""{"of":"7@$noon","text":"Your one-time password is [password] EUR 25.00 at the bookshop."}"""), made.of("phone.text_words"))
        assertEquals("a picture has no words", 1, TextMessages.entries(Texted(8, noon, out = true, number = "5550100", text = null), 570).size)
        assertTrue("not without end", TextMessages.entries(Texted(9, noon, out = true, number = "5550100", text = "a".repeat(100_000)), 570).sumOf { it.body.size } < 5_000)
    }

    @Test
    fun aPieceIsNotedWhenItBeginsAndWhenItStops() {
        val plays = Plays { 570 }
        fun say(state: String, title: String, at: Long, into: Long = 0) = plays.said(Playing("com.example.player", state, title, "The Examples", lengthMs = 200_000, atMs = into), noon + at)
        assertEquals("left behind by a player long ago", null, say(Plays.PAUSED, "Old tune", 0))
        assertEquals("""{"app":"com.example.player","state":"playing","title":"First","by":"The Examples","length_s":200,"at_s":0}""", say(Plays.PLAYS, "First", 1_000)!!.let { Entry.text(it.enc, it.body) })
        assertEquals("the same again", null, say(Plays.PLAYS, "First", 9_000, 8_000))
        assertTrue(""""state":"paused"""" in say(Plays.PAUSED, "First", 60_000, 59_000)!!.let { Entry.text(it.enc, it.body) })
        assertTrue(""""title":"Second"""" in say(Plays.PLAYS, "Second", 90_000)!!.let { Entry.text(it.enc, it.body) })
        plays.withoutApps = setOf("com.example.player")
        assertEquals(null, say(Plays.PLAYS, "Third", 99_000))
    }

    /** 78.5 */
    @Test
    fun aPieceThatMovesToAnotherDeviceIsNotedAgain() {
        val plays = Plays { 570 }
        fun say(elsewhere: Boolean?, at: Long) = plays.said(Playing("com.example.player", Plays.PLAYS, "First", elsewhere = elsewhere), noon + at)?.let { Entry.text(it.enc, it.body) }
        assertEquals("""{"app":"com.example.player","state":"playing","title":"First","elsewhere":false}""", say(false, 0))
        assertEquals(null, say(false, 1_000))
        assertEquals("""{"app":"com.example.player","state":"playing","title":"First","elsewhere":true}""", say(true, 2_000))
        assertEquals("unknown is neither", """{"app":"com.example.player","state":"playing","title":"First"}""", say(null, 3_000))
    }

    @Test
    fun whatIsHandedOverIsPutTogetherAsItWasHeard() {
        val desk = Parcel.Desk()
        fun entry(n: Int) = Entry.packed("phone.notices", noon + n, noon + n, 570, 1, "{}", "$n")
        val rows = listOf(
            Parcel.Row(1, entry(1)), Parcel.Row(2, entry(2)), Parcel.Row(3, null, noon, noon + 9, 14),
            Parcel.Row(4, null, noon + 10, noon + 20, 3), Parcel.Row(5, entry(5)),
        )
        val parcels = rows.mapNotNull(desk::take)
        assertEquals(listOf(3L, 4L), parcels.map { it.upTo })
        assertEquals("fourteen were heard and two kept", listOf(14 to 2, 3 to 0), parcels.map { it.seen to it.entries.size })
        assertEquals("the last one waits for its end", 1, desk.take(Parcel.Row(6, null, noon + 21, noon + 22, 1))!!.entries.size)
    }
}
