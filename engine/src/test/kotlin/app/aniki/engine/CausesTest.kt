package app.aniki.engine

import app.aniki.core.Json
import app.aniki.engine.find.Around
import app.aniki.engine.find.Draws
import app.aniki.engine.find.Question
import app.aniki.engine.find.Subject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 84.11 and 97.16: what may lead to what, and what has to be held still because of it. */
class CausesTest {
    private val own = Causes.own

    private fun register(measures: List<String>) = Register.of(
        mapOf(
            "mind" to Json.write(
                mapOf(
                    "measures" to measures.map { id -> mapOf("id" to id, "title" to "Title of $id", "unit" to "1", "high" to "much of it", "low" to "little of it", "ways" to listOf(mapOf("id" to "watch", "title" to "the watch", "from" to "steps", "take" to "sum", "seen" to listOf("phone")))) },
                    "methods" to emptyList<Any>(),
                ),
            ),
        ),
        emptySet(),
    )

    private fun map(arrows: String, vararg asked: Question, origin: String = "by reason") = Causes(
        Json.write(mapOf("arrows" to arrows.split(' ').map { mapOf("from" to it.substringBefore('>'), "to" to it.substringAfter('>'), "origin" to origin) }, "groups" to emptyMap<String, String>())), register(listOf("w", "a", "m", "b", "c")), asked.toList(),
    )

    private fun Hold.ids() = hold.map { "${it.what}-${it.back}" }

    /** The known number of what_to_hold. */
    @Test
    fun whatToHoldComesOutThroughTheMap() {
        val hold = map("w>a w>b a>m m>b a>c b>c").hold("a", "b", 0)
        assertTrue(hold.known)
        assertEquals(listOf("weekday-0", "season-0", "b-1", "w-0"), hold.ids())
        assertEquals(listOf("c", "m"), hold.never.filter { it.back == 0 }.map { it.what })
        assertEquals("Held still: weekday, season, Title of b, Title of w.", map("w>a w>b").let { it.line(it.hold("a", "b", 0)) })
    }

    @Test
    fun aCircleWithinOneDayIsRefused() {
        assertEquals("within one day it goes round in a circle: a, m, b, a", assertThrows(IllegalArgumentException::class.java) { map("a>m m>b b>a") }.message)
        for (to in listOf("weekday", "season", "weather")) assertThrows(IllegalArgumentException::class.java) { map("a>$to") }
        assertThrows(IllegalArgumentException::class.java) { map("a>b", origin = " ") }
        // A question counts as an arrow, unless it would close a circle. From one day to the next there is none.
        fun asked(x: String, y: String, lag: Int) = Question(x, y, lag, 1, "invented")
        assertEquals(listOf("a b", "a c", "b c"), map("a>b a>c", asked("b", "c", 0)).arrows.map { "${it.from} ${it.to}" })
        assertEquals(listOf("b a"), map("a>b", asked("b", "a", 0)).refused.map { "${it.x} ${it.y}" })
        assertEquals(emptyList<Question>(), map("a>b", asked("b", "a", 1)).refused)
        // What a question says of three days later counts as well.
        assertTrue("c-3" in map("a>b a>c", asked("c", "b", 3)).hold("a", "b", 0).ids())
    }

    /** What is measured in the night comes before the day of the same date. */
    @Test
    fun theDayLeadsToTheNightAfterIt() {
        // Screen time of the day before, and how long the night was.
        val sleep = own.hold("screen_hours", "sleep_hours", 1)
        assertTrue("${sleep.ids()}", sleep.ids().containsAll(listOf("weekday-0", "season-0", "sleep_hours-1", "day_kind-1", "steps-1", "night_outside-0", "meeting_hours-1", "told_caffeine-1")))
        assertTrue("nothing of the day after the night", sleep.hold.filter { it.back == 0 }.all { it.what in listOf("weekday", "season", "night_outside") })
        assertTrue("what is nearly the same isn't held still", sleep.hold.none { it.what in listOf("pickups", "night_screen", "longest_look") })
        // The pulse at night follows the day before, and the one by day the same day.
        assertTrue("steps-1" in own.hold("told_alcohol", "night_pulse", 1).ids() && "steps-0" !in own.hold("told_alcohol", "night_pulse", 1).ids())
        assertTrue("steps-0" in own.hold("told_alcohol", "day_pulse", 0).ids())
        // What the first brings about on the way to the second is never held still.
        val mood = own.hold("sleep_hours", "told_mood", 0)
        assertTrue("${mood.never}", Held("steps", 0) in mood.never && mood.hold.none { it.what == "steps" && it.back == 0 })
        for (m in listOf(sleep, mood)) assertEquals(emptySet<Held>(), m.hold.toSet() intersect m.never.toSet())
    }

    /** What leads to a night lies on the day before it, also when something later is asked about. */
    @Test
    fun whatLedToTheFirstOfTheTwoIsHeldStill() {
        for (lag in 0..7) assertTrue("$lag", own.hold("sleep_hours", "told_mood", lag).ids().containsAll(listOf("told_caffeine-${lag + 1}", "day_kind-${lag + 1}", "steps-${lag + 1}")))
    }

    /** The search names two numbers of the same date by the alphabet. */
    @Test
    fun theOrderOfTwoNumbersOfOneDateSaysNothing() {
        for ((x, y) in listOf("sleep_hours" to "day_pulse", "night_pulse" to "steps", "steps" to "day_pulse", "sleep_hours" to "pickups")) {
            val (one, other) = own.hold(x, y, 0) to own.hold(y, x, 0)
            assertEquals("$x $y", one.hold to one.never, other.hold to other.never)
        }
        assertTrue(Held("steps", 0) in own.hold("day_pulse", "sleep_hours", 0).never)
        assertTrue(Held("day_pulse", 1) in own.hold("day_pulse", "sleep_hours", 0).hold)
    }

    /** Heat at night and dust by day are both weather, and not the same thing. */
    @Test
    fun onlyWhatIsNearlyTheSameIsLeftOut() {
        assertTrue("night_outside-0" in own.hold("fine_dust", "night_pulse", 1).ids())
        assertTrue("fine_dust-1" in own.hold("night_outside", "sleep_hours", 0).ids())
    }

    @Test
    fun whatIsNotRecordedIsNamed() {
        val without = own.hold("steps", "sleep_hours", 1) { own.group(it) !in listOf("calls", "food") && it != "messages" }
        assertTrue("${without.missing}", without.missing.containsAll(listOf("calls", "call_hours")))
        assertTrue("others of its group are", "messages" !in without.missing && "notifications-1" in without.ids())
        assertTrue(without.hold.none { it.what.startsWith("call") })
        val phone = own.hold("told_caffeine", "fell_asleep", 1) { it == "night_screen" }
        assertTrue("the night doesn't stand for the day", "night_screen-0" in phone.ids() && "screen_hours" in phone.missing && "day_kind" in phone.missing)
    }

    /** Of what was there before build 6, only these two have no group. */
    @Test
    fun whatHasNoGroupIsListed() {
        val off = Register.own.measures.filter { own.group(it.id) == null }
        println("not on the map: ${off.map { it.id }}")
        assertEquals(listOf("height", "told_ac"), off.filter { !it.family.matches(Regex("r6[a-d]\\d\\d")) }.map { it.id }.sorted())
        assertTrue("a question of 5c's that the table lacks", own.arrows.any { it.from == "messages" && it.to == "heart" && it.lag == 1 })
        println("questions that the map can't take in: ${own.refused.map { "${it.x} ${it.y}" }}")
        val hold = own.hold("told_ac", "sleep_hours", 0)
        assertEquals(false to listOf("weekday-0", "season-0", "sleep_hours-1"), hold.known to hold.ids())
    }

    @Test
    fun aFindingAboutSomethingOffTheMapIsNeverQuiteSure() {
        fun note(x: String?, y: String) = OffTheMap.of(Subject("s", x, y, 0, 1, 0.99, emptyList()), Around(0, emptyMap(), emptyMap(), lazy { emptyMap() }, Draws(1)) {})
        assertNull(note("steps", "sleep_hours"))
        assertNull("a question about cases has no first number", note(null, "sleep_hours"))
        assertEquals(0.8, note("told_ac", "sleep_hours")!!.most!!, 0.0)
        assertEquals("What else plays a part here isn't on the map.", note(null, "height")!!.line)
    }
}
