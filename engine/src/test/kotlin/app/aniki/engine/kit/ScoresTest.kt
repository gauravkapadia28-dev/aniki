package app.aniki.engine.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoresTest {
    @Test
    fun logScore() {
        assertEquals(2.302585092994046, logScore(0.9, false), 1e-9)
        assertEquals(0.020202707317519466, logScore(0.999, true), 1e-9)
    }

    @Test
    fun honest() {
        val forecasts = listOf(
            0.2 to false,
            0.2 to true,
            0.4 to false,
            0.6 to true,
            0.8 to true,
        )
        val out = honest(forecasts)
        val expected = listOf(
            0.2 to 0.3333333333333333,
            0.4 to 0.3333333333333333,
            0.6 to 1.0,
            0.8 to 1.0,
        )
        assertEquals(expected.size, out.steps.size)
        for (i in expected.indices) {
            assertEquals(expected[i].first, out.steps[i].t, 1e-9)
            assertEquals(expected[i].second, out.steps[i].value, 1e-9)
        }
        assertEquals(0.18666666666666668, out.off, 1e-9)
    }

    @Test
    fun takesTheLead() {
        val leader = noise(1, 60).map { it + 1 }
        val rival = noise(2, 60).toList()
        val out = takesTheLead(leader, rival, 20)
        assertTrue(out.takes)
        assertEquals(5.235745412296611, out.ahead!!, 1e-9)
    }

    @Test
    fun takesTheLeadWithTooFewDays() {
        val leader = noise(1, 27).map { it + 1 }
        val rival = noise(2, 27).toList()
        val out = takesTheLead(leader, rival, 1)
        assertFalse(out.takes)
        assertNull(out.ahead)
    }

    @Test
    fun takesTheLeadWithoutChange() {
        val leader = List(30) { 1.0 }
        val rival = List(30) { 2.0 }
        val out = takesTheLead(leader, rival, 1)
        assertFalse(out.takes)
        assertNull(out.ahead)
    }

    @Test
    fun shown() {
        val answers = listOf(
            "a" to doubleArrayOf(65.0, 1.0, 3.0),
            "b" to doubleArrayOf(60.0, 2.9, 5.0),
            "c" to doubleArrayOf(58.0, 1.2, 2.8),
            "d" to doubleArrayOf(50.0, 6.0, 8.0),
        )
        assertEquals(listOf("a", "b", "d"), shown(answers))
    }

    @Test
    fun shownOnlyLeader() {
        val answers = listOf(
            "a" to doubleArrayOf(80.0, 1.0, 3.0),
            "b" to doubleArrayOf(60.0, 2.9, 5.0),
        )
        assertEquals(listOf("a"), shown(answers))
    }
}
