package app.aniki

import android.app.KeyguardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.engine.Span
import app.aniki.ui.Bar
import app.aniki.ui.DayBand
import app.aniki.ui.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** S24: what stands on a home screen, where others can see it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetSaysTest {
    private val stays = listOf(Bar("episode:1", 0, 30, "Asleep", Tone.ASLEEP, 1.0), Bar("episode:2", 30, 60, "Mill Lane", Tone.ELSEWHERE, 1.0), Bar("episode:3", 60, 70, "Home", Tone.HOME, 1.0), Bar("episode:4", 75, 80, "Home", Tone.HOME, 1.0))
    private fun band(parts: List<Bar> = stays, phone: List<Span> = emptyList()) =
        DayBand(0, 100, 80, parts, parts.take(1).map { Bar("episode:9", 70, 75, "Walk to Mill Lane", Tone.WAY, 1.0) }, phone, listOf(Bar("entry:5", 90, 95, "Dinner with Robin", Tone.INK, 1.0)), emptyList(), null, emptyList(), "Today so far: Mill Lane from 1 to 2, Dinner with Robin at 3")
    private val names = setOf("Robin", "Mill Lane", "Dinner with Robin", "")

    private fun says(new: String? = null, unusual: String? = null, band: DayBand = band(), locked: Boolean = false, recording: Boolean = true) = widgetSays(new, unusual, names, band, "14:30", locked, recording)

    @Test
    fun theFirstRowThatFitsWins() {
        val (new, unusual) = "You sleep longer than in the month before." to "Steps, 14,200, far above usual."
        says(new, unusual, locked = true, recording = false).run {
            assertEquals("Open Aniki", line)
            assertNull(band)
        }
        says(new, unusual, recording = false).run {
            assertEquals("Recording is paused.", line)
            assertTrue(band != null)
        }
        assertEquals(new, says(new, unusual).line)
        assertEquals(unusual, says(null, unusual).line)
        assertEquals("Nothing unusual so far.", says().line)
        val bare = DayBand(0, 100, 80, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), null, emptyList(), "Nothing is known of today yet.")
        assertEquals("Nothing is known of today yet.", says(band = bare).line)
        assertEquals("once the phone was used, something is known", "Nothing unusual so far.", says(band = band(emptyList(), listOf(Span(10, 20)))).line)
        assertEquals("14:30", says().at)
    }

    @Test
    fun aSentenceWithANameOrTooLongStaysInside() {
        val unusual = "Steps, 14,200, far above usual."
        assertEquals(unusual, says("You talk with ROBIN more than before.", unusual).line)
        assertEquals("Nothing unusual so far.", says("You talk with Robin more than before.", "Longer at mill lane than usual.").line)
        assertEquals(80, "a".repeat(80).let { says(it).line }.length)
        assertEquals("Nothing unusual so far.", says("a".repeat(81)).line)
        assertEquals("Nothing unusual so far.", says(" ").line)
    }

    @Test
    fun theBandHasNoNames() {
        val band = says().band!!
        assertTrue((band.parts + band.ways + band.plans).all { it.label.isEmpty() && it.page == null })
        assertEquals("Today so far: asleep, elsewhere, at home, on the way", band.says)
        assertEquals("Today so far: at the phone", says(band = band(emptyList(), listOf(Span(10, 20)))).band!!.says)
        assertEquals(stays.map { Triple(it.from, it.to, it.tone) }, band.parts.map { Triple(it.from, it.to, it.tone) })
    }

    @Test
    fun aLockThatIsWantedOnAPhoneWithoutOneShutsNothing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keys = shadowOf(context.getSystemService(KeyguardManager::class.java))
        keys.setIsDeviceSecure(false)
        assertFalse(Gate(context, { true }).locks)
        keys.setIsDeviceSecure(true)
        assertTrue(Gate(context, { true }).locks)
        assertFalse(Gate(context, { false }).locks)
    }
}
