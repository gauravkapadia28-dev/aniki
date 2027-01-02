package app.aniki

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.graphics.Color
import app.aniki.record.State
import app.aniki.record.sources.Wallpaper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowWallpaperManager

/** 73.6, G3: a new wallpaper. It needs no right, so all of this is with nothing allowed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [WallpaperTest.Stand::class])
class WallpaperTest {
    /** Gives the numbers that Android would. */
    @Implements(WallpaperManager::class)
    class Stand : ShadowWallpaperManager() {
        @Implementation
        protected fun getWallpaperId(which: Int): Int = if (which == WallpaperManager.FLAG_SYSTEM) number else 99

        @Implementation
        protected fun getWallpaperColors(which: Int): WallpaperColors? = colours
    }

    private companion object {
        var number = 7
        var colours: WallpaperColors? = null
    }

    private val one = Lone(Wallpaper())

    @After
    fun asBefore() {
        number = 7
        colours = null
    }

    @Test
    fun anotherNumberIsStoredWithItsColours() {
        one.start()
        assertEquals("the one that was there first is no change", 0, one.kept().size)
        colours = WallpaperColors(Color.valueOf(Color.rgb(0x11, 0x22, 0x33)), Color.valueOf(Color.rgb(0xFF, 0, 0)), null)
        number = 8
        one.round(Lone.DAY)
        assertEquals(listOf(mapOf("number" to 8L, "colours" to listOf("#112233", "#FF0000"))), one.kept())
        colours = null
        number = 9
        repeat(3) { one.round(60 * 60_000L) }
        assertEquals("once a day is enough, on the charger too", 1, one.kept().size)
        one.round(Lone.DAY)
        assertEquals(mapOf("number" to 9L), one.kept().last())
        assertEquals(listOf("A new wallpaper. Its main colours: #112233, #FF0000", "A new wallpaper"), one.words())
    }

    @Test
    fun oneThatChangesByItselfFallsSilentForAsLongAsItDoes() {
        one.start()
        fun day(changes: Boolean) {
            if (changes) number++
            one.round(Lone.DAY)
        }
        repeat(10) { day(changes = true) }
        assertEquals(10, one.kept().size)
        assertNull(one.standing.source.word)
        repeat(60) { day(changes = true) }
        assertEquals("not for the weeks after that either", 10, one.kept().size)
        assertEquals(State.WORKING, one.standing.state)
        assertTrue("${one.standing.source.word}", "changes by itself" in one.standing.source.word!!)
        one.stop()
        one.start()
        assertTrue("also after a restart", "changes by itself" in one.standing.source.word.orEmpty())
        repeat(28) { day(changes = false) }
        assertNull(one.standing.source.word)
        day(changes = true)
        assertEquals("once it has stopped, the next one counts again", 11, one.kept().size)
    }

    @Test
    fun aPhoneThatGivesNoNumberSaysSoOnce() {
        number = -1
        one.start()
        one.round(Lone.DAY)
        assertEquals(State.MISSING to "This phone gives its wallpaper no number", one.standing.state to one.standing.detail)
        assertEquals(0, one.kept().size)
        assertEquals("the recorder notes it once", 1, one.ledger.read("recorder.source", 0, Long.MAX_VALUE / 2).size)
    }
}
