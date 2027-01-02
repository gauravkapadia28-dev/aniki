package app.aniki.companion

import android.app.Notification
import android.app.Person
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.database.Cursor
import android.media.AudioAttributes
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.hand.Outbox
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
import org.robolectric.shadows.PlaybackInfoBuilder
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.time.Duration

/** R13 and R14, with invented apps and people. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CompanionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val hatch = Robolectric.buildContentProvider(Hatch::class.java).create("app.aniki.companion").get()
    private val ears = Robolectric.buildService(Ears::class.java).create().get()
    private var asks: String? = "app.aniki"

    private fun install(key: String) = shadowOf(context.packageManager).installPackage(PackageInfo().apply {
        packageName = "app.aniki"
        @Suppress("DEPRECATION")
        signatures = arrayOf(Signature(key))
    })

    @Before
    @Suppress("DEPRECATION")
    fun withAniki() {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).signatures = arrayOf(Signature("a1"))
        install("a1")
    }

    @After
    fun letGo() {
        ears.onListenerDisconnected()
        Aide.of(context).outbox.close()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun want(door: String, on: Boolean = true, apps: List<String> = emptyList(), people: List<String> = emptyList()): Bundle {
        shadowOf(hatch).setCallingPackage(asks)
        val order = Bundle().apply {
            putBoolean("on", on)
            putStringArrayList("apps", ArrayList(apps))
            putStringArrayList("people", ArrayList(people))
        }
        return hatch.call("want", door, order).also { settle() }
    }

    private class Row(val id: Long, val stream: String?, val t0: Long, val t1: Long, val n: Int, val said: String?)

    private fun heard(stored: Long = 0, after: Long = stored, door: String = "notifications"): List<Row> {
        shadowOf(hatch).setCallingPackage(asks)
        return hatch.query(Uri.parse("content://app.aniki.companion/heard?door=$door&stored=$stored&after=$after"), null, null, null, null).rows()
    }

    private fun Cursor.rows() = use {
        List(count) {
            moveToNext()
            Row(getLong(0), getString(1), getLong(2), getLong(3), getInt(5), if (isNull(7)) null else Entry.text(getInt(6), getBlob(7)))
        }
    }

    /** Connects the listener and takes out the line about its first look, so that only what comes afterwards is there. */
    private fun connect() {
        ears.onListenerConnected()
        heard(stored = heard().single().id)
    }

    private fun post(title: String, text: String, app: String = "com.example.mail", id: Int = 1, kind: String? = Notification.CATEGORY_EMAIL, style: Notification.Style? = null) =
        letter(title, text, app, id, kind, style).also { ears.onNotificationPosted(it, null) }

    private fun letter(title: String, text: String, app: String = "com.example.mail", id: Int = 1, kind: String? = Notification.CATEGORY_EMAIL, style: Notification.Style? = null): StatusBarNotification {
        val n = Notification.Builder(context, "letters").setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle(title).setContentText(text).setCategory(kind).apply { style?.let(::setStyle) }.build()
        @Suppress("DEPRECATION")
        return StatusBarNotification(app, app, id, null, 10_100, 0, 0, n, UserHandle.getUserHandleForUid(10_100), System.currentTimeMillis())
    }

    @Test
    fun itAnswersNobodyButAniki() {
        asks = "com.example.nosy"
        assertThrows(SecurityException::class.java) { want("notifications") }
        assertThrows(SecurityException::class.java) { heard() }
        asks = null
        assertThrows(SecurityException::class.java) { want("notifications") }
        asks = "app.aniki"
        install("b2")
        assertThrows("one that was signed by somebody else", SecurityException::class.java) { heard() }
        install("a1")
        assertEquals(0, heard().size)
        assertThrows(IllegalArgumentException::class.java) { want("location") }
    }

    @Test
    fun itListensOnlyWhileAnikiWantsIt() {
        ears.onListenerConnected()
        assertNull("nobody has asked for anything yet", Ears.current)
        post("Robin", "One")
        assertEquals(0, heard().size)
        want("notifications")
        ears.onListenerConnected()
        post("Robin", "Two")
        want("notifications", on = false)
        post("Robin", "Three")
        val said = heard().mapNotNull { it.said }
        assertEquals("$said", 2, said.size)
        assertTrue("$said", said.any { "Two" in it } && said.none { "One" in it || "Three" in it })
        assertNull(Ears.current)
    }

    private fun plays(where: Int) = PlaybackInfoBuilder.newBuilder().setVolumeType(where).setAudioAttributes(AudioAttributes.Builder().build()).build()

    /** 78.5 */
    @Test
    fun aPlayerSaysWhetherItPlaysOnAnotherDevice() {
        val binder = Class.forName("android.media.session.ISessionController")
        val token = ReflectionHelpers.callConstructor(MediaSession.Token::class.java, ClassParameter.from(Int::class.javaPrimitiveType, 10_100), ClassParameter(binder, ReflectionHelpers.createDeepProxy(binder)))
        val player = MediaController(context, token)
        val shadow = shadowOf(player)
        shadow.setPackageName("com.example.player")
        shadow.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        shadow.setPlaybackInfo(plays(MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL))
        shadowOf(context.getSystemService(MediaSessionManager::class.java)).addController(player)
        want("players")
        ears.onListenerConnected()
        fun said() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2)).let { heard(door = "players").mapNotNull { it.said } }
        assertTrue(said().toString(), """"elsewhere":false""" in said().single())
        val away = plays(MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE)
        shadow.setPlaybackInfo(away)
        shadow.callbacks.forEach { it.onAudioInfoChanged(away) }
        assertTrue(said().toString(), said().size == 2 && """"elsewhere":true""" in said().last())
    }

    @Test
    fun whatCameWhileItWasOffIsLeftAlone() {
        want("notifications")
        want("notifications", on = false)
        val quiet = letter("Robin", "While it was off")
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(1))
        Thread.sleep(5)
        want("notifications")
        ears.onListenerConnected()
        // It is still on the screen.
        ears.onNotificationPosted(quiet, null)
        post("Robin", "Afterwards", id = 2)
        val said = heard().mapNotNull { it.said }
        assertTrue("$said", said.any { "Afterwards" in it } && said.none { "While it was off" in it })
    }

    /** T1 */
    @Test
    fun aLookAtTheScreenIsLoggedEvenIfItBringsNothing() {
        want("notifications")
        val before = System.currentTimeMillis()
        ears.onListenerConnected()
        val row = heard().single()
        assertEquals(null to 0, row.stream to row.n)
        assertTrue(row.t0 >= before && row.t1 == row.t0)
        assertEquals("once", 0, heard(stored = row.id).size)
        want("players")
        assertEquals("players as well", listOf(null to 0), heard(door = "players").map { it.stream to it.n })
    }

    @Test
    fun whatAnikiHasStoredIsTakenOut() {
        want("notifications")
        connect()
        val one = post("Robin", "The minutes")
        post("Robin", "The minutes")
        ears.onNotificationRemoved(one, null, 1)
        val rows = heard()
        assertEquals(listOf("phone.notices", "phone.notice_words", "phone.notices_gone", null), rows.map { it.stream })
        assertTrue(""""from":"Robin"""" in rows[0].said!! && "minutes" !in rows[0].said!!)
        assertTrue("minutes" in rows[1].said!!)
        assertTrue(""""how":"opened"""" in rows[2].said!!)
        assertEquals("three were heard", 3, rows[3].n)
        assertTrue(rows[3].t0 <= rows[3].t1)
        assertEquals("asked again before anything was stored, it is still there", 4, heard().size)
        assertEquals("read on from the middle", 2, heard(stored = 0, after = rows[1].id).size)
        assertEquals(0, heard(stored = rows[3].id).size)
        assertEquals("and stays away", 0, heard().size)
    }

    @Test
    fun secretsNeverComeToLieInTheBox() {
        want("notifications")
        ears.onListenerConnected()
        post("482913 is your code", "Never share it. Card 4111 1111 1111 1111. Password: hunter2", app = "com.example.bank", kind = Notification.CATEGORY_MESSAGE)
        Aide.of(context).notices.close()
        val bytes = Aide.of(context).outbox.readableDatabase.rawQuery("SELECT enc, body FROM item WHERE stream IS NOT NULL", null).use { c -> List(c.count) { c.moveToNext(); Entry.text(c.getInt(0), c.getBlob(1)) } }.joinToString()
        assertFalse(bytes, "482913" in bytes || "4111" in bytes || "hunter2" in bytes)
        assertTrue(bytes, "[code]" in bytes && "[card]" in bytes && "[password]" in bytes)
    }

    @Test
    fun aConversationIsTakenApartIntoItsMessages() {
        want("notifications")
        ears.onListenerConnected()
        val sam = Person.Builder().setName("Sam").setKey("sam").build()
        val self = Person.Builder().setName("Me").setKey("me").build()
        // Only messages from the time since it listens; what was written before stays out.
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(1))
        val since = Aide.of(context).wants.since(app.aniki.core.Doors.NOTICES)
        val at = since + 10_000
        val chat = Notification.MessagingStyle(self).setConversationTitle("Reading circle").setGroupConversation(true)
            .addMessage("Long ago", since - 5_000, sam).addMessage("Are you there?", at - 2_000, sam).addMessage("Yes", at - 1_000, self)
        post("Reading circle", "Yes", app = "com.example.chat", kind = Notification.CATEGORY_MESSAGE, style = chat)
        val said = heard().filter { it.stream == "phone.notices" }
        assertEquals(listOf(at - 2_000, at - 1_000), said.map { it.t0 })
        assertTrue(said[0].said, """"from":"Sam"""" in said[0].said!! && """"chat":"Reading circle"""" in said[0].said!!)
        assertTrue(said[1].said, """"own":true""" in said[1].said!! && "from" !in said[1].said!!)
    }

    @Test
    fun whoIsLeftOutLeavesNoTrace() {
        want("notifications", apps = listOf("com.example.private"), people = listOf("Sam"))
        connect()
        val one = post("Robin", "Hello", app = "com.example.private")
        val other = post("Sam", "Hello", id = 2)
        ears.onNotificationRemoved(one, null, 2)
        ears.onNotificationRemoved(other, null, 2)
        assertEquals("only that something was heard", listOf(null to 4), heard().map { it.stream to it.n })
        want("notifications")
        post("Sam", "Hello again", id = 2)
        assertTrue(heard().any { it.said?.contains("Hello again") == true })
    }

    @Test
    fun withoutAnikiItStopsByItself() {
        want("notifications")
        ears.onListenerConnected()
        shadowOf(context.packageManager).deletePackage("app.aniki")
        post("Robin", "Hello")
        assertNull(Ears.current)
        assertFalse(Aide.of(context).wants.listening)
        Aide.of(context).notices.close()
        val rows = Aide.of(context).outbox.beyond(app.aniki.core.Doors.NOTICES, 0, 10)
        assertEquals("what came then was neither kept nor counted", listOf(null to 0), rows.map { it.entry to it.seen })
    }

    @Test
    fun whatWasLeftOpenIsClosedAfterwards() {
        want("notifications")
        connect()
        post("Robin", "Hello")
        // The companion is ended before anyone fetches, and starts again.
        val again = Outbox(context)
        again.mend(app.aniki.core.Doors.NOTICES)
        val rows = again.beyond(app.aniki.core.Doors.NOTICES, 0, 100)
        assertEquals(3, rows.size)
        assertNull(rows.last().entry)
        assertEquals(2, rows.last().seen)
        again.mend(app.aniki.core.Doors.NOTICES)
        assertEquals("once is enough", 3, again.beyond(app.aniki.core.Doors.NOTICES, 0, 100).size)
        again.close()
    }
}
