package app.aniki.neighbour

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/** Takes its orders from the cable: `content call --uri content://app.aniki.neighbour --method post --arg <JSON in Base64>`. */
class Neighbour : ContentProvider() {
    private val notices by lazy {
        context!!.getSystemService(NotificationManager::class.java).apply {
            createNotificationChannel(NotificationChannel("letters", "Letters", NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null) })
        }
    }
    private var player: MediaSession? = null

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (Binder.getCallingUid() !in setOf(Process.ROOT_UID, Process.SHELL_UID)) throw SecurityException("only the cable gives orders here")
        val order = arg?.let { String(Base64.getDecoder().decode(it), Charsets.UTF_8) }.orEmpty()
        when (method) {
            "post" -> post(JSONObject(order))
            // Many short messages, one after the other. Android shows only so many of one app at a time.
            "letters" -> JSONArray(order).let { all ->
                for (i in 0 until all.length()) {
                    post(JSONObject().put("id", 1_000 + i).put("title", "Letter ${i + 1}").put("text", all.getString(i)).put("kind", Notification.CATEGORY_MESSAGE))
                    Thread.sleep(250)
                    if (i >= 15) notices.cancel(1_000 + i - 15)
                }
                // The last one has to be up before it goes, or nobody hears of it.
                Thread.sleep(3_000)
                notices.cancelAll()
            }
            "cancel" -> notices.cancel(order.toInt())
            "play" -> Handler(Looper.getMainLooper()).post { play(JSONObject(order)) }
            "leave" -> Handler(Looper.getMainLooper()).post {
                player?.release()
                player = null
            }
            else -> error("no order called $method")
        }
        return Bundle.EMPTY
    }

    private fun post(o: JSONObject) {
        val here = context!!
        val n = Notification.Builder(here, "letters").setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle(o.getString("title")).setContentText(o.getString("text"))
            .setCategory(o.optString("kind").ifEmpty { null }).setOngoing(o.optBoolean("lasting")).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(here, 0, Intent(here, Letter::class.java), PendingIntent.FLAG_IMMUTABLE))
        o.optJSONArray("lines")?.let { lines ->
            val self = Person.Builder().setName("Me").setKey("me").build()
            val chat = Notification.MessagingStyle(self)
            o.optString("chat").ifEmpty { null }?.let { chat.setConversationTitle(it).isGroupConversation = true }
            for (i in 0 until lines.length()) {
                val line = lines.getJSONObject(i)
                val who = line.optString("who").ifEmpty { null }?.let { Person.Builder().setName(it).setKey(it).build() } ?: self
                chat.addMessage(line.getString("text"), line.getLong("at"), who)
            }
            n.style = chat
        }
        notices.notify(o.getInt("id"), n.build())
    }

    private fun play(o: JSONObject) {
        val session = player ?: MediaSession(context!!, "neighbour").also { player = it }
        session.setMetadata(
            MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, o.getString("title")).putString(MediaMetadata.METADATA_KEY_ARTIST, o.getString("by"))
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 200_000).build(),
        )
        val state = if (o.getBoolean("on")) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        session.setPlaybackState(PlaybackState.Builder().setState(state, o.getLong("at"), if (o.getBoolean("on")) 1f else 0f).build())
        session.isActive = true
    }

    override fun query(uri: Uri, columns: Array<String>?, where: String?, having: Array<String>?, order: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, where: String?, having: Array<String>?) = 0
    override fun delete(uri: Uri, where: String?, having: Array<String>?) = 0
}

class Letter : Activity()
