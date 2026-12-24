package app.aniki.record

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/** What the shared parts need to know about the app they run in. The app's Application class implements it. */
interface Host {
    val recorder: Recorder

    /** False while the owner has paused recording. */
    val recording: Boolean

    /** What was noticed last and when, in a few words, or null. Only a phone that is unlocked shows it. */
    val noticed: String? get() = null

    /** Stops all reading until [go]. A pause holds through restarts. */
    fun pause()

    fun go()

    /** The service as declared in the app's manifest. */
    val service: Class<out RecorderService>

    /** The screen a notification opens. */
    val screen: Class<out Activity>

    /** The small white icon in the status bar. */
    val icon: Int
}

val Context.host: Host get() = applicationContext as Host

/** The clocks. A test can move them. */
interface Time {
    /** Wall clock, in milliseconds. */
    fun now(): Long

    /** Milliseconds since the device started, sleep included. */
    fun up(): Long

    /** The same in nanoseconds: the clock that sensor events carry. */
    fun nanos(): Long = up() * 1_000_000

    /** How often the device has started, by its own count, or null where it keeps none. */
    fun starts(context: Context): String? = null

    object Real : Time {
        override fun now() = System.currentTimeMillis()
        override fun up() = SystemClock.elapsedRealtime()
        override fun nanos() = SystemClock.elapsedRealtimeNanos()
        override fun starts(context: Context): String? = Settings.Global.getString(context.contentResolver, Settings.Global.BOOT_COUNT)
    }
}
