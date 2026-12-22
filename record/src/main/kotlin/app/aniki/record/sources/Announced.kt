package app.aniki.record.sources

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import app.aniki.record.Group
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.Way

/** A source that hears what the system announces. */
abstract class Announced(id: String, title: String, about: String, group: Group, private vararg val actions: String) : Source(id, title, about, group, Way.ARRIVES) {
    private var receiver: BroadcastReceiver? = null

    override fun start(r: Recording) {
        val listener = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = heard(r, intent)
        }
        r.context.listen(listener, IntentFilter().apply { actions.forEach(::addAction) }, r)
        receiver = listener
    }

    override fun stop(r: Recording) {
        receiver?.let { r.context.unregisterReceiver(it) }
        receiver = null
        flush(r)
    }

    protected abstract fun heard(r: Recording, intent: Intent)
}

/** All actions here can only be sent by the system, which on Android 13 and later still has to be let in: Bluetooth runs as its own user. */
private fun Context.listen(receiver: BroadcastReceiver, filter: IntentFilter, r: Recording): Intent? =
    if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(receiver, filter, null, r.handler, Context.RECEIVER_EXPORTED)
    } else {
        registerReceiver(receiver, filter, null, r.handler)
    }
