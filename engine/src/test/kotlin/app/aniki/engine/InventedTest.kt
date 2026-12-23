package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The invented people have to be like people, or what is tested on them says nothing. */
class InventedTest {
    @Test
    fun theyLiveLikePeople() {
        for (habit in Invented.Habit.entries) {
            val one = Invented(7, 28, habit)
            val nights = one.sleeps.filter { it.length > 3 * 3_600_000L }
            val hours = nights.map { it.length / 3.6e6 }
            println("$habit: ${nights.size} nights of ${"%.1f".format(hours.average())} h, ${one.sleeps.size - nights.size} naps, ${one.awakenings.size} times awake, " +
                "${one.trips.size} trips, ${one.stays.map { it.spot.name }.distinct().size} places, ${one.sessions.size / 28} sessions a day of ${"%.0f".format(one.sessions.sumOf { it.length } / 28 / 6e4)} min, " +
                "${one.calls.size} calls, ${one.lives().size} lives")
            for (s in listOf("phone.screen", "phone.apps", "phone.location", "phone.moves", "phone.network", "phone.steps", "phone.light", "phone.power", "health.sleep", "health.heart_rate", "phone.calls")) {
                print(" $s ${one.read(s, one.start, one.end).size}")
            }
            println()
            assertTrue("$habit", nights.size in 24..32)
            assertTrue("$habit ${hours.average()}", hours.average() in 6.0..9.0)
            assertTrue(one.stays.zipWithNext().all { (a, b) -> a.to <= b.from })
            assertTrue(one.sleeps.sortedBy { it.from }.zipWithNext().all { (a, b) -> a.to < b.from })
            assertEquals("the same person twice", one.sessions, Invented(7, 28, habit).sessions)
        }
    }
}
