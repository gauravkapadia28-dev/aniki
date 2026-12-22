package app.aniki.store

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Enc
import app.aniki.core.Entry
import app.aniki.core.link.Link
import app.aniki.core.link.Row
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LedgerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val hour = 3_600_000L
    private val noon = 1_797_908_400_000L // 22 December 2026, 12:30 at +09:30
    private lateinit var phone: Ledger
    private lateinit var watch: Ledger

    @Before
    fun open() {
        phone = Ledger(context, "phone", "Test phone", "0.1", archive = true, name = "phone.db") { noon }
        watch = Ledger(context, "watch", "Test watch", "0.1", archive = false, name = "watch.db") { noon }
    }

    private fun light(t: Long, lux: Int = 5) = Entry("phone.light", t, t + 1000, 570, 3, Enc.SERIES, byteArrayOf(1, lux.toByte()))
    private fun call(id: Int, t: Long) = Entry("phone.calls", t, t, 570, 1, Enc.JSON, """{"id":$id}""".toByteArray(), "$id")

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
    fun anImportReadTwiceIsStoredOnce() {
        assertEquals(2, phone.append(listOf(call(1, noon), call(2, noon + 5))))
        assertEquals(1, phone.append(listOf(call(2, noon + 5), call(3, noon + 9))))
        assertEquals(3, phone.read("phone.calls", 0, noon + hour).size)
        assertEquals(3, phone.totals("phone").single { it.stream == "phone.calls" }.records)
    }

    @Test
    fun thePastCannotBeRewritten() {
        phone.append(listOf(light(noon)))
        val db = phone.writableDatabase
        assertThrows(SQLiteConstraintException::class.java) { db.execSQL("UPDATE record SET t0 = 0") }
        assertThrows(SQLiteConstraintException::class.java) { db.execSQL("DELETE FROM record") }
        assertThrows(IllegalStateException::class.java) { phone.forget(100, noon) }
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
    fun theWatchHandsOverAndLetsGo() {
        val motion = (1..300).map { Entry("watch.motion", noon + it * 1000L, noon + it * 1000L + 900, 570, 10, Enc.SERIES, ByteArray(2000) { b -> (b + it).toByte() }) }
        watch.append(motion)
        watch.ended(watch.begin(noon, "started"), "reboot")
        assertEquals(301, transfer()) // the clock reading travels along
        assertEquals(0, transfer(expectOnlyClock = true))
        val there = phone.read("watch.motion", noon, noon + hour)
        assertEquals(300, there.size)
        assertArrayEquals(motion[41].body, there[41].entry.body)
        assertEquals("reboot", phone.lives("watch").single().ended)
        assertEquals(0, phone.lives("phone").size)
        assertTrue(watch.mark(LedgerOutbox.CONFIRMED)!!.toLong() >= 301)

        val top = watch.newestId
        assertEquals("too recent to let go", 0, watch.forget(top, noon))
        assertTrue(watch.forget(top, noon + 2 * hour) > 300)
        watch.append(motion.take(1))
        assertEquals("numbers are never used again", top + 1, watch.newestId)
        assertEquals(2, transfer())
    }

    /** Sends what the watch has to the phone and returns how many records arrived. */
    private fun transfer(expectOnlyClock: Boolean = false): Int {
        val toPhone = PipedOutputStream()
        val atPhone = PipedInputStream(toPhone, 1 shl 20)
        val toWatch = PipedOutputStream()
        val atWatch = PipedInputStream(toWatch, 1 shl 20)
        val pool = Executors.newFixedThreadPool(2)
        val sent = pool.submit(Callable { Link.send(atWatch, toPhone, LedgerOutbox(watch, { 570 }) { noon }) { noon } })
        val received = pool.submit(Callable { Link.receive(atPhone, toWatch, LedgerInbox(phone)) { noon } })
        val count = received.get(30, TimeUnit.SECONDS).second
        assertEquals(count, sent.get(30, TimeUnit.SECONDS).rows)
        pool.shutdown()
        return if (expectOnlyClock) count - 1 else count
    }

    @Test
    fun aDamagedLedgerIsSetAsideNotDeleted() {
        phone.append(listOf(light(noon)))
        phone.close()
        val file = context.getDatabasePath("phone.db")
        val size = file.length()
        RandomAccessFile(file, "rw").use { it.write(ByteArray(4096) { 0x5A }) }

        val next = Ledger(context, "phone", "Test phone", "0.1", archive = true, name = "phone.db") { noon }
        assertEquals("recording goes on in a new ledger", 1, next.append(listOf(light(noon + hour))))
        assertEquals(noon + hour, next.read("phone.light", 0, noon + 2 * hour).single().entry.t0)
        assertEquals("the damaged one is kept as it was", size, next.damaged.single().length())
    }

    @Test
    fun aBackupPieceStandsOnItsOwn() {
        phone.append(listOf(light(noon), call(1, noon)))
        phone.store(watch.device, listOf(Row(7, Entry.json("watch.worn", noon, 570, "on" to true), noon)))
        phone.begin(noon, "started")
        val file = File(context.cacheDir, "piece.db")
        val last = phone.copyTo(file, 0)!!
        assertNull("nothing new", phone.copyTo(file, last))
        phone.append(listOf(light(noon + hour)))
        val second = File(context.cacheDir, "piece2.db")
        assertNotEquals(last, phone.copyTo(second, last))

        fun count(f: File, sql: String) = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(sql, null).use { it.moveToFirst(); it.getInt(0) }
        }
        assertEquals(3, count(file, "SELECT count(*) FROM record"))
        assertEquals(1, count(second, "SELECT count(*) FROM record"))
        assertEquals(1, count(file, "SELECT count(*) FROM record r JOIN device d ON d.id = r.device WHERE d.kind = 'watch' AND r.origin = 7"))
        assertEquals(1, count(second, "SELECT count(*) FROM record r JOIN stream s ON s.id = r.stream WHERE s.name = 'phone.light' AND s.columns = 'light|lux|1'"))
        assertEquals(1, count(second, "SELECT count(*) FROM life"))
    }
}
