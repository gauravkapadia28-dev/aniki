package app.aniki.record.sources

import android.content.Context
import app.aniki.core.Door
import app.aniki.core.Doors
import app.aniki.core.Parcel
import app.aniki.record.Errand
import app.aniki.record.Group
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.Way

/**
 * Something the companion listens to. It goes on while the recorder is down, and hands over what it has heard on each
 * round. While the source is off, or Aniki is paused, it doesn't listen.
 */
abstract class Heard(private val door: Door, title: String, about: String, group: Group) : Source(door.source, title, about, group, Way.ARRIVES) {
    override val needs get() = listOf(PhoneNeed.NOTICES)
    override val watched get() = 10_000L
    private val mark = "companion.${door.id}"

    override fun missing(context: Context): String? = Mate.missing(context)

    override fun off(r: Recording) {
        if (Mate.missing(r.context) == null) Mate.want(r.context, door, false, r::without)
    }

    override fun visit(r: Recording) {
        val told = Mate.want(r.context, door, true, r::without)
        r.taken(this).busyNs += Work.since(told.busyMs)
        val (box, upTo) = r.ledger.mark(mark)?.split('|') ?: listOf("", "0")
        // A box that was made anew, after the companion was removed for instance, counts from one again.
        var stored = if (box == told.box) upTo.toLong() else 0
        var after = stored
        val desk = Parcel.Desk()
        while (true) {
            val rows = Mate.heard(r.context, door, stored, after)
            if (rows.isEmpty()) return
            after = rows.last().id
            for (parcel in rows.mapNotNull(desk::take)) {
                r.looks.brought(door, parcel, mark, "${told.box}|${parcel.upTo}")
                stored = parcel.upTo
            }
        }
    }

    /** The companion counts its work as a whole, so whichever source asks first takes it on. */
    private object Work {
        private var before = 0L

        fun since(busyMs: Long): Long = ((if (busyMs >= before) busyMs - before else busyMs) * 1_000_000).also { before = busyMs }
    }
}

class Notifications : Heard(
    Doors.NOTICES, "Notifications", "Who writes, through which app, and what; and whether you open it, dismiss it or let it lie.", Group.PEOPLE,
) {
    override val parts get() = listOf(Part.APP, Part.PERSON)
}

class Listening : Heard(
    Doors.PLAYERS, "What plays", "Which music, podcast or video plays in which app, and when you stop it, on the phone or through it on another device. What a television plays by itself stays unseen. Never the sound itself.", Group.PHONE,
) {
    override val parts get() = listOf(Part.APP)
}

/** The phone keeps its text messages anyway, so they are read from the first one on, a few times a day. */
class TextsKept : Errand(
    "texts", "Text messages", "With whom, when and what. Chats of other apps, and newer kinds of chat in the messages app, only come as notifications.", Group.PEOPLE, Way.KEPT,
) {
    override val needs get() = listOf(PhoneNeed.TEXTS)
    override val watched get() = 2 * 60_000L
    override val parts get() = listOf(Part.PERSON)
    override val patience get() = 3 * 60_000L

    override fun missing(context: Context): String? = Mate.missing(context)

    override fun off(r: Recording) {
        if (Mate.missing(r.context) == null) Mate.want(r.context, Doors.TEXTS, false, r::without)
    }

    override fun run(r: Recording) {
        Mate.want(r.context, Doors.TEXTS, true, r::without)
        // A day back each time, for messages that Android showed late. What is here already isn't stored twice. A mark that
        // lies ahead is from before the clock was set back.
        var at = (r.ledger.mark(MARK)?.toLong() ?: 0).let { if (it > r.now()) r.now() - A_MONTH else it - A_DAY }
        var id = 0L
        do {
            if (Thread.interrupted()) throw InterruptedException()
            val more = r.look(Doors.TEXTS) { look ->
                val some = Mate.texts(r.context, at, id)
                look.saw(some.seen)
                at = some.at
                id = some.id
                look.keep(some.entries, MARK, "$at")
                some.more
            }
        } while (more)
    }

    private companion object {
        const val MARK = "texts.until"
        const val A_DAY = 24 * 60 * 60_000L
        const val A_MONTH = 30 * A_DAY
    }
}
