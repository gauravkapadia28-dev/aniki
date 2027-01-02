package app.aniki

import android.app.KeyguardManager
import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.aniki.engine.Span
import app.aniki.ui.Bar
import app.aniki.ui.DayBand
import app.aniki.ui.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** S24, B2: when the widget is drawn, and what can be seen on it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var awake = true
    private var time = 1_000_000L
    private var ids = intArrayOf(1)
    private var line = "Nothing unusual so far."
    private var now = 80L
    private var worked = 0
    private val put = mutableListOf<RemoteViews>()
    private val widgets = Widgets(context, { worked += 1; says() }, { awake }, { time }, { ids }, { _, views -> put += views })

    private fun band() = DayBand(
        0, 100, now, listOf(Bar(null, 0, 30, "", Tone.ASLEEP, 1.0), Bar(null, 30, now, "", Tone.HOME, 1.0)), listOf(Bar(null, 40, 45, "", Tone.WAY, 1.0)),
        listOf(Span(10, 20)), listOf(Bar(null, 90, 95, "", Tone.INK, 1.0)), listOf(Span(45, 50)), null, listOf(0L to "0", 50L to "12"), "Today so far: asleep, at home",
    )

    private fun says() = WidgetSays(line, "14:30", band())

    private fun shown(views: RemoteViews): View = views.apply(context, FrameLayout(context))

    @Test
    fun itRestsWhileNobodyLooks() {
        awake = false
        assertFalse(widgets.draw())
        assertFalse("not even when something was switched", widgets.draw(anew = true))
        awake = true
        ids = IntArray(0)
        assertFalse(widgets.draw())
        assertEquals("nothing is worked out for a widget that isn't there", 0, worked)
        assertTrue(put.isEmpty())
    }

    @Test
    fun twoRoundsWithTheSameToSayDrawOnce() {
        assertTrue(widgets.draw())
        time += 14 * 60_000
        now = 85
        assertFalse("the day going on is nothing new", widgets.draw())
        assertEquals(1, put.size)
        line = "Recording is paused."
        assertTrue(widgets.draw())
        time += 14 * 60_000
        assertFalse(widgets.draw())
        assertTrue("a switch counts at once", widgets.draw(anew = true))
        time += 15 * 60_000
        assertTrue("the time on it is a quarter of an hour old", widgets.draw())
        assertEquals(4, put.size)
    }

    @Test
    fun whatGoesWrongStaysWithTheWidget() {
        val broken = Widgets(context, { error("no ledger") }, { true }, { time }, { ids }, { _, views -> put += views })
        assertFalse(broken.draw())
        Widgets(context, ::says, { true }, { time }, { ids }, { _, _ -> error("no home screen") }).draw()
        assertTrue(put.isEmpty())
    }

    @Test
    fun withTheLockOnItSaysNothing() {
        val view = shown(widgets.one(WidgetSays(LOCKED, "14:30", null), 250, 120f))
        assertEquals("Open Aniki", view.findViewById<TextView>(R.id.line).text.toString())
        assertEquals("", view.findViewById<TextView>(R.id.at).text.toString())
        val band = view.findViewById<ImageView>(R.id.band)
        assertEquals(View.GONE, band.visibility)
        assertEquals("no picture goes along either", null, band.drawable)
    }

    /** P1: what is worked out for it asks the lock itself. */
    @Test
    fun nothingIsLookedUpBehindTheLock() {
        val app = ApplicationProvider.getApplicationContext<Aniki>()
        val keys = shadowOf(app.getSystemService(KeyguardManager::class.java))
        keys.setIsDeviceSecure(true)
        assertTrue("the lock is on from the start", app.prefs.guarded)
        app.widgetNow().run {
            assertEquals(LOCKED, line)
            assertEquals(null, band)
        }
        keys.setIsDeviceSecure(false)
        assertEquals("Nothing is known of today yet.", app.widgetNow().line)
        app.still = true
        assertEquals("while something is erased, nobody has paused it", "Nothing is known of today yet.", app.widgetNow().line)
        app.prefs.recording = false
        assertEquals("Recording is paused.", app.widgetNow().line)
    }

    @Test
    fun beforeTheFirstDrawingItSaysTheSame() {
        val view = shown(RemoteViews(context.packageName, R.layout.widget))
        assertEquals("Open Aniki", view.findViewById<TextView>(R.id.line).text.toString())
        assertEquals(View.GONE, view.findViewById<ImageView>(R.id.band).visibility)
    }

    @Test
    fun theSentenceTheTimeAndTheStrip() {
        val view = shown(widgets.one(says(), 250, 48f))
        assertEquals(line, view.findViewById<TextView>(R.id.line).text.toString())
        assertEquals("14:30", view.findViewById<TextView>(R.id.at).text.toString())
        view.findViewById<ImageView>(R.id.band).run {
            assertEquals(View.VISIBLE, visibility)
            assertEquals("Today so far: asleep, at home", contentDescription)
        }
        assertTrue("a tap opens Aniki", view.hasOnClickListeners() || view.findViewById<View>(android.R.id.background).hasOnClickListeners())
    }

    @Test
    fun aPictureIsNeverLargerThanTheWidgetOrAMegabyte() {
        val density = context.resources.displayMetrics.density
        for (high in listOf(false, true)) for (wide in listOf(250, 800, 4_000)) for (dark in listOf(false, true)) {
            val picture = widgets.picture(band(), wide, high, dark)
            assertTrue("$wide", picture.width <= wide * density && picture.height <= (if (high) 58 else 16) * density + 1)
            assertTrue("$wide: ${picture.width} by ${picture.height}", picture.width * picture.height * 4 <= 1_048_576)
        }
    }

    @Test
    fun theSentenceHasRoomInEverySize() {
        val long = WidgetSays("You sleep longer on the night after a day on which you have walked for an hour.", "14:30", band())
        for ((height, lines) in listOf(32f to 1, 40f to 1, 72f to 1, 100f to 2, 140f to 2)) {
            val view = shown(widgets.one(long, 230, height))
            val row = view.findViewById<View>(R.id.row).layoutParams as android.view.ViewGroup.MarginLayoutParams
            val strip = view.findViewById<View>(R.id.band).layoutParams.height
            assertEquals("$height", lines, view.findViewById<TextView>(R.id.line).maxLines)
            assertTrue("$height: ${row.height} and ${row.topMargin} below $strip", row.height >= (if (height < 40) 14 else 17) && row.height + row.topMargin + strip <= height)
        }
    }

    @Test
    fun onlyWhatItShowsCounts() {
        assertTrue(Widgets.same(says(), WidgetSays(line, "14:45", band())))
        assertFalse(Widgets.same(says(), WidgetSays("Open Aniki", "14:30", null)))
        assertNotEquals(LOCKED, line)
    }
}
