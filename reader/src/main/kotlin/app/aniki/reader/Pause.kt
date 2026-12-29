package app.aniki.reader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import app.aniki.core.Entry
import java.util.TimeZone

/**
 * Pausing the reader while an app objects, resuming it, and the notifications for both. A pause is a mark that holds
 * through the end of the process and restarts. While it stands, [Eyes] reads nothing. All of it runs on the main thread,
 * but for [show] and [hide], which the reading thread calls too.
 */
class Pause(private val lens: Lens) : Notice {
    private val store = lens.getSharedPreferences("pause", Context.MODE_PRIVATE)
    private val notices get() = lens.getSystemService(NotificationManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    val marked get() = store.contains(SINCE)

    /** When Resume was tapped, as long as the service hasn't connected since. */
    private var tapped: Long? = null

    /** What is to be done once the service has connected or has been waited for long enough. */
    private var waiting: (() -> Unit)? = null

    private val late = Runnable {
        notRight()
        finish()
    }

    override fun show(app: String) {
        if (marked) return
        val pause = broadcast(Taps.PAUSE, app)
        notify(
            OBJECTS,
            notification(lens.getString(R.string.objects, name(app)))
                .addAction(Notification.Action.Builder(null, lens.getString(R.string.pause), pause).build())
                .setDeleteIntent(broadcast(Taps.NOT_NOW, app))
                .setOnlyAlertOnce(true),
        )
    }

    override fun hide() = notices.cancel(OBJECTS)

    /** The mark comes first, so that nothing is read from here on. What was read before is closed and kept. */
    fun pause(app: String) {
        if (marked) return
        store.edit().putLong(SINCE, System.currentTimeMillis()).putString(APP, app).putBoolean(OFF, false).commit()
        lens.objections.add(app)
        lens.objections.forget()
        write("paused", app)
        lens.end()
        // Only now is the reading thread done with what it had started, so it can't put the first notification back.
        hide()
        paused()
        val eyes = Eyes.current
        if (eyes != null) {
            eyes.quit()
            off()
        } else if (!Taps.listed(lens)) {
            off()
        }
    }

    /**
     * The service has connected. False if it has to go again, because it was on the way while Pause was tapped. A
     * connection after it was switched off is a resume, whoever switched it on.
     */
    fun connected(eyes: Eyes): Boolean {
        if (!marked) return true
        if (!store.getBoolean(OFF, false)) {
            eyes.quit()
            off()
            return false
        }
        resumed()
        return true
    }

    /** [switchOn] writes Android's setting. [done] is called once this is over, in ten seconds at the latest. */
    fun resume(switchOn: () -> Unit, done: () -> Unit) {
        if (!marked) {
            notices.cancel(PAUSED)
            return done()
        }
        if (waiting != null) return done()
        off()
        tapped = SystemClock.elapsedRealtime()
        try {
            switchOn()
        } catch (e: RuntimeException) {
            // Mostly the right is missing. Android's log is told nothing.
            tapped = null
            notRight()
            return done()
        }
        waiting = done
        // A marked service never stays connected, so there is always one to wait for.
        main.postDelayed(late, WAIT)
    }

    /** After a restart of the phone or an update, what stood there is put up again. */
    fun again() {
        if (marked) paused()
    }

    private fun off() {
        store.edit().putBoolean(OFF, true).commit()
    }

    private fun resumed() {
        val seconds = tapped?.let { SystemClock.elapsedRealtime() - it }?.takeIf { it <= SLOW }?.let { it / 1000 }
        tapped = null
        write("resumed", store.getString(APP, null), seconds)
        store.edit().clear().commit()
        notices.cancel(PAUSED)
        finish()
    }

    private fun finish() {
        main.removeCallbacks(late)
        val done = waiting
        waiting = null
        done?.invoke()
    }

    /** Into the box. An app that the owner left out isn't named. */
    private fun write(what: String, app: String?, seconds: Long? = null) {
        val now = System.currentTimeMillis()
        val fields = listOfNotNull(
            "what" to what,
            app?.takeUnless { it in lens.wants.withoutApps }?.let { "app" to it },
            seconds?.let { "seconds" to it },
        )
        lens.state.heard(listOf(Entry.json("screen.reader", now, TimeZone.getDefault().getOffset(now) / 60_000, *fields.toTypedArray())), now)
    }

    private fun paused() = notify(
        PAUSED,
        notification(lens.getString(R.string.paused))
            .setContentText(lens.getString(R.string.paused_about))
            .addAction(Notification.Action.Builder(null, lens.getString(R.string.resume), broadcast(Taps.RESUME, null)).build())
            .setOngoing(true),
    )

    private fun notRight() {
        val page = PendingIntent.getActivity(lens, 0, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), PendingIntent.FLAG_IMMUTABLE)
        notify(PAUSED, notification(lens.getString(R.string.not_started)).setContentText(lens.getString(R.string.not_started_about)).setContentIntent(page).setOngoing(true))
    }

    private fun notification(title: String): Notification.Builder =
        Notification.Builder(lens, CHANNEL).setSmallIcon(R.drawable.ic_eye).setContentTitle(title).setShowWhen(false)

    /** Without the right to notify, Android shows nothing and says nothing. */
    private fun notify(id: Int, notification: Notification.Builder) {
        notices.createNotificationChannel(
            NotificationChannel(CHANNEL, lens.getString(R.string.pause_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        notices.notify(id, notification.build())
    }

    private fun broadcast(action: String, app: String?): PendingIntent = PendingIntent.getBroadcast(
        lens,
        app.hashCode(),
        Intent(action, null, lens, Taps::class.java).putExtra(Taps.APP, app),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** What Android calls the app, or its package where Android doesn't tell. */
    private fun name(app: String): String {
        val apps = lens.packageManager
        val label = try {
            apps.getApplicationLabel(apps.getApplicationInfo(app, 0)).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            ""
        }
        return label.ifBlank { app }
    }

    companion object {
        const val OBJECTS = 1
        const val PAUSED = 2
        private const val CHANNEL = "pause"
        private const val SINCE = "since"
        private const val APP = "app"
        private const val OFF = "off"
        private const val WAIT = 10_000L
        private const val SLOW = 60_000L
    }
}
