package app.aniki.engine.six

import app.aniki.engine.Contest
import app.aniki.engine.Figure
import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.NightForecasts
import app.aniki.engine.Register
import app.aniki.engine.Rival
import app.aniki.engine.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.ln
import kotlin.math.sqrt

class R6a50Test {
    private val first = 20_003L

    private fun log(hours: List<Double>, view: String, vararg says: Pair<String, Any>): Double? {
        val row = Forecast(mapOf("method" to "short_nights", "version" to 1, "choice" to "all", "measure" to "sleep_hours") + says)
        val entry = NightForecasts.of(Side.WITH, view, first, first + hours.size - 1, listOf(row))
        return Forecasts.score(listOf(entry), Register.own, { _, _ -> hours.mapIndexed { i, v -> Figure("sleep_hours", first + i, v, "watch", 1.0, emptyMap()) } }, { _, _ -> true }).single().log
    }

    private fun yes(p: Double, vararg hours: Double, view: String = Forecasts.DAY) = log(hours.toList(), view, "yes" to p, "below" to 7.0, "base" to 0.5)!!

    /** 95.4: worked out by hand. It was foretold with so much certainty that a night would be shorter than 7 hours. */
    @Test
    fun aYesHasASecondScore() {
        assertEquals(-ln(0.8), yes(0.8, 6.0), 1e-12)
        assertEquals(-ln(0.2), yes(0.8, 8.0), 1e-12)
        assertEquals("one miss can't sink a method", -ln(0.02), yes(1.0, 8.0), 1e-12)
        assertEquals("three and three", -(ln(0.8) + ln(0.2)) / 2, yes(0.8, 6.0, 6.0, 6.0, 8.0, 8.0, 8.0, view = Forecasts.WEEK), 1e-12)
        assertNull("a range has none", log(listOf(7.0), Forecasts.DAY, "low" to 6.0, "high" to 8.0, "base" to listOf(5.0, 9.0)))
    }

    private fun rows(name: String, scores: List<Double>, choice: String = "all") = scores.mapIndexed { i, s -> Contest.Row(Rival(name, 1, choice), first + i, i * 10L, s) }
    private fun said(some: List<Contest.Ahead>) = some.map { "${it.method} > ${it.than}" }

    /** 96.24: the old claim is better than the usual day, and no better than the new one. */
    @Test
    fun theBestOfTheClaimsIsFound() {
        val r = Random(5)
        val day = List(120) { r.nextGaussian() }
        fun claim(by: Double) = day.map { 10 + it + 0.5 * r.nextGaussian() - by }
        val rows = rows("usual", claim(0.0)) + rows("old", claim(1.0)) + rows("new", claim(1.0))
        assertEquals(listOf("old > usual", "new > usual"), said(Contest.between(listOf("old", "new", "usual"), rows)))
        assertEquals(120, Contest.between(listOf("old", "usual"), rows).single().days)
        // By hand: ahead by 0 and 2 in turns on 28 days, with no day like the one before, so a mean of 1 and an error of 1 / sqrt(28).
        val turns = rows("a", List(28) { 5.0 }) + rows("b", List(28) { if (it % 2 == 0) 5.0 else 7.0 })
        assertEquals(sqrt(28.0), Contest.between(listOf("a", "b"), turns).single().errors, 1e-9)
        assertEquals("always by the same", listOf("a > b"), said(Contest.between(listOf("a", "b"), rows("a", List(28) { 5.0 }) + rows("b", List(28) { 6.0 }))))
    }

    @Test
    fun whereNothingIsPlantedNobodyIsAhead() {
        val ahead = (1..40L).count { seed ->
            val r = Random(seed)
            Contest.between(listOf("a", "b"), rows("a", List(200) { r.nextGaussian() }) + rows("b", List(200) { r.nextGaussian() })).isNotEmpty()
        }
        assertTrue("two errors are passed in 1 of 20 cases, and it was $ahead of 40", ahead <= 5)
        val few = rows("a", List(27) { it % 2.0 }) + rows("b", List(27) { 5.0 })
        assertEquals("27 days are too few", emptyList<String>(), said(Contest.between(listOf("a", "b", "c"), few)))
    }

    /** What the present season says is told apart from all days. */
    @Test
    fun aSeasonIsAskedByItself() {
        val r = Random(7)
        val a = List(200) { r.nextGaussian() + if (it < 150) 0.0 else 2.0 }
        val b = List(200) { r.nextGaussian() + if (it < 150) 2.0 else 0.0 }
        val rows = rows("a", a) + rows("b", b)
        assertEquals(listOf("a > b"), said(Contest.between(listOf("a", "b"), rows)))
        assertEquals(listOf("b > a"), said(Contest.between(listOf("a", "b"), rows, since = first + 150)))
        // Each speaks by the choice of days that it was scored on most often.
        assertEquals(listOf("a > b"), said(Contest.between(listOf("a", "b"), rows + rows("a", List(40) { 99.0 }, choice = "like"))))
        // A new version speaks for its method as soon as it has enough days.
        fun newer(days: Int) = List(days) { Contest.Row(Rival("b", 2, "all"), first + 199 - it, 5_000L, -5.0 + it % 2) }
        assertEquals(listOf("a > b"), said(Contest.between(listOf("a", "b"), rows + newer(27))))
        assertEquals(listOf("b > a"), said(Contest.between(listOf("a", "b"), rows + newer(28))))
    }
}
