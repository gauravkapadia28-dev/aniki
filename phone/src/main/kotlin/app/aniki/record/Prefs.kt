package app.aniki.record

import android.content.Context
import android.net.Uri
import app.aniki.record.sources.Reading
import java.util.Base64

/** The owner's few choices. Kept apart from the ledger, which holds only what was recorded. */
class Prefs(context: Context) {
    private val store = context.getSharedPreferences("choices", Context.MODE_PRIVATE)

    /** Whether to record at all. On from the first start; a pause holds through restarts. */
    var recording: Boolean
        get() = store.getBoolean("recording", true)
        set(value) = store.edit().putBoolean("recording", value).apply()

    fun isOn(source: String): Boolean = store.getBoolean("on.$source", true)

    fun turn(source: String, on: Boolean) = store.edit().putBoolean("on.$source", on).apply()

    /** What is left out of the sources, by the names they give it. */
    fun without(part: Part): Set<String> = store.getStringSet("without.${part.name}", emptySet()).orEmpty()

    fun leave(part: Part, name: String, out: Boolean) {
        val all = if (out) without(part) + name else without(part) - name
        store.edit().putStringSet("without.${part.name}", all).apply()
        // With nobody left out, the note about them has no reason to stay.
        if (part == Part.PERSON && all.isEmpty()) alike = emptyMap()
    }

    /** By what other names and numbers those go who are left out, as the phone's contacts had it. It stands here because nothing about them goes into the ledger. */
    var alike: Map<String, Set<String>>
        get() = store.getStringSet("alike", emptySet()).orEmpty().map { it.split(BETWEEN, limit = 2) }.groupBy({ it[0] }, { it[1] }).mapValues { it.value.toSet() }
        set(value) = store.edit().putStringSet("alike", value.flatMapTo(HashSet()) { (who, all) -> all.map { "$who$BETWEEN$it" } }).apply()

    /** Whether the screens ask for the phone's lock after a minute away. */
    var guarded: Boolean
        get() = store.getBoolean("guarded", true)
        set(value) = store.edit().putBoolean("guarded", value).apply()

    /** The folder for backups, if one was picked. */
    var backupFolder: Uri?
        get() = store.getString("backup", null)?.let(Uri::parse)
        set(value) = store.edit().putString("backup", value?.toString()).apply()

    /**
     * How the backups are locked: [locks] can lock them and not open them. [key] is what opens them, itself locked with the
     * passphrase, as it lies beside the backups in a file of its own.
     */
    class Lock(val locks: String, val key: ByteArray, val since: Long)

    /** Null until the owner has chosen a passphrase. */
    var lock: Lock?
        get() = store.getString("lock", null)?.let {
            Lock(it, Base64.getDecoder().decode(store.getString("lock.key", "")), store.getLong("lock.since", 0))
        }
        set(value) {
            store.edit()
                .putString("lock", value?.locks)
                .putString("lock.key", value?.let { Base64.getEncoder().encodeToString(it.key) })
                .putLong("lock.since", value?.since ?: 0)
                .commit()
        }

    /** How files with the same columns are read, by the sign of the table. */
    fun reading(sign: String): Reading? = store.getString("columns.$sign", null)?.split('|', limit = 3)?.let { (time, end, name) -> Reading(name, time.toInt(), end.toIntOrNull()) }

    fun remember(sign: String, how: Reading) = store.edit().putString("columns.$sign", "${how.time}|${how.end ?: ""}|${how.name}").apply()

    /** What the owner is called in the conversations they have added. */
    var selves: Set<String>
        get() = store.getStringSet("selves", emptySet()).orEmpty()
        set(value) = store.edit().putStringSet("selves", value).apply()

    /** Of when the backup is that the owner last copied to a computer. */
    var copied: Long
        get() = store.getLong("copied", 0)
        set(value) = store.edit().putLong("copied", value).apply()

    /** The folder in which Samsung Health leaves its exports, if the owner has shown it. */
    var exportFolder: Uri?
        get() = store.getString("export", null)?.let(Uri::parse)
        set(value) = store.edit().putString("export", value?.toString()).apply()

    /** How many kinds of health record may be read. Before Android 14 only Health Connect itself knows. */
    var healthGranted: Int
        get() = store.getInt("health", 0)
        set(value) = store.edit().putInt("health", value).apply()

    /** What was already asked for, so the app neither asks twice by itself nor opens a dialog that Android will no longer show. */
    var asked: Set<String>
        get() = store.getStringSet("asked", emptySet()).orEmpty()
        set(value) = store.edit().putStringSet("asked", value).apply()

    /** What was allowed at some time. When it no longer is, the owner has taken it back. */
    var had: Set<String>
        get() = store.getStringSet("had", emptySet()).orEmpty()
        set(value) = store.edit().putStringSet("had", value).apply()

    /** Whether to ask for [need] on the first screen: only for what was never asked for and never allowed. */
    fun asks(need: PhoneNeed): Boolean = need.action != null && need.id !in asked && (need.forItself || need.id !in had)

    /** Remembers what is allowed now. What Android itself took back, such as the battery setting after an update, may be asked for once more. */
    fun note(context: Context) {
        val met = PhoneNeed.entries.filter { it.met(context) }
        val now = had + met.map { it.id }
        if (now != had) had = now
        val again = asked - met.filter { it == PhoneNeed.BATTERY }.map { it.id }.toSet()
        if (again != asked) asked = again
    }

    private companion object {
        /** No name has this sign in it. */
        const val BETWEEN = '\u001f'
    }
}
