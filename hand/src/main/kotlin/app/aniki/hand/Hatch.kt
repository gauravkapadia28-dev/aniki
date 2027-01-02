package app.aniki.hand

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.Process
import app.aniki.core.App
import app.aniki.core.Door
import app.aniki.core.Doors
import app.aniki.core.Entry

/**
 * The only way out of an app that helps Aniki. It opens for Aniki and for nobody else: for the app of that name, signed
 * with the same key. Nothing that an app adds is reached before that is checked.
 */
abstract class Hatch : ContentProvider() {
    /** The app that this is the way out of. */
    protected abstract val app: App
    protected abstract val box: Outbox
    protected abstract val wants: Wants

    /** The number of the form in which this app says things. It goes up when an entry gets something that an older Aniki doesn't know. */
    protected open val form: Int get() = 1

    /** Puts what is still being counted for [door] into the box, before it is handed over. */
    protected abstract fun close(door: Door)

    /** What an app answers beyond "heard", at most [limit] rows of it. Null if there is nothing at [uri]. */
    protected open fun more(uri: Uri, limit: Int): Cursor? = null

    /** What an app understands from Aniki beyond "want". Null if it knows no order called [method]. */
    protected open fun order(method: String, arg: String?, extras: Bundle?): Bundle? = null

    final override fun onCreate() = true

    private fun guard() {
        val apps = checkNotNull(context).packageManager
        val known = callingPackage == App.ANIKI.id && apps.checkSignatures(App.ANIKI.id, app.id) == PackageManager.SIGNATURE_MATCH
        if (!known) throw SecurityException("${app.id} answers nobody but Aniki")
    }

    private fun door(id: String?): Door = Doors.all.firstOrNull { it.id == id && it.app == app } ?: throw IllegalArgumentException("no door called $id")

    /** Aniki says whether it wants what comes through a door, and what to leave out. It learns which box it will be asking. */
    final override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        guard()
        if (method != WANT) return order(method, arg, extras) ?: throw IllegalArgumentException("no order called $method")
        val settings = Bundle(extras ?: Bundle.EMPTY).apply { ORDER.forEach(::remove) }
        wants.tell(door(arg), extras?.getBoolean("on") == true, extras?.getStringArrayList("apps").orEmpty(), extras?.getStringArrayList("people").orEmpty(), settings)
        return Bundle().apply {
            putInt("form", form)
            putString("box", box.name)
            putLong("busy_ms", Process.getElapsedCpuTime())
        }
    }

    final override fun query(uri: Uri, columns: Array<String>?, where: String?, having: Array<String>?, order: String?): Cursor {
        guard()
        val limit = uri.getQueryParameter("limit")?.toInt() ?: 500
        if (uri.lastPathSegment != "heard") return more(uri, limit) ?: throw IllegalArgumentException("nothing here at ${uri.path}")
        // What was heard, from row "after" on. What Aniki has stored already is taken out.
        fun number(name: String) = uri.getQueryParameter(name)?.toLong() ?: 0
        val door = door(uri.getQueryParameter("door"))
        close(door)
        box.drop(door, number("stored"))
        val answer = MatrixCursor(COLUMNS)
        for (row in box.beyond(door, number("after"), limit)) {
            answer.addRow(row.entry?.let { cells(row.id, it) } ?: arrayOf(row.id, null, row.from, row.to, 0, row.seen, 0, null, null))
        }
        return answer
    }

    /** One entry as a row under [COLUMNS]. */
    protected fun cells(id: Long, e: Entry): Array<Any?> = arrayOf(id, e.stream, e.t0, e.t1, e.zone, e.n, e.enc, e.body, e.key)

    final override fun getType(uri: Uri): String? = null
    final override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    final override fun update(uri: Uri, values: ContentValues?, where: String?, having: Array<String>?): Int = throw UnsupportedOperationException()
    final override fun delete(uri: Uri, where: String?, having: Array<String>?): Int = throw UnsupportedOperationException()

    companion object {
        const val WANT = "want"
        val COLUMNS = arrayOf("id", "stream", "t0", "t1", "zone", "n", "enc", "body", "key")

        /** What every order holds. All else in it is the door's own. */
        private val ORDER = listOf("on", "apps", "people")
    }
}
