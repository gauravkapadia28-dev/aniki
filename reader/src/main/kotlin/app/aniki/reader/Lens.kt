package app.aniki.reader

import android.app.Application
import android.content.Context
import app.aniki.core.App
import app.aniki.core.Doors
import app.aniki.hand.Outbox
import app.aniki.hand.Tally
import app.aniki.hand.Wants

/**
 * The reader. It has no screen of its own: Aniki tells it what to read, it takes out what is never stored, and Aniki
 * fetches the rest. Nothing is read yet.
 */
class Lens : Application() {
    val wants: Wants by lazy { Wants(this, { it.on(Doors.SCREEN_PAGES) || it.on(Doors.SCREEN_TYPED) }) { Eyes.rouse() } }
    val outbox by lazy { Outbox(this).also { box -> Doors.all.filter { it.app == App.READER }.forEach(box::mend) } }
    val pages by lazy { Tally(outbox, Doors.SCREEN_PAGES) }
    val typed by lazy { Tally(outbox, Doors.SCREEN_TYPED) }
    val state by lazy { Tally(outbox, Doors.READER_STATE) }

    companion object {
        fun of(context: Context) = context.applicationContext as Lens
    }
}
