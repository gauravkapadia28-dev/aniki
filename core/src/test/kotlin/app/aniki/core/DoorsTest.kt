package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DoorsTest {
    /** The build compares the finished app with this page, so the page has to be what the app reads from. */
    @Test
    fun theListOfDoorsMatchesItsPage() {
        for ((app, name) in listOf(App.ANIKI to "doors.md", App.COMPANION to "doors-companion.md", App.READER to "doors-reader.md")) {
            val page = File("../docs/$name")
            if (System.getenv("ANIKI_WRITE_PAGES") == "1") page.writeText(Doors.markdown(app))
            assertEquals(page.readText(), Doors.markdown(app))
        }
    }

    @Test
    fun everyDoorIsOpenedInOneWayAndFillsWhatIsKnown() {
        assertEquals(Doors.all.size, Doors.all.map { it.id }.distinct().size)
        for (d in Doors.all) {
            assertTrue("${d.id} can be opened", d.sensor != null || d.provider != null || d.report != null || d.announced.isNotEmpty() || d.by.isNotEmpty())
            assertEquals("${d.id}: calls and the classes that make them go together", d.by.isEmpty(), d.where.isEmpty())
            for (stream in d.brings) assertTrue("${d.id} fills $stream", stream in setOf("health.*", "samsung.*", "guna.*", "file.*") || Streams.find(stream) != null)
        }
    }

    @Test
    fun theWordsOfAReportCanHoldNoOtherQuestion() {
        for (d in Doors.all) {
            for (w in d.words) {
                assertTrue("${d.id}: the word '$w' is not empty", w.isNotBlank())
                assertFalse("${d.id}: the word '$w' holds no command or line break", w.any { it in ";|>\n\r" })
            }
        }
    }

    @Test
    fun aReportIsNamedWithItsFixedWords() {
        val d = Door("example", "example", "An example report", brings = listOf("phone.diary"), report = "appops", words = listOf("--history", "--include-discrete", "0"))
        assertTrue(Doors.line(d), "the report `appops --history --include-discrete 0`" in Doors.line(d))
    }

    @Test
    fun everythingInTheLedgerCameThroughADoor() {
        val filled = Doors.all.flatMap { d -> d.brings.map { it to d.source } }.groupBy({ it.first }, { it.second })
        for (s in Streams.all) {
            // What the recorder notes about itself, what the owner says inside the app and what Aniki itself writes isn't read from anywhere.
            if (s.name.startsWith("recorder.") || s.name.startsWith(Streams.SAID) || s.name.startsWith(Streams.MADE)) continue
            val by = filled[if (s.name.startsWith(SamsungExport.PREFIX)) "samsung.*" else if (s.name.startsWith(Streams.FILE)) "file.*" else s.name].orEmpty().distinct()
            assertEquals("${s.name} belongs to one source", 1, by.size)
        }
    }
}
