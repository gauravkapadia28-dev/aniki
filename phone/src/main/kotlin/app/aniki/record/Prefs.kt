package app.aniki.record

import android.content.Context
import android.net.Uri

/** The owner's few choices. Kept apart from the ledger, which holds only what was recorded. */
class Prefs(context: Context) {
    private val store = context.getSharedPreferences("choices", Context.MODE_PRIVATE)

    /** Whether to record at all. On from the first start; a pause holds through restarts. */
    var recording: Boolean
        get() = store.getBoolean("recording", true)
        set(value) = store.edit().putBoolean("recording", value).apply()

    fun isOn(source: String): Boolean = store.getBoolean("on.$source", true)

    fun turn(source: String, on: Boolean) = store.edit().putBoolean("on.$source", on).apply()

    /** The folder for backups, if one was picked. */
    var backupFolder: Uri?
        get() = store.getString("backup", null)?.let(Uri::parse)
        set(value) = store.edit().putString("backup", value?.toString()).apply()

    /** The folder in which Samsung Health leaves its exports, if the owner has shown it. */
    var exportFolder: Uri?
        get() = store.getString("export", null)?.let(Uri::parse)
        set(value) = store.edit().putString("export", value?.toString()).apply()

    /** How many kinds of health record may be read. Before Android 14 only Health Connect itself knows. */
    var healthGranted: Int
        get() = store.getInt("health", 0)
        set(value) = store.edit().putInt("health", value).apply()

    /** Permissions already asked for, so the app doesn't open a dialog that Android will no longer show. */
    var asked: Set<String>
        get() = store.getStringSet("asked", emptySet()).orEmpty()
        set(value) = store.edit().putStringSet("asked", value).apply()
}
