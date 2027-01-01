package app.aniki.companion

import android.content.Context
import android.net.Uri
import android.provider.Telephony
import android.telephony.PhoneNumberUtils
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.LeftOut
import app.aniki.core.TextMessages
import app.aniki.core.Texted
import java.util.Locale

/** Whether two numbers are the same, written with or without the code of the phone's own country. */
internal fun sameNumber(a: String, b: String): Boolean = PhoneNumberUtils.areSamePhoneNumber(a, b, Locale.getDefault().country)

/** Reads the phone's text messages. The phone keeps them anyway, so there is nothing to listen for. */
class Texts(private val context: Context) {
    /** Some messages: [seen] of them were looked at, the last one is number [id] of time [at], and there may be [more]. */
    class Some(val entries: List<Entry>, val seen: Int, val at: Long, val id: Long, val more: Boolean)

    /** What comes after message [id] of time [at], oldest first. Messages with someone in [without] are looked past. */
    fun after(at: Long, id: Long, limit: Int, without: Set<String>): Some {
        val store = Uri.Builder().scheme("content").authority(Doors.TEXTS.provider).build()
        val columns = arrayOf(Telephony.Sms._ID, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.SUBSCRIPTION_ID)
        val finished = "${Telephony.Sms.TYPE} IN (${Telephony.Sms.MESSAGE_TYPE_INBOX}, ${Telephony.Sms.MESSAGE_TYPE_SENT})"
        val cursor = context.contentResolver.query(
            store, columns, "$finished AND (${Telephony.Sms.DATE} > ? OR (${Telephony.Sms.DATE} = ? AND ${Telephony.Sms._ID} > ?))", arrayOf("$at", "$at", "$id"),
            "${Telephony.Sms.DATE}, ${Telephony.Sms._ID}",
        ) ?: error("the phone's messages gave no answer")
        val out = LeftOut(without, ::sameNumber)
        return cursor.use { c ->
            val entries = ArrayList<Entry>()
            var seen = 0
            var lastAt = at
            var lastId = id
            while (seen < limit && c.moveToNext()) {
                seen++
                lastId = c.getLong(0)
                lastAt = c.getLong(1)
                val number = c.getString(3)
                if (number in out) continue
                val line = if (c.isNull(5) || c.getInt(5) < 0) null else c.getString(5)
                entries += TextMessages.entries(Texted(lastId, lastAt, c.getInt(2) == Telephony.Sms.MESSAGE_TYPE_SENT, number, c.getString(4), line), Aide.zone(lastAt))
            }
            Some(entries, seen, lastAt, lastId, seen == limit)
        }
    }
}
