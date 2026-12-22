package app.aniki.record

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Coverage
import app.aniki.core.Entry
import app.aniki.store.Ledger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecorderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val minute = 60_000L
    private val hour = 60 * minute
    private val gigabyte = 1_000_000_000L

    private class Hands(var wall: Long, var since: Long) : Time {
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
    private class Clerk(id: String, override val needs: List<Need> = emptyList(), override val large: Boolean = false) : Source(id, id, "", Group.DEVICE) {
        var broken = false
        var absent: String? = null
        var starts = 0
        var stops = 0

        override fun missing(context: Context) = absent

        override fun start(r: Recording) {
            starts++
            check(!broken) { "it broke" }
        }

        override fun stop(r: Recording) {
            stops++
        }

        override fun visit(r: Recording) {
            check(!broken) { "it broke" }
            r.event("recorder.note", "from" to id)
        }
    }

    private val time = Hands(1_797_922_800_000L, 10 * hour)
    private val ledger = Ledger(context, "phone", "Test phone", "0.1", archive = true, name = "recorder.db") { time.wall }
    private var free = 50 * gigabyte
    private val switches = HashMap<String, Boolean>()

    private fun recorder(vararg sources: Source) =
        Recorder(context, ledger, sources.asList(), "0.1", { switches[it] ?: true }, time, { free })

    private fun Recorder.settle() = also { shadowOf(it.handler.looper).idle() }
    private fun Recorder.round() = also { visit() }.settle()
    private fun Recorder.states() = state.value.sources.associate { it.source.id to it.state }
    private fun lines(from: String) = ledger.read("recorder.note", 0, Long.MAX_VALUE / 2).count { """"from":"$from"""" in Entry.text(it.entry.enc, it.entry.body) }

    @After
    fun close() = ledger.close()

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
        assertEquals("rounds a quarter of an hour apart are no gap", 1, ledger.lives("phone").size)
        time.move(3 * hour)
        r.round()
        val lives = ledger.lives("phone")
        assertEquals(2, lives.size)
        assertEquals("held back by the device", lives[0].ended)
        assertEquals("went on", lives[1].reason)
        val coverage = Coverage.of(lives, lives[0].started, time.wall)
        assertEquals(0.25, coverage.share, 0.001)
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
    fun aRestartIsKnownEvenWhenTheClockWentBack() {
        fun starts(n: Int) = Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, n)
        starts(7)
        val first = recorder(Clerk("one"))
        first.start("test")
        first.settle()
        time.move(15 * minute)
        first.round()
        // The battery ran flat, and the clock starts again from an older date.
        starts(8)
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
    fun aRoundThatFailsAtTheEndIsNotedAndTheRestIsKept() {
        val r = Recorder(context, ledger, listOf(Clerk("one")), "0.1", time = time, free = { free }) { error("the folder is gone") }
        r.start("test")
        r.settle()
        assertEquals(1, lines("one"))
        r.round()
        val notes = ledger.read("recorder.note", 0, Long.MAX_VALUE / 2).map { Entry.text(it.entry.enc, it.entry.body) }
        assertTrue(notes.any { "the folder is gone" in it })
    }
}
