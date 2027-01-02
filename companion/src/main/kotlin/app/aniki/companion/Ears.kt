package app.aniki.companion

import android.app.Notification
import android.app.Person
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.aniki.core.App
import app.aniki.core.Doors
import app.aniki.core.Notices
import app.aniki.core.Posted

/**
 * Hears notifications, for as long as Aniki wants them. Android binds it once the owner has given notification access,
 * and lets go of it when nobody wants anything, so that nothing is heard then.
 */
class Ears : NotificationListenerService() {
    private val aide get() = Aide.of(this)
    private val notices = Notices(::sameNumber, Aide::zone)
    private var players: Players? = null

    override fun onListenerConnected() {
        current = this
        follow()
        if (!wanted()) return
        // Android hands over what is on the screen and keeps a record of that, so it is logged even if none of it is new.
        aide.notices.looked()
        // Some of it may have come while nobody listened.
        for (one in activeNotifications.orEmpty()) runCatching { onNotificationPosted(one, currentRanking) }
        // At once, or an end of the companion before Aniki asks would take the line along.
        aide.notices.close()
    }

    override fun onListenerDisconnected() {
        if (current === this) current = null
        quiet()
    }

    override fun onDestroy() {
        onListenerDisconnected()
        super.onDestroy()
    }

    /** Does as Aniki has said. */
    fun follow() {
        val wants = aide.wants
        notices.withoutApps = wants.withoutApps
        notices.withoutPeople = wants.withoutPeople
        if (!wants.listening) {
            quiet()
            current = null
            requestUnbind()
            return
        }
        if (!wants.on(Doors.PLAYERS)) quietPlayers() else if (players == null) players = Players(this, aide.players).apply { start(ComponentName(this@Ears, Ears::class.java)) }
        players?.withoutApps = wants.withoutApps
        if (!wants.on(Doors.NOTICES)) aide.notices.close()
    }

    private fun quiet() {
        quietPlayers()
        aide.notices.close()
    }

    private fun quietPlayers() {
        players?.stop()
        players = null
        aide.players.close()
    }

    private fun wanted() = current === this && aide.wants.on(Doors.NOTICES)

    override fun onNotificationPosted(one: StatusBarNotification, ranking: RankingMap?) {
        if (!wanted() || one.packageName in OWN || one.postTime < aide.wants.since(Doors.NOTICES)) return
        if (!aide.wants.listening) return follow()
        val rank = Ranking()
        val loud = if (ranking?.getRanking(one.key, rank) == true) rank.importance >= android.app.NotificationManager.IMPORTANCE_DEFAULT else null
        val said = try {
            posted(one, loud)
        } catch (e: RuntimeException) {
            // An app can put things of its own into a notification that nobody else can unpack.
            Posted(one.key, one.packageName, one.postTime, one.notification.category, one.notification.channelId, loud = loud)
        }
        aide.notices.heard(notices.posted(said))
    }

    override fun onNotificationRemoved(one: StatusBarNotification, ranking: RankingMap?, reason: Int) {
        if (!wanted() || one.packageName in OWN) return
        aide.notices.heard(notices.removed(one.key, one.packageName, reason, System.currentTimeMillis()))
    }

    private fun posted(one: StatusBarNotification, loud: Boolean?): Posted {
        val n = one.notification
        val x = n.extras
        return Posted(
            id = one.key,
            app = one.packageName,
            at = one.postTime,
            kind = n.category,
            channel = n.channelId,
            title = x.words(Notification.EXTRA_TITLE),
            text = x.words(Notification.EXTRA_BIG_TEXT) ?: x.words(Notification.EXTRA_TEXT) ?: x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n"),
            lines = lines(x),
            chat = x.words(Notification.EXTRA_CONVERSATION_TITLE),
            lasting = one.isOngoing,
            moving = x.getInt(Notification.EXTRA_PROGRESS_MAX) > 0 || x.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE),
            stands = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            loud = loud,
        )
    }

    /** The messages of a conversation, for apps that show them one by one. Each is a bundle whose names haven't changed since Android 7. */
    private fun lines(x: Bundle): List<Posted.Line> {
        val since = aide.wants.since(Doors.NOTICES)
        val self = x.person(Notification.EXTRA_MESSAGING_PERSON)
        @Suppress("DEPRECATION")
        return x.getParcelableArray(Notification.EXTRA_MESSAGES).orEmpty().filterIsInstance<Bundle>().filter { it.getLong("time") >= since }.map {
            val who = it.person("sender_person")
            val name = who?.name?.toString() ?: it.words("sender")
            // Android leaves the name out for the owner's own messages. Some apps give it all the same.
            val own = name == null || (who?.key != null && who.key == self?.key) || name == self?.name?.toString()
            Posted.Line(if (own) null else name, it.words("text"), it.getLong("time"))
        }
    }

    @Suppress("DEPRECATION")
    private fun Bundle.person(name: String): Person? = getParcelable(name)

    private fun Bundle.words(name: String): String? = getCharSequence(name)?.toString()?.trim()?.ifEmpty { null }

    companion object {
        /** The listener that Android has bound, if it has. */
        @Volatile var current: Ears? = null
            private set

        /** Has Android bind the listener, or has it do as Aniki now says. The listener keeps to the main thread. */
        fun rouse(context: Context) {
            val ears = current
            when {
                ears != null -> ears.follow()
                Aide.of(context).wants.listening -> requestRebind(ComponentName(context, Ears::class.java))
            }
        }

        private val OWN = App.entries.map { it.id }.toSet()
    }
}
