package app.aniki.record

import android.content.Context
import android.os.Handler
import app.aniki.core.Entry
import app.aniki.core.Rates
import app.aniki.store.Ledger

/** Where a source belongs on the screen. */
enum class Group(val title: String) {
    BODY("Body"),
    PHONE("Phone"),
    PLACES("Places and surroundings"),
    PEOPLE("People and plans"),
    DEVICE("The devices themselves"),
}

/**
 * One thing the device can tell. Every source stands alone: it checks for itself whether this device has
 * what it takes, and when it can't work the others don't notice.
 *
 * All calls come on the recorder's thread. A source may throw; the recorder notes it and tries again later.
 */
abstract class Source(val id: String, val title: String, val about: String, val group: Group) {
    /** What the owner has to allow first. */
    open val needs: List<Need> get() = emptyList()

    /** What it can do without but does better with. The source starts afresh when one of these changes. */
    open val helps: List<Need> get() = emptyList()

    /** Whether it fills much storage. The recorder pauses these first when storage is almost full. */
    open val large: Boolean get() = false

    /** Why this device can't provide it, or null if it can. Asked again on every round. */
    open fun missing(context: Context): String? = null

    /** Begins to listen. Only called when nothing is missing and every need is met. */
    open fun start(r: Recording) = Unit

    open fun stop(r: Recording) = Unit

    /** Called about every quarter of an hour, and once right after [start]. For things that are read, not heard. */
    open fun visit(r: Recording) = Unit

    /** Hands over what is still in memory. */
    open fun flush(r: Recording) = Unit
}

/** What the recorder offers its sources. */
interface Recording {
    val context: Context
    val handler: Handler
    val ledger: Ledger
    val rates: Rates

    fun now(): Long

    /** Wall-clock time of a sensor event. */
    fun time(eventNanos: Long): Long

    /** Minutes east of UTC at [t]. */
    fun zone(t: Long): Int

    /** Stores [entry] with the next batch; null is ignored, so buffers can hand over directly. */
    fun write(entry: Entry?)

    /** An event that happened now. Fields without a value are left out. */
    fun event(stream: String, vararg fields: Pair<String, Any?>) {
        val t = now()
        write(Entry.json(stream, t, zone(t), *fields))
    }

    /** Stores the state of something when it differs from the last time. */
    fun snapshot(stream: String, json: String)
}

/** How a source is doing. */
enum class State {
    /** Listening. */
    WORKING,

    /** Needs the owner to allow something first. */
    WAITING,

    /** This device doesn't have it. */
    MISSING,

    /** Switched off by the owner. */
    OFF,

    /** It broke; the recorder will try again. */
    FAILING,

    /** Paused, because the recorder isn't running or storage is almost full. */
    IDLE,
}

class Standing(val source: Source, val state: State, val need: Need? = null, val detail: String? = null)
