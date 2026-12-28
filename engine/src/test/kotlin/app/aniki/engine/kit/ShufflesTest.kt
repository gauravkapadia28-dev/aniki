package app.aniki.engine.kit

import app.aniki.engine.find.Draws
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShufflesTest {
    @Test
    fun blocks() {
        assertEquals(listOf(3, 4, 5, 0, 1, 2, 6, 7, 8, 9), blocks(10, 3, Draws(1)))
    }

    @Test
    fun drawnAgain() {
        assertEquals(listOf(5, 6, 7, 3, 4, 5, 1, 2, 3, 2), drawnAgain(10, 3, Draws(1)))
    }

    @Test
    fun moved() {
        assertEquals(listOf(34, 74, 114), moved(listOf(20, 60, 100), 120, 14))
    }

    @Test
    fun datesAgain() {
        val series = noise(6, 120)
        val result = datesAgain(listOf(20, 60, 100), 120, { days -> days.sumOf { series[it] } }, Draws(1), 200)
        assertEquals(3.486148165991854, result.own, 1e-9)
        assertEquals(0.03980099502487562, result.chance, 1e-9)
    }

    @Test
    fun againstOtherDates() {
        val series = noise(6, 120)
        val result = againstOtherDates({ d: Int -> series[d] }, 3, (10 until 120).toList())!!
        assertEquals(0.2072072072072072, result, 1e-9)
    }

    @Test
    fun againstOtherDatesWithFewerThan40() {
        val series = noise(6, 120)
        assertNull(againstOtherDates({ d: Int -> series[d] }, 3, (10 until 49).toList()))
    }

    @Test
    fun weekShape() {
        val series = noise(1, 70)
        val x = series.mapIndexed { t, v -> Pair(t % 7, v + if (t % 7 == 5) 2.0 else 0.0) }
        val result = weekShape(x, Draws(1), 200)
        val expected = listOf(
            0.4116440903000363,
            0.016266557585967227,
            0.08154330549150653,
            -0.07326266708533449,
            -0.23219968182575773,
            1.1357470898891648,
            0.6079294503434957,
        )
        assertEquals(7, result.own.size)
        for (i in expected.indices) assertEquals(expected[i], result.own[i], 1e-9)
        assertEquals(0.004975124378109453, result.chance, 1e-9)
    }
}
