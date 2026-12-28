package app.aniki.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ObjectionTest {
    @Test
    fun objectsToAShortPageWithAButton() {
        val words = listOf("accessibility")
        assertEquals(true, Objection.objects("turn off accessibility for sample to go on", 45, 1, 900, words))
        assertEquals(false, Objection.objects("turn off accessibility for sample to go on", 45, 1, 16_000, words))
        assertEquals(false, Objection.objects("a long page on accessibility", 5_200, 3, 900, words))
    }

    @Test
    fun wentToSettingsSoonAfterTheAppCameToTheFront() {
        assertEquals(true, Objection.wentToSettings(1_000, 9_000))
        assertEquals(false, Objection.wentToSettings(1_000, 90_000))
    }

    @Test
    fun closesItselfThreeTimesQuickly() {
        assertEquals(
            true,
            Objection.closesItself(listOf(0L to 90_000L, 100_000L to 1_200L, 110_000L to 900L, 130_000L to 2_000L)),
        )
        assertEquals(false, Objection.closesItself(listOf(100_000L to 1_200L, 110_000L to 900L)))
        assertEquals(false, Objection.closesItself(listOf(0L to 1_200L, 60_000L to 900L, 150_000L to 900L)))
    }
}
