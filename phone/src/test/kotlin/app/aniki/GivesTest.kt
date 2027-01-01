package app.aniki

import app.aniki.engine.Measure
import app.aniki.made.Lone
import app.aniki.ui.Gives
import app.aniki.ui.gives
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S20: what the page says about each source. */
class GivesTest {
    private val measures = (1..12).map { Measure("m$it", "Number $it", "h", emptyList()) }
    private fun rows(source: String, known: Int, lost: Int = 0) = measures.mapIndexed { i, m -> Lone(source, m.id, 0, i < known, i < lost) }
    private fun told(vararg rows: List<Lone>): Gives = gives(rows.toList().flatten(), measures) { it.replaceFirstChar(Char::uppercase) }!!

    @Test
    fun theSentenceIsAboutTheOneThatGivesAwayTheMost() {
        assertEquals("No source alone gives away a daily number.", told(rows("wifi", 0), rows("steps", 0, 3)).says)
        assertEquals("Steps alone gives away 1 of the 12 daily numbers, number 1.", told(rows("wifi", 0, 5), rows("steps", 1)).says)
        assertEquals("Wifi alone gives away 11 of the 12 daily numbers, among them number 1 and number 2.", told(rows("steps", 1), rows("wifi", 11)).says)
    }

    @Test
    fun theyStandByWhatTheyKnowAndThenByWhatIsLost() {
        val told = told(rows("a", 2, 1), rows("b", 5), rows("c", 2, 4), rows("d", 0), rows("e", 0, 2))
        assertEquals("one that tells nothing isn't there", listOf("b", "c", "a", "e"), told.some.map { it.source })
        assertEquals(listOf(5 to 0, 2 to 4, 2 to 1, 0 to 2), told.some.map { it.known to it.lost })
        assertEquals(12, told.all)
        assertEquals("in the order of the register", listOf("Number 1", "Number 2"), told.some[1].titles)
        assertTrue(told.some.last().titles.isEmpty())
    }

    @Test
    fun withoutAFinishedChapterThereIsNothingToTell() = assertNull(gives(emptyList(), measures) { it })
}
