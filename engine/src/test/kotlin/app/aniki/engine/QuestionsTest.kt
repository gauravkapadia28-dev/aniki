package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S7: questions with known answers. */
class QuestionsTest {
    private val one = Invented(651, 60)
    private val questions = Kept.of(one).known(Side.WITH).let { Questions(Register.own, it) }

    @Test
    fun howMuch() {
        val nights = one.sleeps.filter { it.length > 3 * 3_600_000L }.sortedBy { it.from }
        val answer = questions.ask("How long did I sleep in the last 3 weeks?")
        assertEquals("sleep_hours", answer.measure?.id)
        assertTrue("${answer.used.size}", answer.used.size in 14..21)
        assertEquals(nights.takeLast(21).map { it.length / 3_600_000.0 }.median(), answer.middle!!, 0.7)
        assertEquals("steps", questions.ask("how many steps do I walk?").measure?.id)
        assertEquals("home_hours", questions.ask("How much time am I at home?").measure?.id)
    }

    @Test
    fun itSaysWhatIsMissingAndWhatItDoesNotUnderstand() {
        questions.ask("how long did I sleep in the last 2 days?").run { assertTrue("$missing", middle == null && missing in 3..5) }
        assertNull(questions.ask("What is the meaning of it all?").measure)
        assertNull(questions.ask("how much cheese do I eat?").measure)
    }
}
