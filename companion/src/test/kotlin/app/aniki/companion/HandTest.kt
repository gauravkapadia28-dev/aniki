package app.aniki.companion

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.hand.Wants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What an update finds from 0.4.133, and the settings that an order may carry for one door (R14). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HandTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val hatch = Robolectric.buildContentProvider(Hatch::class.java).create("app.aniki.companion").get()

    @Before
    @Suppress("DEPRECATION")
    fun withAniki() {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).signatures = arrayOf(Signature("a1"))
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = "app.aniki"
            signatures = arrayOf(Signature("a1"))
        })
        shadowOf(hatch).setCallingPackage("app.aniki")
    }

    @After
    fun letGo() {
        Aide.of(context).outbox.close()
    }

    /** The statements of 0.4.133, as they were. */
    private fun oldBox() = context.openOrCreateDatabase("outbox.db", Context.MODE_PRIVATE, null).use { db ->
        db.execSQL("CREATE TABLE box(name TEXT NOT NULL)")
        db.execSQL("INSERT INTO box(name) VALUES(?)", arrayOf("abcd1234"))
        db.execSQL(
            """CREATE TABLE item(id INTEGER PRIMARY KEY AUTOINCREMENT, door TEXT NOT NULL, stream TEXT, t0 INTEGER NOT NULL, t1 INTEGER NOT NULL,
                zone INTEGER NOT NULL, n INTEGER NOT NULL, enc INTEGER NOT NULL, body BLOB, key TEXT)""",
        )
        db.execSQL("CREATE INDEX item_by_door ON item(door, id)")
        fun insert(vararg values: Any?) = db.execSQL("INSERT INTO item(door, stream, t0, t1, zone, n, enc, body, key) VALUES(?,?,?,?,?,?,?,?,?)", values)
        insert("notifications", "phone.notices", 1000L, 1000L, 60, 1, 0, "first".toByteArray(), "one")
        insert("notifications", null, 1000L, 2000L, 0, 3, 0, null, null)
        // Left open: the update ended the old app before anything closed it.
        insert("notifications", "phone.notices", 3000L, 3000L, 60, 1, 0, "second".toByteArray(), null)
        db.version = 1
    }

    @Test
    fun theOldBoxGoesOn() {
        oldBox()
        val answer = hatch.call("want", "notifications", Bundle().apply { putBoolean("on", true) })
        assertEquals(2, answer.getInt("form"))
        assertEquals("abcd1234", answer.getString("box"))
        fun heard(stored: Long) = hatch.query(Uri.parse("content://app.aniki.companion/heard?door=notifications&stored=$stored&after=$stored"), null, null, null, null)!!.use { c ->
            List(c.count) {
                c.moveToNext()
                listOf(c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3), c.getInt(4), c.getInt(5), if (c.isNull(7)) null else Entry.text(c.getInt(6), c.getBlob(7)), c.getString(8)).joinToString("|")
            }
        }
        assertEquals(
            listOf(
                "1|phone.notices|1000|1000|60|1|first|one",
                "2|null|1000|2000|0|3|null|null",
                "3|phone.notices|3000|3000|60|1|second|null",
                "4|null|3000|3000|0|1|null|null",
            ),
            heard(0),
        )
        assertEquals("what is stored is taken out", listOf("3", "4"), heard(2).map { it.substringBefore('|') })
    }

    @Test
    fun theOldOrdersStillHold() {
        context.getSharedPreferences("wants", Context.MODE_PRIVATE).edit()
            .putBoolean("notifications", true).putLong("notifications.since", 1234).putStringSet("apps", setOf("com.example.private"))
            .putStringSet("people", setOf("Sam")).putLong("asked", System.currentTimeMillis()).commit()
        val wants = Aide.of(context).wants
        assertTrue(wants.on(Doors.NOTICES))
        assertFalse(wants.on(Doors.PLAYERS))
        assertEquals(1234L, wants.since(Doors.NOTICES))
        assertEquals(setOf("com.example.private"), wants.withoutApps)
        assertEquals(setOf("Sam"), wants.withoutPeople)
        assertTrue(wants.listening)
        assertTrue(wants.settings(Doors.NOTICES).isEmpty)
    }

    @Test
    fun itKnowsNoOrderOfTheReaders() {
        assertThrows(IllegalArgumentException::class.java) { hatch.call("end", null, null) }
    }

    @Test
    fun theSettingsOfADoorAreKeptForIt() {
        hatch.call("want", "notifications", Bundle().apply {
            putBoolean("on", true)
            putStringArrayList("apps", ArrayList())
            putBoolean("often", true)
            putInt("lines", 3)
            putLong("most", 5_000_000_000)
            putFloat("share", 0.5f)
            putDouble("rate", 0.1)
            putString("name", "quiet")
            putStringArrayList("words", arrayListOf("b", "a", "b"))
            putByteArray("odd", byteArrayOf(1))
        })
        hatch.call("want", Doors.PLAYERS.id, Bundle().apply { putBoolean("on", false); putInt("lines", 7) })
        shadowOf(Looper.getMainLooper()).idle()
        // Read anew, as after a restart.
        val wants = Wants(context, { false }) {}
        val kept = wants.settings(Doors.NOTICES)
        assertEquals(setOf("often", "lines", "most", "share", "rate", "name", "words"), kept.keySet())
        assertTrue(kept.getBoolean("often"))
        assertEquals(3, kept.getInt("lines"))
        assertEquals(5_000_000_000, kept.getLong("most"))
        assertEquals(0.5f, kept.getFloat("share"), 0f)
        assertEquals(0.1, kept.getDouble("rate"), 0.0)
        assertEquals("quiet", kept.getString("name"))
        assertEquals(listOf("b", "a", "b"), kept.getStringArrayList("words"))
        assertEquals(7, wants.settings(Doors.PLAYERS).getInt("lines"))
        hatch.call("want", "notifications", Bundle().apply { putBoolean("on", true) })
        assertTrue("an order without settings leaves none", wants.settings(Doors.NOTICES).isEmpty)
        assertEquals(7, wants.settings(Doors.PLAYERS).getInt("lines"))
        assertNull(context.getSharedPreferences("wants", Context.MODE_PRIVATE).getString("notifications.settings", null))
    }
}
