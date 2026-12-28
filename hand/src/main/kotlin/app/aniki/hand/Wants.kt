package app.aniki.hand

import android.content.Context
import android.os.Bundle
import app.aniki.core.App
import app.aniki.core.Door
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Aniki has told an app that helps it to do. It holds through restarts, and lapses when nobody asks any more. Each
 * app listens in its own way: [wanted] says whether anything it was told needs listening to, and [follow], which runs on
 * the main thread, starts or stops that.
 */
class Wants(private val context: Context, private val wanted: (Wants) -> Boolean, private val follow: () -> Unit) {
    private val store = context.getSharedPreferences("wants", Context.MODE_PRIVATE)

    fun on(door: Door): Boolean = store.getBoolean(door.id, false)

    /** Since when. What came while it was off is left alone, also when it is still on the screen. */
    fun since(door: Door): Long = store.getLong("${door.id}.since", 0)

    /** What the owner has left out. */
    val withoutApps: Set<String> get() = store.getStringSet("apps", emptySet()).orEmpty()
    val withoutPeople: Set<String> get() = store.getStringSet("people", emptySet()).orEmpty()

    /** Whether there is anything to listen for, and still someone who wants to know. */
    val listening: Boolean
        get() = wanted(this) && System.currentTimeMillis() - store.getLong("asked", 0) < A_WEEK &&
            runCatching { context.packageManager.getPackageInfo(App.ANIKI.id, 0) }.isSuccess

    /** The settings that came with the last order for [door], and are the door's own. */
    fun settings(door: Door): Bundle {
        val kept = JSONObject(store.getString("${door.id}.settings", null) ?: "{}")
        return Bundle().apply {
            for (name in kept.keys()) {
                val (kind, value) = kept.getJSONArray(name).let { it.getString(0) to it.get(1) }
                when (kind) {
                    "boolean" -> putBoolean(name, value as Boolean)
                    "int" -> putInt(name, "$value".toInt())
                    "long" -> putLong(name, "$value".toLong())
                    "float" -> putFloat(name, "$value".toFloat())
                    "double" -> putDouble(name, "$value".toDouble())
                    "string" -> putString(name, value as String)
                    "strings" -> (value as JSONArray).let { list -> putStringArrayList(name, ArrayList(List(list.length()) { list.getString(it) })) }
                }
            }
        }
    }

    fun tell(door: Door, on: Boolean, apps: Collection<String>, people: Collection<String>, settings: Bundle = Bundle()) {
        val now = System.currentTimeMillis()
        store.edit().apply { if (on && !on(door)) putLong("${door.id}.since", now) }
            .putBoolean(door.id, on).putStringSet("apps", apps.toSet()).putStringSet("people", people.toSet()).putLong("asked", now)
            .putString("${door.id}.settings", written(settings)).commit()
        context.mainExecutor.execute(follow)
    }

    /** Each setting with its kind, since Android's store knows fewer kinds than an order. One of another kind is passed over. */
    private fun written(settings: Bundle): String? {
        val out = JSONObject()
        for (name in settings.keySet()) {
            val (kind, value) = when (val v = settings.any(name)) {
                is Boolean -> "boolean" to v
                is Int -> "int" to "$v"
                is Long -> "long" to "$v"
                is Float -> "float" to "$v"
                is Double -> "double" to "$v"
                is String -> "string" to v
                is ArrayList<*> -> if (v.all { it is String }) "strings" to JSONArray(v) else continue
                else -> continue
            }
            out.put(name, JSONArray().put(kind).put(value))
        }
        return if (out.length() == 0) null else out.toString()
    }

    @Suppress("DEPRECATION")
    private fun Bundle.any(name: String): Any? = get(name)

    private companion object {
        /** An Aniki that hasn't asked for this long is broken or was stopped by its owner. Either way nobody is waiting. */
        const val A_WEEK = 7 * 24 * 60 * 60_000L
    }
}
