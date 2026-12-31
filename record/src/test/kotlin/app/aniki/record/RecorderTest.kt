package app.aniki.record

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Coverage
import app.aniki.core.Door
import app.aniki.core.Entry
import app.aniki.core.Pace
import app.aniki.store.Ledger
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager
import org.robolectric.shadows.ShadowPowerManager
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecorderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val minute = 60_000L
    private val hour = 60 * minute
    private val gigabyte = 1_000_000_000L

    private class Hands(var wall: Long, var since: Long) : Time {
        var count: String? = null
        override fun starts(context: Context) = count
        override fun now() = wall
        override fun up() = since
        fun move(ms: Long) {
            wall += ms
            since += ms
        }
    }

    private class Wish : Need {
        var granted = true
        override val id = "wish"
        override val title = "Something"
        override val why = "Because"
        override val permissions = emptyList<String>()
        override fun met(context: Context) = granted
        override fun page(context: Context) = Intent()
    }

    /** A source that writes one line on every visit and can be told to break. */
    private class Clerk(
        id: String,
        override val needs: List<Need> = emptyList(),
        override val large: Boolean = false,
        way: Way = Way.ARRIVES,
        override val heavy: Boolean = false,
        override val dear: Boolean = false,
        override val watched: Long? = null,
    ) : Source(id, id, "", Group.DEVICE, way) {
        private val door = Door("door of $id", id, "A door", brings = listOf("recorder.note"))
        override val doors = listOf(door)
        override var parts: List<Part> = emptyList()
        var broken = false
        var absent: String? = null
        var starts = 0
        var stops = 0
        var offs = 0
        val spared = ArrayList<Boolean>()

        override fun paced(r: Recording) {
            spared += r.spares(this)
        }

        override fun missing(context: Context) = absent

        override fun start(r: Recording) {
            starts++
            check(!broken) { "it broke" }
        }

        override fun stop(r: Recording) {
            stops++
        }

        override fun off(r: Recording) {
            offs++
        }

        override fun visit(r: Recording) {
            check(!broken) { "it broke" }
            r.saw(door, 3)
            r.event(door, "recorder.note", "from" to id)
        }
    }

    private val time = Hands(1_797_922_800_000L, 10 * hour)
    private val ledger = Ledger(context, "phone", "Test phone", "0.1", name = "recorder.db") { time.wall }
    private var free = 50 * gigabyte
    private var battery = Power(80.0, charging = false, saver = false)
    private val switches = HashMap<String, Boolean>()

    private fun recorder(vararg sources: Source) =
        Recorder(context, ledger, sources.asList(), "0.1", { switches[it] ?: true }, time, { free }, { battery })

    private fun Recorder.settle() = also { shadowOf(it.handler.looper).idle() }
    private fun Recorder.round() = also { visit() }.settle()
    private fun Recorder.states() = state.value.sources.associate { it.source.id to it.state }
    private fun lines(from: String) = ledger.read("recorder.note", 0, Long.MAX_VALUE / 2).count { """"from":"$from"""" in Entry.text(it.entry.enc, it.entry.body) }

    @Before
    fun screenOff() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        shadowOf(context.getSystemService(PowerManager::class.java)).turnScreenOn(false)
    }

    @After
    fun close() = ledger.close()

    /** What is only read on a round is read at once while somebody looks, but not more often than it needs, and never while the screen is off. */
    @Test
    fun whileSomebodyLooksItReadsMoreOften() {
        val list = Clerk("list", way = Way.KEPT, watched = minute)
        val other = Clerk("other", way = Way.KEPT)
        val long = Clerk("long", way = Way.KEPT, heavy = true, watched = minute)
        val r = recorder(list, other, long)
        r.start("test")
        r.settle()
        r.round()
        val before = lines("list") to lines("other")
        fun look(ms: Long) = time.move(ms).also { r.look() }.also { r.settle() }
        look(2 * minute)
        assertEquals("nobody can look at a dark screen", before, lines("list") to lines("other"))
        shadowOf(context.getSystemService(PowerManager::class.java)).turnScreenOn(true)
        look(0)
        for (i in 1..11) look(5_000)
        assertEquals("one look a minute", before.first + 1 to before.second, lines("list") to lines("other"))
        look(10_000)
        assertEquals(before.first + 2 to before.second, lines("list") to lines("other"))
        assertEquals("the first long read waits for the charger", 0, lines("long"))
    }

    @Test
    fun aSourceThatBreaksIsTriedAgainLessAndLessOften() {
        val good = Clerk("good")
        val bad = Clerk("bad").apply { broken = true }
        val r = recorder(bad, good)
        r.start("test")
        r.settle()
        assertEquals(mapOf("bad" to State.FAILING, "good" to State.WORKING), r.states())
        assertEquals("IllegalStateException: it broke", r.state.value.sources[0].detail)
        assertEquals(1, bad.starts)

        // 15 minutes, then 30, then 60, and never more than six hours apart.
        val tries = ArrayList<Long>()
        var before = bad.starts
        val began = time.wall
        repeat(4 * 30) {
            time.move(15 * minute)
            r.round()
            if (bad.starts > before) tries += (time.wall - began) / minute
            before = bad.starts
        }
        assertEquals(listOf(15L, 45L, 105L, 225L, 465L, 825L, 1185L, 1545L), tries)
        assertEquals("the other one never noticed", 121, lines("good"))
        assertEquals(1, good.starts)

        bad.broken = false
        r.review()
        r.settle()
        assertEquals("a look at the switches tries at once", State.WORKING, r.states()["bad"])
        assertEquals(State.WORKING, r.round().states()["bad"])
        assertEquals(1, lines("bad"))
    }

    @Test
    fun withdrawingOnePermissionStopsOneSource() {
        val wish = Wish()
        val needy = Clerk("needy", listOf(wish))
        val other = Clerk("other")
        val r = recorder(needy, other)
        r.start("test")
        r.settle()
        assertEquals(State.WORKING, r.states()["needy"])
        wish.granted = false
        time.move(15 * minute)
        r.round()
        assertEquals(State.WAITING, r.states()["needy"])
        assertEquals("wish", r.state.value.sources[0].need?.id)
        assertEquals(1, needy.stops)
        assertEquals(1, lines("needy"))
        assertEquals(2, lines("other"))
        wish.granted = true
        r.review()
        r.settle()
        assertEquals(State.WORKING, r.states()["needy"])
    }

    @Test
    fun aSourceThatBeginsLateKeepsItsPlace() {
        val wish = Wish().apply { granted = false }
        val r = recorder(Clerk("first", listOf(wish)), Clerk("second"))
        r.start("test")
        r.settle()
        wish.granted = true
        r.review()
        r.settle()
        time.move(15 * minute)
        r.round()
        val order = ledger.read("recorder.note", time.wall, Long.MAX_VALUE / 2).map { Entry.text(it.entry.enc, it.entry.body) }
        assertEquals("the second takes along what the first has found", listOf("""{"from":"first"}""", """{"from":"second"}"""), order)
    }

    @Test
    fun whatIsMissingOrSwitchedOffIsLeftOut() {
        val absent = Clerk("absent").apply { absent = "Not here" }
        val off = Clerk("off")
        switches["off"] = false
        val r = recorder(absent, off, Clerk("other"))
        r.start("test")
        r.settle()
        assertEquals(mapOf("absent" to State.MISSING, "off" to State.OFF, "other" to State.WORKING), r.states())
        assertEquals("Not here", r.state.value.sources[0].detail)
        assertEquals(0, absent.starts + off.starts)
        switches["off"] = true
        r.review()
        r.settle()
        assertEquals(1, off.starts)
    }

    @Test
    fun aLongSilenceIsAGapEvenWhenNothingWasEnded() {
        val r = recorder(Clerk("one"))
        r.start("test")
        r.settle()
        repeat(4) {
            time.move(15 * minute)
            r.round()
        }
        time.move(hour)
        r.round()
        assertEquals("rounds an hour apart are no gap: the phone was at rest", 1, ledger.lives("phone").size)
        time.move(3 * hour)
        r.round()
        val lives = ledger.lives("phone")
        assertEquals(2, lives.size)
        assertEquals("held back by the device", lives[0].ended)
        assertEquals("went on", lives[1].reason)
        val coverage = Coverage.of(lives, lives[0].started, time.wall)
        assertEquals(0.4, coverage.share, 0.001)
        assertEquals(3 * hour, coverage.longest!!.length)
        assertEquals("held back by the device", coverage.longest!!.why)
        assertEquals(time.wall, r.state.value.since)
    }

    @Test
    fun aMovedClockClaimsNoTimeThatNeverWas() {
        val bad = Clerk("bad").apply { broken = true }
        val r = recorder(Clerk("one"), bad)
        r.start("test")
        r.settle()
        repeat(4) {
            time.move(15 * minute)
            r.round()
        }
        // The phone had the wrong date, and learns the right one between two rounds.
        time.wall += 1_000 * hour
        time.move(10 * minute)
        r.round()
        val lives = ledger.lives("phone")
        assertEquals(listOf("the clock was moved", null), lives.map { it.ended })
        assertEquals("up to the moment it was moved", 70 * minute, lives[0].alive - lives[0].started)
        assertEquals(lives[1].started, r.state.value.since)
        val c = Coverage.of(lives, lives[0].started, time.wall)
        assertEquals(70 * minute, c.covered)
        assertEquals(1_000 * hour, c.gaps.single().length)

        // Back again by a year. What broke is still tried again when its time has come, not a year later.
        time.wall -= 8_760 * hour
        val before = bad.starts
        repeat(24) {
            time.move(15 * minute)
            r.round()
        }
        assertEquals(3, ledger.lives("phone").size)
        assertTrue("${bad.starts - before} tries", bad.starts > before)
        assertEquals("an ordinary correction changes nothing", 3, r.also { time.wall += 2_000 }.round().let { ledger.lives("phone").size })
        assertTrue("no hour is counted that never was", ledger.read(CostBook.STREAM, 0, Long.MAX_VALUE / 2).all { it.entry.t1 - it.entry.t0 <= 75 * minute })
    }

    @Test
    fun theNextRunSaysHowTheLastOneEnded() {
        val first = recorder(Clerk("one"))
        first.start("test")
        first.settle()
        // The device goes dark and comes back an hour later, up for two minutes.
        time.wall += hour
        time.since = 2 * minute
        val second = recorder(Clerk("one"))
        second.start("the device restarted")
        second.settle()
        val lives = ledger.lives("phone")
        assertEquals("the device restarted", lives[0].ended)
        assertNull(lives[1].ended)
        second.stop("paused")
        second.settle()
        assertEquals("paused", ledger.lives("phone")[1].ended)
        assertFalse(second.state.value.recording)
        assertEquals(State.IDLE, second.states()["one"])
    }

    @Test
    fun androidKnowsWhenItEndedTheLastRun() {
        val first = recorder(Clerk("one"))
        first.start("test")
        first.settle()
        time.move(40 * minute)
        val exit = ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder().setTimestamp(time.wall).setReason(ApplicationExitInfo.REASON_LOW_MEMORY).build()
        shadowOf(context.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(exit)
        time.move(5 * minute)
        recorder(Clerk("one")).also { it.start("brought back by Android") }.settle()
        val lives = ledger.lives("phone")
        assertEquals("the last sign-in alone would have left this open", 40 * minute, lives[0].alive - lives[0].started)
        assertEquals("stopped by Android: low memory", lives[0].ended)
        assertEquals(5 * minute, Coverage.of(lives, lives[0].started, time.wall).longest!!.length)
    }

    @Test
    fun aRestartIsKnownEvenWhenTheClockWentBack() {
        time.count = "7"
        val first = recorder(Clerk("one"))
        first.start("test")
        first.settle()
        time.move(15 * minute)
        first.round()
        // The battery ran flat, and the clock starts again from an older date.
        time.count = "8"
        time.wall -= 500 * hour
        time.since = minute
        recorder(Clerk("one")).also { it.start("the device restarted") }.settle()
        assertEquals("the device restarted", ledger.life(1)!!.ended)
        // The same start of the device, but a new run: this time it wasn't a restart.
        time.move(15 * minute)
        recorder(Clerk("one")).also { it.start("brought back by Android") }.settle()
        assertEquals("unknown", ledger.life(2)!!.ended)
    }

    @Test
    fun aFullPhonePausesTheLargeStreamsOnly() {
        val large = Clerk("large", large = true)
        val small = Clerk("small")
        val r = recorder(large, small)
        r.start("test")
        r.settle()
        assertEquals(emptyList<String>(), r.state.value.troubles)
        free = 1_500_000_000L
        r.round()
        assertEquals(State.WORKING, r.states()["large"])
        assertTrue(r.state.value.troubles.single().contains("1500 MB left"))
        free = 400_000_000L
        r.round()
        assertEquals(State.IDLE, r.states()["large"])
        assertEquals(State.WORKING, r.states()["small"])
        assertEquals(1, large.stops)
        free = 50 * gigabyte
        r.round()
        assertEquals(State.WORKING, r.states()["large"])
        assertEquals(emptyList<String>(), r.state.value.troubles)
    }

    @Test
    fun withoutAnyRoomItWaitsAndDoesNotCrash() {
        ledger.writableDatabase.execSQL("CREATE TRIGGER no_room BEFORE INSERT ON life BEGIN SELECT RAISE(ABORT, 'the disk is full'); END")
        val r = recorder(Clerk("one"))
        r.start("test")
        r.round()
        assertFalse(r.state.value.recording)
        assertTrue(r.state.value.troubles.single().contains("the disk is full"))
        ledger.writableDatabase.execSQL("DROP TRIGGER no_room")
        r.round()
        assertTrue(r.state.value.recording)
        assertEquals(emptyList<String>(), r.state.value.troubles)
        assertEquals(1, lines("one"))
        assertEquals(listOf("test"), ledger.lives("phone").map { it.reason })
    }

    @Test
    fun pausedWhileItHadNoRoomItStaysPaused() {
        ledger.writableDatabase.execSQL("CREATE TRIGGER no_room BEFORE INSERT ON life BEGIN SELECT RAISE(ABORT, 'the disk is full'); END")
        val r = recorder(Clerk("one"))
        r.start("test")
        r.stop("paused")
        r.settle()
        ledger.writableDatabase.execSQL("DROP TRIGGER no_room")
        r.round()
        assertFalse(r.state.value.recording)
    }

    @Test
    fun aRoundThatFailsAtTheEndIsNotedAndTheRestIsKept() {
        val r = Recorder(context, ledger, listOf(Clerk("one")), "0.1", time = time, free = { free }, power = { battery }, afterRounds = { error("the folder is gone") })
        r.start("test")
        r.settle()
        assertEquals(1, lines("one"))
        r.round()
        val notes = ledger.read("recorder.note", 0, Long.MAX_VALUE / 2).map { Entry.text(it.entry.enc, it.entry.body) }
        assertTrue(notes.any { "the folder is gone" in it })
    }

    @Test
    fun whatIsKeptAnywayIsReadAFewTimesADay() {
        val log = Clerk("log", way = Way.KEPT)
        val ear = Clerk("ear")
        val r = recorder(log, ear)
        r.start("test")
        r.settle()
        repeat(24) {
            time.move(hour)
            r.round()
        }
        assertEquals(25, lines("ear"))
        assertEquals(5, lines("log"))
        r.also { it.visit(asked = true) }.settle()
        assertEquals("the owner asked for it", 6, lines("log"))
        battery = Power(60.0, charging = true, saver = false)
        repeat(3) {
            time.move(hour)
            r.round()
        }
        assertEquals("on the charger it keeps up", 9, lines("log"))
    }

    @Test
    fun someLooksLieApartOnTheChargerToo() {
        class Weekly : Source("weekly", "Weekly", "", Group.DEVICE, Way.KEPT) {
            var visits = 0
            private val door = Door("the door", id, "A door", brings = emptyList(), looked = true)
            override val doors = listOf(door)
            override val every get() = 7 * 24 * hour
            override val apart get() = every
            override fun visit(r: Recording) = r.look(door) {
                visits++
                Unit
            }
        }
        battery = Power(60.0, charging = true, saver = false)
        val first = Weekly()
        val r = recorder(first)
        r.start("test")
        r.settle()
        repeat(48) {
            time.move(hour)
            r.round()
        }
        assertEquals(1, first.visits)
        r.stop("test")
        r.settle()
        val second = Weekly()
        val again = recorder(second)
        again.start("test")
        again.settle()
        assertEquals("a new start of the recorder doesn't forget it", 0, second.visits)
        again.also { it.visit(asked = true) }.settle()
        assertEquals("the owner may ask at any time", 1, second.visits)
        time.move(7 * 24 * hour)
        again.round()
        assertEquals(2, second.visits)
    }

    @Test
    fun aPhoneThatHasJustStartedIsLeftToItself() {
        val log = Clerk("log", way = Way.KEPT)
        val ear = Clerk("ear")
        time.since = minute
        val r = recorder(log, ear)
        r.start("test")
        r.settle()
        assertEquals(listOf(0, 1), listOf("log", "ear").map(::lines))
        time.move(15 * minute)
        r.round()
        assertEquals(listOf(1, 2), listOf("log", "ear").map(::lines))
    }

    @Test
    fun longWorkWaitsForAChargerAndACoolBattery() {
        val work = Clerk("work", way = Way.KEPT, heavy = true)
        val r = recorder(work)
        r.start("test")
        r.settle()
        assertEquals(State.WORKING, r.states()["work"])
        battery = Power(60.0, charging = true, saver = false, heat = 41.0)
        time.move(hour)
        r.round()
        assertEquals(0, lines("work"))
        battery = Power(60.0, charging = true, saver = false, heat = 33.0)
        time.move(15 * minute)
        r.round()
        assertEquals(1, lines("work"))
    }

    @Test
    fun aLowBatterySlowsItDownAndTheLedgerSaysSo() {
        val asked = Clerk("asked", way = Way.ASKED)
        val kept = Clerk("kept", way = Way.KEPT)
        val ear = Clerk("ear")
        val r = recorder(asked, kept, ear)
        r.start("test")
        r.settle()
        fun at(level: Double, saver: Boolean = false, charging: Boolean = false) {
            battery = Power(level, charging, saver)
            time.move(6 * hour)
            r.round()
        }
        at(50.0, saver = true)
        assertEquals(listOf(true), asked.spared)
        assertEquals(Pace.SPARING, r.state.value.pace)
        at(8.0)
        assertEquals("almost empty: only what arrives by itself", listOf(2, 2, 3), listOf("asked", "kept", "ear").map(::lines))
        at(9.0, charging = true)
        assertEquals(listOf(true, true, false), asked.spared)
        assertEquals(listOf(3, 3, 4), listOf("asked", "kept", "ear").map(::lines))
        val paces = ledger.read("recorder.pace", 0, Long.MAX_VALUE / 2).map { JSONObject(Entry.text(it.entry.enc, it.entry.body)).getString("pace") }
        assertEquals(listOf("sparing", "bare", "full"), paces)
    }

    @Test
    fun aSourceThatTookTooMuchIsHeldBackForAWhile() {
        val dear = Clerk("dear", dear = true)
        val other = Clerk("other", dear = true)
        val day = 24 * hour
        fun cost(back: Int) = Entry.packed(
            CostBook.STREAM, time.wall - back * day - 20 * hour, time.wall - back * day, 0, 1,
            """{"capacity_mAh":4000,"mAh":{"dear":90,"other":4,"rounds":10}}""",
        )
        time.wall = 1_797_897_600_000L // midnight UTC, so that each entry lies within one day
        ledger.append(listOf(cost(2), cost(1)))
        val r = recorder(dear, other)
        r.start("test")
        r.settle()
        val today = CostBook.day(time.wall)
        assertEquals(mapOf("dear" to today + 2), r.state.value.held)
        assertTrue(r.spares(dear))
        assertFalse(r.spares(other))
        time.move(2 * day)
        r.round()
        assertEquals("then it gets another try", emptyMap<String, Long>(), r.state.value.held)
        assertFalse(r.spares(dear))
    }

    @Test
    fun itCountsWhatItCosts() {
        val r = recorder(Clerk("one"))
        r.start("test")
        r.settle()
        repeat(3) {
            time.move(hour)
            r.round()
        }
        val days = CostBook.days(ledger, time.wall)
        assertEquals(3.0, days.sumOf { it.hours }, 0.01)
        assertTrue("the rounds themselves are counted: ${days.map { it.bySource }}", days.sumOf { it.bySource[CostBook.ROUNDS] ?: 0.0 } > 0)
        assertTrue(days.all { it.total < 0.1 })
    }

    @Test
    fun aSourceThatIsDoneEarlyLetsThePhoneSleep() {
        val one = Clerk("one")
        val r = recorder(one)
        r.start("test")
        r.settle()
        val before = r.taken(one).awakeMs
        val sleep = r.awake(one, minute)
        r.settle()
        assertEquals(minute, r.taken(one).awakeMs - before)
        time.move(2_000)
        repeat(2) { sleep() }
        r.settle()
        assertEquals("two seconds, and saying it twice changes nothing", 2_000, r.taken(one).awakeMs - before)
    }

    @Test
    fun whatArrivesIsLoggedByTheHourAndEveryEntryKnowsItsLine() {
        val r = recorder(Clerk("ear"), Clerk("other"))
        r.start("test")
        r.settle()
        val began = time.wall
        repeat(10) {
            time.move(15 * minute)
            r.round()
        }
        val log = ledger.reads("ear")
        assertEquals("eleven visits in two hours and a half", 3, log.size)
        assertTrue(log.all { it.to - it.from < hour })
        assertEquals(began, log.last().from)
        assertEquals(time.wall, log.first().to)
        assertEquals(33, log.sumOf { it.seen })
        assertEquals("what was looked at, and what was kept of it", 11, log.sumOf { it.kept })
        val brought = log.flatMap { ledger.brought(it) }
        assertEquals(11, brought.size)
        assertTrue(brought.all { """"from":"ear"""" in Entry.text(it.entry.enc, it.entry.body) })
        assertEquals("door of ear", ledger.look(ledger.record(brought[0].id)!!.read!!)!!.door)
        assertNull("the recorder's own words came through no door", ledger.newest("recorder.start")!!.read)
        r.stop("paused")
        r.settle()
        val lines = ledger.reads().size
        time.move(5 * minute)
        r.start("test")
        r.settle()
        assertEquals("after a pause each door has a line of its own again", lines + 2, ledger.reads().size)
    }

    @Test
    fun aLookIsLoggedWhateverComesOfIt() {
        val r = recorder()
        val door = Door("shelf", "books", "A shelf", rights = listOf("the key", "READ_CALENDAR"), brings = emptyList(), looked = true)
        val t = time.wall
        val entry = { n: Int -> Entry("phone.calls", t, t, 0, 1, 0, """{"n":$n}""".toByteArray(), "$n") }
        val new = r.look(door, "the first row") { look ->
            look.saw(3)
            look.keep(listOf(entry(1), entry(2)), "books", "2") + look.keep(listOf(entry(2), entry(3)), "books", "3")
        }
        assertEquals("one was there before", 3, new)
        r.look(door) { }
        val broken = runCatching { r.look<Unit>(door, "the last row") { throw SecurityException("the shelf is locked") } }
        assertTrue(broken.isFailure)
        val (last, empty, first) = ledger.reads("books")
        assertEquals(listOf("the first row", 3L, 3L, null), listOf(first.about, first.seen, first.kept, first.trouble))
        assertEquals("only rights that it has, and those without a name", "the key", first.rights)
        assertEquals(listOf(0L, 0L, null), listOf(empty.seen, empty.kept, empty.about))
        assertEquals("the shelf is locked", last.trouble)
        assertEquals(3, ledger.brought(first).size)
        assertEquals("3", ledger.mark("books"))
    }

    @Test
    fun aSourceThatIsOffIsNotRead() {
        val ear = Clerk("ear")
        val r = recorder(ear, Clerk("other"))
        r.start("test")
        r.settle()
        switches["ear"] = false
        r.review()
        r.settle()
        val before = ledger.reads("ear").sumOf { it.seen }
        repeat(8) {
            time.move(15 * minute)
            r.round()
        }
        assertEquals(before, ledger.reads("ear").sumOf { it.seen })
        assertEquals(9 * 3, ledger.reads("other").sumOf { it.seen })
        r.stop("paused")
        r.settle()
        r.round()
        assertEquals("paused, nothing is", 9 * 3, ledger.reads("other").sumOf { it.seen })
    }

    /** Somebody else may be listening for a source. That one has to stop as well, but not when only the recorder is down. */
    @Test
    fun aSourceIsToldWhenItsOwnerSwitchesItOff() {
        val ear = Clerk("ear")
        val eye = Clerk("eye")
        switches["ear"] = false
        val r = recorder(ear, eye)
        r.start("test")
        r.settle()
        r.round()
        assertEquals("off from the start, and told once", 1 to 0, ear.offs to eye.offs)
        r.stop("the service was ended", goesOn = true)
        r.settle()
        assertEquals("the recorder is down for a moment", 1 to 0, ear.offs to eye.offs)
        assertEquals(1, eye.stops)
        r.start("test")
        r.settle()
        switches["ear"] = true
        r.review()
        r.settle()
        switches["ear"] = false
        r.review()
        r.settle()
        r.round()
        assertEquals("switched off again", 3 to 0, ear.offs to eye.offs)
        r.stop("paused")
        r.settle()
        assertEquals("a pause is for all, and the one that knows isn't told again", 3 to 1, ear.offs to eye.offs)
    }

    @Test
    fun theLedgerSaysHowMuchIsLeftOutAndNotWhat() {
        var out = emptySet<String>()
        val shelf = Clerk("shelf").apply { parts = listOf(Part.WIFI) }
        val r = Recorder(context, ledger, listOf(shelf), "0.1", time = time, free = { free }, power = { battery }, leftOut = { out })
        r.start("test")
        r.settle()
        out = setOf("Secret network")
        r.review()
        r.settle()
        val told = ledger.read("recorder.source", 0, Long.MAX_VALUE / 2).map { Entry.text(it.entry.enc, it.entry.body) }
        assertTrue(told.last(), """"left_out":1""" in told.last())
        assertTrue(told.none { "Secret" in it })
    }

    @Test
    fun anErrandThatFailsIsKnownAtOnceAndTriedAgainLessOften() {
        val errand = object : Errand("errand", "Errand", "", Group.DEVICE, Way.ARRIVES) {
            var broken = true
            var runs = 0
            override val patience get() = minute
            override fun run(r: Recording) {
                runs++
                check(!broken) { "nobody is there" }
            }
        }
        val r = recorder(errand)
        fun wait() {
            // It works on a thread of its own and tells the recorder when it is done.
            val before = errand.runs
            repeat(100) {
                if (errand.runs == before) Thread.sleep(10)
            }
            Thread.sleep(50)
            r.settle()
        }
        r.start("test")
        r.settle()
        wait()
        assertEquals(State.FAILING, r.states()["errand"])
        assertEquals("IllegalStateException: nobody is there", r.state.value.sources[0].detail)
        assertEquals(1, errand.runs)
        time.move(15 * minute)
        r.round()
        wait()
        assertEquals(2, errand.runs)
        time.move(15 * minute)
        r.round()
        assertEquals("the second pause is twice as long", 2, errand.runs)
        errand.broken = false
        time.move(15 * minute)
        r.round()
        wait()
        assertEquals(3, errand.runs)
        assertEquals(State.WORKING, r.states()["errand"])
        assertNull("and the trouble is over", r.state.value.sources[0].detail)
    }

    @Test
    fun theDiaryIsReadOnceACharge() {
        val diary = object : Source("diary", "Diary", "", Group.DEVICE, Way.KEPT) {
            var visits = 0
            override val heavy get() = true
            override val atCharge get() = true
            override fun visit(r: Recording) {
                visits++
            }
        }
        val r = recorder(diary)
        r.start("test")
        r.settle()
        fun at(charging: Boolean, after: Long) {
            battery = Power(60.0, charging, saver = false)
            time.move(after)
            r.round()
        }
        at(false, hour)
        assertEquals("it waits for the charger", 0, diary.visits)
        at(true, hour)
        repeat(4) { at(true, hour) }
        assertEquals(1, diary.visits)
        repeat(2) { at(true, hour) }
        assertEquals("and again when it stays there long", 2, diary.visits)
        at(false, 15 * minute)
        at(true, 15 * minute)
        assertEquals("the next charge brings the next one", 3, diary.visits)
    }

    @Test
    fun takenOffTheChargerItLetsThePhoneSleep() {
        val r = recorder(Clerk("one"))
        r.start("test")
        r.settle()
        context.sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        r.settle()
        val lock = ShadowPowerManager.getLatestWakeLock()
        assertTrue("it waits a moment for the charger to stay", lock.isHeld)
        context.sendBroadcast(Intent(Intent.ACTION_POWER_DISCONNECTED))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        r.settle()
        assertFalse(lock.isHeld)
    }

    @Test
    fun whileThePhoneIsAwakeItKeepsUp() {
        val ear = Clerk("ear")
        val r = recorder(ear)
        r.start("test")
        r.settle()
        assertEquals(Recorder.REST, r.next)
        val before = lines("ear")
        r.moving = true
        time.move(10 * minute)
        r.also { it.handler.post { it.stir() } }.settle()
        assertEquals("too soon", before, lines("ear"))
        time.move(5 * minute)
        r.also { it.handler.post { it.stir() } }.settle()
        assertEquals(before + 1, lines("ear"))
        assertTrue("and someone looks after it sooner", r.next < Recorder.REST)
    }
}
