package app.aniki.companion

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
 * The only way out of the companion. It opens for Aniki and for nobody else: for the app of that name, signed with the
 * same key.
 */
class Hatch : ContentProvider() {
    private val aide get() = Aide.of(checkNotNull(context))

    override fun onCreate() = true

    private fun guard() {
        val apps = checkNotNull(context).packageManager
        val known = callingPackage == App.ANIKI.id && apps.checkSignatures(App.ANIKI.id, App.COMPANION.id) == PackageManager.SIGNATURE_MATCH
        if (!known) throw SecurityException("The companion answers nobody but Aniki")
    }

    private fun door(id: String?): Door = Doors.all.firstOrNull { it.id == id && it.app == App.COMPANION } ?: throw IllegalArgumentException("no door called $id")

    /** Aniki says whether it wants what comes through a door, and what to leave out. It learns which box it will be asking. */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        guard()
        if (method != WANT) throw IllegalArgumentException("no order called $method")
        aide.wants.tell(door(arg), extras?.getBoolean("on") == true, extras?.getStringArrayList("apps").orEmpty(), extras?.getStringArrayList("people").orEmpty())
        return Bundle().apply {
            putInt("form", FORM)
            putString("box", aide.outbox.name)
            putLong("busy_ms", Process.getElapsedCpuTime())
        }
    }

    override fun query(uri: Uri, columns: Array<String>?, where: String?, having: Array<String>?, order: String?): Cursor {
        guard()
        val limit = uri.getQueryParameter("limit")?.toInt() ?: 500
        fun number(name: String) = uri.getQueryParameter(name)?.toLong() ?: 0
        val answer = MatrixCursor(COLUMNS)
        when (uri.lastPathSegment) {
            // What was heard, from row "after" on. What Aniki has stored already is taken out.
            "heard" -> {
                val door = door(uri.getQueryParameter("door"))
                (if (door == Doors.NOTICES) aide.notices else aide.players).close()
                aide.outbox.drop(door, number("stored"))
                for (row in aide.outbox.beyond(door, number("after"), limit)) {
                    answer.addRow(row.entry?.let { cells(row.id, it) } ?: arrayOf(row.id, null, row.from, row.to, 0, row.seen, 0, null, null))
                }
            }
            "texts" -> {
                if (!aide.wants.on(Doors.TEXTS)) throw IllegalStateException("texts are switched off")
                val some = Texts(checkNotNull(context)).after(number("at"), number("id"), limit, aide.wants.withoutPeople)
                for (entry in some.entries) answer.addRow(cells(0, entry))
                answer.extras = Bundle().apply {
                    putInt("seen", some.seen)
                    putLong("at", some.at)
                    putLong("id", some.id)
                    putBoolean("more", some.more)
                }
            }
            else -> throw IllegalArgumentException("nothing here at ${uri.path}")
        }
        return answer
    }

    private fun cells(id: Long, e: Entry): Array<Any?> = arrayOf(id, e.stream, e.t0, e.t1, e.zone, e.n, e.enc, e.body, e.key)

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, where: String?, having: Array<String>?): Int = throw UnsupportedOperationException()
    override fun delete(uri: Uri, where: String?, having: Array<String>?): Int = throw UnsupportedOperationException()

    companion object {
        const val WANT = "want"
        const val FORM = 1
        val COLUMNS = arrayOf("id", "stream", "t0", "t1", "zone", "n", "enc", "body", "key")
    }
}
