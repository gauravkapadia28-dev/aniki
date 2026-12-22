package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsTest {
    @Test
    fun theWordsCannotBeMistakenForOneAnother() {
        assertEquals(2048, Words.list.size)
        assertEquals("no two begin with the same four letters", 2048, Words.list.map { it.take(4) }.toSet().size)
        assertTrue(Words.list.all { word -> word.length in 3..8 && word.all { it in 'a'..'z' } })
    }

    @Test
    fun aPassphraseIsMadeUpAnewEachTime() {
        val some = List(50) { Words.some() }
        assertEquals(50, some.toSet().size)
        assertTrue(some.all { it.split(' ').size == 6 && it.length >= Words.SHORTEST })
        // Out of so many draws, words from all over the list.
        assertTrue(some.flatMap { it.split(' ') }.map { it[0] }.toSet().size > 15)
    }
}
