package app.aniki

import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.find.What
import app.aniki.made.Review
import app.aniki.ui.LinkWords
import app.aniki.ui.ReviewStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S10 and V7: what the page of a review makes of its stored entry. */
class ReviewPageTest {
    private val words = LinkWords(Register.own, { "day $it" }) { x, _ -> "$x" }
    private fun named(id: String) = Review.Named(id, 1)
    private fun of(review: Review) = ReviewStory.of(review, Register.own.measures, words)

    @Test
    fun eachPartOfAFullReviewIsThere() {
        val told = of(
            Review(
                Side.WITH, 20_328, 20_301, listOf(Review.Standing("steps>sleep_hours>1", 1, 0.97)), listOf(named("steps>sleep_hours>1"), named("gone>steps>0")), listOf(named("steps>pickups>0")), listOf(named("screen_hours>sleep_hours>1")),
                listOf(Review.Happened(What.TRIP, 20_310, 20_314)), 30.0, 4, listOf("steps>sleep_hours>1"), listOf(Review.Guessing("steps", 20, 28, "sleep_hours", 1), Review.Guessing("gone", 1, 2, "steps", 1)),
            ),
        )
        assertEquals("day 20301 to day 20328", told.title)
        assertEquals("a measure that is gone from the register has no line", listOf(words.sentence("steps", "sleep_hours", 1, 1)), told.found.map { it.title })
        assertEquals(listOf("finding:steps>pickups>0"), told.faded.map { it.page })
        assertEquals(1, told.back.size)
        assertEquals("After the trip from day 20311 to day 20313" to "event:TRIP:20310", told.events.single().let { it.title to it.page })
        assertEquals("1 finding stood at the end.", told.standing)
        assertEquals("30 h of these four weeks were not recorded.", told.missed)
        val (steps, sleep) = listOf("steps", "sleep_hours").map { Register.own.measure(it)!!.title }
        assertEquals(listOf("1 finding rests on what you entered.", "$steps: guessed right on 20 of 28 days from \"$sleep\". Chance would be right on half."), told.entries)
        assertTrue("That is too often" in told.shuffled)
        assertNull(told.quiet)
    }

    @Test
    fun aQuietMonthSaysSo() {
        val told = of(Review(Side.WITH, 20_328, 20_301, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), 0.9, null, emptyList(), emptyList()))
        assertEquals("Nothing changed in these four weeks.", told.quiet)
        assertEquals("0 findings stood at the end.", told.standing)
        assertEquals("Nothing was missed.", told.missed)
        assertTrue(told.entries.isEmpty() && told.found.isEmpty() && told.faded.isEmpty() && told.back.isEmpty() && told.events.isEmpty())
        assertEquals("Aniki tests itself on shuffled days once there are 12 weeks.", told.shuffled)
    }
}
