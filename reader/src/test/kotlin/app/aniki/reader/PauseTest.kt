package app.aniki.reader

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAccessibilityNodeInfo
import org.robolectric.shadows.ShadowAccessibilityService
import org.robolectric.shadows.ShadowAccessibilityWindowInfo
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** Robolectric's service, which also notes what was so when it switched itself off. */
@Implements(AccessibilityService::class)
class Quitting : ShadowAccessibilityService() {
    @Implementation
    fun disableSelf() {
        calls.add(atQuit())
    }

    companion object {
        val calls = mutableListOf<String>()
        var atQuit: () -> String = { "" }
    }
}

/** Android's secure settings, which refuse to be written without the right. */
@Implements(Settings.Secure::class)
class Guarded {
    companion object {
        var refuses = false
        val there = HashMap<String, String?>()
        val written = mutableListOf<Pair<String, String?>>()

        @JvmStatic
        @Implementation
        fun getString(resolver: ContentResolver, name: String): String? = there[name]

        @JvmStatic
        @Implementation
        fun putString(resolver: ContentResolver, name: String, value: String?): Boolean {
            if (refuses) throw SecurityException("no right")
            written.add(name to value)
            there[name] = value
            return true
        }

        @JvmStatic
        @Implementation
        fun putInt(resolver: ContentResolver, name: String, value: Int): Boolean {
            if (refuses) throw SecurityException("no right")
            there[name] = value.toString()
            return true
        }
    }
}

/** Q6, Q7, G5: pausing and resuming, from the tap to the box. All apps here are invented. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [Quitting::class, Guarded::class])
class PauseTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val hatch = Robolectric.buildContentProvider(Hatch::class.java).create("app.aniki.reader").get()
    private val lens get() = Lens.of(context)
    private val notices get() = context.getSystemService(NotificationManager::class.java)
    private var service: ServiceController<Eyes>? = null
    private val eyes get() = service!!.get()

    @Before
    @Suppress("DEPRECATION")
    fun withAniki() {
        Quitting.calls.clear()
        Quitting.atQuit = { "marked ${lens.pause.marked}, box ${words()}" }
        Guarded.refuses = false
        Guarded.written.clear()
        Guarded.there.clear()
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).signatures = arrayOf(Signature("a1"))
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = "app.aniki"
            signatures = arrayOf(Signature("a1"))
        })
        shadowOf(hatch).setCallingPackage("app.aniki")
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        setting(SERVICES, "$OTHER_ONE:$OURS")
    }

    @After
    fun letGo() {
        service?.get()?.onUnbind(null)
        lens.outbox.close()
    }

    private fun setting(name: String, value: String?) {
        Guarded.there[name] = value
    }

    private fun want(on: Boolean = true, without: List<String> = emptyList(), objecting: List<String> = emptyList()) {
        hatch.call("want", "screen_pages", Bundle().apply {
            putBoolean("on", on)
            putStringArrayList("apps", ArrayList(without))
            putStringArrayList("objecting", ArrayList(objecting))
        })
        idle()
    }

    private fun connect() {
        service = Robolectric.buildService(Eyes::class.java).create()
        Eyes::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(eyes)
        idle()
    }

    /** As Android does after the service has switched itself off, or its owner has. */
    private fun unbind() {
        eyes.onUnbind(null)
        service = null
        idle()
    }

    private fun idle(ms: Long = 0) {
        shadowOf(Looper.getMainLooper()).idle()
        val reading = service?.get()?.hand?.looper
        if (reading != null) shadowOf(reading).idleFor(Duration.ofMillis(ms)) else shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun window(app: String, words: String): AccessibilityWindowInfo {
        @Suppress("DEPRECATION")
        val root = AccessibilityNodeInfo.obtain().apply {
            packageName = app
            isVisibleToUser = true
        }
        @Suppress("DEPRECATION")
        Shadow.extract<ShadowAccessibilityNodeInfo>(root).addChild(AccessibilityNodeInfo.obtain().apply {
            packageName = app
            isVisibleToUser = true
            text = words
        })
        @Suppress("DEPRECATION")
        val window = AccessibilityWindowInfo.obtain()
        Shadow.extract<ShadowAccessibilityWindowInfo>(window).apply {
            setId(app.hashCode())
            setType(AccessibilityWindowInfo.TYPE_APPLICATION)
            setRoot(root)
            setTitle("Sample")
        }
        return window
    }

    /** [app] comes to the front with [words] and stays for [ms]. */
    private fun come(app: String, words: String = "hello", ms: Long = 1000) {
        val window = window(app, words)
        Shadow.extract<ShadowAccessibilityService>(eyes).setWindows(listOf(window))
        @Suppress("DEPRECATION")
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        ReflectionHelpers.setField(event, "mSourceWindowId", window.id)
        eyes.onAccessibilityEvent(event)
        idle(ms)
    }

    /** The reader is on, and an app that Aniki lists is in front, so the first notification stands. */
    private fun objecting(words: String = "see you at the pond") {
        want(objecting = listOf(BANK))
        connect()
        come(BANK, words, 3000)
    }

    private fun notice(id: Int): Notification? = shadowOf(notices).getNotification(id)

    private fun title(id: Int) = notice(id)?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun text(id: Int) = notice(id)?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun tap(id: Int) {
        notice(id)!!.actions.single().actionIntent.send()
        idle()
    }

    private fun fields(stream: String, door: String): List<Map<String, Any?>> =
        lens.outbox.beyond(Doors.find(door)!!, 0, 1000).mapNotNull { it.entry }.filter { it.stream == stream }.map { Json.fields(Entry.text(it.enc, it.body)) }

    private fun words(): List<String> = fields("screen.text", "screen_pages").flatMap { o -> (o["lines"] as List<*>).map { (it as List<*>)[1] as String } }

    private fun told(): List<Map<String, Any?>> = fields("screen.reader", "reader_state").filter { it["what"] == "paused" || it["what"] == "resumed" }

    @Test
    fun theReaderGoesToTheEndOfTheListAndTheOthersStayAsTheyWere() {
        assertEquals(OURS, Taps.withReader(null))
        assertEquals(OURS, Taps.withReader(""))
        assertEquals("$OTHER_ONE:$OURS", Taps.withReader(OTHER_ONE))
        val three = "$OTHER_ONE:com.example.two/com.example.two.Two:com.example.three/.Three"
        assertEquals("$three:$OURS", Taps.withReader(three))
        assertEquals("$OTHER_ONE:$OURS", Taps.withReader("$OTHER_ONE:"))
        for (spelling in listOf(OURS, "app.aniki.reader/.Eyes")) {
            assertEquals("$OTHER_ONE:$spelling:$OTHER_ONE", Taps.withReader("$OTHER_ONE:$spelling:$OTHER_ONE"))
        }
    }

    @Test
    fun theNotificationSaysWhoObjectsAndMakesNoSound() {
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = BANK
            applicationInfo = ApplicationInfo().apply {
                packageName = BANK
                nonLocalizedLabel = "Sample Bank"
            }
        })
        objecting()
        assertEquals("Sample Bank seems to object to the reader.", title(Pause.OBJECTS))
        assertEquals(listOf("Pause the reader"), notice(Pause.OBJECTS)!!.actions.map { it.title.toString() })
        val channel = notices.getNotificationChannel(notice(Pause.OBJECTS)!!.channelId)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertFalse(channel.canShowBadge())
    }

    @Test
    fun anAppWhoseNameAndroidHidesIsCalledByItsPackage() {
        objecting()
        assertEquals("$BANK seems to object to the reader.", title(Pause.OBJECTS))
    }

    @Test
    fun aPauseInTheMiddleOfAVisitKeepsItAndOnlyThenSwitchesOff() {
        objecting()
        assertTrue("the visit is open", words().isEmpty())
        tap(Pause.OBJECTS)
        assertEquals("marked, and all in the box, before it switched off", listOf("marked true, box [see you at the pond]"), Quitting.calls)
        assertEquals(listOf("see you at the pond"), words())
        assertEquals(listOf(mapOf("what" to "paused", "app" to BANK)), told())
        assertNull(notice(Pause.OBJECTS))
        assertEquals("The reader is paused.", title(Pause.PAUSED))
        assertEquals("Nothing on the screen is recorded.", text(Pause.PAUSED))
        assertEquals("Resume", notice(Pause.PAUSED)!!.actions.single().title.toString())
        assertTrue(notice(Pause.PAUSED)!!.flags and Notification.FLAG_ONGOING_EVENT != 0)
    }

    @Test
    fun whileItIsPausedNothingIsReadEvenByAServiceThatIsStillThere() {
        objecting()
        val still = eyes
        tap(Pause.OBJECTS)
        come(OTHER, "after the pause", 120_000)
        still.follow()
        idle(120_000)
        hatch.call("end", null, null)
        assertEquals(listOf("see you at the pond"), words())
        assertNull(notice(Pause.OBJECTS))
    }

    @Test
    fun twoTapsOnPauseDoItOnce() {
        objecting()
        val button = notice(Pause.OBJECTS)!!.actions.single().actionIntent
        button.send()
        button.send()
        idle()
        assertEquals(1, told().size)
        assertEquals(1, Quitting.calls.size)
    }

    @Test
    fun anAppThatIsLeftOutIsNotNamedInTheBox() {
        want(objecting = listOf(BANK), without = listOf(BANK))
        connect()
        come(BANK)
        tap(Pause.OBJECTS)
        assertEquals(listOf(mapOf("what" to "paused")), told())
        tap(Pause.PAUSED)
        unbind()
        connect()
        assertEquals(listOf("paused", "resumed"), told().map { it["what"] })
        assertTrue(told().none { "app" in it })
    }

    private fun paused() {
        objecting()
        tap(Pause.OBJECTS)
        unbind()
        // Android takes a service that switched itself off out of its list.
        setting(SERVICES, OTHER_ONE)
    }

    @Test
    fun resumeSwitchesItOnAndSaysHowLongItTookOnceAndroidHasConnectedIt() {
        paused()
        tap(Pause.PAUSED)
        assertEquals(listOf(SERVICES to "$OTHER_ONE:$OURS"), Guarded.written)
        assertEquals("1", Guarded.there["accessibility_enabled"])
        assertEquals("nothing is said before it has started", 1, told().size)
        idle(3000)
        connect()
        assertEquals(mapOf("what" to "resumed", "app" to BANK, "seconds" to 3L), told().last())
        assertNull(notice(Pause.PAUSED))
        assertFalse(lens.pause.marked)
        come(OTHER, "back again", 3000)
        hatch.call("end", null, null)
        assertTrue("back again" in words())
    }

    @Test
    fun twoTapsOnResumeDoItOnce() {
        paused()
        val button = notice(Pause.PAUSED)!!.actions.single().actionIntent
        button.send()
        button.send()
        idle()
        assertEquals(1, Guarded.written.size)
        connect()
        button.send()
        idle()
        assertEquals(listOf("paused", "resumed"), told().map { it["what"] })
        assertEquals(1, Guarded.written.size)
        assertNull(notice(Pause.PAUSED))
    }

    @Test
    fun aSecondResumeWhileAndroidIsWaitedForWritesNothingAndIsDoneAtOnce() {
        paused()
        var written = 0
        var done = 0
        lens.pause.resume({ written++ }) { done++ }
        lens.pause.resume({ written++ }) { done++ }
        assertEquals("the second is over, the first still waits", 1 to 1, written to done)
        connect()
        assertEquals("so that neither broadcast is left open", 2, done)
    }

    @Test
    fun ifAndroidDoesNotStartItTheNotificationSaysSoAndALateStartStillCounts() {
        paused()
        tap(Pause.PAUSED)
        idle(9000)
        assertEquals("The reader is paused.", title(Pause.PAUSED))
        idle(2000)
        assertEquals("Android didn’t let the reader start.", title(Pause.PAUSED))
        assertEquals("Tap to switch it on yourself.", text(Pause.PAUSED))
        val page = shadowOf(notice(Pause.PAUSED)!!.contentIntent).savedIntent
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, page.action)
        assertTrue(lens.pause.marked)
        assertEquals(1, told().size)
        connect()
        assertEquals("resumed", told().last()["what"])
        assertNull(notice(Pause.PAUSED))
    }

    @Test
    fun aTapWithoutTheRightSaysSoAndStaysPaused() {
        paused()
        Guarded.refuses = true
        tap(Pause.PAUSED)
        assertEquals("Android didn’t let the reader start.", title(Pause.PAUSED))
        assertTrue(lens.pause.marked)
        assertEquals(1, told().size)
        idle(60_000)
        connect()
        assertEquals("switched on by hand", mapOf("what" to "resumed", "app" to BANK), told().last())
    }

    @Test
    fun switchedOnByHandIsAResumeAsWell() {
        paused()
        connect()
        assertEquals(mapOf("what" to "resumed", "app" to BANK), told().last())
        assertNull(notice(Pause.PAUSED))
    }

    @Test
    fun switchedOffByHandNothingIsPausedOrOffered() {
        want()
        connect()
        come(OTHER)
        unbind()
        assertFalse(lens.pause.marked)
        assertNull(notice(Pause.PAUSED))
        Begin().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNull(notice(Pause.PAUSED))
        assertTrue(told().isEmpty())
        assertTrue(Guarded.written.isEmpty())
    }

    @Test
    fun aPauseWhileTheServiceIsStillOnItsWaySwitchesItOffWhenItComes() {
        lens.pause.show(BANK)
        tap(Pause.OBJECTS)
        want()
        connect()
        assertEquals(1, Quitting.calls.size)
        assertTrue(lens.pause.marked)
        assertEquals(listOf("paused"), told().map { it["what"] })
        unbind()
        connect()
        assertEquals(listOf("paused", "resumed"), told().map { it["what"] })
    }

    @Test
    fun aPauseOfAServiceThatWasSwitchedOffByHandDoesNotUndoTheNextStart() {
        setting(SERVICES, OTHER_ONE)
        lens.pause.show(BANK)
        tap(Pause.OBJECTS)
        connect()
        assertTrue(Quitting.calls.isEmpty())
        assertEquals("resumed", told().last()["what"])
    }

    @Test
    fun afterARestartOrAnUpdateThePauseIsShownAgain() {
        paused()
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            notices.cancelAll()
            context.sendBroadcast(Intent(context, Begin::class.java).setAction(action))
            idle()
            assertEquals("The reader is paused.", title(Pause.PAUSED))
        }
        assertEquals("and nothing else is done", 1, told().size)
        assertTrue(Guarded.written.isEmpty())
    }

    @Test
    fun aSwipeMeansNotNowForADay() {
        objecting()
        notice(Pause.OBJECTS)!!.deleteIntent.send()
        idle()
        notices.cancel(Pause.OBJECTS)
        come(OTHER)
        come(BANK)
        assertNull(notice(Pause.OBJECTS))
        assertFalse(lens.pause.marked)
        lens.objections.notNow(BANK, System.currentTimeMillis() - 24 * 60 * 60_000L)
        come(OTHER)
        come(BANK)
        assertNotNull(notice(Pause.OBJECTS))
    }

    @Test
    fun theNotificationGoesOnceAnotherAppHasBeenInFrontForAMinute() {
        objecting()
        come(OTHER, ms = 50_000)
        assertNotNull(notice(Pause.OBJECTS))
        come(BANK, ms = 100_000)
        assertNotNull("its own time doesn't count", notice(Pause.OBJECTS))
        lens.objections.listed = emptySet()
        come(OTHER, ms = 30_000)
        come("com.example.third", ms = 25_000)
        assertNotNull(notice(Pause.OBJECTS))
        idle(10_000)
        assertNull(notice(Pause.OBJECTS))
    }

    @Test
    fun theNotificationGoesWithThePagesAndWithTheService() {
        objecting()
        want(false)
        assertNull(notice(Pause.OBJECTS))
        want(objecting = listOf(BANK))
        come(OTHER)
        come(BANK)
        assertNotNull(notice(Pause.OBJECTS))
        unbind()
        assertNull(notice(Pause.OBJECTS))
    }

    @Test
    fun withoutTheRightToNotifyPauseAndResumeStillWork() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notices).setNotificationsEnabled(false)
        objecting()
        lens.pause.pause(BANK)
        idle()
        unbind()
        lens.pause.resume({}) {}
        connect()
        assertEquals(listOf("paused", "resumed"), told().map { it["what"] })
        assertEquals("nothing was asked for", null, shadowOf(context).nextStartedActivity)
    }

    private companion object {
        const val BANK = "com.example.bank"
        const val OTHER = "com.example.other"
        const val OTHER_ONE = "com.example.one/.One"
        const val OURS = "app.aniki.reader/app.aniki.reader.Eyes"
        const val SERVICES = "enabled_accessibility_services"
    }
}
