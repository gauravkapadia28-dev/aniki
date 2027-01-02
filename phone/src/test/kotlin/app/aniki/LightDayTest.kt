package app.aniki

import app.aniki.core.Entry
import app.aniki.record.PhoneNeed
import app.aniki.record.State
import app.aniki.record.sources.LightDay
import app.aniki.record.sources.LitDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/** 75.2, G3, L6: the light around an invented phone's screen, as Android counted it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LightDayTest {
    private val today = LocalDate.ofEpochDay(Lone.NOON / Lone.DAY)
    private var days = emptyList<LitDay>()
    private var asked = 0
    private val one = Lone(LightDay { asked++; days })

    private fun day(ago: Long, vararg seconds: Double) = LitDay(today.minusDays(ago), listOf(0.0, 0.1, 100.0).take(seconds.size), seconds.toList())
    private fun allow() = shadowOf(one.app).grantPermissions(RIGHT)

    @Test
    fun aDayIsKeptOnceItIsOver() {
        allow()
        days = listOf(day(2, 1.0, 59.6, 3_600.0), day(1, 0.0, 0.0, 0.0), day(0, 5.0, 5.0, 5.0))
        one.start()
        assertEquals("not one on which nothing was counted, and not today", listOf(mapOf("bounds" to listOf(0.0, 0.1, 100.0), "seconds" to listOf(1L, 60L, 3_600L))), one.kept().map { o -> o.mapValues { (name, all) -> (all as List<*>).map { if (name == "bounds") (it as Number).toDouble() else (it as Number).toLong() } } })
        val kept = one.entries().single()
        assertEquals("${today.minusDays(2)}" to Lone.DAY, kept.key to kept.t1 - kept.t0)
        days = listOf(day(2, 9.0, 9.0, 9.0), day(0, 6.0, 6.0, 6.0))
        one.round(Lone.DAY)
        assertEquals("what was today is over now, and what is kept is not kept twice", listOf("${today.minusDays(2)}", "$today"), one.entries().map { it.key })
    }

    @Test
    fun aDayOfWhichSomethingWasErasedStaysAway() {
        allow()
        one.ledger.append(listOf(Entry.json("recorder.erased", Lone.NOON - Lone.DAY / 2, 0, "count" to 1)))
        days = listOf(day(2, 5.0), day(1, 5.0), day(0, 5.0))
        one.start()
        one.round(2 * Lone.DAY)
        assertEquals(listOf("$today"), one.entries().map { it.key })
    }

    @Test
    fun aPhoneThatDoesNotAnswerShowsItAsMissing() {
        val shut = Lone(LightDay { throw NoSuchMethodException("getAmbientBrightnessStats") })
        shadowOf(shut.app).grantPermissions(RIGHT)
        shut.start()
        shut.round()
        assertEquals(State.MISSING to "This phone doesn't give it away", shut.standing.state to shut.standing.detail)
    }

    /** Whatever the test's Android has behind the call, the recorder goes on. That it answers as expected only a phone can show. */
    @Test
    fun theRealCallEndsWellEitherWay() {
        val real = Lone(LightDay())
        shadowOf(real.app).grantPermissions(RIGHT)
        real.start()
        real.round()
        assertTrue("${real.standing.state} ${real.standing.detail}", real.standing.state in setOf(State.WORKING, State.MISSING, State.FAILING))
    }

    @Test
    fun withNothingAllowedItWaits() {
        days = listOf(day(2, 5.0))
        one.start()
        assertEquals(State.WAITING to PhoneNeed.LIGHT_DAY, one.standing.state to one.standing.need)
        assertEquals(0 to 0, asked to one.kept().size)
        assertEquals("only the cable can give it, so no button is offered", null, PhoneNeed.LIGHT_DAY.action)
    }

    private companion object {
        const val RIGHT = "android.permission.ACCESS_AMBIENT_LIGHT_STATS"
    }
}
