package app.aniki

import app.aniki.engine.Register
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Stand
import app.aniki.ui.Page
import app.aniki.ui.UseWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 6a.34 (E37, T8): the page of a source says what becomes of each kind of reading. */
class UsesPageTest {
    private val own = UseWords(Register.own, emptyMap(), null) { "stands like this" }

    @Test
    fun aReadingHasItsUsesOrSaysWhyNot() {
        val (screen, wallpaper, device) = own.streams(listOf("phone.screen", "phone.wallpaper", "phone.device"), emptyList())
        assertTrue(screen.about, Regex("Used by [0-9]+").matches(screen.about))
        assertEquals(Page.uses("phone.screen"), screen.page)
        assertEquals("Recorded, and used by nothing yet." to null, wallpaper.about to wallpaper.page)
        assertEquals("For the recorder itself." to null, device.about to device.page)
    }

    @Test
    fun aNameWithAStarStandsForAllOfThem() {
        val health = own.streams(listOf("health.*"), listOf("health.sleep", "health.something_new", "phone.screen")).map { it.title }
        assertTrue("$health", "Something new" in health && health.size == health.distinct().size && health.none { "creen" in it })
    }

    @Test
    fun behindItAreTheTitles() {
        val story = own.story("phone.screen")
        assertEquals("Numbers", story.groups.first().first)
        val lines = story.groups.flatMap { it.second }
        assertTrue(story.about.startsWith("Used by ${lines.size}. "))
        assertEquals("A number for each day", lines.first { it.page == Page.measure("screen_hours") }.about)
        assertTrue(lines.filter { it.page.orEmpty().startsWith("method:") }.let { some -> some.isNotEmpty() && some.all { it.about == "stands like this" } })
        assertEquals("Recorded, and used by nothing yet." to emptyList<Any>(), own.story("phone.wallpaper").let { it.about to it.groups })
    }

    @Test
    fun aQuestionLeadsToWhatWasFound() {
        fun asked(words: UseWords) = words.story("phone.screen").groups.single { it.first == "Questions about your days" }.second
        assertTrue(asked(own).all { it.page == null && it.about.startsWith("Not asked yet") })
        val question = Register.own.questions.first { it.x == "screen_hours" || it.y == "screen_hours" }
        val link = FoundLink(question.x, question.y, question.lag, 1, Origin.ADVANCE, false, false, null, Stand.TRIAL, 0.5, 0.0, 90, emptyList(), null, null, null, emptyList())
        val found = Found(20_000, 20_100, listOf(link), emptyList(), null, 1)
        assertEquals(listOf(Page.finding(link.id)), asked(UseWords(Register.own, emptyMap(), found) { "" }).mapNotNull { it.page })
        assertNull(UseWords(Register.own, emptyMap(), null) { "" }.story("phone.screen").groups.flatMap { it.second }.firstOrNull { it.page.orEmpty().startsWith("finding:") })
    }
}
