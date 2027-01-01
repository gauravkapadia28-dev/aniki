package app.aniki

import app.aniki.core.Check
import app.aniki.core.Coverage
import app.aniki.core.Gap
import app.aniki.core.Verdict
import app.aniki.record.Board
import app.aniki.ui.Cause
import app.aniki.ui.Numbers
import app.aniki.ui.gapsLine
import app.aniki.ui.settings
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

    private fun rows(numbers: Numbers = Numbers(), checks: List<Check> = emptyList(), causes: List<Cause> = emptyList(), kinds: Int? = 0, guarded: Boolean = false, last: String? = null) =
        settings(Board(true, 0, 0, emptyList()), numbers, checks, causes, kinds, guarded, last, "None today, none yesterday") { "2 hours ago" }.associate { it.title to it.about }

    @Test
    fun aRecorderThatHasJustBegunSaysWhatIsntThereYet() {
        assertEquals(
            mapOf(
                "Sources" to "0 of 0 are on", "What was read" to "Nothing read yet", "Gaps" to "None today, none yesterday", "Battery" to "Needs a whole day first", "Storage" to "0 bytes",
                "Backup" to "None yet", "Lock" to "Off", "Files you added" to "None", "Checks and tests" to "Test report",
                "Every right, one by one" to "What Aniki's apps may do, and what they leave alone",
            ),
            rows(),
        )
    }

    @Test
    fun eachRowSaysHowItStands() {
        val checks = listOf(Check("a", Verdict.PASSED, ""), Check("b", Verdict.FAILED, ""), Check("c", Verdict.INFO, ""))
        val told = rows(Numbers(cost = 1.14, backupAt = 1), checks, listOf(Cause("", "", null, "", false, 3)), 2, true, "14:31")
        assertEquals("0 of 0 are on. 1 cause holds back 3 things", told["Sources"])
        assertEquals("Last at 14:31", told["What was read"])
        assertEquals("About 1.1% of a full battery a day", told["Battery"])
        assertEquals("Last one 2 hours ago", told["Backup"])
        assertEquals("Asks for your fingerprint or PIN", told["Lock"])
        assertEquals("2 kinds", told["Files you added"])
        assertEquals("what only tells something isn't counted", "1 of 2 checks passed. Test report", told["Checks and tests"])
        assertEquals("The last try didn't work", rows(Numbers(backupAt = 1, backupTrouble = "no room"))["Backup"])
    }
}
