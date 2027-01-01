package app.aniki

import android.Manifest.permission
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.State
import app.aniki.record.sources.Recordings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 72.9, G2, G3, T5: when an invented owner recorded something. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordingsTest {
    /** Plays the phone's list of sound files, and notes what it was asked for. */
    class Shelf : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, having: Array<String>?, order: String?): Cursor {
            asked += "$uri ${columns!!.joinToString(",")} $where"
            return MatrixCursor(columns).apply { rows.forEach { addRow(it) } }
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle = Bundle().apply { putString(Intent.EXTRA_TEXT, version) }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, having: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, having: Array<String>?) = 0
    }

    private companion object {
        val rows = ArrayList<Array<Any?>>()
        val asked = ArrayList<String>()
        var version = "one"
    }

    private var out = emptySet<String>()
    private val one = Lone(Recordings()) { if (it == Part.APP) out else emptySet() }

    init {
        Robolectric.buildContentProvider(Shelf::class.java).create("media")
    }

    private fun allow() = shadowOf(one.app).grantPermissions(permission.READ_MEDIA_AUDIO)

    /** Recorded so many [days] before noon. Android may have put it on its list later than that, if it had to write the list anew. */
    private fun tape(id: Long, days: Long, ms: Long?, app: String? = "com.example.recorder", listed: Long = days) {
        rows += arrayOf(id, (Lone.NOON - listed * Lone.DAY) / 1000, ms, app, (Lone.NOON - days * Lone.DAY) / 1000)
    }

    @After
    fun away() {
        rows.clear()
        asked.clear()
        version = "one"
    }

    @Test
    fun eachOneIsKeptOnceWithItsLength() {
        allow()
        tape(7, 3, 95_400)
        tape(9, 1, null, null)
        one.start()
        assertEquals(State.WORKING to null, one.standing.state to one.standing.detail)
        assertEquals(listOf(mapOf("length_s" to 95L, "app" to "com.example.recorder"), emptyMap()), one.kept())
        assertEquals(listOf("You recorded 2 min of sound. With Recorder", "You made a sound recording"), one.words())
        assertEquals("only what a recorder made is asked for, and no name of a file", "content://media/external/audio/media _id,date_added,duration,owner_package_name,date_modified is_recording = 1", asked.single())
        one.round(Lone.DAY)
        assertEquals("a second look brings nothing twice", 2 to 2, asked.size to one.kept().size)
    }

    /** After a repair, or an update of Android. Then the files are as old as before, and everything else about them is new. */
    @Test
    fun aListThatWasWrittenAnewBringsNothingTwice() {
        allow()
        tape(7, 3, 95_400)
        tape(9, 1, 2_000)
        one.start()
        val old = one.entries().first { it.key!!.startsWith("7@") }
        one.ledger.erase(one.ledger.read("phone.recordings", old.t0, old.t0).map { it.id }.toSet(), emptyList(), emptyList(), one.now, 0)
        rows.clear()
        version = "two"
        tape(1, 3, 95_400, listed = -1)
        tape(2, 1, 2_000, listed = -1)
        tape(3, -2, 1_000, listed = -3)
        repeat(2) { one.round(3 * Lone.DAY) }
        assertEquals("nor what was erased, and a new one comes in", listOf(2L, 1L), one.kept().map { it["length_s"] })
        assertEquals("with the time at which it was made", Lone.NOON + 2 * Lone.DAY, one.entries().last().t0)
    }

    @Test
    fun withoutAnyItAsksOnceAWeek() {
        allow()
        one.start()
        assertEquals("None so far", one.standing.source.word)
        one.round(Lone.DAY)
        one.stop()
        one.start()
        assertEquals("also after a restart", 1 to "None so far", asked.size to one.standing.source.word)
        tape(7, -2, 60_000)
        one.round(6 * Lone.DAY)
        assertEquals(2 to 1, asked.size to one.kept().size)
        one.round(Lone.DAY)
        assertEquals("now once a day again", 3, asked.size)
    }

    @Test
    fun anAppThatIsLeftOutLeavesNothing() {
        allow()
        out = setOf("com.example.recorder")
        tape(7, 3, 95_400)
        tape(8, 2, 5_000, "com.example.notes")
        // Made with an app that was removed since, and nobody knows which.
        tape(9, 1, 5_000, null)
        one.start()
        assertEquals(listOf("com.example.notes"), one.kept().map { it["app"] })
    }

    @Test
    fun withNothingAllowedItWaits() {
        tape(7, 3, 95_400)
        one.start()
        assertEquals(State.WAITING to PhoneNeed.RECORDINGS, one.standing.state to one.standing.need)
        assertEquals(0 to 0, asked.size to one.kept().size)
    }
}
