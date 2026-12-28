package app.aniki.engine.find

import app.aniki.core.Json
import app.aniki.engine.Register
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AskedTest {
    private fun question(
        x: String = "screen_hours", y: String = "fell_asleep", lag: Int = 1, sign: Int = 1,
        origin: String = "Doc 3 v2, Bedtime phone use and sleep",
    ) = mapOf("x" to x, "y" to y, "lag" to lag, "sign" to sign, "origin" to origin)

    private fun text(vararg entries: Map<String, Any?>) = Json.write(mapOf("questions" to entries.toList()))

    private fun why(vararg entries: Map<String, Any?>): String =
        assertThrows(IllegalArgumentException::class.java) { Asked.of(text(*entries), Register.own) }.message!!

    @Test
    fun theTwentyQuestionsOfTheAppAreReadInOrder() {
        val expected = listOf(
            listOf("screen_hours", "fell_asleep", 1, 1, "Doc 3 v2, Bedtime phone use and sleep"),
            listOf("screen_hours", "deep_sleep", 1, -1, "Doc 3 v2, Evening screen and room light"),
            listOf("workout_hours", "night_pulse", 1, 1, "Doc 3 v2, Evening training and sleep"),
            listOf("workout_hours", "night_variability", 1, -1, "Doc 3 v2, Training volume and its after-effects"),
            listOf("night_outside", "sleep_hours", 0, -1, "Doc 3 v2, Night heat and the air-conditioning set-point"),
            listOf("night_outside", "night_awake", 0, 1, "Doc 3 v2, Night heat and the air-conditioning set-point"),
            listOf("night_outside", "night_pulse", 0, 1, "Doc 3 v2, Night heart rate against night heat"),
            listOf("fine_dust", "night_pulse", 1, 1, "Doc 3 v2, Daily fine dust against the body"),
            listOf("fine_dust", "night_variability", 1, -1, "Doc 3 v2, Daily fine dust against the body"),
            listOf("fine_dust", "night_breathing", 1, 1, "Doc 3 v2, Daily fine dust against the body"),
            listOf("travel_hours", "sleep_hours", 1, -1, "Doc 3 v2, Commute load and its cost"),
            listOf("meeting_hours", "night_variability", 1, -1, "Doc 3 v2, Calendar density and meeting load"),
            listOf("notifications", "night_variability", 1, -1, "Doc 3 v2, Interruption cost"),
            listOf("work_hours", "fell_asleep", 1, 1, "Doc 3 v2, Work-to-home spillover"),
            listOf("sleep_hours", "longest_look", 0, -1, "Doc 3 v2, Binge sessions"),
            listOf("told_caffeine", "fell_asleep", 1, 1, "Doc 3 v2, Caffeine cutoff"),
            listOf("told_alcohol", "night_pulse", 1, 1, "Doc 3 v2, Alcohol dose and the night"),
            listOf("told_alcohol", "night_variability", 1, -1, "Doc 3 v2, Alcohol dose and the night"),
            listOf("sleep_hours", "told_libido", 0, 1, "Doc 3 v2, Libido against the night before"),
            listOf("told_daylight", "told_mood", 0, 1, "Doc 3 v2, Morning outdoor light"),
        )
        assertEquals(expected, Asked.own.map { listOf(it.x, it.y, it.lag, it.sign, it.origin) })
    }

    @Test
    fun aQuestionIsRead() {
        val one = Asked.of(text(question(x = "told_caffeine")), Register.own).single()
        assertEquals(listOf("told_caffeine", "fell_asleep", 1, 1, "Doc 3 v2, Bedtime phone use and sleep"), listOf(one.x, one.y, one.lag, one.sign, one.origin))
    }

    @Test
    fun anUnknownMeasureIsRefusedAndNamed() {
        val bad = why(question(x = "no_such_measure"))
        assertTrue(bad.contains("question 1"))
        assertTrue(bad.contains("no_such_measure"))
        val other = why(question(y = "no_such_measure"))
        assertTrue(other.contains("no_such_measure"))
    }

    @Test
    fun twoEqualMeasuresAreRefused() {
        val bad = why(question(x = "sleep_hours", y = "sleep_hours"))
        assertTrue(bad.contains("question 1"))
        assertTrue(bad.contains("sleep_hours"))
    }

    @Test
    fun aLagOutsideZeroToThreeIsRefused() {
        for (lag in listOf(-1, 4)) {
            val bad = why(question(lag = lag))
            assertTrue(bad.contains("question 1"))
            assertTrue(bad.contains("$lag"))
        }
    }

    @Test
    fun aSignOtherThanOneOrMinusOneIsRefused() {
        for (sign in listOf(0, 2)) {
            val bad = why(question(sign = sign))
            assertTrue(bad.contains("question 1"))
            assertTrue(bad.contains("$sign"))
        }
    }

    @Test
    fun anEmptyOriginIsRefused() {
        val bad = why(question(origin = " "))
        assertTrue(bad.contains("question 1"))
        assertTrue(bad.contains("origin"))
    }

    @Test
    fun aPairThatComesTwiceInEitherOrderIsRefused() {
        val first = question(x = "sleep_hours", y = "fell_asleep", lag = 1, sign = 1)
        val second = question(x = "fell_asleep", y = "sleep_hours", lag = 0, sign = -1)
        val bad = why(first, second)
        assertTrue(bad.contains("question 2"))
        assertTrue(bad.contains("fell_asleep"))
    }
}
