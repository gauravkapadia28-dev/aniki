package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Chapter
import app.aniki.engine.Chronicle
import app.aniki.engine.Day
import app.aniki.engine.Figure
import app.aniki.engine.Invented
import app.aniki.engine.Planted
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Small
import app.aniki.engine.find.Check
import app.aniki.engine.find.Event
import app.aniki.engine.find.Findings
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Stand
import app.aniki.engine.find.Table
import app.aniki.engine.find.What
import app.aniki.engine.find.clean
import app.aniki.made.Both
import app.aniki.made.Made
import app.aniki.made.Review
import app.aniki.made.Reviews
import app.aniki.made.Scribe
import app.aniki.store.Ledger
import app.aniki.ui.LinkWords
import app.aniki.ui.ReviewStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR
private const val FIRST = 20_003L

/** S10, E22 and V7: the review every 28 days, on invented days. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReviewsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun ledger() = Ledger(context, "phone", "invented", "test", null)
    private fun stored(ledger: Ledger) = ledger.read(Reviews.STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE)

    @Test
    fun anInventedYearLeavesAReviewEveryFourWeeks() {
        val one = Invented(507, 365)
        val ledger = ledger()
        val both = Both(context, null)
        var now = one.start
        val scribe = Scribe(context, ledger, both) { now }
        val entries = Chronicle.READS.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry }.sortedBy { it.t1 }
        val lives = one.lives()
        var next = 0
        val began = HashMap<Long, Long>()
        while (now < one.end) {
            now = minOf(now + 28 * DAY, one.end)
            for (life in lives.filter { it.started <= now }) ledger.alive(began.getOrPut(life.started) { ledger.begin(life.started, "test") }, minOf(life.alive, now))
            var some = next
            while (some < entries.size && entries[some].t1 <= now) some++
            ledger.append(entries.subList(next, some))
            next = some
            assertTrue("${scribe.trouble}", scribe.write())
            assertTrue("${scribe.trouble}", scribe.find())
        }
        val reviews = Side.entries.associateWith { Reviews.all(ledger, it) }
        for ((side, some) in reviews) {
            assertTrue("$side ${some.size}", some.size in 11..13)
            assertEquals(some.map { it.date }.sortedDescending().distinct(), some.map { it.date })
            assertTrue(some.all { it.date % 28 == 0L && it.from == it.date - 27 && it.missed >= 0 && it.missed <= 28 * 24 })
        }
        assertTrue(reviews.getValue(Side.ALONE).all { it.brought.isEmpty() && it.guesses.isEmpty() })

        // A second night on the same date writes nothing, not even when it works everything out again.
        val before = stored(ledger).map { it.id }
        both.clear()
        assertTrue(scribe.write())
        assertTrue("${scribe.trouble}", scribe.find())
        now += HOUR
        assertTrue("${scribe.trouble}", scribe.find())
        assertEquals(before, stored(ledger).map { it.id })
    }

    /** The first [finished] positions of [raw], cleaned, and the day after them, which is still going on. */
    private fun table(raw: Map<String, DoubleArray>, finished: Int): Table {
        val some = raw.mapValues { (_, values) -> values.copyOf(finished) }
        val cleaned = some.mapValues { (_, values) ->
            val days = values.indices.filter { !values[it].isNaN() }.map { Triple(FIRST + it, values[it], "phone") }
            clean(days, FIRST, finished).values
        }
        fun open(m: Map<String, DoubleArray>) = m.mapValues { (_, v) -> v.copyOf(v.size + 1).also { it[v.size] = Double.NaN } }
        return Table(FIRST, FIRST + finished, open(some), open(cleaned), emptyMap(), emptyMap(), raw.keys.associateWith { it })
    }

    @Test
    fun aPlantedErrorIsTakenBackByTheNextReview() {
        val truth = Small.invented(5, 700)
        val wrong = truth.getValue("m5").copyOf()
        for (t in 60..220) wrong[t] = truth.getValue("m4")[t - 1]
        val ledger = ledger()
        val both = Both(context, null)
        fun night(raw: Map<String, DoubleArray>, position: Int) {
            val table = table(raw, position + 1)
            for (side in Side.entries) both.of(side).put(Findings.of(table, side, null, emptyList(), emptyList(), emptyList(), null), "$position")
            Reviews.write(ledger, both, Register.own, (FIRST + position + 2) * DAY)
        }
        night(truth + ("m5" to wrong), 213)
        night(truth, 241)
        for (side in Side.entries) {
            val (later, early) = Reviews.all(ledger, side)
            assertEquals(listOf(FIRST + 241, FIRST + 213), listOf(later.date, early.date))
            assertTrue("m4>m5>1" in early.standing.map { it.id })
            assertTrue(early.back.isEmpty())
            assertTrue("m4>m5>1" in later.back.map { it.id })
            assertTrue("m4>m5>1" !in later.standing.map { it.id })
            assertTrue("m0>m1>1" in later.found.map { it.id })
        }
    }

    private fun link(x: String, state: Stand, held: Boolean = false, vararg moves: Pair<Long, Stand>) =
        FoundLink(x, "b", 1, -1, Origin.SEARCH, false, held, null, state, 0.5, 0.47, 90, moves.toList(), null, null, null, emptyList())

    @Test
    fun eachFieldHoldsWhatItSays() {
        val date = 20_216L
        val from = date - 27
        val links = listOf(
            link("new", Stand.STANDS, moves = arrayOf(from to Stand.STANDS)),
            link("old", Stand.STANDS, moves = arrayOf(from - 1 to Stand.STANDS)),
            link("late", Stand.STANDS, moves = arrayOf(date + 1 to Stand.STANDS)),
            link("hidden", Stand.STANDS, true, date to Stand.STANDS),
            link("gone", Stand.FADED, moves = arrayOf(from - 90 to Stand.STANDS, date to Stand.FADED)),
            link("long", Stand.FADED, moves = arrayOf(from - 90 to Stand.STANDS, from - 30 to Stand.FADED)),
            link("unsure", Stand.TRIAL),
            // Something beside it speaks against it since a week.
            link("limited", Stand.TRIAL, moves = arrayOf(from - 90 to Stand.STANDS, date - 7 to Stand.TRIAL)),
            link("free", Stand.STANDS, moves = arrayOf(from - 90 to Stand.STANDS, from - 30 to Stand.TRIAL, date - 7 to Stand.STANDS)),
        )
        val trip = Event(What.TRIP, date - 10, date - 6, emptyList(), emptyMap())
        val home = Event(What.HOME, date - 200, date - 199, emptyList(), emptyMap())
        val found = Found(date - 300, date + 2, links, listOf(home, trip), Check(2900L, 2, null), 0)
        val alone = Found(date - 300, date + 2, listOf(links[1]), emptyList(), null, 0)
        fun stood(vararg x: String) = x.map { Review.Standing("$it>b>1", -1, 0.97) }
        val before = Review(
            Side.WITH, date - 28, date - 55, stood("old", "hidden", "gone", "long", "unsure", "limited", "absent"), emptyList(), emptyList(), emptyList(),
            listOf(Review.Happened(What.HOME, date - 200, date - 199)), 0.0, null, emptyList(), emptyList(),
        )
        val review = Reviews.of(Side.WITH, date, found, alone, listOf(before), 2.5, listOf(Review.Guessing("told_mood", 7, 10, "steps", 1)))
        fun ids(some: List<Review.Named>) = some.map { it.id.substringBefore('>') }

        assertEquals(listOf(from, 2.5, 2), listOf(review.from, review.missed, review.check))
        assertEquals(listOf("new>b>1", "old>b>1", "late>b>1", "free>b>1"), review.standing.map { it.id })
        assertEquals(0.97, review.standing[0].sure, 1e-9)
        assertEquals(listOf("new", "free"), ids(review.found))
        assertEquals(listOf("gone"), ids(review.faded))
        // "gone" faded since and "hidden" is only held back. "long" had faded before, so what stood then didn't come out again.
        assertEquals(listOf("long", "unsure", "limited", "absent"), ids(review.back))
        assertEquals(listOf(What.TRIP to date - 10), review.events.map { it.kind to it.lastBefore })
        assertEquals(listOf("new>b>1", "late>b>1", "free>b>1"), review.brought)
        assertEquals(review.json(), Review.read(review.json()).json())

        val single = Reviews.of(Side.ALONE, date, found, null, emptyList(), 0.0, review.guesses)
        assertTrue(single.back.isEmpty() && single.brought.isEmpty() && single.guesses.isEmpty())
        assertEquals(2, single.events.size)
        assertTrue("brought" !in single.json() && "guesses" !in single.json())
        assertEquals(single.json(), Review.read(single.json()).json())
        assertNull(Review.read(Reviews.of(Side.ALONE, date, alone, null, emptyList(), 0.0, emptyList()).json()).check)

        val ledger = ledger()
        fun entry(key: String, body: String) = Entry.packed(Reviews.STREAM, date * DAY, date * DAY, 0, 1, body, key)
        ledger.append(listOf(entry("WITH@1", before.json()), entry("WITH@2", "not json"), entry("WITH@3", Json.obj("side" to "WITH")), entry("WITH@4", review.json()), entry("ALONE@1", single.json())))
        assertEquals(listOf(date, date - 28), Reviews.all(ledger, Side.WITH).map { it.date })
        assertEquals(listOf(date), Reviews.all(ledger, Side.ALONE).map { it.date })
    }

    /** Puts days into a version as if the chapters had been written, [values] giving the figures of each measure by position. */
    private fun Made.days(values: Map<String, DoubleArray>) {
        val size = values.values.first().size
        val figures = values.flatMap { (id, some) ->
            val way = Register.own.measure(id)!!.ways.first().id
            some.indices.filter { !some[it].isNaN() }.map { Figure(id, FIRST + it, some[it], way, 1.0, emptyMap()) }
        }
        val days = List(size) { Day(FIRST + it, (FIRST + it) * DAY, (FIRST + it + 1) * DAY, true) }
        put(Chapter(1, FIRST * DAY, (FIRST + size) * DAY, false, days = days, zones = mapOf(0L to 0), figures = figures), 0, Register.own.print)
    }

    @Test
    fun whatWasNotRecordedIsCounted() {
        val ledger = ledger()
        val both = Both(context, null)
        val from = (FIRST + 186) * DAY
        ledger.alive(ledger.begin(FIRST * DAY, "test"), from + 2 * DAY)
        ledger.alive(ledger.begin(from + 2 * DAY + 10 * HOUR, "test"), (FIRST + 215) * DAY)
        both.with.put(Found(FIRST, FIRST + 213, emptyList(), emptyList(), null, 0), "one")
        Reviews.write(ledger, both, Register.own, (FIRST + 215) * DAY)
        assertEquals(10.0, Reviews.all(ledger, Side.WITH).single().missed, 1e-9)
        assertTrue("the version alone has found nothing yet", Reviews.all(ledger, Side.ALONE).isEmpty())
    }

    /** V7: invented entries, of which one follows the steps of the day before and one follows nothing. */
    @Test
    fun entriesThatFollowARuleAreGuessedBetterThanChance() {
        val invented = Planted(11, 400)
        val steps = invented.noise()
        val values = mapOf(
            "steps" to steps,
            "sleep_hours" to invented.noise(),
            "told_mood" to invented.after(steps, invented.noise(), 1, 1.0),
            "told_energy" to invented.noise(),
            // Too few days to say anything.
            "told_racing" to invented.noise().also { it.fill(Double.NaN, 27) },
        )
        val ledger = ledger()
        val both = Both(context, null)
        both.with.days(values)
        both.with.put(Found(FIRST, FIRST + 398, emptyList(), emptyList(), null, 0), "one")
        Reviews.write(ledger, both, Register.own, (FIRST + 400) * DAY)
        val guesses = Reviews.all(ledger, Side.WITH).single().guesses.associateBy { it.id }
        assertEquals(setOf("told_energy", "told_mood"), guesses.keys)
        val mood = guesses.getValue("told_mood")
        assertEquals("steps" to 1, mood.by to mood.lag)
        assertTrue(mood.right.toDouble() / mood.judged > 0.6)
        val energy = guesses.getValue("told_energy")
        assertTrue(energy.right.toDouble() / energy.judged in 0.4..0.6)
    }

    /** E9: what stands is tried without each source. A night that is cut short writes nothing, and the next one all of it. */
    @Test
    fun aReviewSaysWhatEachSourceIsWorth() {
        val raw = Small.person(3, 0.5, 400)
        val values = mapOf("steps" to raw.getValue("m00"), "sleep_hours" to raw.getValue("m01"))
        val ledger = ledger()
        val both = Both(context, null)
        both.with.days(values)
        val way = Register.own.measure("steps")!!.ways.first().id
        val known = both.known(Side.WITH)
        assertTrue("before it was worked out, no source is asked about", known.sources.isEmpty())
        both.with.lessen(1, emptyMap())
        val (gone, same) = known.sources
        both.with.lessen(1, mapOf(gone to values.getValue("steps").indices.map { Figure("steps", FIRST + it, null, null, 0.0, emptyMap()) }, same to known.figures("steps").take(1).map { Figure("steps", it.day, it.value, way, 1.0, emptyMap()) }))
        val link = FoundLink("steps", "sleep_hours", 1, 1, Origin.SEARCH, false, false, FIRST + 60, Stand.STANDS, 0.1, 0.89, 300, listOf(FIRST + 120 to Stand.STANDS), null, null, null, emptyList())
        both.with.put(Found(FIRST, FIRST + 398, listOf(link), emptyList(), null, 1), "one")
        val now = (FIRST + 400) * DAY
        var asked = 0
        try {
            Reviews.write(ledger, both, Register.own, now) { if (++asked == 3) throw IllegalStateException("time is up") }
            assertTrue("it went on", false)
        } catch (e: IllegalStateException) {
            assertTrue("nothing is written by halves", stored(ledger).isEmpty())
        }
        Reviews.write(ledger, both, Register.own, now)
        val told = Reviews.all(ledger, Side.WITH).single().without.single()
        assertEquals(link.id to gone, told.id to told.source)
        assertTrue(told.whole >= 0.95 && told.less < 0.5)
    }

    @Test
    fun anErasedReviewStaysAwayAndAForecastDoesNot() {
        val ledger = ledger()
        val both = Both(context, null)
        for (side in Side.entries) both.of(side).put(Found(FIRST, FIRST + 213, emptyList(), emptyList(), null, 0), "one")
        val now = (FIRST + 215) * DAY
        val forecast = Entry.packed("made.forecast", now, now, 0, 1, Json.obj("view" to "day"), "with/day/1")
        assertEquals(1, ledger.append(listOf(forecast)))
        Reviews.write(ledger, both, Register.own, now)
        val written = stored(ledger)
        assertEquals(listOf("ALONE@${FIRST + 213}", "WITH@${FIRST + 213}"), written.map { it.entry.key })

        ledger.erase((written.map { it.id } + ledger.numbers("made.forecast")).toSet(), emptyList(), emptyList(), now, 0)
        Reviews.write(ledger, both, Register.own, now)
        assertTrue(stored(ledger).isEmpty())
        assertEquals(0, ledger.append(written.map { it.entry }))
        assertEquals("a forecast may be worked out anew", 1, ledger.append(listOf(forecast)))

        // The next one is written as ever.
        for (side in Side.entries) both.of(side).put(Found(FIRST, FIRST + 241, emptyList(), emptyList(), null, 0), "two")
        Reviews.write(ledger, both, Register.own, now + 28 * DAY)
        assertEquals(2, stored(ledger).size)
    }

    /** V7: the review of the version alone is stored, and no page shows it. */
    @Test
    fun noPageShowsTheReviewOfTheVersionAlone() {
        val ledger = ledger()
        fun put(side: Side, date: Long, missed: Double) = Review(side, date, date - 27, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), missed, null, emptyList(), emptyList()).let {
            ledger.append(listOf(Entry.packed(Reviews.STREAM, date * DAY, date * DAY, 0, 1, it.json(), "$side@$date")))
        }
        put(Side.WITH, FIRST + 84, 2.0)
        put(Side.ALONE, FIRST + 84, 5.0)
        put(Side.ALONE, FIRST + 112, 5.0)
        val words = LinkWords(Register.own, { "day $it" }) { x, _ -> "$x" }
        fun page(date: Long) = ReviewStory.on(ledger, date, Register.own.measures, words)
        assertEquals("2 h of these four weeks were not recorded.", page(FIRST + 84)!!.missed)
        assertNull(page(FIRST + 112))
        assertEquals("both are kept", 3, stored(ledger).size)
    }
}
