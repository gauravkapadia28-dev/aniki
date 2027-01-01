package app.aniki

import app.aniki.engine.View
import app.aniki.made.Verdict
import app.aniki.ui.Area
import app.aniki.ui.Columns
import app.aniki.ui.Ground
import app.aniki.ui.Learned
import app.aniki.ui.opening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** S15: which sentences stand on top of Portrait. */
class OpeningTest {
    private val chart = Columns("Monday to Sunday", listOf(1.0), emptyList(), "")
    private fun thinks(id: String, part: Area, sure: Double?, found: Boolean = true, verdict: String? = null) =
        Learned(id, Ground.THINKS, part, id, "", null, null, verdict = verdict, sure = sure, found = found)
    private fun seen(id: String, part: Area) = Learned(id, Ground.SEEN, part, id, "", null, null)
    private fun opened(vararg all: Learned, drawn: Set<String> = emptySet(), none: Set<String> = emptySet()) =
        opening(all.toList(), drawn.associateWith { chart }) { if (it in none) View.NONE else View.DAY }
    private fun ids(vararg all: Learned, drawn: Set<String> = emptySet(), none: Set<String> = emptySet()) = opened(*all, drawn = drawn, none = none).some.map { it.id }

    @Test
    fun aChartNeedsSeventyPercent() {
        val almost = opened(thinks("a", Area.SLEEP, 0.69), thinks("b", Area.PHONE, 0.8), drawn = setOf("a"))
        assertEquals(listOf("b", "a"), almost.some.map { it.id })
        assertNull(almost.chart)
        val enough = opened(thinks("a", Area.SLEEP, 0.7), thinks("b", Area.PHONE, 0.8), drawn = setOf("a"))
        assertEquals("the surer one without a chart comes second", listOf("a", "b"), enough.some.map { it.id })
        assertSame(chart, enough.chart)
    }

    @Test
    fun threeComeFromThreePartsIfThereAreThree() {
        val all = arrayOf(thinks("a", Area.SLEEP, 0.9), thinks("b", Area.SLEEP, 0.89), thinks("c", Area.BODY, 0.7), thinks("d", Area.PHONE, null))
        assertEquals(listOf("a", "c", "d"), ids(*all))
        assertEquals("with two parts only, the surest of any part follows", listOf("a", "c", "b"), ids(*all.sliceArray(0..2)))
    }

    @Test
    fun twoAreFilledUpWithWhatWasSeen() {
        val some = arrayOf(seen("home", Area.PLACES), seen("nights", Area.SLEEP), thinks("a", Area.SLEEP, 0.9), thinks("b", Area.PLACES, 0.8), seen("calls", Area.PEOPLE))
        assertEquals(listOf("a", "b", "calls"), ids(*some))
        assertEquals("from any part when none is new", listOf("a", "b", "home"), ids(*some.sliceArray(0..3)))
    }

    @Test
    fun whatWasCalledWrongFoundNothingOrShowsNoCertaintyIsNotThere() {
        assertEquals(listOf("c"), ids(thinks("a", Area.SLEEP, 0.9, verdict = Verdict.WRONG), thinks("b", Area.BODY, 0.9, found = false), thinks("c", Area.PHONE, 0.6), thinks("d", Area.HABITS, 0.9), none = setOf("d")))
    }

    @Test
    fun withNothingItIsEmpty() {
        assertTrue(opened().some.isEmpty())
        assertNull(opened().chart)
    }
}
