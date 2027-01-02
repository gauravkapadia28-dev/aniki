package app.aniki

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CallLog
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.Power
import app.aniki.record.Prefs
import app.aniki.record.Recorder
import app.aniki.record.State
import app.aniki.record.Time
import app.aniki.record.sources.Calls
import app.aniki.record.sources.Contacts
import app.aniki.record.sources.Namesakes
import app.aniki.store.Ledger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

/** P2, L6, T5: a name for a number, with invented people. The numbers are from the range that films use. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContactsTest {
    /** Plays the phone's lists of contacts and of calls. */
    class Stand : ContentProvider() {
        override fun onCreate() = true

        override fun query(uri: Uri, columns: Array<String>?, where: String?, having: Array<String>?, order: String?): Cursor {
            val out = MatrixCursor(columns)
            if (uri.authority == "com.android.contacts") {
                asked += columns!!.toList()
                for ((name, number) in contacts) out.addRow(arrayOf(name, number))
            } else {
                for ((id, call) in calls.withIndex().let { if (order.orEmpty().endsWith("DESC")) it.reversed() else it }) if (having == null || id + 1 > having[0].toLong()) out.addRow(columns!!.map { column ->
                    when (column) {
                        CallLog.Calls._ID -> id + 1L
                        CallLog.Calls.DATE -> noon + id
                        CallLog.Calls.DURATION -> 60L
                        CallLog.Calls.TYPE -> 1
                        CallLog.Calls.NUMBER -> call.second
                        CallLog.Calls.CACHED_NAME -> call.first
                        else -> null
                    }
                })
            }
            return out
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, having: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, having: Array<String>?) = 0
    }

    companion object {
        private const val noon = 1_797_908_400_000L // 22 December 2026, 03:00 UTC
        private const val DAY = 24 * 60 * 60_000L
        private val contacts = ArrayList<Pair<String, String>>()
        private val calls = ArrayList<Pair<String?, String>>()
        private val asked = HashSet<List<String>>()
    }

    private class Hands(var wall: Long) : Time {
        override fun starts(context: Context): String? = null
        override fun now() = wall
        override fun up() = wall
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val time = Hands(noon + 60_000)
    private val ledger = Ledger(context, "phone", "Test phone", "0.2", name = "contacts.db") { time.wall }
    private val prefs = Prefs(context)
    private val namesakes = Namesakes(prefs, ledger)
    private val source = Contacts(namesakes)
    private val recorder = Recorder(context, ledger, listOf(Calls(), source), "0.2", { true }, time, { 50_000_000_000L }, { Power(90.0, charging = true, saver = false) }, leftOut = namesakes::without)

    @Before
    fun lists() {
        Locale.setDefault(Locale.US)
        contacts.clear()
        calls.clear()
        asked.clear()
        for (store in listOf("com.android.contacts", "call_log")) Robolectric.buildContentProvider(Stand::class.java).create(store)
        shadowOf(context.packageManager).setSystemFeature("android.hardware.telephony", true)
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.READ_CONTACTS, android.Manifest.permission.READ_CALL_LOG)
    }

    @After
    fun close() = ledger.close()

    private fun settle() {
        shadowOf(recorder.handler.looper).idle()
        val until = System.currentTimeMillis() + 20_000
        while (source.busy && System.currentTimeMillis() < until) Thread.sleep(5)
        shadowOf(recorder.handler.looper).idle()
        assertTrue("${recorder.state.value.sources.map { it.detail }}", recorder.state.value.sources.none { it.state == State.FAILING })
    }

    /** What one more day brings. */
    private fun day() {
        time.wall += DAY
        recorder.visit(asked = true)
        settle()
        // The calls were read on this round, and an errand may have been faster than they were stored.
        recorder.visit(asked = true)
        settle()
    }

    private fun kept(stream: String = "phone.contacts") = ledger.read(stream, 0, Long.MAX_VALUE / 2).sortedBy { it.id }.map { Json.fields(Entry.text(it.entry.enc, it.entry.body)) }
    private fun names() = kept().map { it["name"] to it["numbers"] }
    private fun raw() = listOf("", "-wal").map { File(context.getDatabasePath("contacts.db").path + it) }.filter { it.exists() }.joinToString("") { it.readBytes().toString(Charsets.ISO_8859_1) }

    @Test
    fun onlyWhomYouHadContactWithIsKept() {
        contacts += listOf("Robin Example" to "(212) 555-0101", "Quentin Zebulon" to "(212) 555-0102")
        calls += null to "+12125550101"
        recorder.start("test")
        settle()
        day()
        assertEquals(listOf("Robin Example" to listOf("(212) 555-0101")), names())
        assertEquals("nothing but a name and a number is asked for", setOf(listOf("display_name", "data1")), asked)
        assertTrue("Robin Example" in raw())
        assertFalse("the other one appears nowhere, not even in the log", "Zebulon" in raw() || "555-0102" in raw())
        assertTrue("the log says how many were looked at", ledger.reads("contacts").any { it.seen == 2L && it.kept == 1L })
        day()
        assertEquals("the same is not stored again", 1, kept().size)
    }

    @Test
    fun aChangedNameIsStoredBesideTheOld() {
        contacts += "Robin" to "(212) 555-0101"
        calls += "Robin" to "2125550101"
        recorder.start("test")
        settle()
        day()
        contacts[0] = "Robin Example" to "(212) 555-0101"
        day()
        assertEquals(listOf("Robin", "Robin Example"), names().map { it.first })
        prefs.leave(Part.PERSON, "Robin", true)
        assertEquals(setOf("Robin", "Robin Example", "(212) 555-0101"), namesakes.without(Part.PERSON))
    }

    @Test
    fun whoeverIsLeftOutByNameIsLeftOutByNumberToo() {
        contacts += listOf("Robin" to "(212) 555-0101", "Kim" to "(212) 555-0103")
        calls += "Kim" to "2125550103"
        prefs.leave(Part.PERSON, "Robin", true)
        recorder.start("test")
        settle()
        day()
        calls += listOf(null to "+12125550101", null to "+12125550104")
        day()
        assertEquals(listOf("2125550103", "+12125550104"), kept("phone.calls").map { it["number"] })
        assertEquals("nor do they stand among the contacts", listOf<Any?>("Kim"), names().map { it.first })
        assertFalse("Robin" in raw() || "5550101" in raw() || "555-0101" in raw())

        prefs.leave(Part.PERSON, "Robin", false)
        prefs.leave(Part.PERSON, "Robin", true)
        assertEquals("somebody who changes their mind needn't wait for the contacts", setOf("Robin", "(212) 555-0101"), namesakes.without(Part.PERSON))
        prefs.leave(Part.PERSON, "Robin", false)
        assertEquals(emptySet<String>(), namesakes.without(Part.PERSON))
        calls += null to "+12125550101"
        day()
        assertEquals(3, kept("phone.calls").size)
        assertEquals(listOf<Any?>("Kim", "Robin"), names().map { it.first })
        assertTrue("the note about them is gone", prefs.alike.isEmpty())
    }

    /** Who is left out by name keeps no hold on a number that went to somebody else. */
    @Test
    fun aNumberThatWentToSomebodyElseIsKeptAgain() {
        contacts += "Robin" to "(212) 555-0101"
        prefs.leave(Part.PERSON, "Robin", true)
        recorder.start("test")
        settle()
        day()
        assertEquals(setOf("Robin", "(212) 555-0101"), namesakes.without(Part.PERSON))
        contacts.clear()
        contacts += listOf("Robin" to "(212) 555-0102", "Kim" to "(212) 555-0101", "Kim" to "(212) 555-0103")
        day()
        assertEquals(setOf("Robin", "(212) 555-0102"), namesakes.without(Part.PERSON))
        calls += "Kim" to "2125550103"
        day()
        assertEquals(1, kept("phone.calls").size)
    }

    /** A list of texts from years ago may come in long after the contacts were read first. */
    @Test
    fun whoeverIsKnownFromLongAgoIsFoundLater() {
        contacts += "Robin" to "(212) 555-0101"
        calls += "Kim" to "2125550103"
        recorder.start("test")
        settle()
        day()
        assertTrue(kept().isEmpty())
        val old = noon - 800 * DAY
        ledger.append(listOf(Entry.packed("phone.texts", old, old, 0, 1, Json.obj("way" to "in", "number" to "+12125550101"), "9@$old")))
        day()
        assertEquals(listOf<Any?>("Robin"), names().map { it.first })
    }

    @Test
    fun andTheOtherWayRound() {
        contacts += "Robin" to "(212) 555-0101"
        prefs.leave(Part.PERSON, "2125550101", true)
        recorder.start("test")
        settle()
        day()
        calls += "Robin" to "2125550199"
        day()
        assertTrue(kept("phone.calls").isEmpty() && kept().isEmpty())
    }

    /** G3, G4 */
    @Test
    fun withoutTheRightItWaitsAlsoWhenItIsTakenBack() {
        contacts += "Robin" to "(212) 555-0101"
        shadowOf(context as android.app.Application).denyPermissions(android.Manifest.permission.READ_CONTACTS)
        recorder.start("test")
        settle()
        fun state() = recorder.state.value.sources.single { it.source === source }
        assertEquals(State.WAITING to PhoneNeed.CONTACTS, state().state to state().need)
        assertTrue(asked.isEmpty() && kept().isEmpty())
        shadowOf(context).grantPermissions(android.Manifest.permission.READ_CONTACTS)
        day()
        assertEquals(State.WORKING, state().state)
        shadowOf(context).denyPermissions(android.Manifest.permission.READ_CONTACTS)
        asked.clear()
        day()
        assertEquals(State.WAITING, state().state)
        assertTrue(asked.isEmpty())
    }
}
