package app.aniki

import app.aniki.ui.Certainty
import org.junit.Assert.assertEquals
import org.junit.Test

/** S15: how sure a sentence is, in three steps. */
class CalmTest {
    @Test
    fun theStepSaysHowSureASentenceIs() {
        assertEquals(Certainty.LOW, Certainty.of(0.5))
        assertEquals(Certainty.LOW, Certainty.of(0.59))
        assertEquals(Certainty.FAIR, Certainty.of(0.6))
        assertEquals(Certainty.FAIR, Certainty.of(0.84))
        assertEquals(Certainty.HIGH, Certainty.of(0.85))
        assertEquals(Certainty.HIGH, Certainty.of(1.0))
    }
}
