package app.aniki.reader

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.Signature
import android.net.Uri
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.App
import app.aniki.core.Doors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Q6, G1, G2: the third app, before it reads anything. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val hatch = Robolectric.buildContentProvider(Hatch::class.java).create("app.aniki.reader").get()
    private var asks: String? = "app.aniki"

    private fun install(key: String) = shadowOf(context.packageManager).installPackage(PackageInfo().apply {
        packageName = "app.aniki"
        @Suppress("DEPRECATION")
        signatures = arrayOf(Signature(key))
    })

    @Before
    @Suppress("DEPRECATION")
    fun withAniki() {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).signatures = arrayOf(Signature("a1"))
        install("a1")
    }

    @After
    fun letGo() {
        Lens.of(context).outbox.close()
    }

    private fun want(door: String): Bundle {
        shadowOf(hatch).setCallingPackage(asks)
        return hatch.call("want", door, Bundle().apply { putBoolean("on", true) })
    }

    private fun heard(door: String): Int {
        shadowOf(hatch).setCallingPackage(asks)
        return hatch.query(Uri.parse("content://app.aniki.reader/heard?door=$door"), null, null, null, null)!!.use { it.count }
    }

    @Test
    fun itAnswersNobodyButAniki() {
        for (other in listOf("com.example.nosy", "app.aniki.companion", null)) {
            asks = other
            assertThrows(SecurityException::class.java) { want("screen_pages") }
            assertThrows(SecurityException::class.java) { heard("screen_pages") }
        }
        asks = "app.aniki"
        install("b2")
        assertThrows("one that was signed by somebody else", SecurityException::class.java) { heard("screen_pages") }
    }

    @Test
    fun itHasABoxAndThreeDoorsWithNothingBehindThem() {
        val doors = Doors.all.filter { it.app == App.READER }.map { it.id }
        assertEquals(listOf("screen_pages", "screen_typed", "reader_state"), doors)
        for (door in doors) {
            val answer = want(door)
            assertEquals(1, answer.getInt("form"))
            assertEquals(Lens.of(context).outbox.name, answer.getString("box"))
            assertEquals(0, heard(door))
        }
        for (door in Doors.all.filter { it.app != App.READER }) assertThrows(door.id, IllegalArgumentException::class.java) { want(door.id) }
    }

    @Test
    fun theServiceAsksForNoMoreThanItShould() {
        val service = context.packageManager.getServiceInfo(ComponentName(context, Eyes::class.java), PackageManager.GET_META_DATA)
        assertTrue(service.exported)
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", service.permission)
        // Android reads the description of a service with a constructor that apps don't see.
        val info = AccessibilityServiceInfo::class.java.getConstructor(ResolveInfo::class.java, Context::class.java)
            .newInstance(ResolveInfo().apply { serviceInfo = service }, context)
        val events = AccessibilityEvent.TYPE_VIEW_CLICKED or AccessibilityEvent.TYPE_VIEW_LONG_CLICKED or AccessibilityEvent.TYPE_VIEW_SCROLLED or
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED or AccessibilityEvent.TYPE_VIEW_FOCUSED or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        assertEquals(events, info.eventTypes)
        assertEquals(AccessibilityServiceInfo.DEFAULT or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS, info.flags)
        assertEquals(AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT, info.capabilities)
        assertEquals(0L, info.notificationTimeout)
        assertEquals(false, info.isAccessibilityTool)
        assertEquals(AccessibilityServiceInfo.FEEDBACK_GENERIC, info.feedbackType)
        assertNull(info.packageNames)
        assertNull(info.settingsActivityName)
        assertEquals(
            "Reads the text on the screen for Aniki, on this phone alone. It presses nothing and changes nothing. Password fields are never read.",
            info.loadDescription(context.packageManager),
        )
    }

    @Test
    fun theFileNamesNothingElse() {
        val xml = context.resources.getXml(R.xml.eyes)
        while (xml.next() != org.xmlpull.v1.XmlPullParser.START_TAG) Unit
        val named = List(xml.attributeCount, xml::getAttributeName).toSet()
        assertEquals(setOf("accessibilityEventTypes", "accessibilityFeedbackType", "accessibilityFlags", "canRetrieveWindowContent", "description", "isAccessibilityTool", "notificationTimeout"), named)
    }

    @Test
    fun theServiceIsKnownWhileAndroidHoldsIt() {
        assertNull(Eyes.current)
        val eyes = Robolectric.buildService(Eyes::class.java).create().get()
        eyes.javaClass.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(eyes)
        assertEquals(eyes, Eyes.current)
        eyes.onUnbind(null)
        assertNull(Eyes.current)
    }
}
