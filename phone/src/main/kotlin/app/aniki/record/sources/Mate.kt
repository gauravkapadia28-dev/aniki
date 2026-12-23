package app.aniki.record.sources

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import app.aniki.core.App
import app.aniki.core.Door
import app.aniki.core.Entry
import app.aniki.core.Parcel
import app.aniki.record.Part

/**
 * The line to the companion, the other app that belongs to Aniki. It holds two rights that Android's guards against
 * fraud like least, hears notifications and reads texts, and hands over what may be stored. It answers nobody else.
 */
object Mate {
    private val APP = App.COMPANION.id
    private val EARS = ComponentName(APP, "$APP.Ears")
    private const val FORM = 1
    const val MANY = 500

    fun missing(context: Context): String? =
        if (runCatching { context.packageManager.getPackageInfo(APP, 0) }.isSuccess) null else "Aniki's companion isn't on this phone. The install script brings it along"

    /** Whether the owner has given it notification access. */
    fun hears(context: Context): Boolean = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        .split(':').any { ComponentName.unflattenFromString(it) == EARS }

    fun readsTexts(context: Context): Boolean = context.packageManager.checkPermission(android.Manifest.permission.READ_SMS, APP) == PackageManager.PERMISSION_GRANTED

    /** Where notification access is given. Older versions only have a page for all apps. */
    fun hearingPage(): Intent = if (Build.VERSION.SDK_INT >= 30) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, EARS.flattenToString())
    } else {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }

    fun ownPage(): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", APP, null))

    /** The box that things are fetched from, and how long the companion's processor has worked since it was started. */
    class Told(val box: String, val busyMs: Long)

    /** Says whether [door] is wanted, and what is left out. */
    fun want(context: Context, door: Door, on: Boolean, without: (Part) -> Set<String>): Told {
        val order = Bundle().apply {
            putBoolean("on", on)
            putStringArrayList("apps", ArrayList(without(Part.APP)))
            putStringArrayList("people", ArrayList(without(Part.PERSON)))
        }
        val answer = context.contentResolver.call(address(), "want", door.id, order) ?: error("the companion gave no answer")
        check(answer.getInt("form") == FORM) { "the companion is of another version. Run the install script once more" }
        return Told(checkNotNull(answer.getString("box")), answer.getLong("busy_ms"))
    }

    /** What the companion heard, from row [after] on. It takes out what is [stored] here by now. */
    fun heard(context: Context, door: Door, stored: Long, after: Long): List<Parcel.Row> =
        context.contentResolver.query(address("heard", "door" to door.id, "stored" to stored, "after" to after, "limit" to MANY), null, null, null, null).rows("the companion") {
            if (isNull(1)) Parcel.Row(getLong(0), null, getLong(2), getLong(3), getInt(5)) else Parcel.Row(getLong(0), entry())
        }

    /** Text messages, after number [id] of time [at]. */
    class Texts(val entries: List<Entry>, val seen: Int, val at: Long, val id: Long, val more: Boolean)

    fun texts(context: Context, at: Long, id: Long): Texts {
        val cursor = context.contentResolver.query(address("texts", "at" to at, "id" to id, "limit" to MANY), null, null, null, null) ?: error("the companion gave no answer")
        val how = cursor.extras
        return Texts(cursor.rows("the companion") { entry() }, how.getInt("seen"), how.getLong("at"), how.getLong("id"), how.getBoolean("more"))
    }

    private fun android.database.Cursor.entry() = Entry(getString(1), getLong(2), getLong(3), getInt(4), getInt(5), getInt(6), getBlob(7), text(8))

    private fun address(path: String = "", vararg wanted: Pair<String, Any>): Uri = Uri.Builder().scheme("content").authority(APP).appendPath(path)
        .apply { for ((name, value) in wanted) appendQueryParameter(name, "$value") }.build()
}
