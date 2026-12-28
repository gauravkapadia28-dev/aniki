package app.aniki.reader

import android.os.Bundle
import app.aniki.core.App
import app.aniki.core.Door
import app.aniki.core.Doors
import app.aniki.hand.Outbox
import app.aniki.hand.Wants

/** The reader's way out. */
class Hatch : app.aniki.hand.Hatch() {
    private val lens get() = Lens.of(checkNotNull(context))

    override val app get() = App.READER
    override val box: Outbox get() = lens.outbox
    override val wants: Wants get() = lens.wants

    /** "end": every visit is over now, so that the next look into the box gets all of them. */
    override fun order(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != END) return null
        lens.end()
        return Bundle()
    }

    override fun close(door: Door) = when (door) {
        Doors.SCREEN_PAGES -> lens.pages
        Doors.SCREEN_TYPED -> lens.typed
        else -> lens.state
    }.close()

    private companion object {
        const val END = "end"
    }
}
