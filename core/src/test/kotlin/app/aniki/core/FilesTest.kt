package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** Y2 and Y3: files that others have written, in whatever way they write. */
class FilesTest {
    private val zone = ZoneId.of("Etc/GMT-2")
    private fun at(text: String) = LocalDateTime.parse(text).toInstant(ZoneOffset.ofHours(2)).toEpochMilli()
    private fun read(vararg some: String, here: Locale = Locale.UK) = Times.of(some.toList(), here)?.let { t -> some.map { t.read(it, zone)?.from } }

    @Test
    fun timesAreReadHoweverTheyAreWritten() {
        val noon = at("2026-03-04T12:30")
        for (text in listOf(
            "2026-03-04 12:30", "2026-03-04T12:30:00", "2026/03/04 12:30", "2026-03-04T10:30:00Z", "2026-03-04T10:30:00.000+00:00", "2026-03-04 05:30:00 -0500", "4 Mar 2026 12:30", "4 March 2026, 12:30",
            "Mar 4, 2026 12:30 PM", "March 4, 2026, 12:30:00 pm", "${noon / 1000}", "$noon", "${noon / 1000}.000",
        )) assertEquals(text, listOf<Long?>(noon), read(text))
        assertEquals("midnight has two names", listOf<Long?>(at("2026-03-04T00:05"), at("2026-03-04T12:05")), read("Mar 4, 2026 12:05 AM", "Mar 4, 2026 12:05 PM"))
        assertEquals("a narrow space before the half of the day", listOf<Long?>(at("2026-03-14T21:41")), read("14/03/2026, 9:41\u202fpm"))
        val day = Times.of(listOf("2026-03-04", "2026-03-05"))!!.read("2026-03-04", zone)!!
        assertEquals("a date alone is a whole day", at("2026-03-04T00:00") to at("2026-03-05T00:00") - 1, day.from to day.to)
        for (no in listOf("hello", "12", "3.5", "12:30", "2026-13-45", "99/99/2026", "")) assertEquals(no, null, read(no))
    }

    @Test
    fun whetherTheDayOrTheMonthComesFirstIsSeenFromAllOfThem() {
        assertEquals("a 13 settles it", listOf<Long?>(at("2026-04-03T08:00"), at("2026-04-13T08:00")), read("3/4/26 08:00", "13/4/26 08:00", here = Locale.US))
        assertEquals(listOf<Long?>(at("2026-03-04T08:00"), at("2026-03-13T08:00")), read("3/4/2026 08:00", "3/13/2026 08:00", here = Locale.UK))
        val sorted = listOf("1/2/2026 08:00", "2/2/2026 08:00", "3/2/2026 08:00", "4/2/2026 08:00", "1/3/2026 08:00", "2/3/2026 08:00")
        assertEquals("or the order in which they stand", at("2026-02-01T08:00"), read(*sorted.toTypedArray(), here = Locale.US)!![0])
        assertEquals("and only then the owner's own way", at("2026-01-02T08:00"), read("1/2/2026 08:00", here = Locale.US)!![0])
        assertEquals(at("2026-02-01T08:00"), read("1/2/2026 08:00", here = Locale.UK)!![0])
        assertEquals("with dots in between the day is first everywhere", at("2026-02-01T08:00"), read("1.2.2026 08:00", here = Locale.US)!![0])
    }

    @Test
    fun aTableIsReadWithWhateverStandsBetween() {
        val table = Table.read("\uFEFFDate;Amount;What for\r\n04.03.2026 12:30;-4,20;\"Bread; and \"\"butter\"\"\"\r\n05.03.2026 09:00;12,00;\"two\r\nlines\"\r\n")!!
        assertEquals(listOf("Date", "Amount", "What for"), table.header)
        assertEquals(listOf("04.03.2026 12:30", "-4,20", "Bread; and \"butter\""), table.rows[0])
        assertEquals("two\r\nlines", table.rows[1][2])
        assertEquals(listOf(0), table.times().map { it.first })
        val bare = Table.read("1772620200,71.4\n1772706600,71.1\n")!!
        assertEquals(listOf("column 1", "column 2") to 2, bare.header to bare.rows.size)
        assertEquals(listOf(0), bare.times().map { it.first })
        val two = Table.read("name,start time,end time\nrun,2026-03-04 07:00,2026-03-04 07:40\nrun,2026-03-05 07:00,2026-03-05 07:31\n")!!
        assertEquals(listOf(1, 2), two.times().map { it.first })
        assertEquals("the same kind of file is known again", two.sign, Table.read("Name,Start time,End time\nswim,2026-04-04 07:00,2026-04-04 07:40\n")!!.sign)
        assertEquals(null, Table.read("Just a letter.\nWith two lines.\n"))
    }

    @Test
    fun numbersAreReadAsTheWholeFileWritesThem() {
        fun numbers(vararg some: String) = Figures.of(some.toList()).let { f -> some.map { f.read(it) } }
        assertEquals(listOf(1234.0, 12.5, 100000.25, -3.0), numbers("1,234", "12.50", "1,00,000.25", "(3)"))
        assertEquals("the comma of the second tells what the point of the first is", listOf(1234.0, 12.5, 1234567.8), numbers("1.234", "12,50", "1.234.567,8"))
        assertEquals("alone, a point begins a fraction", listOf(1.234), numbers("1.234"))
        assertEquals("and a comma stands between thousands", listOf(1234.0), numbers("1,234"))
        assertEquals(listOf(1200.0, 7.5, 1234.0, -4.0), numbers("€ 1,200.00", "7.50 USD", "1 234", "\u22124"))
        assertEquals("these are names", List(7) { null }, numbers("007", "1.2.3", "12.03.2026", "1234567890123456", "4a", "", "12:30"))

        val table = Table.read("Date,Amount,Reference,Card,PIN\n2026-03-04,\"1,200.50\",0012,4111 1111 1111 1111,1234\n2026-03-05,7,0013,none,4321\n")!!
        assertEquals(listOf(1200.5, "0012", "[card]"), listOf(1, 2, 3).map { table.value(table.rows[0], it) })
        assertEquals(listOf(false, false, false, false, true), table.header.indices.map(table::secret))
    }

    @Test
    fun aConversationIsReadFromBothKindsOfPhone() {
        val android = """
            12/12/2025, 21:41 - Messages and calls are end-to-end encrypted.
            12/12/2025, 21:41 - Robin: See you at 9: bring the map
            and a torch
            13/12/2025, 08:02 - Kim Lee: ok
            13/12/2025, 08:03 - Robin: <Media omitted>
        """.trimIndent()
        val chat = ChatExport.read(android, zone)!!
        assertEquals(listOf("Robin", "Kim Lee"), chat.people)
        assertEquals("See you at 9: bring the map\nand a torch", chat.messages[0].text)
        assertEquals(at("2025-12-12T21:41") to at("2025-12-13T08:02"), chat.messages[0].at to chat.messages[1].at)
        val apple = "\u200e[12/13/25, 9:41:03\u202fPM] Robin: one\n\u200e[12/13/25, 9:42:00\u202fPM] \u200eKim Lee: two\n[12/14/25, 7:00:00\u202fAM] Robin: three\n"
        val other = ChatExport.read(apple, zone)!!
        assertEquals(listOf("one", "two", "three"), other.messages.map { it.text })
        assertEquals(at("2025-12-13T21:41:03"), other.messages[0].at)
        assertEquals("Kim Lee", other.messages[1].who)
        assertEquals(null, ChatExport.read("Dear Robin,\nit is 12/12/2025, 21:41 - Kim: no\n", zone))
        assertEquals("Robin", ChatExport.title("WhatsApp Chat with Robin.txt"))
        assertEquals("The hikers", ChatExport.title("WhatsApp Chat - The hikers.zip"))
        assertTrue(ChatExport.title("statement.csv") == null)
    }
}
