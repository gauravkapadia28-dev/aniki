package app.aniki.engine.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GapsTest {
    private val steps = timeBetween(listOf(3, 5, 5, 9, 20), 7)

    @Test
    fun timeBetween() {
        val expected = listOf(3 to 0.8333333333333334, 5 to 0.5, 9 to 0.25, 20 to 0.0)
        assertEquals(expected.size, steps.size)
        for (i in expected.indices) {
            assertEquals(expected[i].first, steps[i].days)
            assertEquals(expected[i].second, steps[i].share, 1e-9)
        }
    }

    @Test
    fun lasts() {
        assertEquals(0.5, lasts(steps, 6), 1e-9)
    }

    @Test
    fun within() {
        assertEquals(0.5, within(listOf(3, 5, 5, 9, 20), 7, 7), 1e-9)
    }

    @Test
    fun longerThan() {
        assertEquals(5, longerThan(steps, 0.5))
        assertNull(longerThan(steps, -1.0))
    }
}
