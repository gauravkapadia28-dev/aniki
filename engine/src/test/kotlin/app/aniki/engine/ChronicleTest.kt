package app.aniki.engine

import app.aniki.core.Fix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** E1, and what holds the chapters together. */
class ChronicleTest {
    private fun told(c: Chapter) = "${c.number} ${c.from} ${c.to} ${c.settled} ${c.days.map { it.number to it.from }} ${c.episodes} ${c.roles} ${c.zones} ${c.places.map { listOf(it.id, it.latitude, it.longitude, it.routers.sorted()) }}"
    private fun all(book: Book, one: Invented): List<Chapter> = (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).map { Chronicle(book, one.start).write(it, one.end) }

    @Test
    fun writtenAgainItComesOutTheSame() {
        val one = Invented(401, 60, Invented.Habit.SHIFTS)
        assertEquals(all(one, one).map(::told), all(one, one).map(::told))
    }

    /** Whoever keeps the results asks only after these streams, so none may be missing. */
    @Test
    fun itReadsNoStreamThatItDoesNotName() {
        val one = Invented(400, 20)
        val asked = HashSet<String>()
        val book = object : Book {
            override fun read(stream: String, from: Long, to: Long) = one.read(stream, from, to).also { asked += stream }
            override fun lives() = one.lives()
        }
        all(book, one)
        assertEquals(Chronicle.READS.toSet(), asked)
    }

    /** T8, from the other side: a source can say what rests on it. */
    @Test
    fun whatRestsOnAStreamIsKnown() {
        val one = Invented(406, 20)
        val asked = HashSet<String>()
        val book = object : Book {
            override fun read(stream: String, from: Long, to: Long) = one.read(stream, from, to).also { asked += stream }
            override fun lives() = one.lives()
        }
        fun by(work: () -> Unit): Set<String> {
            asked.clear()
            work()
            return asked - "recorder.source"
        }
        // Places only take the time of day from these.
        fun places(work: () -> Unit) = by(work) - setOf("phone.screen", "phone.apps", "phone.light")
        val a = one.start
        val b = one.end
        val zones = Zones.of(one, a, b)
        val looks = Looks.of(one, a, b)
        val finds = mapOf(
            Kind.SLEEP to by { Sleeps.find(book, a, b, zones) }, Kind.STAY to places { Whereabouts.find(book, a, b) }, Kind.TRIP to places { Whereabouts.find(book, a, b) },
            Kind.WALK to by { Doings.walks(book, a, b) }, Kind.WORKOUT to by { Doings.workouts(book, a, b) }, Kind.CALL to by { Doings.calls(book, a, b) },
            Kind.MEETING to by { Doings.meetings(book, a, b, looks, emptyList(), emptyList()) }, Kind.SESSION to by { Doings.sessions(Looks.of(book, a, b)) },
        )
        assertEquals(finds, Chronicle.USES)
        assertTrue(Chronicle.READS.containsAll((Chronicle.USES.values + Chronicle.TIES.values).flatten()))
    }

    /** What an import brings later leads to the same as if it had been there from the beginning. */
    @Test
    fun onlyTheChaptersThatAnImportTouchesChange() {
        val one = Invented(402, 100, Invented.Habit.OFFICE)
        val late = Span(one.start + 20 * DAY, one.start + 24 * DAY)
        val before = object : Book {
            override fun read(stream: String, from: Long, to: Long) = one.read(stream, from, to).filter { stream != "health.sleep" || it.t0 !in late.from..late.to }
            override fun lives() = one.lives()
        }
        val first = all(before, one)
        val then = all(one, one)
        val chronicle = Chronicle(one, one.start)
        val touched = first.map { it.number }.filter { chronicle.reach(it).touches(late) }
        assertTrue("$touched of ${first.size}", touched.isNotEmpty() && touched.size < first.size)
        for ((a, b) in first.zip(then)) if (a.number !in touched) assertEquals(told(a), told(b))
        assertTrue("and there it does change", first.zip(then).any { (a, b) -> told(a) != told(b) })
    }

    @Test
    fun theChaptersFitTogether() {
        for (habit in Invented.Habit.entries) {
            val one = Invented(403, 100, habit)
            val chapters = all(one, one)
            assertTrue("$habit", chapters.zipWithNext().all { (a, b) -> a.to == b.from } && chapters.first().from == one.start)
            val days = chapters.flatMap { it.days }
            assertTrue("$habit: no date twice", days.map { it.number }.distinct().size == days.size && days.zipWithNext().all { (a, b) -> a.to == b.from })
            val sleeps = chapters.flatMap { it.episodes }.filter { it.kind == Kind.SLEEP }.sortedBy { it.from }
            assertTrue("$habit: no night twice", sleeps.zipWithNext().all { (a, b) -> a.to <= b.from })
            val nights = one.sleeps.filter { it.length > 3 * HOUR && it.from > one.start && it.to < one.end }
            val missed = nights.count { n -> sleeps.none { Span(it.from, it.to).shared(n) > n.length / 2 } }
            assertTrue("$habit: $missed of ${nights.size} nights missed", missed <= 3)
            val stays = chapters.flatMap { it.episodes }.filter { it.kind == Kind.STAY || it.kind == Kind.TRIP }.sortedBy { it.from }
            assertTrue("$habit: in one place at a time", stays.zipWithNext().all { (a, b) -> a.to <= b.from })
            println("$habit: ${chapters.size} chapters, ${days.size} days, $missed of ${nights.size} nights missed, ${chapters.sumOf { it.episodes.size }} episodes, ${chapters.sumOf { it.episodes.size } / days.size} a day")
        }
    }

    @Test
    fun placesKeepTheirNumbersAndTheirRoles() {
        for (habit in Invented.Habit.entries) {
            val one = Invented(404, 100, habit)
            val chapters = all(one, one)
            val atlas = Atlas(chapters.map(::Sighted))
            fun spot(site: Site) = one.stays.map { it.spot }.distinct().minBy { site.place.metresTo(Fix(0, it.latitude, it.longitude, 0.0)) }
            val names = atlas.sites.map { spot(it).name }
            println("$habit: ${atlas.sites.size} places for ${one.stays.map { it.spot }.distinct().size}: ${names.take(8)}")
            val often = one.stays.groupBy { it.spot.name }.filter { it.value.size > 4 }.keys
            for (name in often) assertEquals("$habit: $name has one number", 1, names.count { it == name })
            for (chapter in chapters.filter { it.to - it.from > 14 * DAY }) {
                val roles = chapter.roles.entries.associate { (place, role) -> role.first to atlas.site(chapter.number, place)?.let { id -> spot(atlas.sites[id - 1]).name } }
                println("   chapter ${chapter.number}: $roles")
                assertEquals("$habit", "home", roles[Role.HOME])
                if (habit == Invented.Habit.OFFICE || habit == Invented.Habit.SHIFTS) assertEquals("$habit", "work", roles[Role.WORK])
                if (habit == Invented.Habit.HOME) assertEquals("nobody goes to work who doesn't", null, roles[Role.WORK])
            }
        }
    }

    /** Today's chapter is written every night as far as it goes. In the end it is as if it had been written once. */
    @Test
    fun aChapterGrowsWithTheDays() {
        val one = Invented(405, 70)
        val number = Chronicle.number(one.start + 30 * DAY)
        fun until(now: Long) = object : Book {
            override fun read(stream: String, from: Long, to: Long) = one.read(stream, from, minOf(to, now)).filter { it.t0 <= now }
            override fun lives() = one.lives().filter { it.started < now }
        }
        val reach = Chronicle(one, one.start).reach(number)
        val half = reach.from + 25 * DAY
        val early = Chronicle(until(half), one.start).write(number, half)
        assertTrue("not settled, and it says so", !early.settled && early.to == half)
        assertTrue(early.episodes.isNotEmpty())
        val later = Chronicle(until(reach.to), one.start).write(number, reach.to)
        assertTrue(later.settled)
        assertEquals("what comes after its reach doesn't matter", told(later), told(Chronicle(one, one.start).write(number, one.end)))
        val nights = early.episodes.filter { it.kind == Kind.SLEEP && it.length > 3 * HOUR && it.to < half - 2 * DAY }
        assertTrue("a night stays what it was", nights.count { n -> later.episodes.any { it.kind == Kind.SLEEP && abs(it.from - n.from) < 40 * MIN && abs(it.to - n.to) < 40 * MIN } } >= nights.size - 1)
    }

    /** While a new chapter begins, the old one isn't settled yet. No hour may be in both of them, and no date twice. */
    @Test
    fun wherePartsAreStillOpenTheyFitTogetherToo() {
        for (habit in listOf(Invented.Habit.OFFICE, Invented.Habit.SHIFTS)) {
            val one = Invented(407, 70, habit)
            val next = Chronicle.number(one.start) + 1
            val border = Chronicle(one, one.start).reach(next).from + 14 * DAY
            for (hour in 0..60 step 5) {
                val now = border + hour * HOUR
                val book = object : Book {
                    override fun read(stream: String, from: Long, to: Long) = one.read(stream, from, minOf(to, now)).filter { it.t0 <= now }
                    override fun lives() = one.lives().filter { it.started < now }
                }
                val (a, b) = Chronicle(book, one.start).let { it.write(next - 1, now) to it.write(next, now) }
                assertEquals("$habit, $hour hours on", a.to, if (b.days.isEmpty()) now else b.from)
                val dates = (a.days + b.days).map { it.number }
                assertEquals("$habit, $hour hours on", dates.distinct(), dates)
                assertEquals("$habit, $hour hours on", now, maxOf(a.to, b.to))
            }
        }
    }
}
