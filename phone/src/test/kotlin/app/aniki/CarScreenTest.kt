package app.aniki

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import app.aniki.record.State
import app.aniki.record.sources.CarScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 78.1, G3: the phone on the car's screen. It needs no right, so all of this is with nothing allowed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CarScreenTest {
    /** Plays Android Auto. */
    class Stand : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, having: Array<String>?, order: String?): Cursor? =
            if (shut) null else MatrixCursor(arrayOf("CarConnectionState")).apply { state?.let { addRow(arrayOf(it)) } }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, having: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, having: Array<String>?) = 0
    }

    private companion object {
        const val STORE = "androidx.car.app.connection"
        var state: Int? = 0
        var shut = false
    }

    private val one = Lone(CarScreen())

    private fun install() {
        Robolectric.buildContentProvider(Stand::class.java).create(STORE)
        shadowOf(one.app.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.example.auto"
            providers = arrayOf(ProviderInfo().apply {
                authority = STORE
                packageName = "com.example.auto"
                name = Stand::class.java.name
            })
        })
    }

    private fun tell(now: Int?) {
        state = now
        one.app.sendBroadcast(Intent("$STORE.action.CAR_CONNECTION_UPDATED"))
        one.settle()
        one.round()
    }

    @After
    fun asBefore() {
        state = 0
        shut = false
    }

    /** Any app can send the call, and Android Auto may be in the middle of an update. Neither may end the recorder. */
    @Test
    fun withoutAnAnswerItAsksAgainOnTheNextRound() {
        install()
        one.start()
        shut = true
        state = 2
        one.app.sendBroadcast(Intent("$STORE.action.CAR_CONNECTION_UPDATED"))
        one.settle()
        assertEquals(State.WORKING, one.standing.state)
        shut = false
        one.round()
        one.round()
        assertEquals(listOf("no", "screen"), one.kept().map { it["is"] })
    }

    @Test
    fun eachChangeIsStoredOnce() {
        install()
        one.start()
        for (now in listOf(2, 2, 0, 1)) tell(now)
        assertEquals(listOf("no", "screen", "no", "built_in"), one.kept().map { it["is"] })
        assertEquals("The phone was on the car's screen", one.words()[1])
        tell(null)
        tell(77)
        assertEquals("an answer that nobody knows says nothing", 4, one.kept().size)
        assertEquals(State.WORKING, one.standing.state)
        one.stop()
        tell(2)
        assertEquals(4, one.kept().size)
        one.start()
        assertEquals("what changed meanwhile is seen at the start", "screen", one.kept().last()["is"])
    }

    @Test
    fun withoutAndroidAutoItSaysSo() {
        one.start()
        assertEquals(State.MISSING to "Android Auto isn't on this phone", one.standing.state to one.standing.detail)
        assertEquals(0, one.kept().size)
        install()
        one.round()
        assertEquals("and once it is there, it is asked", listOf("no"), one.kept().map { it["is"] })
    }
}
