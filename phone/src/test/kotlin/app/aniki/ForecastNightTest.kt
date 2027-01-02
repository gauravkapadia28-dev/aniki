package app.aniki

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.engine.Chronicle
import app.aniki.engine.Forecasts
import app.aniki.engine.Invented
import app.aniki.engine.NightForecasts
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.made.Both
import app.aniki.made.Scribe
import app.aniki.record.Backup
import app.aniki.record.Prefs
import app.aniki.record.Restore
import app.aniki.record.Shelf
import app.aniki.store.Joined
import app.aniki.store.Ledger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.OutputStream

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** E17: the forecasts that are written every night, on an invented person whose days pass one by one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ForecastNightTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val one = Invented(701, 105)
    private var clock = one.start

    /** A ledger that is filled as far as the clock has come. */
    private inner class Passing {
        val ledger = Ledger(app, "phone", "invented", "test", "passing.db") { clock }
        val both = Both(app, null)
        val scribe = Scribe(app, ledger, both) { clock }
        private val entries = Chronicle.READS.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry }.sortedBy { it.t1 }
        private val lives = one.lives().sortedBy { it.started }
        private val begun = ArrayList<Long>()
        private var next = 0

        fun until(t: Long) {
            clock = t
            val from = next
            while (next < entries.size && entries[next].t1 <= t) next++
            ledger.append(entries.subList(from, next))
            while (begun.size < lives.size && lives[begun.size].started <= t) begun += ledger.begin(lives[begun.size].started, "test")
            begun.forEachIndexed { i, id -> ledger.alive(id, minOf(lives[i].alive, t)) }
        }

        fun visit(may: () -> Boolean = { true }) {
            scribe.write()
            scribe.work(may)
            assertNull(scribe.trouble)
        }

        /** Every forecast as it is stored: its key and what it says. */
        fun stored(of: Ledger = ledger) = of.read(Forecasts.STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).sortedBy { it.id }.map { it.entry.key!! to Entry.text(it.entry.enc, it.entry.body) }
        fun entries() = stored().map { NightForecasts.read(it.second)!! }
    }

    private class Memory : Shelf {
        private val files = HashMap<String, ByteArray>()
        override fun names(): Set<String> = files.keys.toSet()
        override fun add(name: String, fill: (OutputStream) -> Unit): Long = ByteArrayOutputStream().also(fill).toByteArray().also { files[name] = it }.size.toLong()
        override fun open(name: String) = files.getValue(name).inputStream()
        override fun remove(name: String) {
            files.remove(name)
        }
    }

    private fun evening(night: Int) = one.start + night * DAY + 22 * HOUR
    private fun date(t: Long) = Math.floorDiv(t + one.zone(t) * 60_000L, DAY)

    @Test
    fun oneNightAfterAnother() {
        val life = Passing()
        val first = 60
        var before = emptyList<Pair<String, String>>()
        for (night in first until first + 14) {
            life.until(evening(night))
            if (night == first + 2) {
                // Cut short: what is done is written, and nothing of an earlier night.
                var left = 30
                life.visit { left-- > 0 }
                val part = life.stored().drop(before.size)
                assertTrue("${part.map { it.first }}", part.isNotEmpty() && part.all { it.first.endsWith("/1") })
                before = life.stored()
                life.scribe.work()
                val added = life.stored().drop(before.size)
                assertTrue("${added.map { it.first }}", added.isNotEmpty() && added.all { it.first.endsWith("/2") })
                val rows = life.entries().filter { it.view == "day" && it.from == date(clock) + 1 }.flatMap { e -> e.all.map { Triple(e.side, it.method, it.choice) } }
                assertEquals("never the same one again", rows.distinct(), rows)
            } else life.visit()
            assertEquals("never changed", before, life.stored().take(before.size))
            before = life.stored()
            // The second time on the charger adds nothing.
            clock += HOUR
            life.scribe.work()
            assertEquals(before, life.stored())
        }
        val dates = (first until first + 14).map { date(evening(it)) + 1 }
        for (side in listOf("alone", "with")) {
            val own = life.entries().filter { it.side == side }
            assertEquals(side, dates, own.filter { it.view == "day" }.map { it.from }.distinct())
            assertTrue(own.filter { it.view == "day" }.all { it.from == it.to })
            val weeks = own.filter { it.view == "week" }
            assertEquals("$side", listOf(dates[0], dates[7]), weeks.map { it.from }.distinct())
            assertTrue(weeks.all { it.to == it.from + 6 })
            // One entry a night, but for the night that was cut short.
            assertEquals(dates.size + 1, own.count { it.view == "day" })
        }
        val day = life.stored().first { it.first.startsWith("alone/day/") }
        val stored = life.ledger.read(Forecasts.STREAM, 0, Long.MAX_VALUE / 2).first { it.entry.key == day.first }
        println("an entry of ${NightForecasts.read(day.second)!!.all.size} rows: ${day.second.length} bytes, ${stored.entry.body.size} stored")

        // Before four in the morning the night belongs to the date that begins with it.
        life.until(evening(first + 14) + 4 * HOUR)
        life.visit()
        assertEquals(date(clock), life.entries().last().from)
        val early = life.stored().size
        // After four, with the chapters as they were, nothing says anything about the date after it.
        clock += 4 * HOUR
        life.scribe.work()
        assertEquals(early, life.stored().size)
        // With the day begun in the chapters, the date after it is forecast.
        life.until(clock)
        life.visit()
        assertEquals(date(clock) + 1, life.entries().last().from)

        // Later figures score them.
        life.until(one.end)
        life.scribe.write()
        for (side in Side.entries) {
            val made = life.both.of(side)
            val until = date(made.chapters().filter { it.settled }.maxOf { it.to })
            val scored = Forecasts.score(life.entries().filter { it.side == side.name.lowercase() }, Register.own, { _, m -> made.figures(m) }, { _, d -> d < until })
            val days = scored.filter { it.view == "day" }
            assertTrue("$side ${days.size} ${scored.size}", days.map { it.from }.distinct().size >= 14 && scored.any { it.view == "week" })
            println("$side: ${days.size} rows for a day scored, ${scored.size - days.size} for a week")
        }

        // V4: the version alone is the same, to the last digit, with and without forecasts in the ledger.
        val without = Ledger(app, "phone", "invented", "test", "without.db") { clock }
        for (l in life.ledger.lives("phone")) without.alive(without.begin(l.started, "test"), l.alive)
        without.append(Chronicle.READS.flatMap { life.ledger.read(it, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE) }.sortedBy { it.id }.map { it.entry })
        val plain = Both(app, null)
        Scribe(app, without, plain) { clock }.run { write(); work() }
        val again = Both(app, null)
        Scribe(app, life.ledger, again) { clock }.run { write(); work() }
        fun said(b: Both) = Register.own.measures.flatMap { b.alone.figures(it.id) }.map { "$it" } +
            b.alone.results().values.sortedBy { it.method }.map { "${it.method} ${it.standing} ${it.from} ${it.to} ${it.used} ${it.says}" }
        assertTrue(said(plain).size > 1_000)
        assertEquals(said(plain), said(again))

        // A restored backup brings them back.
        val shelf = Memory()
        val prefs = Prefs(app)
        prefs.backupFolder = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FAniki")
        val words = "a passphrase that only the owner knows"
        val backup = Backup(app, life.ledger, prefs, cost = 10) { shelf }
        backup.lock(words, clock)
        backup.piece(clock)
        val fresh = Ledger(app, "phone", "New phone", "test", "fresh.db") { clock }
        val restore = Restore(app, fresh) { shelf }
        restore.bring(prefs.backupFolder!!, restore.sets(prefs.backupFolder!!).single(), words)
        fresh.close()
        assertTrue(Joined.takeOver(app, "fresh.db", clock))
        assertEquals(life.stored(), life.stored(Ledger(app, "phone", "New phone", "test", "fresh.db") { clock }))
    }
}
