package app.aniki.reader

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.os.Bundle
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityRecord
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.hand.Outbox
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAccessibilityNodeInfo
import org.robolectric.shadows.ShadowAccessibilityRecord
import org.robolectric.shadows.ShadowAccessibilityService
import org.robolectric.shadows.ShadowAccessibilityWindowInfo
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** Robolectric's announcement, which also writes down when the words in it were asked for, by the window they came from. */
@Implements(AccessibilityRecord::class)
class Overheard : ShadowAccessibilityRecord() {
    @RealObject private lateinit var record: AccessibilityRecord

    @Implementation
    fun getText(): List<CharSequence> {
        if (listening) asked.add("text ${record.className}")
        return Shadow.directlyOn<List<CharSequence>, AccessibilityRecord>(record, AccessibilityRecord::class.java, "getText")
    }

    @Implementation
    fun getBeforeText(): CharSequence? {
        if (listening) asked.add("before ${record.className}")
        return Shadow.directlyOn<CharSequence?, AccessibilityRecord>(record, AccessibilityRecord::class.java, "getBeforeText")
    }

    companion object {
        val asked = mutableListOf<String>()

        /** Only while the reader has the announcement: the test writes into it too. */
        var listening = false
    }
}

/** R13, R21: what is typed, from the announcement to the box. All apps, screens and secrets here are invented. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [Watched::class, Overheard::class])
class TypingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val hatch = Robolectric.buildContentProvider(Hatch::class.java).create("app.aniki.reader").get()
    private val lens get() = Lens.of(context)
    private var service: ServiceController<Eyes>? = null
    private val eyes get() = service!!.get()
    private var clock = 1_000L

    @Before
    @Suppress("DEPRECATION")
    fun withAniki() {
        Watched.asked.clear()
        Watched.found.clear()
        Overheard.asked.clear()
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

    private fun want(door: String, on: Boolean = true, without: List<String> = emptyList()) {
        hatch.call("want", door, Bundle().apply {
            putBoolean("on", on)
            putStringArrayList("apps", ArrayList(without))
        })
        idle()
    }

    private fun idle(ms: Long = 0) {
        shadowOf(Looper.getMainLooper()).idle()
        val reading = service?.get()?.hand?.looper ?: return
        shadowOf(reading).idleFor(Duration.ofMillis(ms))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Suppress("DEPRECATION")
    private fun piece(text: String? = null, set: AccessibilityNodeInfo.() -> Unit = {}, vararg children: AccessibilityNodeInfo): AccessibilityNodeInfo {
        val node = AccessibilityNodeInfo.obtain()
        node.packageName = APP
        node.isVisibleToUser = true
        node.text = text
        node.set()
        children.forEach { Shadow.extract<ShadowAccessibilityNodeInfo>(node).addChild(it) }
        return node
    }

    private fun field(id: String? = "message", hint: String? = "Message", mark: String = "field", set: AccessibilityNodeInfo.() -> Unit = {}) = piece(set = {
        isEditable = true
        isFocused = true
        inputType = 1
        viewIdResourceName = id?.let { "$APP:id/$it" }
        hintText = hint
        className = mark
        set()
    })

    @Suppress("DEPRECATION")
    private fun window(id: Int, vararg pieces: AccessibilityNodeInfo, app: String = APP): AccessibilityWindowInfo {
        val root = piece(children = pieces)
        root.packageName = app
        val window = AccessibilityWindowInfo.obtain()
        Shadow.extract<ShadowAccessibilityWindowInfo>(window).apply {
            setId(id)
            setType(AccessibilityWindowInfo.TYPE_APPLICATION)
            setRoot(root)
            setTitle("Sample")
        }
        return window
    }

    private fun show(vararg windows: AccessibilityWindowInfo) = Shadow.extract<ShadowAccessibilityService>(eyes).setWindows(windows.toList())

    /** The reader, with what is typed wanted and these windows in front. */
    private fun start(vararg windows: AccessibilityWindowInfo, pages: Boolean = false) {
        want("screen_typed")
        if (pages) want("screen_pages")
        service = Robolectric.buildService(Eyes::class.java).create()
        Eyes::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(eyes)
        idle()
        show(*windows)
        if (pages) {
            changed(windows.first().id)
            idle(2000)
        }
    }

    @Suppress("DEPRECATION")
    private fun changed(window: Int, type: Int = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
        val event = AccessibilityEvent.obtain(type)
        ReflectionHelpers.setField(event, "mSourceWindowId", window)
        eyes.onAccessibilityEvent(event)
    }

    /** One announcement: the field now holds [now]. */
    @Suppress("DEPRECATION")
    private fun says(
        node: AccessibilityNodeInfo?, before: String, now: String, window: Int = 1, app: String = APP, password: Boolean = false,
        added: Int? = null, removed: Int? = null, later: Long = 300, mark: String = "event",
    ) {
        node?.text = now
        val same = before.commonPrefixWith(now).length
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED)
        ReflectionHelpers.setField(event, "mSourceWindowId", window)
        event.packageName = app
        event.className = mark
        event.isPassword = password
        event.beforeText = before
        event.text.add(now)
        event.addedCount = added ?: (now.length - same)
        event.removedCount = removed ?: (before.length - same)
        clock += later
        event.eventTime = clock
        if (node != null) Shadow.extract<ShadowAccessibilityRecord>(event).setSourceNode(node)
        Overheard.listening = true
        eyes.onAccessibilityEvent(event)
        Overheard.listening = false
        idle()
    }

    /** Letter by letter, on top of what the field holds. */
    private fun type(node: AccessibilityNodeInfo, words: String, window: Int = 1, from: String = "", password: Boolean = false, app: String = APP): String {
        var held = from
        for (letter in words) {
            says(node, held, held + letter, window, app, password)
            held += letter
        }
        return held
    }

    private fun send(node: AccessibilityNodeInfo, held: String, window: Int = 1) = says(node, held, "", window)

    private fun rows(stream: String): List<Map<String, Any?>> = lens.outbox.beyond(Doors.SCREEN_TYPED, 0, 1000)
        .mapNotNull { it.entry }.filter { it.stream == stream }.map { Json.fields(Entry.text(it.enc, it.body)) }

    private fun texts(): List<String> = rows("screen.typed").map { it["text"] as String }

    private fun changes(): List<List<Long>> = rows("screen.keys").flatMap { o -> (o["changes"] as List<*>).map { c -> (c as List<*>).map { it as Long } } }

    /** All that the box holds, open rows too, unpacked, and the bytes of its file. */
    private fun box(): String = lens.outbox.readableDatabase.rawQuery("SELECT door, key, stream, enc, body FROM item", null).use {
        List(it.count) { _ ->
            it.moveToNext()
            listOf(it.getString(0), it.getString(1), it.getString(2), if (it.isNull(4)) null else Entry.text(it.getInt(3), it.getBlob(4))).joinToString(" ")
        }
    }.joinToString("\n")

    private fun file(): String = context.getDatabasePath("outbox.db").parentFile!!.listFiles().orEmpty()
        .filter { it.name.startsWith("outbox.db") }.joinToString("") { String(it.readBytes(), Charsets.ISO_8859_1) }

    private fun assertNowhere(vararg secrets: String) {
        val all = box() + file()
        for (secret in secrets) assertTrue("$secret is in the box", secret !in all)
    }

    private fun assertNeverAsked(mark: String) = assertEquals(emptyList<String>(), Watched.asked.filter { it.endsWith(" $mark") })

    private fun finish() {
        hatch.call("end", null, null)
        idle()
    }

    @Test
    fun aMessageTypedAndSent() {
        val field = field()
        start(window(1, field))
        send(field, type(field, "see you at six"))
        finish()
        val row = rows("screen.typed").single()
        assertEquals("see you at six", row["text"])
        assertEquals("Message", row["into"])
        assertEquals(APP, row["app"])
        assertEquals(15, changes().size)
        assertEquals(listOf(0L, 1L, 0L), changes().first())
        assertEquals(listOf(4200L, 0L, 14L), changes().last())
        assertTrue("no lines without the pages", "screen.text" !in box() && "screen.pages" !in box())
    }

    @Test
    fun theLastLetterIsNotLostWhenTheFieldIsEmptiedBeforeItCouldBeAsked() {
        val field = field()
        start(window(1, field))
        type(field, "on my wa")
        // Sent so soon after the last letter that both announcements find the field empty.
        says(field, "on my wa", "", added = 1, removed = 0, later = 20)
        says(field, "on my way", "", added = 0, removed = 9, later = 20)
        assertEquals(listOf("on my way"), texts())
    }

    @Test
    fun theNextMessageCanBeThereBeforeTheSendingIsHeardOf() {
        val field = field()
        start(window(1, field))
        type(field, "first")
        says(field, "first", "n", added = 0, removed = 5)
        says(field, "", "next")
        send(field, "next")
        assertEquals(listOf("first", "next"), texts())
    }

    @Test
    fun anAppThatWritesElsewhereOrSaysLessDoesNotCutTheTextShort() {
        val field = field()
        val counter = field("counter", null) { isFocused = false }
        start(window(1, field, counter))
        type(field, "see you")
        says(counter, "", "7")
        type(field, " soon", from = "see you")
        // Emptied, and nothing said of what stood there.
        says(field, "", "", added = 0, removed = 12)
        assertEquals(listOf("see you soon"), texts())
    }

    @Test
    fun whatIsTypedAndTakenBackIsNotKept() {
        val field = field()
        start(window(1, field))
        var held = type(field, "never mind")
        while (held.isNotEmpty()) says(field, held, held.dropLast(1)).also { held = held.dropLast(1) }
        finish()
        assertEquals(emptyList<String>(), texts())
        assertEquals("its times stay", 20, changes().size)
    }

    @Test
    fun aWordSwappedByTheKeyboard() {
        val field = field()
        start(window(1, field))
        type(field, "teh")
        // The keyboard puts the whole word in anew, with each letter and when it corrects one.
        says(field, "teh", "the", added = 3, removed = 3)
        says(field, "the", "the ", added = 4, removed = 3)
        says(field, "the ", "the ", added = 3, removed = 3)
        finish()
        assertEquals(listOf("the"), texts())
        assertEquals(listOf(listOf(1L, 0L), listOf(1L, 0L), listOf(1L, 0L), listOf(2L, 2L), listOf(1L, 0L)), changes().map { it.drop(1) })
    }

    @Test
    fun aPasswordFieldIsDroppedAndItsWordsAreNeverAskedFor() {
        val password = field("entry", null, "secret") {
            isPassword = true
            inputType = 0x81
        }
        start(window(1, password))
        send(password, type(password, "Kingfisher7", password = true))
        // Also when only the field says so, and not the announcement.
        send(password, type(password, "Kingfisher7"))
        finish()
        assertNeverAsked("secret")
        assertEquals(emptyList<String>(), Overheard.asked)
        assertEquals(emptyList<String>(), texts())
        assertEquals(emptyList<List<Long>>(), changes())
        assertNowhere("Kingfisher", "Kingf")
    }

    @Test
    fun aPasswordMadeVisibleWhileItIsTyped() {
        val password = field("entry", null, "secret") {
            isPassword = true
            inputType = 0x81
        }
        start(window(1, password))
        val held = type(password, "Kingf", password = true)
        password.isPassword = false
        password.inputType = 1
        type(password, "isher7", from = held)
        send(password, "Kingfisher7")
        finish()
        assertNeverAsked("secret")
        assertEquals(emptyList<String>(), Overheard.asked)
        assertNowhere("isher", "screen.typed", "screen.keys")
    }

    @Test
    fun aFieldThatBecomesSecretLateTakesAllWithIt() {
        val field = field("entry", null)
        start(window(1, field))
        type(field, "Kingfisher")
        idle(61_000)
        assertTrue("an open row", "screen_typed.open" in box())
        field.inputType = 0x91
        says(field, "Kingfisher", "Kingfisher7")
        finish()
        assertNowhere("Kingfisher", "screen.typed", "screen.keys")
    }

    @Test
    fun aPasswordAnnouncedForAFieldThatLookedPlain() {
        val field = field("entry", null)
        start(window(1, field))
        type(field, "Kingfis")
        says(field, "Kingfis", "Kingfish", password = true)
        finish()
        assertNowhere("Kingf", "screen.keys")
    }

    @Test
    fun aReadingThatFindsASecretTakesTheOpenText() {
        val field = field("entry", null)
        start(window(1, field), pages = true)
        type(field, "Kingfisher")
        // A label turns up that names the field, and the page is read again.
        Shadow.extract<ShadowAccessibilityNodeInfo>(field).setLabeledBy(piece("Passcode"))
        show(window(1, field))
        changed(1)
        idle(10_000)
        finish()
        assertNowhere("Kingfisher", "screen.typed", "screen.keys")
    }

    @Test
    fun aBoxNamedForASecretAndAFieldNamedByWhatIsInIt() {
        val inside = field("entry", null, "secret")
        val box = piece(set = { viewIdResourceName = "$APP:id/pin_view" }, children = arrayOf(inside))
        val holding = field("other", null, "secret")
        Shadow.extract<ShadowAccessibilityNodeInfo>(holding).addChild(piece("Security code"))
        start(window(1, box, holding))
        send(inside, type(inside, "teal7"))
        send(holding, type(holding, "teal8"))
        finish()
        assertNowhere("teal", "screen.typed", "screen.keys")
        assertNeverAsked("secret")
    }

    @Test
    fun aFieldWithoutAUniqueIdIsSecretIfAnyOfItsIdWas() {
        val first = field("entry", null, "one") { isPassword = true }
        val second = field("entry", null, "secret")
        start(window(1, first, second))
        says(first, "", "a", password = true)
        send(second, type(second, "Kingfisher7"))
        assertNowhere("Kingf", "screen.typed", "screen.keys")
        assertNeverAsked("secret")
    }

    @Test
    fun aCodeTypedIntoSixBoxes() {
        val boxes = List(6) { field("box$it", null, "secret") { maxTextLength = 1 } }
        start(window(1, *boxes.toTypedArray()))
        "482913".forEachIndexed { i, digit -> says(boxes[i], "", "$digit") }
        finish()
        assertNowhere("screen.typed", "screen.keys")
        assertNeverAsked("secret")
    }

    @Test
    fun oneLetterIsNoText() {
        val boxes = List(6) { field("box$it", null) }
        start(window(1, *boxes.toTypedArray()))
        "482913".forEachIndexed { i, digit -> says(boxes[i], "", "$digit") }
        finish()
        assertEquals(emptyList<String>(), texts())
        assertEquals(6, changes().size)
    }

    @Test
    fun aCodeWhereThePageAsksForOne() {
        val field = field("entry", null)
        start(window(1, piece("Enter the verification code we sent you"), field))
        type(field, "K7Q2XD")
        idle(61_000)
        finish()
        assertNowhere("K7Q2", "screen.typed", "screen.keys")
    }

    @Test
    fun aTextWithACardNumber() {
        val field = field()
        start(window(1, field))
        type(field, "my card is 4111 1111 1111 1111 ok")
        idle(61_000)
        send(field, "my card is 4111 1111 1111 1111 ok")
        assertEquals(listOf("my card is [card] ok"), texts())
        assertNowhere("4111 1111 1111 1111")
    }

    @Test
    fun aCardNumberThatIsNotTypedToItsEnd() {
        val field = field()
        start(window(1, field))
        type(field, "4111 1111 1111")
        idle(61_000)
        finish()
        assertNowhere("4111 1111", "screen.typed", "screen.keys")
    }

    @Test
    fun whatStandsAfterTheWordPassword() {
        val field = field()
        start(window(1, field))
        send(field, type(field, "the password is teal-heron-9"))
        assertEquals(listOf("the password is [password]"), texts())
        assertNowhere("teal-heron")
    }

    @Test
    fun aNullSourceKeepsNothing() {
        start(window(1, field()))
        says(null, "", "Kingfisher")
        says(null, "Kingfisher", "")
        finish()
        assertEquals("", box().lines().filter { "screen_typed" in it }.joinToString())
        assertEquals(emptyList<String>(), Overheard.asked)
    }

    @Test
    fun aWindowWithANumberPad() {
        val field = field("entry", null, "secret")
        val keys = (0..9).map { piece("$it", set = { isClickable = true }) }
        start(window(1, field, *keys.toTypedArray()))
        send(field, type(field, "4829"))
        finish()
        assertEquals("", box().lines().filter { "screen_typed" in it }.joinToString())
    }

    @Test
    fun anAppThatIsLeftOut() {
        val field = field()
        start(window(1, field))
        type(field, "quiet plans")
        idle(61_000)
        want("screen_typed", without = listOf(APP))
        type(field, "more", from = "quiet plans")
        finish()
        assertNowhere("quiet", APP)
    }

    @Test
    fun aPasswordAppALockedPhoneAndASourceThatIsOff() {
        val field = field(mark = "secret")
        field.packageName = "com.example.bitwarden"
        start(window(1, field, app = "com.example.bitwarden"))
        type(field, "teal", app = "com.example.bitwarden")
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        field.packageName = APP
        type(field, "teal")
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
        want("screen_typed", on = false)
        type(field, "teal")
        finish()
        assertEquals("", box().lines().filter { "screen_typed" in it }.joinToString())
        assertEquals(emptyList<String>(), Overheard.asked)
        assertNeverAsked("secret")
    }

    @Test
    fun withOnlyThePagesOnNothingTypedIsKept() {
        val field = field()
        want("screen_pages")
        service = Robolectric.buildService(Eyes::class.java).create()
        Eyes::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(eyes)
        show(window(1, field, piece("A line")))
        send(field, type(field, "teal heron"))
        changed(1)
        idle(61_000)
        finish()
        assertNowhere("teal", "screen.typed", "screen.keys")
        assertTrue("A line" in box())
    }

    @Test
    fun withThePagesOnATextNamesItsVisit() {
        val field = field()
        start(window(1, field, piece("A line")), pages = true)
        idle(5000)
        send(field, type(field, "hello there"))
        finish()
        val begin = lens.outbox.beyond(Doors.SCREEN_PAGES, 0, 100).mapNotNull { it.entry }.first { it.stream == "screen.pages" }.t0
        assertEquals(begin, rows("screen.typed").single()["of"])
    }

    @Test
    fun aSearchInAnAddressBar() {
        val bar = field("url_bar", "Search or type address")
        start(window(1, bar))
        // The browser puts the address of the page in by itself.
        says(bar, "", "example.com/kites")
        says(bar, "example.com/kites", "r", added = 1, removed = 17)
        type(bar, "ed kites", from = "r")
        // Go: the bar loses the focus and shows the address of the page that came.
        bar.isFocused = false
        says(bar, "red kites", "search.example.com/?q=red+kites")
        assertEquals(listOf("red kites"), texts())
        bar.isFocused = true
        says(bar, "", "example.org/a?token=abc123def")
        type(bar, "example.org/a?token=abc123def")
        finish()
        assertEquals(listOf("red kites", "example.org/a"), texts())
        assertNowhere("abc123def")
    }

    @Test
    fun theSettingsPageForPasswords() {
        val bar = field("url_bar", null)
        start(window(1, bar))
        type(bar, "chrome://password-manager")
        finish()
        assertEquals(emptyList<String>(), texts())
        assertEquals(emptyList<List<Long>>(), changes())
    }

    @Test
    fun aDraftThatWasThereBeforeAndAFieldFilledByTheApp() {
        val draft = field("message")
        draft.text = "an old draft"
        val name = field("name", null) { isFocused = false }
        val street = field("street", null) { isFocused = false }
        start(window(1, draft, name, street))
        // Filled in all at once.
        says(name, "", "Robin Example")
        says(street, "", "1 Pond Lane")
        // Sent as it stood.
        send(draft, "an old draft")
        finish()
        assertEquals("", box().lines().filter { "screen_typed" in it }.joinToString())
    }

    @Test
    fun aTextIsFinishedByAnotherFieldAnotherWindowAndTime() {
        val one = field("one", null)
        val two = field("two", null)
        start(window(1, one, two))
        type(one, "alpha")
        type(two, "bravo")
        assertEquals(listOf("alpha"), texts())
        show(window(2, field(), app = "com.example.other"))
        changed(2, AccessibilityEvent.TYPE_WINDOWS_CHANGED)
        idle()
        assertEquals(listOf("alpha", "bravo"), texts())
        show(window(1, one, two))
        type(one, "charlie")
        idle(5 * 60_000L + 1000)
        assertEquals(listOf("alpha", "bravo", "charlie"), texts())
    }

    @Test
    fun theSameTextIsKeptOnceAndAStretchLastsFiveMinutes() {
        val field = field()
        start(window(1, field), pages = true)
        send(field, type(field, "ok"))
        send(field, type(field, "ok"))
        assertEquals(listOf("ok"), texts())
        var held = ""
        repeat(8) {
            says(field, held, held + "a", later = 60_000).also { _ -> held += "a" }
        }
        finish()
        assertEquals(listOf(3, 3, 5, 3), rows("screen.keys").map { (it["changes"] as List<*>).size })
    }

    @Test
    fun aKilledReaderLosesAtMostAMinute() {
        val field = field()
        start(window(1, field))
        type(field, "typed before the end")
        idle(61_000)
        // Nothing of the running reader is asked: this is what the next one does with the box.
        val after = Outbox(context)
        after.finish(Doors.SCREEN_TYPED)
        after.close()
        assertEquals(listOf("typed before the end"), texts())
    }

    @Test
    fun noLetterInTheTimes() {
        val field = field()
        start(window(1, field))
        send(field, type(field, "zyzzyva quokka"))
        finish()
        for (row in rows("screen.keys")) {
            assertEquals(setOf("app", "changes"), row.keys)
            assertTrue((row["changes"] as List<*>).all { c -> (c as List<*>).all { it is Long } })
        }
        val keys = box().lines().filter { "screen.keys" in it }
        assertTrue(keys.none { "zyz" in it || "quokka" in it })
    }

    private companion object {
        const val APP = "com.example.notes"
    }
}
