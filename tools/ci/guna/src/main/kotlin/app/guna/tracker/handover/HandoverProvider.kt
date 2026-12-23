package app.guna.tracker.handover

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The door that Guna is to have, as the product document describes it, with invented entries behind it. The cable gives
 * the orders: `content call --uri content://app.guna.tracker.handover --method open`.
 */
class HandoverProvider : ContentProvider() {
    private val store by lazy { context!!.getSharedPreferences("stand-in", 0) }
    private var rows: JSONArray
        get() = JSONArray(store.getString("rows", "[]"))
        set(value) = store.edit().putString("rows", value.toString()).apply()

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (Binder.getCallingUid() !in setOf(Process.ROOT_UID, Process.SHELL_UID)) throw SecurityException("only the cable gives orders here")
        when (method) {
            "open" -> store.edit().putBoolean("open", true).apply()
            "shut" -> store.edit().putBoolean("open", false).apply()
            // Some days of entries. The number says how many.
            "fill" -> rows = JSONArray().also { all -> repeat(arg!!.toInt()) { all.put(invent(it)) } }
            // The first one is corrected, the second withdrawn.
            "change" -> rows = rows.also { all ->
                all.put(copy(all.getJSONObject(0)).put("version", 2).put("payload", """{"portion":"small"}"""))
                all.put(copy(all.getJSONObject(1)).put("version", 2).put("retracted", 1))
            }
            // The same entries in another order and under another name, as after a restore.
            "restore" -> {
                rows = rows.let { all -> JSONArray((all.length() - 1 downTo 0).map(all::getJSONObject)) }
                store.edit().putString("book", "restored").apply()
            }
            else -> error("no order called $method")
        }
        return Bundle.EMPTY
    }

    private fun copy(row: JSONObject) = JSONObject(row.toString())

    private fun invent(i: Int): JSONObject {
        val at = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(i.toLong(), ChronoUnit.HOURS)
        val (kind, payload) = when (i % 4) {
            0 -> "food" to """{"portion":"usual","temperature":"warm"}"""
            1 -> "mood_moment" to """{"mood":1}"""
            2 -> "medicine_dose" to """{"medicine_id":${1 + i % 3},"taken":true}"""
            else -> "note" to """{"text":"Invented words, number $i"}"""
        }
        return JSONObject().put("entry", "entry-$i").put("version", 1).put("kind", kind).put("payload", payload).put("start", "$at").put("end", "${at.plusSeconds(600)}")
            .put("precision", "within_30min").put("tz", "UTC").put("logged", "${at.plusSeconds(900)}").put("source", "manual").put("backfilled", 0).put("retracted", 0)
    }

    override fun query(uri: Uri, columns: Array<String>?, where: String?, having: Array<String>?, order: String?): Cursor {
        val guests = context!!.packageManager
        val known = callingPackage == GUEST && guests.hasSigningCertificate(GUEST, CERTIFICATE.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), PackageManager.CERT_INPUT_SHA256)
        if (!known || !store.getBoolean("open", false)) throw SecurityException("this door is shut")
        val all = rows
        return when (uri.path) {
            "/info" -> MatrixCursor(columns ?: INFO).apply {
                val row = mapOf<String, Any?>("format" to 1, "catalogue" to 1, "db_id" to store.getString("book", "first"), "newest" to all.length(), "kinds" to "food,medicine_dose,mood_moment,note")
                addRow(columnNames.map(row::get))
            }
            "/entries" -> MatrixCursor(columns ?: ENTRIES).apply {
                val after = uri.getQueryParameter("after")!!.toInt()
                val limit = uri.getQueryParameter("limit")!!.toInt()
                for (i in after until minOf(after + limit, all.length())) {
                    val row = all.getJSONObject(i)
                    addRow(columnNames.map { if (it == "row") i + 1 else row.opt(it) })
                }
            }
            else -> throw IllegalArgumentException("nothing is called $uri")
        }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException("it only gives")
    override fun delete(uri: Uri, where: String?, having: Array<String>?): Int = throw UnsupportedOperationException("it only gives")
    override fun update(uri: Uri, values: ContentValues?, where: String?, having: Array<String>?): Int = throw UnsupportedOperationException("it only gives")

    private companion object {
        const val GUEST = "app.aniki"
        const val CERTIFICATE = "0db25f64eafe93259eee306a4f1d7ad13d96372f4e9fbdb17c0892c7777f5eac"
        val INFO = arrayOf("format", "catalogue", "db_id", "newest", "kinds")
        val ENTRIES = arrayOf("row", "entry", "version", "kind", "payload", "start", "end", "precision", "tz", "logged", "source", "backfilled", "retracted", "ref")
    }
}
