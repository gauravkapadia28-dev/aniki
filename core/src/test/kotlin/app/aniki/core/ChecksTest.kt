package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChecksTest {
    private val hour = 3_600_000L
    private val clock: (Long) -> String = { "h${it / hour}" }

    @Test
    fun recordingNeedsAWeekWithoutALongHole() {
        fun verdict(vararg lives: Life, to: Long) = Checks.recording(Coverage.of(lives.asList(), 0, to), clock).verdict
        assertEquals(Verdict.WAITING, verdict(to = hour))
        assertEquals(Verdict.WAITING, verdict(Life(0, 50 * hour), to = 50 * hour))
        assertEquals(Verdict.PASSED, verdict(Life(0, 170 * hour), to = 170 * hour))
        assertEquals("one long hole fails at once", Verdict.FAILED, verdict(Life(0, 5 * hour), Life(7 * hour, 20 * hour), to = 20 * hour))
        val holes = Array(170) { Life(it * hour, it * hour + 50 * 60_000L) }
        assertEquals("many short holes fail too", Verdict.FAILED, verdict(*holes, to = 170 * hour))
        val check = Checks.recording(Coverage.of(listOf(Life(0, 5 * hour, ended = "user stopped it"), Life(7 * hour, 9 * hour)), 0, 9 * hour), clock)
        assertEquals("78% of 9 h covered, longest gap 2 h", check.finding)
        assertEquals(listOf("h5: 2 h, user stopped it"), check.details)
    }

    @Test
    fun nightsNeedThreeGoodOnes() {
        fun night(day: Int, share: Double, hours: Double = 7.5) =
            Night(day * 24 * hour, day * 24 * hour + 10 * hour, 25_000, (25_000 * share).toInt(), hours, 90.0, 71.0)
        assertEquals(Verdict.WAITING, Checks.nights(emptyList(), clock, "The sensor kit isn't in this build").verdict)
        assertEquals("The sensor kit isn't in this build", Checks.nights(emptyList(), clock, "The sensor kit isn't in this build").finding)
        assertEquals(Verdict.WAITING, Checks.nights(listOf(night(1, 0.9), night(2, 0.9)), clock, null).verdict)
        assertEquals(Verdict.PASSED, Checks.nights(listOf(night(1, 0.9), night(2, 0.85), night(3, 0.81)), clock, null).verdict)
        assertEquals(Verdict.FAILED, Checks.nights(listOf(night(1, 0.9), night(2, 0.5), night(3, 0.81)), clock, null).verdict)
        assertEquals(Verdict.WAITING, Checks.nights(listOf(night(1, 0.9, hours = 2.0)), clock, null).verdict)
        assertTrue(Checks.nights(listOf(night(1, 0.9)), clock, null).details.single().endsWith("90% of 25000 beats usable over 7.5 h, battery 90% to 71%"))
    }

    @Test
    fun sensorsThatGoQuietAreNamed() {
        val check = Checks.sensors(listOf(Rate("Light", 400.0, 3.0, 1200, 9), Rate("Pressure", 360.0, 355.0, 1000, 2000), Rate("Steps", 2.0, 0.0, 6, 0)))
        assertEquals("2 of 3 do", check.finding)
        assertEquals("Light: 400 an hour on, 3 an hour off, goes quiet", check.details[0])
        assertEquals(Verdict.WAITING, Checks.sensors(emptyList()).verdict)
    }

    @Test
    fun reportHoldsTheAnswers() {
        val checks = listOf(
            Checks.health(mapOf("steps" to mapOf("com.sec.android.app.shealth" to 12, "org.example" to 3)), null),
            Checks.cost(Drain(20.0, 14.0), Drain(24.0, 40.0), mapOf("phone.motion" to 400_000.0, "phone.apps" to 90_000.0)),
        )
        val text = Report.text("Test report", listOf("Phone" to "Pixel 9"), checks, listOf("Sensors" to listOf("a"), "Empty" to emptyList()))
        assertTrue(text.contains("steps: com.sec.android.app.shealth 12, org.example 3"))
        assertTrue(text.contains("Battery falls 0.7% an hour with the screen off, 490 KB a day"))
        assertTrue("an empty section is left out", !text.contains("Empty"))
    }

    @Test
    fun spansReadNaturally() {
        assertEquals("40 s", Checks.span(40_000))
        assertEquals("5 min", Checks.span(5 * 60_000))
        assertEquals("2 h 5 min", Checks.span(125 * 60_000))
        assertEquals("3 days 4 h", Checks.span(76 * hour))
        assertEquals("99.6%", Checks.percent(0.996))
        assertEquals("100%", Checks.percent(1.0))
    }

    @Test
    fun theListOfStreamsMatchesItsPage() {
        assertEquals(Streams.all.size, Streams.all.map { it.name }.distinct().size)
        val page = sequenceOf(File("../docs/data.md"), File("docs/data.md")).firstOrNull { it.exists() }
        if (System.getenv("ANIKI_WRITE_PAGES") == "1") page?.writeText(Streams.markdown())
        assertEquals("docs/data.md is out of date: run tools/write-data-page.sh", Streams.markdown(), page?.readText())
    }
}
