package app.aniki.record.sources

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import app.aniki.core.Door
import app.aniki.record.Group
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.Way

/** A source that hears what the system announces, as far as [door] lists it. */
abstract class Announced(protected val door: Door, title: String, about: String, group: Group) : Source(door.source, title, about, group, Way.ARRIVES) {
    private var receiver: BroadcastReceiver? = null

    override fun start(r: Recording) {
        val listener = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                r.saw(door)
                heard(r, intent)
            }
        }
        r.context.listen(listener, IntentFilter().apply { door.announced.forEach(::addAction) }, r)
        receiver = listener
    }

    override fun stop(r: Recording) {
        receiver?.let { r.context.unregisterReceiver(it) }
        receiver = null
        flush(r)
    }

    protected abstract fun heard(r: Recording, intent: Intent)
}

/** Nearly all actions here can only be sent by the system, which on Android 13 and later still has to be let in: Bluetooth runs as its own user. A source whose action others could send asks for itself what is true. */
private fun Context.listen(receiver: BroadcastReceiver, filter: IntentFilter, r: Recording): Intent? =
    if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(receiver, filter, null, r.handler, Context.RECEIVER_EXPORTED)
    } else {
        registerReceiver(receiver, filter, null, r.handler)
    }
