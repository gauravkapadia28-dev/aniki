package app.aniki.reader

import android.view.accessibility.AccessibilityNodeInfo
import app.aniki.core.LONGEST
import app.aniki.core.Memory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAccessibilityNodeInfo

/**
 * Robolectric's node, which also writes down of which piece the words were asked for. A piece is told apart by its
 * class name, where a test has given it one.
 */
@Implements(AccessibilityNodeInfo::class)
class Watched : ShadowAccessibilityNodeInfo() {
    @RealObject private lateinit var node: AccessibilityNodeInfo

    private fun note(what: String) {
        asked.add("$what ${node.className}")
    }

    private fun <T> real(method: String, kind: Class<T>): T? =
        Shadow.directlyOn<T, AccessibilityNodeInfo>(node, AccessibilityNodeInfo::class.java, method)

    @Implementation
    override fun getText(): CharSequence? {
        note("text")
        check(node.className != BROKEN) { "gone" }
        return super.getText()
    }

    @Implementation
    fun getContentDescription(): CharSequence? {
        note("description")
        return real("getContentDescription", CharSequence::class.java)
    }

    @Implementation
    fun getStateDescription(): CharSequence? {
        note("state")
        return null
    }

    @Implementation
    fun getError(): CharSequence? {
        note("error")
        return null
    }

    @Implementation
    fun getTooltipText(): CharSequence? {
        note("tooltip")
        return null
    }

    @Implementation
    fun getExtras(): android.os.Bundle {
        note("extras")
        return android.os.Bundle()
    }

    @Implementation
    override fun getChild(index: Int): AccessibilityNodeInfo? {
        if (node.className == VANISHING && index > 0) return null
        return super.getChild(index)
    }

    @Implementation
    fun findAccessibilityNodeInfosByViewId(id: String): List<AccessibilityNodeInfo> = listOfNotNull(found[id])

    companion object {
        const val BROKEN = "broken"
        const val VANISHING = "vanishing"
        val asked = mutableListOf<String>()
        val found = mutableMapOf<String, AccessibilityNodeInfo>()
    }
}

/** R13, R21, B1, G5: a window is read, and what is secret is never asked for. All screens here are invented. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [Watched::class])
class WalkTest {
    private val memory = Memory()

    @Before
    fun clear() {
        Watched.asked.clear()
        Watched.found.clear()
    }

    @Suppress("DEPRECATION")
    private fun piece(
        text: CharSequence? = null,
        description: CharSequence? = null,
        id: String? = null,
        mark: String? = null,
        click: Boolean = false,
        visible: Boolean = true,
        set: AccessibilityNodeInfo.() -> Unit = {},
        vararg children: AccessibilityNodeInfo,
    ): AccessibilityNodeInfo {
        val node = AccessibilityNodeInfo.obtain()
        node.text = text
        node.contentDescription = description
        node.viewIdResourceName = id?.let { "com.example:id/$it" }
        node.className = mark
        node.packageName = "com.example"
        node.isClickable = click
        node.isVisibleToUser = visible
        node.set()
        children.forEach { Shadow.extract<ShadowAccessibilityNodeInfo>(node).addChild(it) }
        return node
    }

    private fun box(vararg children: AccessibilityNodeInfo) = piece(children = children)

    private fun field(
        text: CharSequence? = null,
        id: String? = null,
        mark: String? = null,
        hint: String? = null,
        set: AccessibilityNodeInfo.() -> Unit = {},
        vararg children: AccessibilityNodeInfo,
    ) = piece(text, id = id, mark = mark, set = {
        isEditable = true
        inputType = 1
        hintText = hint
        set()
    }, children = children)

    private fun password(text: String = "Sunshine!42", mark: String = "secret", id: String = "key") =
        field(text, id, mark, set = {
            isPassword = true
            inputType = 0x81
            contentDescription = text
        })

    private fun read(root: AccessibilityNodeInfo?, title: CharSequence? = "Sample", clock: () -> Long = { 0L }) = Walk(memory, 1, clock).lines(root, title)

    private fun assertNeverAsked(mark: String) = assertEquals(emptyList<String>(), Watched.asked.filter { it.endsWith(" $mark") })

    @Test
    fun aChat() {
        val got = read(
            box(
                piece("Robin", set = { isHeading = true }),
                box(piece("See you at the pond"), piece("09:12")),
                box(piece("Bring the kite"), piece(description = "Delivered")),
                piece(description = "Send", click = true),
                field(id = "message", hint = "Message", set = { isShowingHintText = true; text = "Message" }),
            ),
            title = null,
        )
        assertEquals(listOf("Robin", "See you at the pond", "09:12", "Bring the kite", "Delivered", "Send"), got.lines)
        assertEquals("Robin", got.title)
        assertNull(got.address)
        assertTrue(got.whole)
        assertFalse(got.pad)
        assertEquals(1, got.buttons)
        assertEquals("Robin".length + "See you at the pond".length + 5 + "Bring the kite".length + 9 + 4, got.letters)
        val input = got.fields.single()
        assertNull("a hint is no text", input.text)
        assertEquals("Message", input.field.hint)
        assertFalse(input.focused)
    }

    @Test
    fun aDescriptionOnlyWhereNothingInsideSpeaks() {
        val got = read(
            box(
                piece(description = "Card of Robin", children = arrayOf(piece("Robin"))),
                piece(description = "A picture of a kite", children = arrayOf(box())),
                piece("Own words", description = "other words", children = arrayOf(piece("Inside"))),
                piece(description = "Search bar", children = arrayOf(field("kites", mark = "typed"))),
            ),
        )
        assertEquals(listOf("Robin", "A picture of a kite", "Own words", "Inside"), got.lines)
        assertEquals("kites", got.fields.single().text)
    }

    @Test
    fun whatIsOutOfSightGivesNothing() {
        val got = read(box(piece("Seen"), piece("Hidden", visible = false, children = arrayOf(piece("Below", mark = "below")))))
        assertEquals(listOf("Seen"), got.lines)
        assertNeverAsked("below")
    }

    @Test
    fun aPageInABrowser() {
        val bar = piece("example.com/kites?key=abc123", id = "url_bar", set = { isEditable = true })
        val got = read(box(bar, box(piece("Kites of the world", set = { isHeading = true }), piece("Red ones fly best"))), title = "")
        assertEquals("example.com/kites", got.address)
        assertEquals("Kites of the world", got.title)
        assertEquals(listOf("Kites of the world", "Red ones fly best"), got.lines)
        assertEquals(emptyList<Input>(), got.fields)
        for (name in listOf("location_bar_edit_text", "mozac_browser_toolbar_url_view", "address_bar", "omnibarTextInput")) {
            assertEquals("example.org", read(box(piece("example.org", id = name))).address)
        }
    }

    @Test
    fun theAddressBarWhileItIsTypedIn() {
        val got = read(box(field("red kit", id = "url_bar", set = { isFocused = true })))
        assertNull(got.address)
        assertEquals("red kit", got.fields.single().text)
        assertTrue(got.fields.single().focused)
    }

    @Test
    fun aFormWithAPassword() {
        val form = box(
            piece("Sign in", set = { isHeading = true }),
            field("robin", id = "user"),
            piece(
                description = "Sunshine!42",
                set = {},
                children = arrayOf(password()),
                mark = "around",
            ),
            piece("Sunshine!42", id = "password_value", mark = "shown", children = arrayOf(piece("inside it", mark = "within"))),
            piece("Forgot your password?"),
            piece("Go on", click = true, mark = "go"),
        )
        val got = read(form)
        assertNeverAsked("secret")
        assertNeverAsked("around")
        assertNeverAsked("shown")
        assertNeverAsked("within")
        assertEquals(listOf("Sign in", "Forgot your password?", "Go on"), got.lines)
        assertEquals(listOf("robin"), got.fields.map { it.text })
        assertFalse(got.toString() + got.lines, got.lines.any { "Sunshine" in it })
        assertTrue("the shadow does see what is asked", "text go" in Watched.asked)
    }

    @Test
    fun aPasswordMadeVisibleIsStillNotAsked() {
        assertEquals(0, read(box(password())).fields.size)
        val got = read(box(field("Sunshine!42", "key", "secret")))
        assertEquals(0, got.fields.size)
        assertNeverAsked("secret")
        // Another window knows nothing of it.
        assertEquals(1, Walk(memory, 2) { 0L }.lines(box(field("kites", "key")), null).fields.size)
    }

    @Test
    fun shownPiecesDoNotShiftTheFields() {
        read(box(password()))
        val got = read(box(piece("A word of advice", id = "key"), field("Sunshine!42", "key", "secret")))
        assertNeverAsked("secret")
        assertEquals(0, got.fields.size)
    }

    @Test
    fun aLabelThatSpeaksOfASecret() {
        val labelled = field("4829", mark = "secret")
        Shadow.extract<ShadowAccessibilityNodeInfo>(labelled).setLabeledBy(piece("PIN"))
        val inside = field("4829", "a", "inside", children = arrayOf(piece("Enter your PIN")))
        val hinted = field("4829", "b", "hinted", hint = "One-time code")
        val single = field("4", "c", "single", set = { maxTextLength = 1 })
        val got = read(box(labelled, inside, hinted, single))
        assertEquals(0, got.fields.size)
        assertEquals(emptyList<String>(), got.lines)
        for (mark in listOf("secret", "inside", "hinted", "single")) assertNeverAsked(mark)
        // And it stays secret when the label has gone.
        read(box(field("4829", "a", "later")))
        assertNeverAsked("later")
    }

    @Test
    fun aFieldGivesNoLineAndNothingInsideItDoes() {
        val got = read(box(field("Dear Sam", "letter", hint = "Write", children = arrayOf(piece("Dear Sam")))))
        assertEquals(emptyList<String>(), got.lines)
        assertEquals("Dear Sam", got.fields.single().text)
        assertEquals("com.example:id/letter\n0", got.fields.single().key)
    }

    @Test
    fun aHintThatRepeatsWhatIsTypedIsDropped() {
        val got = read(box(field("robin@example", hint = "robin@example")))
        assertNull(got.fields.single().field.hint)
    }

    @Test
    fun aFieldWithItsOwnId() {
        val got = read(box(field("a", set = { uniqueId = "first" }), field("b")))
        assertEquals(listOf("first", "\n1"), got.fields.map { it.key })
    }

    @Test
    fun allLinesAreCleaned() {
        val got = read(box(piece("Your one-time code is 482913"), piece("Password\nhorse-7")), title = "Card 4111 1111 1111 1111")
        assertEquals(listOf("Your one-time code is [code]", "Password [password]"), got.lines)
        assertEquals("Card [card]", got.title)
    }

    @Test
    fun aGiantTextIsCutWithoutHalfANumber() {
        val long = "word ".repeat(398) + "tail 4111 1111 1111 1111 and more " + "x".repeat(100_000)
        val got = read(box(piece(long)), title = "t".repeat(500))
        val line = got.lines.single()
        assertTrue(line.length <= LONGEST)
        assertTrue(line.takeLast(20), line.endsWith("tail"))
        assertEquals(200, got.title!!.length)
    }

    @Test
    fun aListOfFiveThousandRows() {
        val rows = Array(5000) { piece("Row number $it of the list") }
        val got = read(piece(description = "The list", children = rows))
        assertEquals(1499, got.lines.size)
        assertEquals("Row number 0 of the list", got.lines.first())
        assertEquals("Row number 1498 of the list", got.lines.last())
        assertFalse(got.whole)
    }

    @Test
    fun itStopsAfterItsTime() {
        var now = 0L
        val got = read(box(*Array(50) { piece("Row $it") }), clock = { now.also { now += 10 } })
        assertFalse(got.whole)
        assertEquals(15, got.lines.size)
    }

    @Test
    fun itGoesSixtyLevelsDeep() {
        var node = piece("Level 99")
        for (i in 98 downTo 0) node = piece("Level $i", children = arrayOf(node))
        val got = read(node)
        assertFalse(got.whole)
        // A piece whose inside wasn't seen says nothing, as a secret could be in there.
        assertEquals(emptyList<String>(), got.lines)
    }

    @Test
    fun aLoopOfChildren() {
        val a = piece("Round")
        val b = piece("and round")
        Shadow.extract<ShadowAccessibilityNodeInfo>(a).addChild(b)
        Shadow.extract<ShadowAccessibilityNodeInfo>(b).addChild(a)
        Shadow.extract<ShadowAccessibilityNodeInfo>(b).addChild(a)
        val got = read(a)
        assertFalse(got.whole)
    }

    @Test
    fun noRootIsAGap() {
        val got = read(null)
        assertEquals(emptyList<String>(), got.lines)
        assertTrue(got.whole)
        assertEquals("Sample", got.title)
        assertEquals(emptyList<String>(), read(box()).lines)
    }

    @Test
    fun aRootThatVanishesInTheMiddle() {
        val got = read(piece(mark = Watched.VANISHING, children = arrayOf(piece("Still there"), piece("Gone"), piece("Gone too"))))
        assertEquals(listOf("Still there"), got.lines)
        assertFalse(got.whole)
    }

    @Test
    fun aPieceThatThrows() {
        val got = read(box(piece("Before"), piece("Broken", mark = Watched.BROKEN), piece("After")))
        assertEquals(listOf("Before", "After"), got.lines)
        assertFalse(got.whole)
    }

    @Test
    fun aPad() {
        val keys = (0..9).map { if (it < 5) piece("$it", click = true) else piece(click = true, children = arrayOf(piece("$it"), piece("ABC"))) }
        val got = read(
            box(
                piece("482 913", set = { isHeading = true }),
                piece("Type the number you were sent"),
                field("4829", "amount"),
                box(*keys.toTypedArray()),
            ),
            title = null,
        )
        assertTrue(got.pad)
        assertEquals(listOf("Type the number you were sent"), got.lines)
        assertNull(got.title)
        assertEquals(emptyList<Input>(), got.fields)
        assertEquals(10, got.buttons)
    }

    @Test
    fun aPadOfDescriptions() {
        assertTrue(read(box(*(1..9).map { piece(description = "$it", click = true) }.toTypedArray())).pad)
    }

    @Test
    fun thePasswordManagersPage() {
        val got = read(box(piece("example.com"), piece("robin"), piece("chrome://password-manager/passwords", id = "url_bar"), piece("after", mark = "after")))
        assertEquals(emptyList<String>(), got.lines)
        assertNull(got.title)
        assertNull(got.address)
        assertEquals(emptyList<Input>(), got.fields)
        assertNeverAsked("after")
    }

    @Test
    fun thePasswordPageWithItsBarBeingTypedIn() {
        val got = read(box(piece("robin"), field("chrome://settings/passwords", "url_bar", set = { isFocused = true })))
        assertEquals(emptyList<String>(), got.lines)
        assertEquals(emptyList<Input>(), got.fields)
    }

    @Test
    fun anAddressBarThatIsOutOfSightOrNotReachedIsLookedUp() {
        Watched.found["com.example:id/url_bar"] = piece("chrome://password-manager", id = "url_bar", visible = false)
        assertEquals(emptyList<String>(), read(box(piece("robin"), box(piece("x", visible = false)))).lines)
        assertEquals(emptyList<String>(), read(box(*Array(2000) { piece("robin $it") })).lines)
        Watched.found["com.example:id/url_bar"] = piece("example.com/a", id = "url_bar")
        assertEquals("example.com/a", read(box(piece("Kites"))).address)
    }
}
