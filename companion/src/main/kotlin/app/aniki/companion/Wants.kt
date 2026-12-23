package app.aniki.companion

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import app.aniki.core.App
import app.aniki.core.Door
import app.aniki.core.Doors

/** What Aniki has told the companion to do. It holds through restarts, and lapses when nobody asks any more. */
class Wants(private val context: Context) {
    private val store = context.getSharedPreferences("wants", Context.MODE_PRIVATE)

    fun on(door: Door): Boolean = store.getBoolean(door.id, false)

    /** Since when. What came while it was off is left alone, also when it is still on the screen. */
    fun since(door: Door): Long = store.getLong("${door.id}.since", 0)

    /** What the owner has left out. */
    val withoutApps: Set<String> get() = store.getStringSet("apps", emptySet()).orEmpty()
    val withoutPeople: Set<String> get() = store.getStringSet("people", emptySet()).orEmpty()

    /** Whether there is anything to listen for, and still someone who wants to know. */
    val listening: Boolean
        get() = (on(Doors.NOTICES) || on(Doors.PLAYERS)) && System.currentTimeMillis() - store.getLong("asked", 0) < A_WEEK &&
            runCatching { context.packageManager.getPackageInfo(App.ANIKI.id, 0) }.isSuccess

    fun tell(door: Door, on: Boolean, apps: Collection<String>, people: Collection<String>) {
        val now = System.currentTimeMillis()
        store.edit().apply { if (on && !on(door)) putLong("${door.id}.since", now) }
            .putBoolean(door.id, on).putStringSet("apps", apps.toSet()).putStringSet("people", people.toSet()).putLong("asked", now).commit()
        follow()
    }

    /** Has Android bind the listener, or let go of it. The listener keeps to the main thread. */
    private fun follow() = context.mainExecutor.execute {
        val ears = Ears.current
        when {
            ears != null -> ears.follow()
            listening -> NotificationListenerService.requestRebind(ComponentName(context, Ears::class.java))
        }
    }

    private companion object {
        /** An Aniki that hasn't asked for this long is broken or was stopped by its owner. Either way nobody is waiting. */
        const val A_WEEK = 7 * 24 * 60 * 60_000L
    }
}
