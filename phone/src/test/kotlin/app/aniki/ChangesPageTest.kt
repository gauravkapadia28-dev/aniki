package app.aniki

import app.aniki.engine.Contest
import app.aniki.engine.Forecasts
import app.aniki.engine.Question
import app.aniki.engine.Register
import app.aniki.engine.Rival
import app.aniki.engine.Side
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.OUTLOOK
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Stand
import app.aniki.engine.find.TONIGHT
import app.aniki.made.SetBack
import app.aniki.ui.ChangesStory
import app.aniki.ui.LinkWords
import app.aniki.ui.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 6a.30 (E36, E34): which way of foretelling took over from which, and which findings went back on trial. */
class ChangesPageTest {
    private val words = LinkWords(Register.own, { "day $it" }) { x, _ -> "$x" }
    private val usual = Rival("steps_usual", 1, Forecasts.ALL)
    private fun change(from: Rival, to: Rival, date: Long = 20_100, days: Int = 61, attempts: Int = 5) = Contest.Change(date, from, to, days, 3.1, attempts)
    private fun outcome(vararg changes: Contest.Change) = Contest.Outcome(changes.last().to, changes.toList(), changes.flatMap { listOf(it.from, it.to) }.associateWith { Contest.Stand(70, 0.4, 20_120) })
    private fun of(with: Map<Question, Contest.Outcome>, alone: Map<Question, Contest.Outcome> = emptyMap(), back: SetBack? = null, found: Found? = null, left: Set<String> = emptySet()) =
        ChangesStory.of(mapOf(Side.ALONE to alone, Side.WITH to with), back, found, left, Register.own, words) { x, unit -> "$x $unit" }

    private fun steps(side: Side = Side.WITH, view: String = Forecasts.DAY, above: Double? = null) = Question(side, view, "steps", null, above)
    private fun says(change: Contest.Change) = of(mapOf(steps() to outcome(change)), mapOf(steps(Side.ALONE) to outcome(change))).leads.single().says

    @Test
    fun withoutAChangeThereIsNothing() {
        val story = of(emptyMap())
        assertFalse(story.some)
        assertEquals(0, story.tried)
    }

    @Test
    fun whoTookOverFromWhom() {
        val some = of(mapOf(steps() to outcome(change(usual, Rival(OUTLOOK, 2, Forecasts.ALL)), change(Rival(OUTLOOK, 2, Forecasts.ALL), usual, 20_170, 30, 1))))
        assertEquals("the newest first", listOf(20_170L, 20_100L), some.leads.map { it.date })
        assertEquals(listOf("\"Your usual steps\" took over from what your findings say. It came closer over 30 days. Nothing else was tried. With your entries.", "What your findings say took over from \"Your usual steps\". It came closer over 61 days. 4 others were tried. With your entries."), some.leads.map { it.says })
        assertEquals("only what the register has can be opened", listOf(Page.method("steps_usual"), null), some.leads.map { it.page })
        assertEquals(2, some.tried)
        assertTrue(some.some)
    }

    @Test
    fun theSameMethodIsToldByItsDays() {
        assertEquals("\"Your usual steps\" now goes by the last 28 days instead of all days. It came closer over 61 days. 4 others were tried.", says(change(usual, usual.copy(choice = Forecasts.LAST28))))
        val days = listOf(Forecasts.ALL, Forecasts.PHASE, Forecasts.LIKE, Forecasts.STRETCH).map { says(change(usual.copy(choice = Forecasts.LAST28), usual.copy(choice = it))).substringAfter("goes by ").substringBefore(" instead of ") }
        assertEquals(listOf("all days", "this phase", "days like now", "the last few months"), days)
        assertTrue(says(change(usual, usual.copy(version = 2))).startsWith("\"Your usual steps\" is worked out in a newer way. "))
        assertTrue(says(change(usual.copy(version = 2), usual)).startsWith("\"Your usual steps\" is worked out in an earlier way. "))
    }

    @Test
    fun oneThatIsGoneIsAnEarlierMethod() {
        val gone = Rival("gone", 1, Forecasts.ALL)
        assertTrue(says(change(gone, usual)).startsWith("\"Your usual steps\" took over from an earlier method. "))
        assertTrue(says(change(gone, gone.copy(version = 2))).startsWith("An earlier method took over from an earlier method. "))
        assertEquals("An earlier method had foretold nothing for four weeks, so how the day has gone so far stands in for it.", says(change(gone, Rival(TONIGHT, 1, Forecasts.ALL), days = 0)))
    }

    @Test
    fun whatIsForetoldHasItsName() {
        val change = change(usual, Rival(OUTLOOK, 2, Forecasts.ALL))
        fun title(asked: Question) = of(mapOf(asked to outcome(change))).leads.single().title
        assertEquals(listOf("Steps", "Steps, over a week", "Steps, for the rest of a day", "Steps, how likely above 9000.0 steps"), listOf(steps(), steps(view = Forecasts.WEEK), steps(view = Forecasts.TODAY), steps(above = 9_000.0)).map(::title))
        val both = of(mapOf(steps() to outcome(change)), mapOf(steps(Side.ALONE) to outcome(change)))
        assertEquals("what happened in both is told once", 1, both.leads.size)
        assertTrue(of(emptyMap(), mapOf(steps(Side.ALONE) to outcome(change(Rival(OUTLOOK, 2, Forecasts.ALL), usual)))).leads.single().let { it.says.endsWith(" Devices alone.") && it.page == Page.both(Page.method("steps_usual")) })
    }

    @Test
    fun aWeekIsForetoldOnceInSevenDays() {
        val change = change(Rival("usual", 0, Forecasts.ALL), Rival(OUTLOOK, 2, Forecasts.ALL), days = 30, attempts = 2)
        fun says(view: String) = of(mapOf(steps(view = view) to outcome(change))).leads.single().says
        assertEquals("What your findings say took over from your usual week. It came closer over 30 weeks. One other was tried. With your entries.", says(Forecasts.WEEK))
        assertEquals("What your findings say took over from your usual day. It came closer over 30 days. One other was tried. With your entries.", says(Forecasts.DAY))
    }

    @Test
    fun findingsThatWentBackOnTrial() {
        fun link(y: String, state: Stand) = FoundLink("steps", y, 1, 1, Origin.ADVANCE, false, false, null, state, 0.9, 0.0, 90, emptyList(), null, null, null, emptyList())
        val found = Found(20_000, 20_100, listOf(link("sleep_hours", Stand.TRIAL), link("woke", Stand.STANDS), link("pickups", Stand.TRIAL)), emptyList(), null, 20)
        val back = SetBack(20_050, listOf("steps>sleep_hours>1", "steps>woke>1", "steps>pickups>1", "steps>gone>1"))
        val some = of(emptyMap(), back = back, found = found, left = setOf("link:steps>pickups>1")).back
        assertEquals("one that stands again, one that was set aside and one that is gone aren't told", listOf(Page.finding("steps>sleep_hours>1")), some.map { it.page })
        assertEquals(words.sentence("steps", "sleep_hours", 1, 1) to "On trial again, because more questions are asked now.", some.single().let { it.title to it.says })
    }
}
