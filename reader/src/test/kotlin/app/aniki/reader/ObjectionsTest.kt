package app.aniki.reader

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Q7, G5: the signs that an app objects, without a service. All apps here are invented. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ObjectionsTest {
    private val store = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("objections", Context.MODE_PRIVATE)
    private val shown = mutableListOf<String>()
    private var hidden = 0
    private val notice = object : Notice {
        override fun show(app: String) {
            shown += app
        }

        override fun hide() {
            hidden++
        }
    }
    private val objections = Objections(store, notice)

    private fun at(ms: Long) = At(ms, ms)

    private fun front(app: String, ms: Long, role: Role = Role.APP, title: String? = null, page: String? = PAGE) =
        objections.front(app, role, title, page, at(ms))

    private fun read(app: String, ms: Long, vararg lines: String, letters: Int = lines.sumOf { it.length }, buttons: Int = 1, title: String? = null) =
        objections.read(app, lines.toList(), letters, buttons, title, WORDS, at(ms))

    private fun settings(app: String, ms: Long) = front(app, ms, Role.SETTINGS, "Accessibility")

    @Test
    fun aShortWindowThatNamesTheMatterRightAfterTheAppCameIsASignOnce() {
        front(BANK, 1000)
        assertEquals(listOf(Sign(BANK, "text")), read(BANK, 1900, "Turn off Accessibility to go on"))
        assertEquals(emptyList<Sign>(), read(BANK, 3000, "Turn off Accessibility to go on"))
        assertEquals(listOf(BANK), shown)
        front(HOME, 4000, Role.HOME)
        front(BANK, 9000)
        assertEquals("another time in front is another sign", listOf(Sign(BANK, "text")), read(BANK, 9500, "a screen reader is on"))
    }

    @Test
    fun theTitleCountsButAWindowWithoutLinesIsNoSign() {
        front(BANK, 1000)
        assertEquals(emptyList<Sign>(), read(BANK, 1100, title = "Accessibility"))
        assertEquals(listOf(Sign(BANK, "text")), read(BANK, 1200, "Please stop", title = "Accessibility"))
    }

    @Test
    fun aLongArticleALatePageAndAPageWithoutAButtonAreNoSign() {
        front(BANK, 1000)
        assertEquals(emptyList<Sign>(), read(BANK, 1100, "An article on accessibility", letters = 5200))
        assertEquals(emptyList<Sign>(), read(BANK, 1200, "accessibility", buttons = 0))
        assertEquals(emptyList<Sign>(), read(BANK, 16_001, "accessibility"))
        assertEquals("not of the app in front", emptyList<Sign>(), read(OTHER, 1300, "accessibility"))
    }

    @Test
    fun goingFromAnAppToTheAccessibilityPageIsASignOfThatApp() {
        front(BANK, 1000)
        assertEquals(listOf(Sign(BANK, "settings")), settings(SETTINGS, 9000))
        assertEquals(emptyList<Sign>(), settings(SETTINGS, 9500))
        assertEquals(listOf(BANK), shown)
    }

    @Test
    fun thePageMayTakeAMomentToGetItsName() {
        front(BANK, 1000)
        assertEquals(emptyList<Sign>(), front(SETTINGS, 2000, Role.SETTINGS, null))
        assertEquals(listOf(Sign(BANK, "settings")), front(SETTINGS, 2500, Role.SETTINGS, "Accessibility"))
    }

    @Test
    fun settingsThatYouOpenedYourselfAreNoSign() {
        front(HOME, 1000, Role.HOME)
        assertEquals(emptyList<Sign>(), settings(SETTINGS, 2000))
        front(BANK, 3000)
        front(HOME, 4000, Role.HOME)
        assertEquals(emptyList<Sign>(), settings(SETTINGS, 5000))
        front(OTHER, 6000, Role.APART)
        assertEquals(emptyList<Sign>(), settings(SETTINGS, 7000))
        assertEquals(emptyList<String>(), shown)
    }

    @Test
    fun anotherPageOfTheSettingsAndALaterWalkToItAreNoSign() {
        front(BANK, 1000)
        assertEquals(emptyList<Sign>(), front(SETTINGS, 2000, Role.SETTINGS, "Display"))
        front(BANK, 3000)
        assertEquals(emptyList<Sign>(), front(SETTINGS, 4000, Role.SETTINGS, "Settings"))
        assertEquals("found inside the settings", emptyList<Sign>(), settings(SETTINGS, 8000))
    }

    @Test
    fun anAppThatWasOpenForLongIsNotWhatSentYouThere() {
        front(BANK, 1000)
        assertEquals(emptyList<Sign>(), settings(SETTINGS, 62_000))
    }

    private fun visit(app: String, begin: Long, length: Long = 1000): List<Sign> {
        front(app, begin)
        return front(HOME, begin + length, Role.HOME)
    }

    @Test
    fun anAppThatClosesThreeTimesAtOnceIsASign() {
        assertEquals(emptyList<Sign>(), visit(BANK, 1000))
        assertEquals(emptyList<Sign>(), visit(BANK, 10_000))
        assertEquals(listOf(Sign(BANK, "closes")), visit(BANK, 20_000))
        assertEquals(listOf(BANK), shown)
    }

    @Test
    fun theScreenGoingDarkIsNotTheAppClosing() {
        visit(BANK, 1000)
        visit(BANK, 10_000)
        front(BANK, 20_000)
        objections.dark()
        assertEquals(emptyList<Sign>(), front(HOME, 21_000, Role.HOME))
    }

    @Test
    fun whatIsLeftOutGivesNoSignAndTheHomeScreenNeverDoes() {
        for (begin in listOf(1000L, 10_000L, 20_000L)) {
            front(BANK, begin, Role.APART)
            assertEquals(emptyList<Sign>(), read(BANK, begin + 100, "accessibility"))
            assertEquals(emptyList<Sign>(), front(HOME, begin + 1000, Role.HOME))
            assertEquals(emptyList<Sign>(), read(HOME, begin + 1100, "accessibility"))
            assertEquals(emptyList<Sign>(), front(OTHER, begin + 2000, Role.APART))
        }
    }

    @Test
    fun aListedAppIsShownAtOnceAndWithoutASign() {
        objections.listed = setOf(BANK)
        assertEquals(emptyList<Sign>(), front(BANK, 1000))
        front(BANK, 2000)
        assertEquals(listOf(BANK), shown)
    }

    @Test
    fun whatTheReaderAddedStaysUntilAnikiHasIt() {
        objections.add(BANK)
        val next = Objections(store, notice)
        next.front(BANK, Role.APP, null, PAGE, at(1000))
        assertEquals(listOf(BANK), shown)
        next.listed = setOf(BANK)
        next.listed = emptySet()
        shown.clear()
        next.front(HOME, Role.HOME, null, PAGE, at(2000))
        next.front(BANK, Role.APP, null, PAGE, at(3000))
        assertEquals("Aniki had it and took it off again", emptyList<String>(), shown)
    }

    @Test
    fun notNowHoldsForADayAlsoThroughARestart() {
        objections.notNow(BANK, 5000)
        assertEquals(1, hidden)
        val next = Objections(store, notice)
        next.front(BANK, Role.APP, null, PAGE, at(10_000))
        assertEquals("the sign is still noted", listOf(Sign(BANK, "text")), next.read(BANK, listOf("accessibility"), 13, 1, null, WORDS, at(10_100)))
        next.listed = setOf(BANK)
        next.front(HOME, Role.HOME, null, PAGE, at(11_000))
        next.front(BANK, Role.APP, null, PAGE, at(5000 + DAY - 1))
        assertEquals(emptyList<String>(), shown)
        next.front(HOME, Role.HOME, null, PAGE, at(5000 + DAY))
        next.front(BANK, Role.APP, null, PAGE, at(5001 + DAY))
        assertEquals(listOf(BANK), shown)
    }

    @Test
    fun whenThePagesAreOffAllIsForgottenAndNothingShows() {
        visit(BANK, 1000)
        visit(BANK, 10_000)
        objections.stop()
        assertEquals(1, hidden)
        assertEquals(emptyList<Sign>(), visit(BANK, 20_000))
    }

    @Test
    fun withoutANameForThePageThereIsNoSettingsSign() {
        front(BANK, 1000, page = null)
        assertEquals(emptyList<Sign>(), front(SETTINGS, 2000, Role.SETTINGS, "Accessibility", page = null))
    }

    private companion object {
        const val BANK = "com.example.bank"
        const val OTHER = "com.example.other"
        const val HOME = "com.example.home"
        const val SETTINGS = "com.example.settings"
        const val PAGE = "accessibility"
        const val DAY = 24 * 60 * 60_000L
        val WORDS = listOf("accessibility", "screen reader")
    }
}
