package app.aniki.record

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log

/**
 * Keeps the app alive while it records, and shows the notification Android asks for in return.
 *
 * The work itself is in [Recorder]; this class only tells Android that it is going on. Phone and watch
 * declare a service of their own, because Android wants different reasons from them.
 */
abstract class RecorderService : Service() {
    /** The reasons to give, the best first. Android refuses some of them at some moments. */
    protected abstract fun types(): List<Int>

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        raise()
        if (!host.recording) {
            stopSelf()
            return START_NOT_STICKY
        }
        up = true
        Notices.clear(this)
        host.recorder.start(intent?.getStringExtra(REASON) ?: "brought back by Android")
        Rounds.plan(this)
        return START_STICKY
    }

    override fun onDestroy() {
        up = false
        host.recorder.stop(if (host.recording) "the service was ended" else "paused")
        super.onDestroy()
    }

    private fun raise() {
        val notification = notification()
        for (type in types().distinct()) {
            try {
                startForeground(ID, notification, type)
                return
            } catch (e: RuntimeException) {
                // The recorder runs for as long as Android lets it; the next round tries again.
                Log.w("Aniki", "could not raise the service with type $type", e)
            }
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.record_channel), NotificationManager.IMPORTANCE_LOW).apply {
                description = getString(R.string.record_channel_about)
                setShowBadge(false)
            },
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, host.screen), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(host.icon)
            .setContentTitle(getString(R.string.record_running))
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val CHANNEL = "recording"
        private const val ID = 1
        private const val REASON = "reason"

        /** Whether the service is running in this process. */
        @Volatile private var up = false

        /** Starts the service unless it runs or recording is paused. Returns false when Android refuses from the background. */
        fun ensure(context: Context, reason: String): Boolean {
            if (up || !context.host.recording) return true
            return try {
                context.startForegroundService(Intent(context, context.host.service).putExtra(REASON, reason))
                true
            } catch (e: IllegalStateException) {
                Log.w("Aniki", "Android refused to start the recorder now", e)
                false
            }
        }

        fun end(context: Context) {
            context.stopService(Intent(context, context.host.service))
        }
    }
}
