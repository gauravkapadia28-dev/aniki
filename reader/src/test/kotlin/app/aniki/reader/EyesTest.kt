package app.aniki.reader

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.content.pm.Signature
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Parcel
import app.aniki.hand.Outbox
import app.aniki.hand.Tally
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAccessibilityNodeInfo
import org.robolectric.shadows.ShadowAccessibilityService
import org.robolectric.shadows.ShadowAccessibilityWindowInfo
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** R21, L1, L6, L8, B1: the service, from an event to the box. All apps and screens here are invented. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EyesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val hatch = Robolectric.buildContentProvider(Hatch::class.java).create("app.aniki.reader").get()
    private val lens get() = Lens.of(context)
    private var service: ServiceController<Eyes>? = null
    private val eyes get() = service!!.get()

    @Before
    @Suppress("DEPRECATION")
    fun withAniki() {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).signatures = arrayOf(Signature("a1"))
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = "app.aniki"
            signatures = arrayOf(Signature("a1"))
        })
        shadowOf(hatch).setCallingPackage("app.aniki")
    }

    @After
    fun letGo() {
        service?.get()?.onUnbind(null)
        lens.outbox.close()
    }

    private fun want(on: Boolean, door: String = "screen_pages", without: List<String> = emptyList()) {
        hatch.call("want", door, Bundle().apply {
            putBoolean("on", on)
            putStringArrayList("apps", ArrayList(without))
        })
        idle()
    }

    private fun connect() {
        service = Robolectric.buildService(Eyes::class.java).create()
        Eyes::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(eyes)
        idle()
    }

    /** Lets both threads do what is due. */
    private fun idle(ms: Long = 0) {
        shadowOf(Looper.getMainLooper()).idle()
        val reading = service?.get()?.hand?.looper ?: return
        shadowOf(reading).idleFor(Duration.ofMillis(ms))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Suppress("DEPRECATION")
    private fun window(id: Int, app: String, vararg texts: String, title: String? = "Sample", type: Int = AccessibilityWindowInfo.TYPE_APPLICATION, pip: Boolean = false, button: String? = null): AccessibilityWindowInfo {
        val root = AccessibilityNodeInfo.obtain().apply {
            packageName = app
            isVisibleToUser = true
        }
        for (words in texts) {
            Shadow.extract<ShadowAccessibilityNodeInfo>(root).addChild(AccessibilityNodeInfo.obtain().apply {
                packageName = app
                isVisibleToUser = true
                text = words
            })
        }
        if (button != null) {
            Shadow.extract<ShadowAccessibilityNodeInfo>(root).addChild(AccessibilityNodeInfo.obtain().apply {
                packageName = app
                isVisibleToUser = true
                isClickable = true
                text = button
            })
        }
        val window = AccessibilityWindowInfo.obtain()
        Shadow.extract<ShadowAccessibilityWindowInfo>(window).apply {
            setId(id)
            setType(type)
            setRoot(root)
            setTitle(title)
            setPictureInPicture(pip)
        }
        return window
    }

    private fun show(vararg windows: AccessibilityWindowInfo) = Shadow.extract<ShadowAccessibilityService>(eyes).setWindows(windows.toList())

    private fun changed(window: Int, times: Int = 1) {
        repeat(times) {
            @Suppress("DEPRECATION")
            val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            ReflectionHelpers.setField(event, "mSourceWindowId", window)
            eyes.onAccessibilityEvent(event)
        }
    }

    private fun event(type: Int, window: Int) {
        @Suppress("DEPRECATION")
        val event = AccessibilityEvent.obtain(type)
        ReflectionHelpers.setField(event, "mSourceWindowId", window)
        eyes.onAccessibilityEvent(event)
    }

    private fun handed(door: String = "screen_pages"): List<Parcel.Row> = lens.outbox.beyond(Doors.find(door)!!, 0, 1000)

    private fun fields(stream: String, door: String = "screen_pages"): List<Map<String, Any?>> =
        handed(door).mapNotNull { it.entry }.filter { it.stream == stream }.map { Json.fields(Entry.text(it.enc, it.body)) }

    private fun words(): List<String> = fields("screen.text").flatMap { o -> (o["lines"] as List<*>).map { (it as List<*>)[1] as String } }

    /** Every row of the box, whatever its door, as text. */
    private fun raw(): List<String> = lens.outbox.readableDatabase.rawQuery("SELECT door, key, stream, enc, body FROM item", null).use {
        List(it.count) { _ ->
            it.moveToNext()
            listOf(it.getString(0), it.getString(1), it.getString(2), if (it.isNull(4)) null else Entry.text(it.getInt(3), it.getBlob(4))).joinToString(" ")
        }
    }

    private fun end() {
        hatch.call("end", null, null)
        idle()
    }

    private fun start(vararg windows: AccessibilityWindowInfo) {
        want(true)
        connect()
        show(*windows)
        changed(windows.firstOrNull()?.id ?: 1)
        idle(1000)
    }

    @Test
    fun aWindowIsReadAndHandedOverOnceAnikiEndsTheVisit() {
        start(window(1, APP, "See you at the pond"))
        assertTrue("an open visit is nowhere yet", handed().isEmpty())
        idle(3000)
        end()
        val answer = hatch.query(Uri.parse("content://app.aniki.reader/heard?door=screen_pages"), null, null, null, null)!!
        assertEquals("two entries and the row that closes them", 3, answer.use { it.count })
        assertEquals(listOf("See you at the pond"), words())
        assertEquals("Sample", fields("screen.pages").single()["title"])
        assertEquals("ended on order, not read again while nothing changes", 1L, fields("screen.pages").single()["readings"])
    }

    @Test
    fun aStormOfAThousandEventsGivesOneReading() {
        start(window(1, APP, "one"))
        idle(10_000)
        show(window(1, APP, "two"))
        changed(1, 1000)
        idle(10_000)
        end()
        assertEquals(2L, fields("screen.pages").single()["readings"])
        assertEquals(listOf("one", "two"), words())
    }

    @Test
    fun twoWindowsAreReadInTheirTurns() {
        start(window(1, APP, "left"), window(2, "com.example.other", "right"))
        idle(5000)
        end()
        assertEquals(setOf("left", "right"), words().toSet())
        assertEquals(2, fields("screen.pages").size)
    }

    @Test
    fun keyboardStatusBarAndPictureInPictureAreNeverAVisit() {
        start(
            window(1, APP, "read me"),
            window(2, "com.example.keys", "q w e", type = AccessibilityWindowInfo.TYPE_INPUT_METHOD),
            window(3, "com.example.bar", "12:00", type = AccessibilityWindowInfo.TYPE_SYSTEM),
            window(4, "com.example.video", "a film", pip = true),
            window(5, "com.example.split", "line", type = AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER),
            window(6, "com.example.over", "over", type = AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY),
        )
        for (id in 2..6) changed(id)
        idle(20_000)
        end()
        assertEquals(listOf("read me"), words())
        assertEquals(1, fields("screen.pages").size)
    }

    @Test
    fun aLockedPhoneIsNotRead() {
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        start(window(1, APP, "private"))
        idle(120_000)
        end()
        assertEquals(emptyList<String>(), raw().filter { it.startsWith("screen_pages") })
    }

    @Test
    fun aVisitEndsWhenThePhoneLocksOrTheScreenGoesOff() {
        start(window(1, APP, "one"))
        idle(3000)
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        context.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        idle()
        assertEquals(listOf("one"), words())
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        idle(10_000)
        changed(1)
        idle(3000)
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        changed(9)
        idle(3000)
        assertEquals(listOf("one", "one"), words())
    }

    @Test
    fun anAppThatIsLeftOutInTheMiddleLeavesNothing() {
        start(window(1, APP, "secret plans"))
        idle(61_000)
        assertTrue(raw().any { it.startsWith("screen_pages.open") && "secret plans" in it })
        want(true, without = listOf(APP))
        changed(1)
        idle(70_000)
        end()
        assertEquals(emptyList<String>(), raw().filter { "secret" in it || APP in it })
    }

    @Test
    fun passwordAppsAndAnikisOwnAreNeverRead() {
        Settings.Secure.putString(context.contentResolver, "autofill_service", "com.example.keeper/.Fill")
        start(window(1, "com.example.keeper", "a"), window(2, "com.example.bitwarden", "b"), window(3, "app.aniki", "c"), window(4, "com.android.systemui", "d"))
        for (id in 1..4) {
            changed(id)
            idle(3000)
        }
        end()
        assertEquals(emptyList<String>(), raw().filter { it.startsWith("screen_pages") })
    }

    @Test
    fun aBrowserThatFillsInPasswordsIsRead() {
        Settings.Secure.putString(context.contentResolver, "autofill_service", "com.example.browser/.Fill")
        val page = Intent(Intent.ACTION_VIEW, Uri.Builder().scheme("https").authority("").build()).addCategory(Intent.CATEGORY_BROWSABLE)
        @Suppress("DEPRECATION")
        shadowOf(context.packageManager).addResolveInfoForIntent(page, ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.example.browser"
                name = "Page"
            }
        })
        start(window(1, "com.example.browser", "ducks"))
        idle(3000)
        end()
        assertEquals(listOf("ducks"), words())
    }

    @Test
    fun switchedOffNothingIsReadAndNoEventIsAskedFor() {
        start(window(1, APP, "one"))
        idle(3000)
        want(false)
        idle()
        assertEquals(0, eyes.events)
        assertEquals(listOf("one"), words())
        show(window(1, APP, "two"))
        changed(1)
        idle(60_000)
        assertEquals(listOf("one"), words())
        want(true, "screen_typed")
        assertTrue("what is typed still needs events", eyes.events != 0)
        want(true)
        idle(3000)
        end()
        assertEquals("what is in front is read without a change", listOf("one", "two"), words())
    }

    @Test
    fun theReaderSaysWhenItStartedAndEnded() {
        start(window(1, APP, "one"))
        idle(3000)
        eyes.onUnbind(null)
        service = null
        assertEquals(listOf("started", "ended"), fields("screen.reader", "reader_state").map { it["what"] })
        assertEquals("ending keeps the visit", listOf("one"), words())
    }

    @Test
    fun withNothingWantedNothingIsWritten() {
        connect()
        assertEquals(0, eyes.events)
        show(window(1, APP, "one"))
        changed(1)
        idle(60_000)
        assertEquals(emptyList<String>(), raw())
    }

    @Test
    fun aVisitThatWasOpenWhenTheReaderWasKilledIsHandedOverAfterwards() {
        // As a reader leaves the box that was ended without a word: nothing has looked into it since.
        val before = Outbox(context)
        val entry = Entry("screen.pages", 1000, 61_000, 0, 1, 0, "{}".toByteArray(), "$APP|1000")
        Tally(before, Doors.SCREEN_PAGES).open(entry.key!!, listOf(entry))
        assertTrue(before.beyond(Doors.SCREEN_PAGES, 0, 10).isEmpty())
        before.close()
        val rows = handed()
        assertEquals(listOf(entry.key, null), rows.map { it.entry?.key })
        assertTrue(raw().none { ".open" in it })
    }

    @Test
    fun whatWasReadUpToTheLastMinuteIsInTheBoxIfTheReaderIsKilled() {
        start(window(1, APP, "read before the end"))
        idle(61_000)
        // Nothing of the running reader is asked: this is what the next one does with the box.
        val after = Outbox(context)
        after.finish(Doors.SCREEN_PAGES)
        after.close()
        assertEquals(listOf("read before the end"), words())
    }

    @Test
    fun aPageThatStandsForMoreThanHalfAnHourIsTwoVisitsThatStandByThemselves() {
        start(window(1, APP, "a long read"))
        idle(31 * 60_000L)
        end()
        assertEquals(listOf("a long read", "a long read"), words())
        assertEquals(30 * 60_000L, handed().mapNotNull { it.entry }.first().let { it.t1 - it.t0 })
    }

    @Test
    fun whatIsOpenIsNeverHandedOverTrimmedOrLostWhenFinished() {
        val box = lens.outbox
        val tally = Tally(box, Doors.SCREEN_PAGES)
        fun entry(key: String, words: String = key) = Entry("screen.text", 1, 2, 0, 1, 0, words.toByteArray(), key)
        tally.open("a", listOf(entry("a", "first form")))
        tally.open("a", listOf(entry("a", "second form")))
        tally.finish("b", listOf(entry("b")))
        tally.close()
        val asked = box.beyond(Doors.SCREEN_PAGES, 0, 10).last().id
        box.together { repeat(50_010) { box.put(Doors.READER_STATE, listOf(entry("c"))) } }
        box.close(Doors.READER_STATE, 0, 1, 1)
        assertEquals("the oldest rows went", 0, box.beyond(Doors.SCREEN_PAGES, 0, 10).size)
        assertEquals(listOf("screen_pages.open screen.text second form"), raw().filter { it.startsWith("screen_pages") }.map { it.replace(" a ", " ") })
        tally.finishOpen()
        val rows = box.beyond(Doors.SCREEN_PAGES, asked, 10)
        assertEquals("Aniki may have asked past the old numbers", listOf("a", null), rows.map { it.entry?.key })
        tally.finishOpen()
        assertEquals("finished once", 2, box.beyond(Doors.SCREEN_PAGES, 0, 10).size)
    }

    /** What Android would answer for its settings and its home screen, with invented apps. */
    @Suppress("DEPRECATION")
    private fun phone(label: String = "Easyways") {
        fun answer(intent: Intent, app: String, name: String?) = shadowOf(context.packageManager).addResolveInfoForIntent(intent, ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = app
                this.name = "Page"
                nonLocalizedLabel = name
                applicationInfo = ApplicationInfo().apply {
                    packageName = app
                    flags = ApplicationInfo.FLAG_SYSTEM
                }
            }
        })
        answer(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), SETTINGS, label)
        answer(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), HOME, "Home")
    }

    /** A window with a line and a button. */
    private fun asking(app: String, words: String) = window(1, app, words, button = "OK")

    /** Another window comes to the front, and stays for [ms]. */
    private fun come(window: AccessibilityWindowInfo, ms: Long = 1000) {
        show(window)
        @Suppress("DEPRECATION")
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        ReflectionHelpers.setField(event, "mSourceWindowId", window.id)
        eyes.onAccessibilityEvent(event)
        idle(ms)
    }

    private fun objected(): List<String> = fields("screen.reader", "reader_state").filter { it["what"] == "objects" }.map { "${it["app"]} ${it["sign"]}" }

    @Test
    fun anAppThatAsksToTurnTheReaderOffIsNotedOnce() {
        start(asking(APP, "Turn off Accessibility to go on"))
        idle(3000)
        changed(1)
        idle(3000)
        assertEquals(listOf("$APP text"), objected())
    }

    @Test
    fun theReadersOwnNameAndThePhonesNameForThePageCount() {
        phone()
        start(asking(APP, "Stop AniKI reader first"))
        come(asking("com.example.other", "Switch EASYWAYS off first"), 3000)
        assertEquals(listOf("$APP text", "com.example.other text"), objected())
    }

    @Test
    fun anAppThatSendsYouToTheAccessibilityPageIsNoted() {
        phone()
        start(window(1, APP, "welcome"))
        come(window(2, SETTINGS, "a switch", title = "Easyways"))
        assertEquals(listOf("$APP settings"), objected())
    }

    @Test
    fun theAccessibilityPageFromTheHomeScreenIsNoSign() {
        phone()
        start(window(1, APP, "welcome"))
        come(window(2, HOME, "icons"))
        come(window(3, SETTINGS, "a switch", title = "Easyways"))
        assertEquals(emptyList<String>(), objected())
    }

    @Test
    fun thePageIsToldAlsoWhereTheSettingsAreLeftOut() {
        phone()
        want(true, without = listOf(SETTINGS))
        connect()
        come(window(1, APP, "welcome"))
        come(window(2, SETTINGS, "a switch", title = "Easyways"))
        assertEquals(listOf("$APP settings"), objected())
        end()
        assertEquals("nothing of the settings", emptyList<Map<String, Any?>>(), fields("screen.pages").filter { it["app"] == SETTINGS })
    }

    @Test
    fun anAppThatIsGoneAtOnceThreeTimesIsNotedBeforeItsWindowIsEverRead() {
        phone()
        start(window(1, HOME, "icons"))
        repeat(3) {
            come(window(2, APP), 200)
            come(window(1, HOME, "icons"), 200)
        }
        assertEquals(listOf("$APP closes"), objected())
    }

    @Test
    fun anAppThatIsLeftOutIsNotNoted() {
        phone()
        want(true, without = listOf(APP))
        connect()
        repeat(3) {
            come(asking(APP, "Turn off accessibility"), 200)
            come(window(2, HOME, "icons"), 200)
        }
        assertEquals(emptyList<String>(), objected())
        assertTrue(raw().none { APP in it })
    }

    @Test
    fun anikisListShowsAtOnce() {
        val shown = mutableListOf<String>()
        lens.objections.notice = object : Notice {
            override fun show(app: String) {
                shown += app
            }

            override fun hide() = Unit
        }
        hatch.call("want", "screen_pages", Bundle().apply {
            putBoolean("on", true)
            putStringArrayList("objecting", arrayListOf(APP))
        })
        connect()
        come(window(1, APP, "hello"))
        assertEquals(listOf(APP), shown)
        assertEquals(emptyList<String>(), objected())
    }

    @Test
    fun withThePagesOffNoSignIsNoted() {
        phone()
        want(true, "screen_typed")
        connect()
        come(asking(APP, "Turn off accessibility"), 3000)
        come(window(2, SETTINGS, "a switch", title = "Easyways"))
        assertEquals(emptyList<String>(), objected())
    }

    @Test
    fun withNoAnswerFromThePhoneTheWordsStillCount() {
        start(window(1, APP, "welcome"))
        come(window(2, SETTINGS, "a switch", title = "Accessibility"))
        come(asking("com.example.other", "no screen reader, please"), 3000)
        assertEquals(listOf("com.example.other text"), objected())
    }

    @Test
    fun tapsAndScrollsAreCountedOncePerSwipe() {
        start(window(1, APP, "one"))
        idle(3000)
        event(AccessibilityEvent.TYPE_VIEW_CLICKED, 1)
        event(AccessibilityEvent.TYPE_VIEW_LONG_CLICKED, 1)
        repeat(10) { event(AccessibilityEvent.TYPE_VIEW_SCROLLED, 1) }
        event(AccessibilityEvent.TYPE_VIEW_CLICKED, 99)
        idle(1000)
        end()
        val pages = fields("screen.pages").single()
        assertEquals(1L, pages["taps"])
        assertEquals(1L, pages["long_taps"])
        assertEquals(1L, pages["scrolls"])
    }

    private companion object {
        const val SETTINGS = "com.example.settings"
        const val HOME = "com.example.home"
        const val APP = "com.example.notes"
    }
}
