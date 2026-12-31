package app.aniki.companion

import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import app.aniki.core.App
import app.aniki.core.Door
import app.aniki.core.Doors
import app.aniki.hand.Outbox
import app.aniki.hand.Wants

/** The companion's way out: what it has heard, and the phone's texts. */
class Hatch : app.aniki.hand.Hatch() {
    private val aide get() = Aide.of(checkNotNull(context))

    override val app get() = App.COMPANION
    override val box: Outbox get() = aide.outbox
    override val wants: Wants get() = aide.wants

    /** Since the second one, players say whether they play on another device. */
    override val form get() = 2

    override fun close(door: Door) = (if (door == Doors.NOTICES) aide.notices else aide.players).close()

    override fun more(uri: Uri, limit: Int): Cursor? {
        if (uri.lastPathSegment != "texts") return null
        if (!wants.on(Doors.TEXTS)) throw IllegalStateException("texts are switched off")
        fun number(name: String) = uri.getQueryParameter(name)?.toLong() ?: 0
        val some = Texts(checkNotNull(context)).after(number("at"), number("id"), limit, wants.withoutPeople)
        val answer = MatrixCursor(COLUMNS)
        for (entry in some.entries) answer.addRow(cells(0, entry))
        answer.extras = Bundle().apply {
            putInt("seen", some.seen)
            putLong("at", some.at)
            putLong("id", some.id)
            putBoolean("more", some.more)
        }
        return answer
    }
}
