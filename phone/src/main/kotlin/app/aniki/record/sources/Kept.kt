package app.aniki.record.sources

import android.content.Context
import android.database.Cursor
import android.net.Uri
import app.aniki.core.Door

/** Asks the store that [door] names, and no other. A store that gives no answer counts as a failure, not as an empty list. */
internal fun <T> Context.ask(
    door: Door, uri: Uri, columns: Array<String>, where: String? = null, having: Array<String>? = null, order: String? = null, read: Cursor.() -> T,
): List<T> {
    check(door.provider != null && uri.authority == door.provider) { "${door.id} does not lead there" }
    return contentResolver.query(uri, columns, where, having, order).rows(door.title, read)
}

/** Runs [read] on each row of an answer. */
internal fun <T> Cursor?.rows(what: String, read: Cursor.() -> T): List<T> {
    val cursor = this ?: error("$what gave no answer")
    return cursor.use { c ->
        val out = ArrayList<T>(c.count)
        while (c.moveToNext()) out += c.read()
        out
    }
}

internal fun Cursor.text(i: Int): String? = if (isNull(i)) null else getString(i)?.ifEmpty { null }

internal fun Cursor.long(i: Int): Long? = if (isNull(i)) null else getLong(i)
