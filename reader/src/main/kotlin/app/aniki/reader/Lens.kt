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
 * fetches the rest. [Eyes] does the reading.
 */
class Lens : Application() {
    val wants: Wants by lazy { Wants(this, { it.on(Doors.SCREEN_PAGES) || it.on(Doors.SCREEN_TYPED) }) { Eyes.rouse() } }
    /** Visits that were open when the app was ended are finished before anything else happens to the box. */
    val outbox by lazy { Outbox(this).also { box -> Doors.all.filter { it.app == App.READER }.forEach(box::finish) } }
    val pages by lazy { Tally(outbox, Doors.SCREEN_PAGES) }
    val typed by lazy { Tally(outbox, Doors.SCREEN_TYPED) }
    val state by lazy { Tally(outbox, Doors.READER_STATE) }
    val pause by lazy { Pause(this) }
    val objections by lazy { Objections(getSharedPreferences("objections", MODE_PRIVATE), pause) }

    /** Ends every visit. What the reading thread doesn't finish in time is finished here, as far as it was written. */
    fun end() {
        Eyes.current?.end()
        pages.finishOpen()
        typed.finishOpen()
    }

    companion object {
        fun of(context: Context) = context.applicationContext as Lens
    }
}
