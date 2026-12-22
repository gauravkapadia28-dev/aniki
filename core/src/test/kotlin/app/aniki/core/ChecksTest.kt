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
        assertEquals("two hours pass", Verdict.WAITING, verdict(Life(0, 50 * hour), Life(52 * hour, 100 * hour), to = 100 * hour))
        assertEquals("one longer hole fails at once", Verdict.FAILED, verdict(Life(0, 50 * hour), Life(53 * hour, 100 * hour), to = 100 * hour))
        val holes = Array(170) { Life(it * hour, it * hour + 50 * 60_000L) }
        assertEquals("many short holes fail too", Verdict.FAILED, verdict(*holes, to = 170 * hour))
        val check = Checks.recording(Coverage.of(listOf(Life(0, 5 * hour, ended = "user stopped it"), Life(7 * hour, 9 * hour)), 0, 9 * hour), clock)
        assertEquals("78% of 9 h covered, longest gap 2 h", check.finding)
        assertEquals(listOf("h5: 2 h, user stopped it"), check.details)
    }

    @Test
    fun theExportIsJudgedByWhatItIsWantedFor() {
        assertEquals("Pick its folder first", Checks.export(emptyMap(), "Pick its folder first").finding)
        assertEquals(Verdict.WAITING, Checks.export(emptyMap(), null).verdict)
        val full = mapOf(
            "samsung.health.hrv" to 40L, "samsung.health.respiratory_rate" to 12L, "samsung.health.skin_temperature" to 12L,
            "samsung.shealth.tracker.oxygen_saturation" to 12L, "samsung.shealth.stress" to 200L, "samsung.shealth.tracker.heart_rate" to 260L,
            "samsung.health.movement" to 260L, "samsung.health.sleep_stage" to 400L, "samsung.shealth.badge" to 3L,
        )
        val good = Checks.export(full, null)
        assertEquals(Verdict.PASSED, good.verdict)
        assertTrue(good.finding, good.finding.startsWith("Heartbeat variability, breathing rate,") && "Not in it" !in good.finding)
        assertTrue("what nobody asked for is listed too", "shealth.badge: 3" in good.details)
        val poor = Checks.export(full - "samsung.health.hrv", null)
        assertEquals(Verdict.FAILED, poor.verdict)
        assertTrue(poor.finding, poor.finding.endsWith("Not in it: heartbeat variability"))
    }

    @Test
    fun theBatteryIsJudgedByWholeDays() {
        fun day(n: Long, places: Double, hours: Double = 24.0) = DayCost(n, hours, mapOf("places" to places, "steps" to 0.1))
        val name = { id: String -> mapOf("places" to "Places", "steps" to "Steps").getValue(id) }
        assertEquals(Verdict.WAITING, Checks.battery(listOf(day(1, 9.0, hours = 5.0)), name).verdict)
        val one = Checks.battery(listOf(day(1, 0.6)), name, listOf("Android counted something"))
        assertEquals(Verdict.WAITING, one.verdict)
        assertEquals("About 0.70% a day, most of it for places", one.finding)
        assertEquals(listOf("Places: 0.60% a day", "Steps: 0.10% a day", "Android counted something"), one.details)
        assertEquals(Verdict.PASSED, Checks.battery((1L..7L).map { day(it, 0.6) }, name).verdict)
        assertEquals("too much is too much from the first day", Verdict.FAILED, Checks.battery(listOf(day(1, 2.4)), name).verdict)
    }

    @Test
    fun reportHoldsTheAnswers() {
        val checks = listOf(
            Checks.health(mapOf("steps" to mapOf("com.sec.android.app.shealth" to 12, "org.example" to 3)), null),
            Checks.storage(mapOf("phone.light" to 400_000.0, "phone.apps" to 90_000.0)),
        )
        val text = Report.text("Test report", listOf("Phone" to "Pixel 9"), checks, listOf("Sensors" to listOf("a"), "Empty" to emptyList()))
        assertTrue(text.contains("steps: com.sec.android.app.shealth 12, org.example 3"))
        assertTrue(text.contains("490 KB a day"))
        assertTrue("an empty section is left out", !text.contains("Empty"))
        assertEquals(Verdict.FAILED, Checks.storage(mapOf("phone.light" to 2_400_000.0)).verdict)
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
