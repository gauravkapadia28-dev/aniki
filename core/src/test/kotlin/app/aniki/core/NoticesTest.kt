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
        assertEquals(listOf("""{"of":"k1@$noon","text":"The minutes of the meeting"}"""), made.of("phone.words"))
        assertTrue(made.all { it.t0 == noon && it.zone == 570 && it.key == "k1@$noon" })
        val parcel = notices.posted(Posted("k2", "com.example.shop", noon, title = "Your parcel is here", text = "Left with a neighbour"))
        assertTrue("what isn't from a person has a headline, not a sender", """"from"""" !in parcel.of("phone.notices").single() && "parcel" in parcel.of("phone.words").single())
    }

    @Test
    fun aConversationGivesEachMessageOnce() {
        assertEquals(1, notices.posted(message(noon, "Sam" to "Are you there?")).of("phone.notices").size)
        assertEquals("shown again without news", 0, notices.posted(message(noon + 1, "Sam" to "Are you there?")).size)
        val more = notices.posted(message(noon + 3 * minute, "Sam" to "Are you there?", null to "Yes", "Sam" to "Good"))
        assertEquals(listOf("Yes", "Good"), more.of("phone.words").map { Regex(""""text":"(\w+)"""").find(it)!!.groupValues[1] })
        assertEquals("the owner's own answer is marked", listOf(true, false), more.of("phone.notices").map { """"own":true""" in it })
        assertEquals("each at its own time", listOf(noon + minute, noon + 2 * minute), more.filter { it.stream == "phone.notices" }.map { it.t0 })
    }

    @Test
    fun whatStaysOnTheScreenIsKeptNowAndThen() {
        var kept = 0
        for (s in 0 until 1_200) kept += notices.posted(Posted("timer", "com.example.timer", noon + s * 1_000L, title = "Timer", text = "$s", lasting = true)).of("phone.notices").size
        assertEquals("twenty minutes, once in five", 4, kept)
        assertEquals("another headline is news", 1, notices.posted(Posted("timer", "com.example.timer", noon + 1_200_000, title = "Done", text = "", lasting = true)).of("phone.notices").size)
        assertEquals("a summary only repeats", 0, notices.posted(Posted("s", "com.example.chat", noon, title = "2 messages", stands = true)).size)
    }

    @Test
    fun saysHowItWentAway() {
        notices.posted(Posted("k1", "com.example.mail", noon, title = "Robin"))
        assertEquals(listOf("""{"id":"k1","app":"com.example.mail","how":"opened","after_s":90}"""), notices.removed("k1", "com.example.mail", "opened", noon + 90_000).of("phone.notices_gone"))
        assertEquals("only once", 0, notices.removed("k1", "com.example.mail", "swiped", noon + 91_000).size)
        assertEquals("of what was never kept it says nothing", 0, notices.removed("k9", "com.example.mail", "swiped", noon).size)
    }

    @Test
    fun whoeverIsLeftOutLeavesNoTrace() {
        notices.withoutApps = setOf("com.example.private")
        notices.withoutPeople = setOf("Sam", "Reading circle")
        assertEquals(0, notices.posted(Posted("p", "com.example.private", noon, title = "Secret")).size)
        assertEquals(0, notices.removed("p", "com.example.private", "swiped", noon).size)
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
}
