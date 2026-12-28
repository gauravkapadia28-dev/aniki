package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** E17: what Aniki makes is no reading, and nothing entered. */
class StreamsTest {
    @Test
    fun aForecastIsNotEntered() {
        assertFalse(Streams.entered("made.forecast"))
    }

    @Test
    fun aSavedQuestionIsEnteredAndAReviewIsNot() {
        assertTrue(Streams.entered("said.question"))
        assertFalse(Streams.entered("made.review"))
        assertFalse(Streams.entered("made.looked"))
    }

    @Test
    fun eachHasItsWords() {
        fun title(stream: String, vararg fields: Pair<String, Any?>) = Plain({ "$it" }) { it }.of(Entry.json(stream, 0, 0, *fields)).title
        assertEquals("Aniki looked back on four weeks", title("made.review"))
        assertEquals("You looked at what Aniki expects", title("made.looked"))
        assertEquals("You saved a question", title("said.question"))
        assertEquals("You took back a question", title("said.question", "gone" to true))
    }
}
