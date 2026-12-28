package app.aniki

import app.aniki.core.Check
import app.aniki.core.Coverage
import app.aniki.core.Gap
import app.aniki.core.Verdict
import app.aniki.ui.gapsLine
import app.aniki.ui.storageLine
import org.junit.Assert.assertEquals
import org.junit.Test

private const val MIN = 60_000L
private const val DAY = 24 * 60 * MIN

/** S1 and S22: the lines about gaps and storage. */
class SettingsTest {
    private val midnight = 20 * DAY
    private val today = midnight..midnight + DAY - 1
    private val yesterday = midnight - DAY..midnight - 1

    private fun coverage(vararg gaps: Gap) = Coverage(midnight - DAY, midnight + DAY, 0, gaps.toList(), 1)

    @Test
    fun withoutCoverageNothingIsSaidOfTheDays() {
        assertEquals("Nothing recorded yet", gapsLine(null, today, yesterday))
    }

    @Test
    fun aDayWithoutAGapSaysNone() {
        assertEquals("None today, none yesterday", gapsLine(coverage(), today, yesterday))
    }

    @Test
    fun aGapIsCountedInTheDayItLies() {
        assertEquals("54 min today, none yesterday", gapsLine(coverage(Gap(midnight + 60 * MIN, midnight + 114 * MIN, null)), today, yesterday))
    }

    @Test
    fun aGapAcrossMidnightIsSplitBetweenTheDays() {
        val gap = Gap(midnight - 30 * MIN, midnight + 24 * MIN, "paused")
        assertEquals("24 min today, 30 min yesterday", gapsLine(coverage(gap), today, yesterday))
    }

    @Test
    fun storageShowsTheSizeAndTheDayOnceThereIsOne() {
        val bytes = 312_000_000L
        assertEquals("312 MB", storageLine(bytes, null))
        assertEquals("312 MB", storageLine(bytes, Check("How much storage does a day take?", Verdict.WAITING, "Needs a whole day first")))
        assertEquals("312 MB, 1.4 MB a day", storageLine(bytes, Check("How much storage does a day take?", Verdict.PASSED, "1.4 MB a day")))
    }
}
