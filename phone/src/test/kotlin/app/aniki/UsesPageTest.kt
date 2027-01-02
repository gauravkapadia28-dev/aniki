package app.aniki

import app.aniki.engine.Register
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Stand
import app.aniki.ui.Page
import app.aniki.ui.UseWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 6a.34 (E37, T8): the page of a source says what becomes of each kind of reading. */
class UsesPageTest {
    private val own = UseWords(Register.own, emptyMap(), null) { "stands like this" }

    @Test
    fun aReadingHasItsUsesOrSaysWhyNot() {
        val (screen, settings, device) = own.streams(listOf("phone.screen", "phone.settings", "phone.device"), emptyList())
        assertTrue(screen.about, Regex("Used by [0-9]+").matches(screen.about))
        assertEquals(Page.uses("phone.screen"), screen.page)
        assertEquals("Recorded, and used by nothing yet." to null, settings.about to settings.page)
        assertEquals("For the recorder itself." to null, device.about to device.page)
    }

    @Test
    fun aNameWithAStarStandsForAllOfThem() {
        val health = own.streams(listOf("health.*"), listOf("health.sleep", "health.something_new", "phone.screen")).map { it.title }
        assertTrue("$health", "Something new" in health && "Steps" in health && health.size == health.distinct().size && health.none { "creen" in it })
    }

    @Test
    fun behindItAreTheTitles() {
        val story = own.story("phone.screen")
        assertEquals("Numbers", story.groups.first().first)
        val lines = story.groups.flatMap { it.second }
        assertTrue(story.about.startsWith("Used by ${lines.size}. "))
        assertEquals("A number for each day", lines.first { it.page == Page.measure("screen_hours") }.about)
        assertTrue(lines.filter { it.page.orEmpty().startsWith("method:") }.let { some -> some.isNotEmpty() && some.all { it.about == "stands like this" } })
        assertEquals("Recorded, and used by nothing yet." to emptyList<Any>(), own.story("phone.settings").let { it.about to it.groups })
    }

    @Test
    fun aQuestionLeadsToWhatWasFound() {
        val six = """{ "chapter": "tools", "measures": [], "methods": [], "tools": [{ "id": "closer", "title": "A closer look", "idea": "1.1", "of": ["figures:screen_hours"] }],
            "questions": [{ "x": "screen_hours", "y": "sleep_hours", "lag": 1, "sign": -1, "origin": "invented" }],
            "cases": [{ "id": "swim", "title": "Days with a swim", "shape": "after", "mark": "swim", "y": "screen_hours", "begin": 0, "end": 3, "sign": 0, "words": "days with a swim", "origin": "invented" }] }"""
        val register = Register.of(mapOf("common" to Register::class.java.getResource("/register/common.json")!!.readText()), six = mapOf("invented" to six))
        assertEquals(emptyList<String>(), register.refused.map { "$it" })
        fun last(found: Found?) = UseWords(register, emptyMap(), found) { "" }.story("phone.screen").groups.takeLast(2).map { (title, lines) -> title to lines.map { it.page } }
        assertEquals(listOf("Questions about your days" to listOf(null, null), "Closer looks" to listOf(Page.tool("closer"))), last(null))
        val link = FoundLink("screen_hours", "sleep_hours", 1, 1, Origin.ADVANCE, false, false, null, Stand.TRIAL, 0.5, 0.0, 90, emptyList(), null, null, null, emptyList())
        val found = Found(20_000, 20_100, listOf(link), emptyList(), null, 1, listOf(foundCase("swim>up", "screen_hours", sure = 0.3), foundCase("swim>down", "screen_hours", -1, sure = 0.6)))
        assertEquals("the likelier direction", listOf(Page.finding("screen_hours>sleep_hours>1"), Page.finding("swim>down")), last(found).first().second)
    }
}
