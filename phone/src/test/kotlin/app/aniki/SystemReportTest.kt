package app.aniki

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Door
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Taken
import app.aniki.record.Errand
import app.aniki.record.Looks
import app.aniki.record.Part
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.sources.SystemReport
import app.aniki.store.Ledger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/** T2: a report is asked with fixed words, its refusal is told plainly, and an unknown form is kept once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SystemReportTest {
    /** A process that says what the test invented. */
    private class Answer(text: String) : Process() {
        private val input = text.byteInputStream()
        private val out = ByteArrayOutputStream()
        private val err = ByteArrayInputStream(ByteArray(0))
        override fun getOutputStream(): OutputStream = out
        override fun getInputStream(): InputStream = input
        override fun getErrorStream(): InputStream = err
        override fun waitFor(): Int = 0
        override fun exitValue(): Int = 0
        override fun destroy() = Unit
    }

    private class Bowl(private val owner: SystemReportTest) : Recording {
        override val context: Context get() = owner.context
        override val handler = Handler(Looper.getMainLooper())
        override val ledger get() = owner.ledger
        override val looks get() = Looks(ledger, { now }, { null })
        override var interactive = false
        override var moving = false
        var left: Set<String> = emptySet()
        var now = 1_797_908_400_000L
        override fun now() = now
        override fun time(eventNanos: Long) = now
        override fun zone(t: Long) = 0
        override fun spares(source: Source) = false
        override fun awake(source: Source, ms: Long): () -> Unit = {}
        override fun taken(source: Source) = Taken()
        override fun stir() = Unit
        override fun ended(errand: Errand, trouble: Exception?) = Unit
        override fun saw(door: Door, n: Int) = Unit
        override fun write(door: Door, entry: Entry?) = Unit
        override fun snapshot(door: Door, stream: String, json: () -> String) = Unit
        override fun without(part: Part): Set<String> = if (part == Part.APP) left else emptySet()
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val ledger = Ledger(context, "phone", "a phone", "test", null)
    private val r = Bowl(this)
    private val stream = "phone.diary"
    private val madeUp = Door("example_report", "example", "An invented report", brings = listOf("phone.diary"), report = "appops", words = listOf("--history", "--include-discrete", "0"))
    private lateinit var start: (List<String>) -> Process

    @Before
    fun remember() {
        start = SystemReport.start
    }

    @After
    fun restore() {
        SystemReport.start = start
        ledger.close()
    }

    @Test
    fun aReportIsAskedWithItsFixedWords() {
        var asked: List<String>? = null
        SystemReport.start = { words ->
            asked = words
            Answer("ok\n")
        }
        val answer = r.look(madeUp) { look -> SystemReport.known(r, look, madeUp, stream) { lines -> lines.first() } }
        assertEquals("ok", answer)
        assertEquals(listOf("dumpsys", "appops", "--history", "--include-discrete", "0"), asked)
    }

    @Test
    fun aReportWithoutItsRightSaysSoForEveryReport() {
        SystemReport.start = { Answer("\n   \nPermission Denial: can't dump something from pid=1\n") }
        for (door in listOf(Doors.DIARY, madeUp)) {
            val thrown = assertThrows(SecurityException::class.java) {
                r.look(door) { look ->
                    SystemReport.known(r, look, door, stream) { error("the lines are no answer") }
                }
            }
            assertEquals("Android gave no answer: the right for this report is missing", thrown.message)
        }
    }

    @Test
    fun aKnownReportIsAnAnswerAndCountsItsLines() {
        SystemReport.start = { Answer("\nfirst\nsecond\n") }
        val answer = r.look(Doors.DIARY) { look ->
            SystemReport.known(r, look, Doors.DIARY, stream) { lines -> lines.toList() }
        }
        assertEquals(listOf("", "first", "second"), answer)
        val read = ledger.reads("diary").single()
        assertEquals(3, read.seen)
        assertEquals(0, read.kept)
        assertEquals(0, ledger.read(stream, 0, Long.MAX_VALUE / 2).size)
    }

    @Test
    fun aReportNobodyCanReadIsKeptOnceAndNotTwice() {
        SystemReport.start = { Answer("an invented form\nsecond line\n") }
        val first = assertThrows(IllegalStateException::class.java) {
            r.look(Doors.DIARY) { look -> SystemReport.known(r, look, Doors.DIARY, stream) { null } }
        }
        assertEquals("Android's own battery diary has a form that this version of Aniki can't read", first.message)
        val kept = ledger.read(stream, 0, Long.MAX_VALUE / 2)
        assertEquals(1, kept.size)
        assertEquals("an invented form\nsecond line\n", Json.fields(Entry.text(kept.single().entry.enc, kept.single().entry.body))["unread"])
        assertEquals(Build.DISPLAY, ledger.mark("battery_diary.unread"))

        assertThrows(IllegalStateException::class.java) {
            r.look(Doors.DIARY) { look -> SystemReport.known(r, look, Doors.DIARY, stream) { null } }
        }
        assertEquals("the same form is not kept twice", 1, ledger.read(stream, 0, Long.MAX_VALUE / 2).size)
    }

    @Test
    fun aFormThatCantBeReadIsNotKeptWhenAppsAreLeftOut() {
        r.left = setOf("com.example.reader")
        SystemReport.start = { Answer("an invented form\n") }
        assertThrows(IllegalStateException::class.java) {
            r.look(Doors.DIARY) { look -> SystemReport.known(r, look, Doors.DIARY, stream) { null } }
        }
        assertEquals(0, ledger.read(stream, 0, Long.MAX_VALUE / 2).size)
        assertNull(ledger.mark("battery_diary.unread"))
    }
}
