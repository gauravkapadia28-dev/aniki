package app.aniki.engine

import app.aniki.core.Json
import app.aniki.engine.find.Around
import app.aniki.engine.find.Draws
import app.aniki.engine.find.Subject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 84.11 and 97.16: what may lead to what, and what has to be held still because of it. */
class CausesTest {
    private val own = Causes.own

    private fun register(measures: List<String>, questions: List<Triple<String, String, Int>> = emptyList()) = Register.of(
        mapOf(
            "mind" to Json.write(
                mapOf(
                    "measures" to measures.map { id -> mapOf("id" to id, "title" to "Title of $id", "unit" to "1", "high" to "much of it", "low" to "little of it", "ways" to listOf(mapOf("id" to "watch", "title" to "the watch", "from" to "steps", "take" to "sum", "seen" to listOf("phone")))) },
                    "methods" to emptyList<Any>(),
                ),
            ),
            "questions" to Json.write(mapOf("questions" to questions.map { (x, y, lag) -> mapOf("x" to x, "y" to y, "lag" to lag, "sign" to 1, "origin" to "invented") })),
        ),
        emptySet(),
    )

    private fun map(arrows: String, register: Register = register(listOf("w", "a", "m", "b", "c")), origin: String = "by reason") =
        Causes(Json.write(mapOf("arrows" to arrows.split(' ').map { mapOf("from" to it.substringBefore('>'), "to" to it.substringAfter('>'), "origin" to origin) }, "groups" to emptyMap<String, String>())), register)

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
        val some = listOf("a", "b", "c")
        assertEquals(listOf("a b", "a c", "b c"), map("a>b a>c", register(some, listOf(Triple("b", "c", 0)))).arrows.map { "${it.from} ${it.to}" })
        assertEquals(listOf("b a"), map("a>b", register(some, listOf(Triple("b", "a", 0)))).refused.map { "${it.x} ${it.y}" })
        assertEquals(emptyList<Link>(), map("a>b", register(some, listOf(Triple("b", "a", 1)))).refused)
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

    @Test
    fun whatIsNotRecordedIsNamed() {
        val without = own.hold("steps", "sleep_hours", 1) { own.group(it) !in listOf("calls", "food") && it != "messages" }
        assertTrue("${without.missing}", without.missing.containsAll(listOf("calls", "call_hours")))
        assertTrue("others of its group are", "messages" !in without.missing && "notifications-1" in without.ids())
        assertTrue(without.hold.none { it.what.startsWith("call") })
    }

    /** Of what was there before build 6, only these two have no group. */
    @Test
    fun whatHasNoGroupIsListed() {
        val off = Register.own.measures.filter { own.group(it.id) == null }
        println("not on the map: ${off.map { it.id }}")
        assertEquals(listOf("height", "told_ac"), off.filter { !it.family.matches(Regex("r6[a-d]\\d\\d")) }.map { it.id }.sorted())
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
