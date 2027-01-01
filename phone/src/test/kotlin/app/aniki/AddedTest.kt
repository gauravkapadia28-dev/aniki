package app.aniki

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Looks
import app.aniki.record.Part
import app.aniki.record.Prefs
import app.aniki.record.sources.Added
import app.aniki.record.sources.Reading
import app.aniki.store.Ledger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Y2 and Y3: what the owner adds from files comes in once, and as they said. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AddedTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val ledger = Ledger(context, "phone", "a phone", "test", null)
    private val prefs = Prefs(context)
    private val added = Added(context.contentResolver, ledger, Looks(ledger, System::currentTimeMillis) { it.rights.joinToString() }, prefs, ZoneId.of("Etc/GMT-2"))

    private fun at(text: String) = LocalDateTime.parse(text).toInstant(ZoneOffset.ofHours(2)).toEpochMilli()
    private fun all(stream: String) = ledger.read(stream, 0, Long.MAX_VALUE / 2).map { it.entry to Json.fields(Entry.text(it.entry.enc, it.entry.body)) }

    private val bank = "Date;Amount;What for;PIN\n04.03.2026 12:30;-1.204,20;Bread;1234\n04.03.2026 12:30;-1.204,20;Bread;1234\n05.03.2026 09:00;12,00;Card 4111 1111 1111 1111;1234\n;0,00;Balance;1234\n"

    @Test
    fun aTableComesInOnce() {
        val file = added.read("statement.csv", bank)
        val how = Reading("My bank!", 0, null)
        val came = added.store(file, how)
        assertEquals("the same row twice is two things that happened, and one has no time", listOf(3, 0, 1), listOf(came.new, came.known, came.left))
        val rows = all("file.my_bank")
        assertEquals(listOf(at("2026-03-04T12:30"), at("2026-03-04T12:30"), at("2026-03-05T09:00")), rows.map { it.first.t0 })
        assertEquals(mapOf("Amount" to -1204.2, "What for" to "Bread"), rows[0].second.mapValues { (_, v) -> if (v is Number) v.toDouble() else v })
        assertEquals("[card]", (rows[2].second["What for"] as String).removePrefix("Card "))
        assertTrue("no column of secrets is stored", rows.none { "PIN" in it.second })
        assertEquals(120, rows[0].first.zone)

        val again = added.store(added.read("statement (1).csv", bank + "06.03.2026 10:00;1,00;Tea;1234\n"), how)
        assertEquals("a newer file brings only what is new", listOf(1, 3), listOf(again.new, again.known))
        val known = added.known(added.read("another.csv", bank))!!
        assertEquals("and is read like the last", listOf("My bank!", 0, null), listOf(known.name, known.time, known.end))
        assertThrows(IllegalStateException::class.java) { added.store(file, Reading("chat words", 0, null)) }
    }

    @Test
    fun aRowCanHaveAnEndAndAnotherChoiceIsAnotherReading() {
        val file = added.read("runs.csv", "what,start,end\nrun,2026-03-04 07:00,2026-03-04 07:40\nrun,2026-03-05 07:00,\nswim,2026-03-06,2026-03-06\n")
        assertEquals(setOf(1, 2), file.times.keys)
        added.store(file, Reading("Sport", 1, 2))
        assertEquals(
            listOf(at("2026-03-04T07:00") to at("2026-03-04T07:40"), at("2026-03-05T07:00") to at("2026-03-05T07:00"), at("2026-03-06T00:00") to at("2026-03-07T00:00") - 1),
            all("file.sport").map { it.first.t0 to it.first.t1 },
        )
        // The first choice of a column may have been a mistake, so the second isn't taken for the same rows.
        assertEquals(2, added.store(file, Reading("Sport", 2, null)).new)
    }

    private val chat = """
        12/12/2025, 21:41 - Messages and calls are end-to-end encrypted.
        12/12/2025, 21:41 - Robin: Your code is 482913. Bring the map
        12/12/2025, 21:42 - Kim: ok
        12/12/2025, 21:42 - Kim: ok
        13/12/2025, 08:03 - Robin: <Media omitted>
    """.trimIndent()

    @Test
    fun aConversationIsWhoAndWhenApartFromItsWords() {
        val file = added.read("WhatsApp Chat with Robin.txt", chat)
        assertEquals("the one whom it isn't with is its owner", "Kim", added.self(file.chat!!, file.title))
        assertEquals(4, added.store(file.chat!!, "Kim", file.title).new)
        val said = all("file.chat")
        assertEquals(listOf("Robin", null, null, "Robin"), said.map { it.second["from"] })
        assertTrue(said.all { it.second["with"] == "Robin" && "chat" !in it.second && "text" !in it.second })
        assertEquals(listOf(null, true, true, null), said.map { it.second["own"] })
        val words = all("file.chat_words")
        assertEquals("[code]. Bring the map", (words[0].second["text"] as String).substringAfter("is "))
        assertEquals(said.map { it.first.key }, words.map { it.second["of"] })
        assertEquals("the same file again", 0, added.store(file.chat!!, "Kim", file.title).new)
        assertEquals("the owner is known from now on", "Kim", added.self(added.read("other.txt", chat.replace("Robin", "Lee")).chat!!, null))
    }

    @Test
    fun whoeverIsLeftOutDoesNotComeInByAFile() {
        val group = chat + "\n13/12/2025, 08:04 - Lee: hello\n"
        prefs.leave(Part.PERSON, "Lee", true)
        val file = added.read("WhatsApp Chat with The hikers.txt", group)
        val came = added.store(file.chat!!, "Kim", file.title)
        assertEquals(listOf(4, 1), listOf(came.new, came.left))
        assertTrue(all("file.chat").all { it.second["chat"] == "The hikers" && it.second["from"] != "Lee" })
        prefs.leave(Part.PERSON, "Robin", true)
        val alone = added.read("WhatsApp Chat with Robin.txt", chat)
        assertEquals(listOf(0, 4), added.store(alone.chat!!, "Kim", alone.title).let { listOf(it.new, it.left) })
    }

    /** P2: a chat app names somebody who isn't among its contacts by their number. */
    @Test
    fun whoeverIsLeftOutByNameDoesNotComeInByNumber() {
        java.util.Locale.setDefault(java.util.Locale.US)
        ledger.append(listOf(Entry.json("phone.contacts", at("2026-03-04T12:30"), 120, "name" to "Robin", "numbers" to listOf("(212) 555-0101"))))
        prefs.leave(Part.PERSON, "Robin", true)
        val file = added.read("WhatsApp Chat with +1 212 555 0101.txt", chat.replace("Robin", "+1 212 555 0101"))
        assertEquals(listOf(0, 4), added.store(file.chat!!, "Kim", file.title).let { listOf(it.new, it.left) })
        assertTrue(all("file.chat").isEmpty())
    }

    @Test
    fun aFileIsOnlyReadWhileTheSourceIsOnAndTheLogHasIt() {
        val uri = Uri.parse("content://com.example.files/1")
        shadowOf(context.contentResolver).registerInputStream(uri, bank.byteInputStream())
        assertEquals(4, added.open(uri).table!!.rows.size)
        assertEquals(listOf(Doors.FILES.id to 0L), ledger.reads("files").map { it.door to it.kept })
        prefs.turn("files", false)
        assertThrows(IllegalStateException::class.java) { added.open(uri) }
        prefs.turn("files", true)
        prefs.recording = false
        assertThrows("nor while Aniki is paused", IllegalStateException::class.java) { added.open(uri) }
        assertEquals(1, ledger.reads("files").size)
        for (no in listOf("Dear Robin,\nhow are you?\n", "a,b\n1,2\n3,4\n")) assertThrows(IllegalStateException::class.java) { added.read("letter.txt", no) }
    }
}
