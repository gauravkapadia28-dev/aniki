package app.aniki.engine.register

import app.aniki.engine.Computations
import app.aniki.engine.Day
import app.aniki.engine.Episode
import app.aniki.engine.Figure
import app.aniki.engine.Invented
import app.aniki.engine.Invented.Said
import app.aniki.engine.Kept
import app.aniki.engine.Kind
import app.aniki.engine.Known
import app.aniki.engine.NotYet
import app.aniki.engine.Place
import app.aniki.engine.Register
import app.aniki.engine.Role
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.engine.Work
import app.aniki.engine.Zones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** The chapter `places.json` on people whose ways are known. The seeds are not those that anything was tuned on. */
class PlacesTest {
    private val methods = Register.own.methods.filter { it.chapter == "places" }
    private val together = listOf("regular_places", "familiar_places", "reach", "evenness")

    /** Those that read what was entered in Guna, and so have nothing to say without it. */
    private val fromGuna = methods.filter { m -> m.reads.flatten().any { name -> Register.own.measure(name)?.ways?.all { it.entered } == true } }
    private val device = methods - fromGuna.toSet()

    /** Some stays and trips, each from an hour to an hour after the beginning, as if every one of [days] days had been seen. */
    private class Told(days: Int, stays: List<Triple<Int, Long, Long>>, trips: List<Pair<Long, Long>>, override val places: Map<Int, Place>, private val blank: Set<Int> = emptySet()) : Known {
        override val days = List(days) { Day(FIRST + it, (FIRST + it) * DAY, (FIRST + it + 1) * DAY, true) }
        override val zones = Zones(java.util.TreeMap())
        private val all = stays.map { (place, a, b) -> Episode(Kind.STAY, FIRST * DAY + a, FIRST * DAY + b, 0.99, "$place") } + trips.map { (a, b) -> Episode(Kind.TRIP, FIRST * DAY + a, FIRST * DAY + b, 0.99, "wheels") }
        override fun figures(measure: String) = days.indices.map { if (it in blank) Figure(measure, FIRST + it, null, null, 0.0, emptyMap()) else Figure(measure, FIRST + it, 1.0, "places", 1.0, emptyMap()) }
        override fun episodes(kind: Kind) = all.filter { it.kind == kind }
        override fun stays(role: Role) = emptyList<Episode>()

        fun says(id: String): Map<String, Any?> = Register.own.method(id)!!.let { m -> Computations.all.getValue(m.compute).of(Work(m, listOf(figures("travel_hours").filter { it.valid }), this)) }

        companion object {
            /** A Monday. */
            const val FIRST = 20_514L
        }
    }

    private fun place(id: Int, latitude: Double, longitude: Double) = id to Place(id, latitude, longitude, emptySet(), 1)

    /** Half of each day at one place and half at another, 20 km to the east, across the line where the longitude jumps. */
    private fun halves(days: Int, blank: Set<Int> = emptySet()) =
        Told(days, (0 until days).flatMap { d -> listOf(Triple(1, d * DAY, d * DAY + 12 * HOUR), Triple(2, d * DAY + 12 * HOUR, (d + 1) * DAY)) }, emptyList(), mapOf(place(1, 0.0, 179.95), place(2, 0.0, -179.8701)), blank)

    @Test
    fun aLifeThatCanBeWorkedOutByHand() {
        val told = halves(182)
        assertEquals(100.0, told.says("regular_places")["regular_in_100"] as Double, 1e-9)
        assertEquals(2, told.says("familiar_places")["familiar"])
        assertEquals(0, told.says("familiar_places")["new_in_four_weeks"])
        assertEquals("half the way between the two", 10.0, told.says("reach")["radius_km"] as Double, 0.01)
        assertEquals("a bit more than half have less than 10 km on the curve of the study", 55.0, (told.says("reach")["closer_in_100"] as Int).toDouble(), 1.0)
        assertEquals(1.0, told.says("evenness")["now"] as Double, 1e-9)
        // Saeb's own example has 80% at home and 20% at work, which is 0.5 before it is divided by the logarithm of 2.
        val fifth = Told(14, (0 until 14).flatMap { d -> listOf(Triple(1, d * DAY, d * DAY + 96 * HOUR / 5), Triple(2, d * DAY + 96 * HOUR / 5, (d + 1) * DAY)) }, emptyList(), emptyMap())
        assertEquals(0.5004 / 0.6931, fifth.says("evenness")["now"] as Double, 1e-3)
    }

    /** What nobody saw is neither home nor away. */
    @Test
    fun aGapIsUnknown() {
        val gaps = (0 until 182).filter { it % 3 == 1 }.toSet()
        for ((id, name) in listOf("regular_places" to "regular_in_100", "reach" to "radius_km")) assertEquals(id, halves(182).says(id)[name] as Double, halves(182, gaps).says(id)[name] as Double, 1e-6)
        val half = (0 until 182).filter { it % 2 == 1 }.toSet()
        assertThrows("too little of two weeks", NotYet::class.java) { halves(182, half).says("evenness") }
        assertThrows("twenty weeks haven't gone by", NotYet::class.java) { halves(139).says("familiar_places") }
    }

    /** E19. A phone is some ten times slower than what runs the tests. */
    @Test
    fun fiveYearsAreNotTooMany() {
        val years = halves(5 * 365)
        val began = System.nanoTime()
        for (id in together) years.says(id)
        val seconds = (System.nanoTime() - began) / 1e9
        assertTrue("$seconds", seconds < 5)
    }

    /** Hours on the way are nowhere usual, and an hour spent elsewhere counts against it. */
    @Test
    fun whatIsIrregularCounts() {
        val days = 84
        // From noon to six on the way each day, and every fourth week somewhere else in the evening.
        val stays = (0 until days).flatMap { d -> listOf(Triple(1, d * DAY, d * DAY + 12 * HOUR), Triple(if (d / 7 % 4 == 3) 2 else 1, d * DAY + 18 * HOUR, (d + 1) * DAY)) }
        val told = Told(days, stays, (0 until days).map { d -> d * DAY + 12 * HOUR to d * DAY + 18 * HOUR }, emptyMap())
        assertEquals(50 + 25 * 0.75, told.says("regular_places")["regular_in_100"] as Double, 1e-9)
    }

    /** The same methods on what really happened and on what the phone kept of it. */
    @Test
    fun whatThePhoneKeptIsLikeTheLife() {
        for (habit in listOf(Invented.Habit.OFFICE, Invented.Habit.HOME, Invented.Habit.SHIFTS)) {
            val one = Invented(881, 150, habit)
            val kept = Kept.of(one, one.with(*weather(one, 150)))
            for (m in fromGuna) assertEquals("$habit, ${m.id}", Standing.LACKS, kept.result(m.id).standing)
            for (m in device) kept.result(m.id).let { r ->
                assertEquals("$habit, ${m.id}: ${r.trouble}", if (m.id == "fine_dust_year") Standing.WAITS else Standing.RUNS, r.standing)
                assertFalse("$habit, ${m.id}", "{" in "${r.says["in_words"]}")
            }
            val spots = one.stays.map { it.spot.name }.distinct()
            val first = one.start + one.zone(one.start) * 60_000L
            val told = Truth(one, spots, Math.floorDiv(first, DAY), 150)
            val m = together.associateWith { id -> Register.own.method(id)!!.let { m -> Computations.all.getValue(m.compute).of(Work(m, listOf(told.figures("")), told)) } }
            fun both(id: String, name: String) = (m.getValue(id)[name] as Number).toDouble() to (kept.result(id).says[name] as Number).toDouble()
            both("regular_places", "regular_in_100").let { (life, phone) -> assertEquals("$habit, regular", life, phone, 6.0) }
            both("familiar_places", "familiar").let { (life, phone) -> assertEquals("$habit, familiar", life, phone, 1.0) }
            both("reach", "radius_km").let { (life, phone) -> assertEquals("$habit, reach", life, phone, 0.15 * life + 0.1) }
            both("evenness", "now").let { (life, phone) -> assertEquals("$habit, evenness", life, phone, 0.12) }
            val km = one.trips.filter { it.carried }.size / 150.0
            assertEquals("$habit, trips", km, kept.known(Side.WITH).figures("trips").filter { it.valid }.map { it.value!! }.average(), 0.5)
        }
    }

    private class Truth(one: Invented, spots: List<String>, first: Long, size: Int) : Known {
        override val days = List(size) { d -> Day(first + d, one.start + d * DAY, one.start + (d + 1) * DAY, true) }
        override val zones = Zones(java.util.TreeMap(mapOf(one.start to one.zone(one.start))))
        override val places = one.stays.map { it.spot }.distinctBy { it.name }.associate { s -> (spots.indexOf(s.name) + 1).let { it to Place(it, s.latitude, s.longitude, emptySet(), 1) } }
        private val all = one.stays.filter { it.to - it.from >= HOUR / 6 }.map { Episode(Kind.STAY, it.from, minOf(it.to, one.end), 1.0, "${spots.indexOf(it.spot.name) + 1}") } + one.trips.map { Episode(Kind.TRIP, it.from, it.to, 1.0) }
        override fun figures(measure: String) = days.map { Figure("travel_hours", it.number, 1.0, "places", 1.0, emptyMap()) }
        override fun episodes(kind: Kind) = all.filter { it.kind == kind }
        override fun stays(role: Role) = emptyList<Episode>()
    }

    /** Each date with a warm night and clean air, but for every fifth. */
    private fun weather(one: Invented, days: Int): Array<Said> = Array(days) { d ->
        val from = one.start + d * DAY
        val odd = d % 5 == 0
        Said("world.weather", from, from + DAY - 1, "city" to "Nowhere", "night" to if (odd) 20.0 else 27.0, "high" to 33.0, "pm2_5" to if (odd) 30.0 else 4.0, key = "Nowhere@$d")
    }

    @Test
    fun theWeatherOfADateStandsOnItsDay() {
        val one = Invented(882, 60)
        val kept = Kept.of(one, one.with(*weather(one, 60)))
        val first = Math.floorDiv(one.start + one.zone(one.start) * 60_000L, DAY)
        val nights = kept.known(Side.WITH).figures("night_outside").filter { it.valid }
        assertTrue("${nights.size}", nights.size >= 57)
        for (f in nights) assertEquals("${f.day - first}", if ((f.day - first) % 5 == 0L) 20.0 else 27.0, f.value!!, 1e-9)
        assertTrue("${kept.result("warm_nights").says}", "warmer than 25" in "${kept.result("warm_nights").says["says"]}")
        assertTrue("${kept.result("fine_dust_days").says}", "no more fine dust" in "${kept.result("fine_dust_days").says["says"]}")
        assertEquals(Standing.WAITS, kept.result("fine_dust_year").standing)
    }

    /** Without positions, nothing is said of places, and without the weather nothing of the air. */
    @Test
    fun aSourceIsTakenOut() {
        val one = Invented(883, 60)
        val none = Kept.of(one, one.without("health.*", "phone.*"))
        for (m in methods) for (side in Side.entries) assertTrue(m.id, none.result(m.id, side).let { it.standing == Standing.LACKS && it.says.isEmpty() })
        val steps = Kept.of(one, one.without("health.*", "phone.steps"))
        assertEquals("positions alone are enough", Standing.RUNS, steps.result("reach").standing)
        assertEquals(Standing.LACKS, steps.result("warm_nights").standing)
    }
}
