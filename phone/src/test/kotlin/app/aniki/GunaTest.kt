package app.aniki

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Chronicle
import app.aniki.engine.Invented
import app.aniki.engine.Register
import app.aniki.made.Both
import app.aniki.made.Scribe
import app.aniki.record.Power
import app.aniki.record.Recorder
import app.aniki.record.State
import app.aniki.record.Time
import app.aniki.record.sources.Guna
import app.aniki.store.Ledger
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** V1: what is entered in Guna arrives by itself, once, with its versions and withdrawals. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GunaTest {
    /** Plays Guna: the same door, with invented entries. */
    class Stand : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, having: Array<String>?, order: String?): Cursor {
            if (shut) throw SecurityException("shut")
            val out = MatrixCursor(columns!!)
            if (uri.path == "/info") return out.apply { addRow(arrayOf<Any?>(form, book, rows.size, kinds.joinToString(","))) }
            asked++
            val after = uri.getQueryParameter("after")!!.toInt()
            val limit = uri.getQueryParameter("limit")!!.toInt()
            for ((i, row) in rows.withIndex().filter { (i, row) -> i + 1 > after && row != null && row[2] in kinds }.take(limit)) out.addRow(listOf<Any?>(i + 1) + row!!.toList())
            return out
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, having: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, having: Array<String>?) = 0
    }

    companion object {
        private var shut = false
        private var form = 1
        private var book = "one"
        private var asked = 0
        private val kinds = sortedSetOf("food", "mood_moment", "medicine_dose")

        /** Rows as Guna keeps them; null stands for one that it doesn't hand over. */
        private val rows = ArrayList<Array<Any?>?>()
    }

    private class Hands(var wall: Long) : Time {
        override fun starts(context: Context): String? = null
        override fun now() = wall
        override fun up() = wall
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val time = Hands(1_797_908_400_000L) // 22 December 2026, 03:00 UTC
    private val ledger = Ledger(context, "phone", "Test phone", "0.2", name = "guna.db") { time.wall }
    private val source = Guna()
    private val recorder = Recorder(context, ledger, listOf(source), "0.2", { true }, time, { 50_000_000_000L }, { Power(90.0, charging = true, saver = false) })

    private fun entry(id: String, version: Int = 1, kind: String = "food", payload: String = """{"portion":"usual"}""", withdrawn: Boolean = false) = arrayOf<Any?>(
        id, version, kind, payload, "2026-12-21T10:00:00.000000+00:00", "2026-12-21T10:30:00.000000+00:00", "within_30min", "Australia/Darwin",
        "2026-12-21T11:00:00.000000+00:00", "manual", 0, if (withdrawn) 1 else 0, null,
    )

    private fun install(provider: Boolean = true) {
        val guna = PackageInfo().apply { packageName = "app.guna.tracker" }
        if (provider) {
            val door = ProviderInfo().apply {
                authority = "app.guna.tracker.handover"
                packageName = "app.guna.tracker"
                name = Stand::class.java.name
            }
            guna.providers = arrayOf(door)
            Robolectric.buildContentProvider(Stand::class.java).create("app.guna.tracker.handover")
        }
        shadowOf(context.packageManager).installPackage(guna)
    }

    /** One round, a day after the last, until the source is done with its errand. */
    private fun day() {
        time.wall += 24 * 3_600_000L
        recorder.visit()
        settle()
        while (source.busy) Thread.sleep(5)
        settle()
    }

    private fun settle() = shadowOf(recorder.handler.looper).idle()
    private fun standing() = recorder.state.value.sources.single()
    private fun stored(kind: String) = ledger.read("guna.$kind", 0, time.wall).map { JSONObject(Entry.text(it.entry.enc, it.entry.body)) }

    @After
    fun close() {
        ledger.close()
        shut = false
        form = 1
        book = "one"
        asked = 0
        rows.clear()
        kinds += listOf("food", "mood_moment", "medicine_dose")
    }

    @Test
    fun withoutGunaItSaysSoAndGoesOn() {
        recorder.start("test")
        settle()
        assertEquals(State.MISSING, standing().state)
        assertEquals("Guna isn't on this phone", standing().detail)
        install(provider = false)
        recorder.review()
        settle()
        assertEquals("This version of Guna hands nothing over yet", standing().detail)
    }

    @Test
    fun aDoorThatIsShutIsNoFailure() {
        shut = true
        install()
        recorder.start("test")
        settle()
        day()
        assertEquals(State.WORKING, standing().state)
        assertTrue(standing().source.word, standing().source.word!!.contains("Let Aniki read my entries"))
        shut = false
        rows += entry("a")
        day()
        assertNull(standing().source.word)
        assertEquals(1, stored("food").size)
    }

    @Test
    fun entriesComeOnceWithTheirVersionsAndWithdrawals() {
        install()
        rows += entry("a")
        rows += null
        rows += entry("b", kind = "mood_moment", payload = """{"mood":-1,"note":"a \"word\" of it"}""")
        rows += entry("c", kind = "medicine_dose", payload = """{"medicine_id":1,"taken":true}""")
        recorder.start("test")
        settle()
        day()
        val food = ledger.read("guna.food", 0, time.wall).single().entry
        assertEquals("at its own time", 1_797_847_200_000L, food.t0)
        assertEquals(30 * 60_000L, food.t1 - food.t0)
        assertEquals("and in its own zone", 570, food.zone)
        assertEquals("a \"word\" of it", stored("mood_moment").single().getJSONObject("payload").getString("note"))
        assertEquals(1, stored("medicine_dose").single().getJSONObject("payload").getInt("medicine_id"))
        assertFalse(stored("food").single().has("withdrawn"))

        val before = asked
        day()
        assertEquals("nothing new, so it doesn't ask for entries", before, asked)

        rows += entry("a", version = 2, payload = """{"portion":"small"}""")
        rows += entry("b", version = 2, kind = "mood_moment", withdrawn = true)
        day()
        assertEquals(listOf("usual", "small"), stored("food").map { it.getJSONObject("payload").getString("portion") })
        assertEquals(listOf(false, true), stored("mood_moment").map { it.optBoolean("withdrawn") })
    }

    @Test
    fun afterARestoreOrANewKindNothingIsStoredTwice() {
        install()
        kinds -= "mood_moment"
        repeat(1_200) { rows += entry("e$it", kind = if (it % 3 == 0) "mood_moment" else "food") }
        recorder.start("test")
        settle()
        day()
        assertEquals(800, stored("food").size)
        assertEquals(0, stored("mood_moment").size)
        kinds += "mood_moment"
        day()
        assertEquals("a kind that was switched on later comes whole", 400, stored("mood_moment").size)
        assertEquals(800, stored("food").size)
        book = "two"
        rows.shuffle(java.util.Random(1))
        day()
        assertEquals("a restored Guna counts its rows anew", 1_200, stored("food").size + stored("mood_moment").size)
    }

    /** The words of a failure go into the report, which leaves the phone. */
    @Test
    fun anEntryThatCannotBeReadIsNotQuoted() {
        install()
        rows += entry("a", payload = "broken words of the owner")
        recorder.start("test")
        settle()
        day()
        assertEquals(State.FAILING, standing().state)
        assertTrue(standing().detail!!, "can't be read" in standing().detail!! && "words" !in standing().detail!!)
    }

    @Test
    fun aMovedEntryChangesBothDays() {
        val app = context as Aniki
        val one = Invented(701, 120)
        for (life in one.lives()) ledger.alive(ledger.begin(life.started, "test"), life.alive)
        ledger.append(Chronicle.READS.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry })
        val register = Register.of(mapOf("food" to """{ "measures": [ { "id": "meals", "title": "Meals entered", "unit": "meals", "high": "much of it", "low": "little of it", "ways": [ { "id": "guna", "title": "Guna", "from": "entries", "stream": "guna.food", "take": "count", "seen": ["value"] } ] } ], "methods": [] }"""))
        time.wall = one.end
        val both = Both(app, null)
        val scribe = Scribe(app, ledger, both, register) { one.end }
        val early = one.start + 30 * 24 * 3_600_000L + 12 * 3_600_000L
        val late = early + 61 * 24 * 3_600_000L
        fun version(number: Int, at: Long, withdrawn: Boolean = false) {
            val content = Json.obj("entry" to "a", "version" to number, "withdrawn" to withdrawn.takeIf { it }, "payload" to Json.Raw("{}"))
            ledger.append(listOf(Entry.packed("guna.food", at, at, 120, 1, content, "a@$number")))
            scribe.write()
            assertNull(scribe.trouble)
        }
        fun meals(at: Long): Double? {
            val day = both.with.days(at, at + 1).single().number
            return both.with.figures("meals").singleOrNull { it.day == day }?.value
        }

        version(1, early)
        assertEquals(listOf(1.0, null), listOf(meals(early), meals(late)))
        val alone = both.alone.changes()
        version(2, late)
        assertEquals(listOf(null, 1.0), listOf(meals(early), meals(late)))
        version(3, early)
        assertEquals(listOf(1.0, null), listOf(meals(early), meals(late)))
        version(4, early, withdrawn = true)
        assertEquals(listOf(null, null), listOf(meals(early), meals(late)))
        assertEquals("the version alone never hears of it", alone, both.alone.changes())
        assertFalse(scribe.write())
    }

    @Test
    fun aFormItDoesNotKnowIsLeftAlone() {
        install()
        form = 2
        rows += entry("a")
        recorder.start("test")
        settle()
        day()
        assertEquals(State.FAILING, standing().state)
        assertTrue(standing().detail!!.contains("doesn't know"))
        assertEquals(0, stored("food").size)
    }
}
