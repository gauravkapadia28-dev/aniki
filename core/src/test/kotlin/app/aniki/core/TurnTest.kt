package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TurnTest {
    @Test
    fun aWindowIsReadAgainAfterQuietOrAtTheGap() {
        assertEquals(2000L, Turn.nextRead(1000, 1100, 0, 2000))
        assertEquals(2500L, Turn.nextRead(1000, 1100, 500, 2000))
        assertEquals(3000L, Turn.nextRead(1000, 9000, 0, 2000))
    }

    @Test
    fun theGapGrowsWithTheWorkOfTheDay() {
        val gaps = listOf(0L, 49L, 50L, 75L, 100L).map { Turn.gapOf(it, 100L) }
        assertEquals(listOf(2000L, 2000L, 4000L, 8000L, null), gaps)
    }
}
