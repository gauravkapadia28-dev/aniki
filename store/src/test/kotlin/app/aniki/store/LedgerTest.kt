package app.aniki.store

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Enc
import app.aniki.core.Entry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LedgerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val hour = 3_600_000L
    private val noon = 1_797_908_400_000L // 22 December 2026, 12:30 at +09:30
    private lateinit var phone: Ledger

    @Before
    fun open() {
        phone = Ledger(context, "phone", "Test phone", "0.1", name = "phone.db") { noon }
    }

    private fun light(t: Long, lux: Int = 5) = Entry("phone.light", t, t + 1000, 570, 3, Enc.SERIES, byteArrayOf(1, lux.toByte()))
    private fun call(id: Int, t: Long) = Entry("phone.calls", t, t, 570, 1, Enc.JSON, """{"id":$id}""".toByteArray(), "$id")

    @Test
    fun anEntrysEarlierVersionsAreFound() {
        fun food(entry: String, version: Int, t: Long) = Entry("guna.food", t, t + 1, 570, 1, Enc.JSON, "{}".toByteArray(), "$entry@$version")
        fun found(after: Long) = phone.moves(listOf("guna.food", "guna.mind"), after).map { it.id to (it.from - noon) / hour }.sortedBy { "$it" }
        // Stored out of order, so the number of the version counts and not that of the record.
        phone.append(listOf(food("a", 10, noon + hour), food("a", 9, noon), food("ab", 1, noon + 5 * hour), light(noon)))
        assertEquals(listOf(1L to 0L), found(0))
        val seen = phone.newestId
        assertEquals(emptyList<Any>(), found(seen))
        phone.append(listOf(food("a", 11, noon + 2 * hour)))
        assertEquals(listOf(seen + 1 to 0L, seen + 1 to 1L), found(seen))
        assertEquals(listOf("a@11", "ab@1"), phone.current("guna.food", noon, noon + 9 * hour).map { it.entry.key })
        assertEquals(emptyList<Stored>(), phone.current("guna.food", noon, noon + hour))
    }

    @Test
    fun recordsComeBackAsStored() {
        assertEquals(2, phone.append(listOf(light(noon), light(noon + hour, 9))))
        val read = phone.read("phone.light", noon, noon + 2 * hour)
        assertEquals(listOf(noon, noon + hour), read.map { it.entry.t0 })
        assertArrayEquals(byteArrayOf(1, 9), read[1].entry.body)
        assertEquals(570, read[0].entry.zone)
        assertEquals(noon + hour, phone.newest("phone.light")!!.entry.t0)
        assertNull(phone.newest("phone.steps"))
        assertEquals(emptyList<Stored>(), phone.read("phone.steps", 0, noon))
    }

    @Test
    fun whatSeemsToComeFromTheFutureIsNoPlaceToGoOnFrom() {
        phone.append(listOf(light(noon), light(noon + 72 * hour)))
        assertEquals(noon + 1000, phone.until("phone.light", noon - hour, noon + hour))
        assertEquals("one that isn't over yet by that time doesn't count", null, phone.until("phone.light", noon - hour, noon + 500))
        assertEquals("nor one from long ago", null, phone.until("phone.light", noon + 1, noon + hour))
        assertEquals(null, phone.until("phone.steps", 0, noon))
    }

    @Test
    fun anImportReadTwiceIsStoredOnce() {
        assertEquals(2, phone.append(listOf(call(1, noon), call(2, noon + 5))))
        assertEquals(1, phone.append(listOf(call(2, noon + 5), call(3, noon + 9))))
        assertEquals(3, phone.read("phone.calls", 0, noon + hour).size)
        assertEquals(3, phone.totals("phone").single { it.stream == "phone.calls" }.records)
        assertEquals(setOf("1", "3"), phone.known("phone.calls", listOf("1", "3", "4")))
        assertEquals("the same name in another stream is something else", emptySet<String>(), phone.known("phone.calendar", listOf("1")))
        assertEquals((1..3).map { "$it" }.toSet(), phone.known("phone.calls", (1..1_700).map { "$it" }))
    }

    @Test
    fun thePastCannotBeRewritten() {
        phone.append(listOf(light(noon)))
        val db = phone.writableDatabase
        assertThrows(SQLiteConstraintException::class.java) { db.execSQL("UPDATE record SET t0 = 0") }
        assertThrows(SQLiteConstraintException::class.java) { db.execSQL("DELETE FROM record") }
        assertEquals(1, phone.read("phone.light", 0, noon + hour).size)
    }

    @Test
    fun aFailedImportLeavesNothingBehind() {
        val broken = object : AbstractList<Entry>() {
            override val size = 2
            override fun get(index: Int) = if (index == 0) call(1, noon) else error("source went away")
        }
        assertThrows(IllegalStateException::class.java) { phone.appendAndMark(broken, "calls", "7") }
        assertNull(phone.mark("calls"))
        assertEquals(0, phone.totals("phone").size)
        assertEquals("the stream is made again after the rollback", 1, phone.appendAndMark(listOf(call(1, noon)), "calls", "1"))
        assertEquals("1", phone.mark("calls"))
        phone.mark("calls", "2")
        assertEquals("2", phone.mark("calls"))
    }

    @Test
    fun totalsCountByLocalDay() {
        val beforeMidnight = noon + 11 * hour // 23:30 local time
        phone.append(listOf(light(noon), light(beforeMidnight), light(beforeMidnight + hour)))
        val today = Math.floorDiv(noon + 570 * 60_000L, 24 * hour)
        assertEquals(3, phone.totals("phone").single().records)
        assertEquals("only what fell after midnight", 1, phone.totals("phone", today + 1).single().records)
        assertEquals(9, phone.totals("phone").single().samples)
        assertEquals(6, phone.totals("phone").single().bytes)
        assertEquals(emptyList<Total>(), phone.totals("watch"))
        phone.append(listOf(Entry("phone.calendar", noon + 5 * hour, noon + 6 * hour, 570, 1, Enc.JSON, "{}".toByteArray(), "1")))
        assertEquals("a plan for later came in now", noon, phone.totals("phone").single { it.stream == "phone.calendar" }.last)
    }

    @Test
    fun livesRememberHowTheyEnded() {
        val first = phone.begin(noon, "started")
        phone.alive(first, noon + hour)
        phone.alive(first, noon) // never goes back
        val second = phone.begin(noon + 2 * hour, "restarted")
        assertEquals(first, phone.openEnded(second))
        phone.ended(first, "low memory")
        phone.ended(first, "something else")
        assertNull(phone.openEnded(second))
        val lives = phone.lives("phone")
        assertEquals(noon + hour, lives[0].alive)
        assertEquals("low memory", lives[0].ended)
        assertNull(lives[1].ended)
    }

    @Test
    fun aDamagedLedgerIsSetAsideNotDeleted() {
        phone.append(listOf(light(noon)))
        phone.close()
        val file = context.getDatabasePath("phone.db")
        val size = file.length()
        RandomAccessFile(file, "rw").use { it.write(ByteArray(4096) { 0x5A }) }

        val next = Ledger(context, "phone", "Test phone", "0.1", name = "phone.db") { noon }
        assertEquals("recording goes on in a new ledger", 1, next.append(listOf(light(noon + hour))))
        assertEquals(noon + hour, next.read("phone.light", 0, noon + 2 * hour).single().entry.t0)
        assertEquals("the damaged one is kept as it was", size, next.damaged.single().length())
    }

    @Test
    fun aBackupPieceStandsOnItsOwn() {
        phone.append(listOf(light(noon), call(1, noon)))
        phone.begin(noon, "started")
        val file = File(context.cacheDir, "piece.db")
        val last = phone.copyTo(file, Reach(0, 0))!!
        assertNull("nothing new", phone.copyTo(file, last))
        phone.append(listOf(light(noon + hour)))
        val second = File(context.cacheDir, "piece2.db")
        assertNotEquals(last, phone.copyTo(second, last))

        fun count(f: File, sql: String) = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(sql, null).use { it.moveToFirst(); it.getInt(0) }
        }
        assertEquals(2, count(file, "SELECT count(*) FROM record"))
        assertEquals(1, count(second, "SELECT count(*) FROM record"))
        assertEquals(2, count(file, "SELECT count(*) FROM record r JOIN device d ON d.id = r.device WHERE d.kind = 'phone'"))
        assertEquals(1, count(second, "SELECT count(*) FROM record r JOIN stream s ON s.id = r.stream WHERE s.name = 'phone.light' AND s.columns = 'light|lux|1'"))
        assertEquals(1, count(second, "SELECT count(*) FROM life"))
    }

    /** Android reads no row of more than 2 MB, so a note about years of imports has to be split, or no backup could be written any more. */
    @Test
    fun yearsOfImportsCanBeErasedAndTheRestBackedUp() {
        phone.append(listOf(call(0, noon)))
        phone.writableDatabase.execSQL(
            """WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 300000)
                INSERT INTO record(device, stream, t0, t1, zone, n, enc, body, key, seen) SELECT r.device, r.stream, r.t0 + i, r.t0 + i, r.zone, 1, r.enc, r.body, 'key' || i, r.seen FROM n, record r WHERE r.id = 1""",
        )
        // Every other one, so that no numbers follow on each other.
        val picked = phone.numbers("phone.calls").filter { it % 2 == 0L || it > 40_000 }.toSet()
        val erased = phone.erase(picked, emptyList(), emptyList(), noon, 0)
        val notes = phone.read(Erased.STREAM, 0, noon + hour).map { Erased.of(it.entry) }
        assertEquals(picked.size, notes.sumOf { it.count })
        assertEquals(erased.numbers, notes.flatMap { it.numbers })
        assertEquals(erased.prints, notes.flatMap { it.prints }.toSet())
        val piece = File(context.cacheDir, "after.db")
        assertEquals(phone.newestId, phone.copyTo(piece, Reach(0, 0))!!.records)
        assertEquals("none of them comes back", 0, phone.append(listOf(call(0, noon).let { Entry(it.stream, it.t0, it.t1, it.zone, it.n, it.enc, it.body, "key299999") })))
    }

    @Test
    fun theLogOfReadsOnlyCountsUp() {
        val line = phone.opened("light", "light", null, null, noon)
        assertEquals(true, phone.counted(line, noon + 5, 7))
        phone.append(listOf(light(noon), light(noon + 1)), line)
        phone.counted(line, noon, 1) // a clock that was set back
        val read = phone.reads("light").single()
        assertEquals(listOf(noon, noon + 5, 8L, 6L), listOf(read.from, read.to, read.seen, read.kept))
        assertEquals(listOf(2L, 1L), phone.brought(read).map { it.id })
        assertEquals(line, phone.record(1)!!.read)
        assertEquals("this ledger has no such line", false, phone.counted(99, noon, 1))
        val db = phone.writableDatabase
        for (change in listOf("UPDATE read SET seen = 0", "UPDATE read SET kept = 1", "UPDATE read SET source = 'dark'", "UPDATE read SET t0 = 0", "UPDATE read SET last = 1", "DELETE FROM read")) {
            assertThrows(change, SQLiteConstraintException::class.java) { db.execSQL(change) }
        }
    }

    @Test
    fun aLineThatStillCountsGoesIntoTheNextPieceAgain() {
        var t = noon
        val ledger = Ledger(context, "phone", "Test phone", "0.1", name = "pieces.db") { t }
        val old = ledger.opened("calls", "call_list", "READ_CALL_LOG", null, noon)
        ledger.append(listOf(call(1, noon)), old)
        t = noon + 5 * hour
        val going = ledger.opened("light", "light", null, null, t)
        ledger.append(listOf(light(t)), going)
        ledger.counted(going, t, 3)
        val first = ledger.copyTo(File(context.cacheDir, "one.db"), Reach(0, 0))!!
        assertEquals("the second line may go on counting", listOf(2L, old), listOf(first.records, first.reads))
        ledger.counted(going, t + 60_000, 4)
        ledger.append(listOf(light(t + 60_000)), going)
        t += 24 * hour
        val second = File(context.cacheDir, "two.db")
        assertEquals(going, ledger.copyTo(second, first)!!.reads)
        SQLiteDatabase.openDatabase(second.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT id, seen FROM read", null).use {
                assertEquals(1, it.count)
                it.moveToFirst()
                assertEquals(listOf(going, 7L), listOf(it.getLong(0), it.getLong(1)))
            }
        }
        ledger.close()
    }
}
