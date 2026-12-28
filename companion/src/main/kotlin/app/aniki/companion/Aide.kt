package app.aniki.companion

import android.app.Application
import android.content.Context
import app.aniki.core.App
import app.aniki.core.Doors
import app.aniki.hand.Outbox
import app.aniki.hand.Tally
import app.aniki.hand.Wants
import java.util.TimeZone

/**
 * The companion. It has no screen and does nothing by itself: Aniki tells it what to listen to, it takes out what is
 * never stored, and Aniki fetches the rest.
 */
class Aide : Application() {
    val wants: Wants by lazy { Wants(this, { it.on(Doors.NOTICES) || it.on(Doors.PLAYERS) }) { Ears.rouse(this) } }
    val outbox by lazy { Outbox(this).also { box -> Doors.all.filter { it.app == App.COMPANION }.forEach(box::mend) } }
    val notices by lazy { Tally(outbox, Doors.NOTICES) }
    val players by lazy { Tally(outbox, Doors.PLAYERS) }

    companion object {
        fun of(context: Context) = context.applicationContext as Aide

        /** Minutes east of UTC at [t]. */
        fun zone(t: Long): Int = TimeZone.getDefault().getOffset(t) / 60_000
    }
}
