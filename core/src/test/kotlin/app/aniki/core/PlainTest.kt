package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** T1: every entry in words that somebody would use. */
class PlainTest {
    private val plain = Plain({ "at $it" }) { if (it == "com.example.chat") "Chat" else it }
    private fun of(stream: String, vararg fields: Pair<String, Any?>, t1: Long = 0) = plain.of(Entry.packed(stream, 0, t1, 0, 1, Json.obj(*fields)))
    private fun title(stream: String, vararg fields: Pair<String, Any?>) = of(stream, *fields).title

    @Test
    fun whatThePhoneNoted() {
        assertEquals("You unlocked the phone", title("phone.screen", "is" to "unlocked"))
        assertEquals("The charger was connected", title("phone.power", "charger" to true))
        assertEquals("On the Wi-Fi Attic", title("phone.network", "over" to "wifi", "wifi" to "Attic"))
        assertEquals("Speaker One disconnected", title("phone.bluetooth", "name" to "Speaker One", "connected" to false))
        assertEquals("A message from Robin", title("phone.notices", "app" to "com.example.chat", "kind" to "msg", "from" to "Robin"))
        assertEquals("A notification from Chat", title("phone.notices", "app" to "com.example.chat", "kind" to "status"))
        assertEquals("A notification of Chat was dismissed", title("phone.notices_gone", "app" to "com.example.chat", "how" to "dismissed"))
        assertEquals("Robin called, and you missed it", title("phone.calls", "type" to 3, "name" to "Robin", "seconds" to 0))
        assertEquals("A Song, by A Band", title("phone.playing", "app" to "com.example.player", "state" to "playing", "title" to "A Song", "by" to "A Band"))
    }

    @Test
    fun aNightAndAMealAreToldLikeOne() {
        val hour = 3_600_000L
        val night = of("health.sleep", "app" to "com.example.watch", "stages" to listOf(listOf(0, hour, 4), listOf(hour, 3 * hour, 5), listOf(3 * hour, 4 * hour, 1)), t1 = 4 * hour)
        assertEquals("Asleep, 4 h", night.title)
        assertEquals(listOf("Light sleep: 1 h", "Deep sleep: 2 h", "Awake: 1 h", "From com.example.watch"), night.lines)
        val meal = of("guna.food", "entry" to "a", "version" to 3, "logged" to 9 * hour, "precision" to "part_of_day", "payload" to mapOf("items" to listOf("bread", "soup"), "amount" to "usual"))
        assertEquals("Food: bread, soup", meal.title)
        assertEquals("Amount: usual", meal.lines[0])
        assertTrue("${meal.lines}", meal.lines.none { "version" in it.lowercase() || "logged" in it.lowercase() || Regex("\\d{5}").containsMatchIn(it) })
    }

    /** Whatever comes, nothing breaks and no field is shown as it is stored. */
    @Test
    fun nothingIsWithoutWords() {
        val bad = Streams.all.mapNotNull { spec ->
            val empty = if (spec.columns.isEmpty()) Entry.packed(spec.name, 0, 0, 0, 1, "{}") else {
                val s = Series(longArrayOf(0, 1000), Array(spec.columns.size) { doubleArrayOf(1.0, 2.0) })
                Entry(spec.name, 0, 1000, 0, 2, Enc.SERIES, SeriesCodec.encode(s, IntArray(spec.columns.size) { 2 }))
            }
            plain.of(empty).title.takeIf { it.isBlank() || "null" in it || '{' in it }?.let { "${spec.name}: $it" }
        }
        assertEquals(emptyList<String>(), bad)
        for (stream in listOf("health.something_new", "samsung.health.something_new", "guna.something_new", "file.my_bank")) {
            val said = of(stream, "a_field" to 3, "payload" to mapOf("what_for" to "tea_time"), "columns" to mapOf("x.y" to "3"))
            assertTrue("$stream: ${said.title} ${said.lines}", said.title.isNotBlank() && said.lines.none { "_" in it })
        }
        assertEquals("Chat, Maps and two others", Plain.some(listOf("Chat", "Maps", "Mail", "Notes")))
        assertEquals("Chat, Maps and Mail", Plain.some(listOf("Chat", "Maps", "Mail")))
    }
}
