package app.aniki

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.TextMessages
import app.aniki.core.Texted
import app.aniki.record.Power
import app.aniki.record.Recorder
import app.aniki.record.State
import app.aniki.record.Time
import app.aniki.record.sources.Listening
import app.aniki.record.sources.Notifications
import app.aniki.record.sources.TextsKept
import app.aniki.store.Ledger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** R11 and R14, from the recorder's side. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MateTest {
    /** Plays the companion. */
    class Stand : ContentProvider() {
        override fun onCreate() = true

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
            check(method == "want")
            wanted[arg!!] = extras!!.getBoolean("on")
            return Bundle().apply {
                putInt("form", form)
                putString("box", box)
                putLong("busy_ms", 5)
            }
        }

        override fun query(uri: Uri, columns: Array<String>?, where: String?, having: Array<String>?, order: String?): Cursor {
            fun number(name: String) = uri.getQueryParameter(name)!!.toLong()
            val out = MatrixCursor(arrayOf("id", "stream", "t0", "t1", "zone", "n", "enc", "body", "key"))
            if (uri.lastPathSegment == "texts") {
                val some = texts.filter { it.at > number("at") || (it.at == number("at") && it.id > number("id")) }.take(number("limit").toInt())
                for (e in some.flatMap { TextMessages.entries(it, 570) }) out.addRow(arrayOf<Any?>(0, e.stream, e.t0, e.t1, e.zone, e.n, e.enc, e.body, e.key))
                out.extras = Bundle().apply {
                    putInt("seen", some.size)
                    putLong("at", some.lastOrNull()?.at ?: number("at"))
                    putLong("id", some.lastOrNull()?.id ?: number("id"))
                    putBoolean("more", some.size == number("limit").toInt())
                }
                return out
            }
            val door = uri.getQueryParameter("door")
            rows.removeAll { it.first == door && it.second[0] as Long <= number("stored") }
            for ((_, row) in rows.filter { it.first == door && it.second[0] as Long > number("after") }.take(few ?: number("limit").toInt())) out.addRow(row)
            return out
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, having: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, having: Array<String>?) = 0
    }

    companion object {
        private var box = "one"
        private var few: Int? = null
        private var form = 2
        private val wanted = HashMap<String, Boolean>()
        private val rows = ArrayList<Pair<String, Array<Any?>>>()
        private val texts = ArrayList<Texted>()
    }

    private class Hands(var wall: Long) : Time {
        override fun starts(context: Context): String? = null
        override fun now() = wall
        override fun up() = wall
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val noon = 1_797_908_400_000L // 22 December 2026, 03:00 UTC
    private val minute = 60_000L
    private val time = Hands(noon)
    private var off = emptySet<String>()
    private val texting = TextsKept()
    private val ledger = Ledger(context, "phone", "Test phone", "0.2", name = "mate.db") { time.wall }
    private val recorder = Recorder(context, ledger, listOf(Notifications(), Listening(), texting), "0.2", { it !in off }, time, { 50_000_000_000L }, { Power(90.0, charging = true, saver = false) })

    private fun install(listens: Boolean = true, reads: Boolean = true) {
        val door = ProviderInfo().apply {
            authority = "app.aniki.companion"
            packageName = "app.aniki.companion"
            name = Stand::class.java.name
        }
        Robolectric.buildContentProvider(Stand::class.java).create("app.aniki.companion")
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = "app.aniki.companion"
            providers = arrayOf(door)
            requestedPermissions = arrayOf(android.Manifest.permission.READ_SMS)
            requestedPermissionsFlags = intArrayOf(if (reads) PackageInfo.REQUESTED_PERMISSION_GRANTED else 0)
        })
        if (listens) Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "com.example.other/.Ears:app.aniki.companion/app.aniki.companion.Ears")
    }

    private var last = 0L

    private fun entry(door: String, stream: String, at: Long, said: String) {
        val e = Entry.packed(stream, at, at, 570, 1, """{"text":"$said"}""", "$said@$at")
        rows += door to arrayOf(++last, e.stream, e.t0, e.t1, e.zone, e.n, e.enc, e.body, e.key)
    }

    private fun end(door: String, from: Long, to: Long, seen: Int) {
        rows += door to arrayOf(++last, null, from, to, 0, seen, 0, null, null)
    }

    private fun round(after: Long = 15 * minute) {
        time.wall += after
        recorder.visit()
        settle()
        while (texting.busy) Thread.sleep(5) // on a thread of its own
        settle()
    }

    private fun settle() = shadowOf(recorder.handler.looper).idle()
    private fun states() = recorder.state.value.sources.associate { it.source.id to it.state }
    private fun stored(stream: String) = ledger.read(stream, 0, time.wall + minute).map { Entry.text(it.entry.enc, it.entry.body) }

    @After
    fun close() {
        ledger.close()
        box = "one"
        few = null
        form = 2
        wanted.clear()
        rows.clear()
        texts.clear()
    }

    @Test
    fun withoutTheCompanionTheRestGoesOn() {
        recorder.start("test")
        settle()
        assertEquals(setOf(State.MISSING), states().values.toSet())
        install(listens = false, reads = false)
        round()
        assertEquals("installed, it waits for a yes", setOf(State.WAITING), states().values.toSet())
        assertEquals("and is told nothing", 0, wanted.size)
    }

    @Test
    fun whatWasHeardIsStoredOnceUnderItsOwnTimes() {
        install()
        val from = noon - 40 * minute
        entry("notifications", "phone.notices", from, "a")
        entry("notifications", "phone.notice_words", from, "words of a")
        end("notifications", from, from + 30 * minute, 14)
        end("notifications", from + 35 * minute, from + 36 * minute, 2)
        entry("players", "phone.playing", from + minute, "tune")
        end("players", from, from + minute, 1)
        recorder.start("test")
        settle()
        round()
        assertEquals(1, stored("phone.notices").size)
        assertEquals(1, stored("phone.notice_words").size)
        assertEquals(1, stored("phone.playing").size)
        val reads = ledger.reads("notices")
        assertEquals("both stretches are in the log, with the times at which it listened", listOf(from + 35 * minute, from), reads.map { it.from })
        assertEquals(listOf(2L to 0L, 14L to 2L), reads.map { it.seen to it.kept })
        assertEquals("notifications", reads[0].door)
        assertEquals("notification access for the companion", reads[0].rights)

        round()
        round()
        assertEquals("nothing twice", 2, ledger.reads("notices").size)
        assertEquals("the companion keeps nothing that is stored here", 0, rows.size)
        assertEquals(State.WORKING, states()["notices"])
    }

    /** An older companion says less, and one from after this Aniki may say what nobody here understands. */
    @Test
    fun aCompanionOfAnotherVersionIsUnderstoodOrTold() {
        install()
        entry("players", "phone.playing", noon - minute, "tune")
        end("players", noon - minute, noon, 1)
        form = 1
        recorder.start("test")
        settle()
        round()
        assertEquals(1 to State.WORKING, stored("phone.playing").size to states()["playing"])
        form = 3
        recorder.stop("test")
        settle()
        recorder.start("test")
        settle()
        assertEquals(State.FAILING, states()["playing"])
    }

    @Test
    fun aLongStretchComesInSeveralAnswers() {
        install()
        few = 7
        repeat(100) { entry("notifications", "phone.notices", noon - minute + it, "n$it") }
        end("notifications", noon - minute, noon, 100)
        recorder.start("test")
        settle()
        round()
        assertEquals(100, stored("phone.notices").size)
        assertEquals(1, ledger.reads("notices").size)
    }

    @Test
    fun aBoxThatWasMadeAnewIsReadFromTheStart() {
        install()
        repeat(5) { entry("notifications", "phone.notices", noon - minute + it, "old$it") }
        end("notifications", noon - minute, noon, 5)
        recorder.start("test")
        settle()
        round()
        assertEquals(5, stored("phone.notices").size)
        // The companion was removed and installed again.
        box = "two"
        last = 0
        rows.clear()
        entry("notifications", "phone.notices", noon + minute, "new")
        end("notifications", noon + minute, noon + 2 * minute, 1)
        round()
        assertEquals(6, stored("phone.notices").size)
    }

    @Test
    fun switchedOffOrPausedItIsToldToStopListening() {
        install()
        recorder.start("test")
        settle()
        round()
        val all = mapOf("notifications" to true, "players" to true, "text_messages" to true)
        assertEquals(all, wanted)
        recorder.stop("the service was ended", goesOn = true)
        settle()
        assertEquals("while the recorder is down, the companion listens on", all, wanted)
        recorder.start("test")
        settle()
        recorder.stop("paused")
        settle()
        assertEquals(all.mapValues { false }, wanted)
        wanted.clear()
        off = setOf("notices")
        recorder.start("test")
        settle()
        round()
        assertEquals("one that is off from the start is told as well", mapOf("notifications" to false, "players" to true, "text_messages" to true), wanted)
    }

    @Test
    fun aStreamThatTheDoorDoesNotBringIsRefused() {
        install()
        entry("notifications", "phone.calls", noon, "somebody made this up")
        end("notifications", noon, noon, 1)
        recorder.start("test")
        settle()
        round()
        assertEquals(0, stored("phone.calls").size)
        assertTrue(recorder.state.value.sources.first { it.source.id == "notices" }.detail!!, "doesn't bring" in recorder.state.value.sources.first { it.source.id == "notices" }.detail!!)
    }

    @Test
    fun textsComeFromTheFirstOneOnAndOnlyOnce() {
        install()
        repeat(1_234) { texts += Texted(it + 1L, noon - 2_000 * minute + it * minute, out = it % 3 == 0, number = "5550100", text = "Number $it") }
        recorder.start("test")
        settle()
        round()
        assertEquals(1_234, stored("phone.texts").size)
        assertEquals(1_234, stored("phone.text_words").size)
        assertEquals("three answers, three lines in the log", 3, ledger.reads("texts").size)
        // Android showed one of yesterday's only now.
        texts += Texted(2_000, noon - 1_000 * minute, out = false, number = "5550101", text = "late")
        texts.sortWith(compareBy({ it.at }, { it.id }))
        round(24 * 60 * minute)
        assertEquals(1_235, stored("phone.texts").size)
    }
}
