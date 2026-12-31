package app.aniki

import app.aniki.engine.Side
import app.aniki.engine.find.Changed
import app.aniki.engine.find.Check
import app.aniki.engine.find.Event
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Stand
import app.aniki.engine.find.What
import app.aniki.made.Review
import app.aniki.ui.FindingsStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S9: what the tab about findings shows, from what a night left behind. */
class FindingsTabTest {
    private val families = mapOf("sleep_hours" to "sleep", "fell_asleep" to "sleep", "steps" to "steps", "walk_hours" to "steps")

    private fun link(x: String, y: String, state: Stand, sure: Double, lag: Int = 0, held: Boolean = false, moves: List<Pair<Long, Stand>> = emptyList()) =
        FoundLink(x, y, lag, 1, Origin.SEARCH, false, held, 20_000, state, sure, 0.0, 100, moves, null, null, null, emptyList())

    private fun found(vararg links: FoundLink, events: List<Event> = emptyList(), check: Check? = null, finished: Long = 20_400) = Found(20_000, finished, links.toList(), events, check, 20)
    private fun trip(lastBefore: Long) = Event(What.TRIP, lastBefore, lastBefore + 4, listOf(Changed("steps", 0.99, 1.0, false)), emptyMap())
    private fun review(date: Long) = Review(Side.WITH, date, date - 27, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), 0.0, null, emptyList(), emptyList())
    private fun of(found: Found?, alone: Found? = null, reviews: List<Review> = emptyList(), left: Set<String> = emptySet()) = FindingsStory.of(found, alone, reviews, left, families)

    @Test
    fun eachPartHasItsRowsOnce() {
        val story = of(
            found(
                link("sleep_hours", "steps", Stand.STANDS, 0.97), link("fell_asleep", "walk_hours", Stand.STANDS, 0.96), link("sleep_hours", "steps", Stand.STANDS, 0.5, lag = 1),
                link("steps", "pickups", Stand.TRIAL, 0.3), link("steps", "screen_hours", Stand.TRIAL, 0.7), link("steps", "app_openings", Stand.TRIAL, 0.09),
                link("walk_hours", "sleep_hours", Stand.FADED, 0.4, lag = 1, moves = listOf(20_100L to Stand.STANDS, 20_200L to Stand.FADED)),
                events = listOf(trip(20_010), trip(20_050), trip(20_300)), check = Check(20_390, 1, null),
            ),
            reviews = listOf(review(20_300), review(20_356)),
        )
        assertNull(story.none)
        assertEquals("what says nearly the same has one row", listOf("sleep_hours>steps>0", "sleep_hours>steps>1"), story.groups.map { it.first.id })
        assertEquals("Also: Walk hours", FindingsStory.also(story.groups[0]) { it.replace('_', ' ').replaceFirstChar(Char::uppercase) })
        assertNull(FindingsStory.also(story.groups[1]) { it })
        assertEquals(listOf("screen_hours", "pickups"), story.trial.map { it.y })
        assertEquals(1, story.less)
        assertEquals(listOf("walk_hours>sleep_hours>1"), story.faded.map { it.id })
        assertEquals("Stood from 20100 to 20200", FindingsStory.stood(story.faded[0], Long::toString))
        assertEquals("a year back, the newest first", listOf(20_300L, 20_050L), story.events.map { it.lastBefore })
        assertEquals(listOf(20_356L, 20_300L), story.reviews.map { it.date })
        assertEquals("On shuffled copies of your days, the same search found something in 1 of 20.", story.fooled)
    }

    @Test
    fun whatIsHeldBackOrSetAsideIsNowhere() {
        val all = Stand.entries.flatMap { state -> listOf(link("steps", "sleep_hours", state, 0.96, lag = state.ordinal, held = true), link("steps", "fell_asleep", state, 0.96, lag = state.ordinal)) }
        val story = of(found(*all.toTypedArray()), left = Stand.entries.map { "link:steps>fell_asleep>${it.ordinal}" }.toSet())
        assertTrue(story.links.isEmpty() && story.groups.isEmpty() && story.trial.isEmpty() && story.less == 0 && story.faded.isEmpty())
        assertTrue(story.none!!.startsWith("Nothing stands yet."))
    }

    @Test
    fun eachCaseWithoutAStandingOneHasItsWords() {
        assertEquals("Not worked out yet. That happens while the phone is on the charger.", of(null).none)
        assertEquals("Nothing yet. Aniki needs at least four weeks of days before it can ask.", of(found()).none)
        assertEquals("Nothing yet. Aniki needs at least four weeks of days before it can ask.", of(found(link("steps", "pickups", Stand.TRIAL, 0.3), finished = -1)).none)
        assertTrue(of(found(link("steps", "pickups", Stand.TRIAL, 0.3))).none!!.startsWith("Nothing stands yet."))
        val empty = of(null)
        assertTrue(empty.events.isEmpty() && empty.reviews.isEmpty() && empty.trial.isEmpty() && empty.less == 0 && !empty.apart)
        assertEquals("Aniki tests itself on shuffled days once there are 12 weeks.", empty.fooled)
    }

    @Test
    fun whenTheTestFailsTooOftenItSaysSo() {
        assertTrue("That is too often" in FindingsStory.fooled(4) && "in 4 of 20" in FindingsStory.fooled(4))
        assertFalse("That is too often" in FindingsStory.fooled(3))
    }

    @Test
    fun theVersionsDifferByWhatStandsInThem() {
        val here = found(link("steps", "sleep_hours", Stand.STANDS, 0.96), link("steps", "pickups", Stand.STANDS, 0.96))
        assertFalse(of(here, found(link("steps", "pickups", Stand.STANDS, 0.99), link("steps", "sleep_hours", Stand.STANDS, 0.98))).apart)
        val without = found(link("steps", "pickups", Stand.STANDS, 0.99), link("steps", "sleep_hours", Stand.TRIAL, 0.5))
        assertTrue(of(here, without).apart)
        assertFalse("what was set aside makes no difference", of(here, without, left = setOf("link:steps>sleep_hours>0")).apart)
    }
}
