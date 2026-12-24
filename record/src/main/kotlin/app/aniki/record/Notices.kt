package app.aniki.record

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

/** What the app shows outside itself: that it records, that it is paused, and that it can't go on. */
object Notices {
    /** The one that keeps the recorder alive. */
    const val RUNNING = 1
    private const val STOPPED = 2
    private const val PAUSED = 3
    private const val QUIET = "recording"
    private const val LOUD = "stopped"

    /** What the first one says at present below its title. */
    @Volatile private var words: String? = null

    /**
     * Shown for as long as it records. Android asks for it. What was noticed last stands in it only while the phone is
     * unlocked: a locked one, and whoever looks at it, sees that it records and nothing else.
     */
    fun running(context: Context): Notification {
        val said = context.host.noticed.takeIf { open(context) }
        words = said
        val plain = records(context)
        if (said == null) return plain.build()
        // A builder hands out the same notice again and again, so the one for the locked phone needs a builder of its own.
        return plain.setPublicVersion(records(context).build()).setVisibility(Notification.VISIBILITY_PRIVATE).setContentText(said).build()
    }

    private fun records(context: Context) =
        quiet(context, R.string.record_running, R.string.record_pause, Turn.PAUSE).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).setOnlyAlertOnce(true)

    /** Brings it up to date, if there is anything else to say. Once the screen is [dark] it says nothing. */
    fun refresh(context: Context, dark: Boolean) {
        val said = if (dark) null else context.host.noticed.takeIf { open(context) }
        if (said == words) return
        // Someone may have paused it or swiped it away, and then it stays away.
        if (context.notices.activeNotifications.none { it.id == RUNNING }) return
        context.notices.notify(RUNNING, if (dark) bare(context) else running(context))
    }

    private fun bare(context: Context): Notification {
        words = null
        return records(context).build()
    }

    private fun open(context: Context) = context.getSystemService(PowerManager::class.java).isInteractive && !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** Shown after a pause, in place of the first, so that recording can go on from there as well. */
    fun paused(context: Context) = context.notices.notify(PAUSED, quiet(context, R.string.record_paused, R.string.record_go, Turn.GO).build())

    /** The one thing the app says unasked: recording has stopped, and Android won't let it start again by itself. */
    fun stopped(context: Context) {
        context.notices.createNotificationChannel(NotificationChannel(LOUD, context.getString(R.string.record_stopped_channel), NotificationManager.IMPORTANCE_DEFAULT))
        context.notices.notify(
            STOPPED,
            Notification.Builder(context, LOUD)
                .setSmallIcon(context.host.icon)
                .setContentTitle(context.getString(R.string.record_stopped))
                .setContentText(context.getString(R.string.record_stopped_about))
                .setContentIntent(context.opens())
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
    }

    /** It records again, so the other two are no longer true. */
    fun clear(context: Context) = context.notices.run {
        cancel(STOPPED)
        cancel(PAUSED)
    }

    private fun quiet(context: Context, title: Int, button: Int, turn: String): Notification.Builder {
        context.notices.createNotificationChannel(
            NotificationChannel(QUIET, context.getString(R.string.record_channel), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.record_channel_about)
                setShowBadge(false)
            },
        )
        val tap = PendingIntent.getBroadcast(context, 0, Intent(turn, null, context, Turn::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(context, QUIET)
            .setSmallIcon(context.host.icon)
            .setContentTitle(context.getString(title))
            .setContentIntent(context.opens())
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, context.getString(button), tap).build())
    }

    private fun Context.opens() = PendingIntent.getActivity(this, 0, Intent(this, host.screen), PendingIntent.FLAG_IMMUTABLE)
    private val Context.notices get() = getSystemService(NotificationManager::class.java)
}

/** A tap on one of the buttons of these notices. */
class Turn : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = if (intent.action == GO) context.host.go() else context.host.pause()

    companion object {
        const val PAUSE = "app.aniki.PAUSE"
        const val GO = "app.aniki.GO"
    }
}
