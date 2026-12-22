package app.aniki.record

import android.content.Context
import android.os.Handler
import app.aniki.core.Entry
import app.aniki.core.Taken
import app.aniki.store.Ledger

/** Where a source belongs on the screen. */
enum class Group(val title: String) {
    BODY("Body"),
    PHONE("Phone"),
    PLACES("Places and surroundings"),
    PEOPLE("People and plans"),
    DEVICE("The phone itself"),
}

/** How a source comes by what it stores, the cheapest way first. */
enum class Way(val title: String) {
    /** The phone or another app keeps it anyway. It is read afterwards, a few times a day. */
    KEPT("Read from what is kept anyway"),

    /** The phone announces it. */
    ARRIVES("Arrives by itself"),

    /** Asked for, in small amounts, and not at all when the battery is low. */
    ASKED("Asked for, sparingly"),
}

/**
 * One thing the device can tell. Every source stands alone: it checks for itself whether this device has
 * what it takes, and when it can't work the others don't notice.
 *
 * All calls come on the recorder's thread. A source may throw; the recorder notes it and tries again later.
 */
abstract class Source(val id: String, val title: String, val about: String, val group: Group, val way: Way) {
    /** What the owner has to allow first. */
    open val needs: List<Need> get() = emptyList()

    /** What it can do without but does better with. The source starts afresh when one of these changes. */
    open val helps: List<Need> get() = emptyList()

    /** Whether it fills much storage. The recorder pauses these first when storage is almost full. */
    open val large: Boolean get() = false

    /** Whether it can be held back when the recorder has taken more than its share of the battery. */
    open val dear: Boolean get() = false

    /** The least time between two visits. What is kept anyway can wait. */
    open val every: Long get() = if (way == Way.KEPT) SEVERAL_TIMES_A_DAY else 0

    /** Whether a visit is long work. It then waits for the charger, and for a battery that isn't warm. */
    open val heavy: Boolean get() = false

    /** Why this device can't provide it, or null if it can. Asked again on every round. */
    open fun missing(context: Context): String? = null

    /** Begins to listen. Only called when nothing is missing and every need is met. */
    open fun start(r: Recording) = Unit

    open fun stop(r: Recording) = Unit

    /** Called on a round, and once right after [start]. For things that are read, not heard. */
    open fun visit(r: Recording) = Unit

    /** The screen has gone on or off. */
    open fun screen(r: Recording, on: Boolean) = Unit

    /** What [Recording.spares] says may have changed. */
    open fun paced(r: Recording) = Unit

    /** Hands over what is still in memory. */
    open fun flush(r: Recording) = Unit

    companion object {
        /** A little under six hours, so that rounds which come early don't put it off by one more. */
        const val SEVERAL_TIMES_A_DAY = 5 * 60 * 60_000L + 40 * 60_000L
        const val ONCE_A_DAY = 23 * 60 * 60_000L
    }
}

/** What the recorder offers its sources. */
interface Recording {
    val context: Context
    val handler: Handler
    val ledger: Ledger

    /** Whether the screen is on. The phone is awake then in any case, so listening costs little. */
    val interactive: Boolean

    /** Whether the phone is on its way, set by the source that can tell. The rounds come closer together then. */
    var moving: Boolean

    fun now(): Long

    /** Wall-clock time of a sensor event. */
    fun time(eventNanos: Long): Long

    /** Minutes east of UTC at [t]. */
    fun zone(t: Long): Int

    /** Whether [source] should ask for nothing at present: the battery is low, or the source took too much of it. */
    fun spares(source: Source): Boolean

    /**
     * Keeps the phone awake for [ms] at the most, for readings that [source] has just asked for. What it returns
     * lets the phone sleep again, once they are in. Both may be called from any thread.
     */
    fun awake(source: Source, ms: Long): () -> Unit

    /** Where [source] notes what it takes from the battery. */
    fun taken(source: Source): Taken

    /** For a source that was woken anyway: makes a round if one is due. */
    fun stir()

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
