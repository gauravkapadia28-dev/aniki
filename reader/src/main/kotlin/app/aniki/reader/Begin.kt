package app.aniki.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** After a restart of the phone or an update of the reader, a pause is shown again. Nothing else is done. */
class Begin : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Lens.of(context).pause.again()
    }
}
