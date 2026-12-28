package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SheetTest {
    @Test
    fun aLineIsTidiedAndShaped() {
        assertEquals("Good morning", tidy("  Good \n morning "))
        assertEquals("Room 00b", shape("Room 12b"))
    }

    @Test
    fun aSheetKeepsEachLineOnceAndCountsTheNewOnes() {
        val rounds = listOf(
            listOf("Hello  there", "Hello there", "0:01"),
            (1 until 40).map { "0:${it.toString().padStart(2, '0')}" } + "Bye",
        )
        val sheet = Sheet()
        val counts = rounds.mapIndexed { i, texts -> sheet.see(texts, i * 2) }
        assertEquals(listOf(2, 20), counts)
        assertEquals(22, sheet.lines.size)
        assertEquals(2 to "Bye", sheet.lines.last())
        assertEquals(94, sheet.letters)
    }
}
