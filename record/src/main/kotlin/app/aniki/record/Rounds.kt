package app.aniki.record

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock

/**
 * Looks after the recorder: wakes it once an hour while the phone rests, and brings it back if the device has ended it.
 *
 * There are two ways, because devices differ in which one they honour: an alarm, which is punctual and may
 * start the recorder again, and a job, which survives an emptied alarm list. While the phone is awake, the
 * recorder makes its rounds by itself and puts the alarm off each time, so that it never has to ring.
 */
object Rounds {
    private const val JOB = 1

    fun plan(context: Context) {
        next(context)
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (jobs.getPendingJob(JOB) == null) {
            jobs.schedule(JobInfo.Builder(JOB, ComponentName(context, RoundsJob::class.java)).setPeriodic(Recorder.REST).setPersisted(true).build())
        }
    }

    /** Sets the alarm anew, counted from now. */
    fun next(context: Context, wait: Long = context.host.recorder.next) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val go = PendingIntent.getBroadcast(
            context, 0, Intent(context, RoundsReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + wait, go)
        } else {
            // Android may be late with this one by three quarters of the wait.
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + wait * 4 / 7, go)
        }
    }

    /** Android has ended the recorder, and its owner didn't ask for that. In a minute the alarm starts it again, or says that it can't. */
    fun soon(context: Context) = next(context, 60_000)

    /** One round. Holds the device awake for it, for two minutes at the most. */
    fun go(context: Context, reason: String, asked: Boolean = false, done: () -> Unit = {}) {
        val host = context.host
        if (!host.recording) return done()
        next(context)
        val awake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aniki:rounds")
        awake.acquire(2 * 60_000L)
        if (!RecorderService.ensure(context, reason)) Notices.stopped(context)
        host.recorder.visit(asked) {
            if (awake.isHeld) awake.release()
            done()
        }
    }
}

class RoundsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Rounds.go(context, "brought back by the alarm") { pending.finish() }
    }
}

class RoundsJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        // Nothing to look after when a round has just been made.
        if (host.recorder.fresh) return false
        Rounds.go(this, "brought back by the timer") { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}

/** After a restart of the device or an update of the app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reason = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> "the device restarted"
            Intent.ACTION_MY_PACKAGE_REPLACED -> "the app was updated"
            else -> return
        }
        if (!RecorderService.ensure(context, reason)) Notices.stopped(context)
        Rounds.plan(context)
    }
}
