package app.aniki.record

import android.content.Context
import android.os.Debug
import android.os.Handler
import app.aniki.core.Door
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Parcel
import app.aniki.core.Taken
import app.aniki.store.Ledger
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Where a source belongs on the screen. */
enum class Group(val title: String) {
    BODY("Body"),
    PHONE("Phone"),
    PLACES("Places and surroundings"),
    PEOPLE("People and plans"),
    DEVICE("The phone itself"),
    ENTERED("What you enter yourself"),
}

/** How a source comes by what it stores, the cheapest way first. */
enum class Way(val title: String) {
    /** The phone or another app keeps it anyway. It is read afterwards, a few times a day. */
    KEPT("Read a few times a day"),

    /** The phone announces it. */
    ARRIVES("Noted the moment it happens"),

    /** Asked for, in small amounts, and not at all when the battery is low. */
    ASKED("Measured now and then"),
}

/** What the owner can leave out of a source, one by one. */
enum class Part(val title: String, val about: String) {
    APP("Apps", "An app that is off here is dropped as soon as Android names it: from app use, from the list of apps and from Android's diary. If it sets your alarm clock, the time is noted without its name."),
    CALENDAR("Calendars", "A calendar that is off here is not asked for."),
    DEVICE("Devices", "A device that is off here is dropped as soon as Android names it. If sound goes to it, that is noted without its name."),
    WIFI("Wi-Fi names", "A Wi-Fi that is off here is recorded as Wi-Fi, without its name."),
    PLACE("Places", "At a place that is off here, no position is kept, and neither is the name of its Wi-Fi or its mobile cells. Aniki still has to notice that you are there, or it couldn't leave it out."),
    PERSON("People", "Someone who is off here leaves no trace: no message, notification, text or call of theirs is kept. A person can be here more than once, by name and by number. If your contacts have both, leaving out one leaves out the other."),
}

/**
 * One thing the device can tell. Every source stands alone: it checks for itself whether this device has
 * what it takes, and when it can't work the others don't notice.
 *
 * All calls come on the recorder's thread. A source may throw; the recorder notes it and tries again later.
 */
abstract class Source(val id: String, val title: String, val about: String, val group: Group, val way: Way) {
    /** What it reads through. It has no other way to anything. */
    open val doors: List<Door> get() = Doors.of(id)

    /** What can be left out of it one by one. */
    open val parts: List<Part> get() = emptyList()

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

    /**
     * The least time between two visits while somebody is looking at the screens, or null when it needs none for that. What
     * arrives by itself is only written down sooner.
     */
    open val watched: Long? get() = null

    /** Whether a visit is long work. It then waits for the charger, and for a battery that isn't warm. */
    open val heavy: Boolean get() = false

    /**
     * The least time between two looks that went well, also on the charger, where the others keep up by the hour, and also
     * after a restart. Null if more of them do no harm.
     */
    open val apart: Long? get() = null

    /** Whether each charge brings something to read, however short the time since the last visit. */
    open val atCharge: Boolean get() = false

    /** What its owner should know while it works, for instance that another app keeps its door shut. */
    open val word: String? get() = null

    /** Why this device can't provide it, or null if it can. Asked again on every round. */
    open fun missing(context: Context): String? = null

    /** Begins to listen. Only called when nothing is missing and every need is met. */
    open fun start(r: Recording) = Unit

    open fun stop(r: Recording) = Unit

    /**
     * The owner has switched it off or paused Aniki. [stop] also comes when Android ends the recorder for a while; this is
     * for a source that somebody else goes on with meanwhile. It is called once, and also when the source never ran.
     */
    open fun off(r: Recording) = Unit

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

/** A source whose visits are long, so that they are made on a thread of their own. How one went is told when it is over. */
abstract class Errand(id: String, title: String, about: String, group: Group, way: Way) : Source(id, title, about, group, way) {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, id).apply { isDaemon = true } }
    private var running: Future<*>? = null

    /** Whether it is on its way. */
    val busy: Boolean get() = running?.isDone == false

    /** How long one errand may keep the phone awake. */
    protected abstract val patience: Long

    protected abstract fun run(r: Recording)

    final override fun visit(r: Recording) {
        if (busy) return
        val sleep = r.awake(this, patience)
        running = worker.submit {
            val before = Debug.threadCpuTimeNanos()
            try {
                run(r)
                r.ended(this, null)
            } catch (e: InterruptedException) {
                // The source was stopped. That is no trouble.
            } catch (e: Exception) {
                r.ended(this, e)
            }
            val busy = Debug.threadCpuTimeNanos() - before
            r.handler.post { r.taken(this).busyNs += busy }
            sleep()
        }
    }

    override fun stop(r: Recording) {
        running?.cancel(true)
    }
}

/** One look at something that is kept elsewhere, as the log of reads has it. */
class Look(private val ledger: Ledger, private val door: Door, private val rights: String?, private val about: String?, private val now: () -> Long) {
    private var id: Long? = null
    private val began = now()
    private var seen = 0

    private fun line(): Long = id ?: ledger.opened(door.source, door.id, rights, about, began).also { id = it }

    /** So many more were looked at. */
    fun saw(n: Int) {
        seen += n
    }

    /** Stores what is new among [entries] and, in the same step, how far the import has got. Returns how many were new. */
    fun keep(entries: List<Entry>, mark: String? = null, upTo: String = ""): Int = ledger.together {
        val line = line()
        ledger.counted(line, now(), seen)
        seen = 0
        if (mark == null) ledger.append(entries, line) else ledger.appendAndMark(entries, mark, upTo, line)
    }

    /** A look that brought nothing has its line as well. */
    internal fun close(trouble: String?) {
        if (id != null && seen == 0 && trouble == null) return
        ledger.together { ledger.counted(line(), now(), seen.also { seen = 0 }, trouble) }
    }
}

/** Puts looks into the log of reads. */
class Looks(private val ledger: Ledger, private val now: () -> Long, private val rights: (Door) -> String?) {
    /** Takes over what the companion has heard through [door], under the times at which it did. */
    fun brought(door: Door, parcel: Parcel, mark: String, upTo: String): Int = ledger.together {
        val stranger = parcel.entries.firstOrNull { it.stream !in door.brings }
        require(stranger == null) { "${door.id} doesn't bring ${stranger?.stream}" }
        val line = ledger.opened(door.source, door.id, rights(door), null, parcel.from)
        ledger.counted(line, parcel.to, parcel.seen)
        ledger.appendAndMark(parcel.entries, mark, upTo, line)
    }

    fun <T> look(door: Door, about: String? = null, rights: String? = null, work: (Look) -> T): T {
        val look = Look(ledger, door, rights ?: this.rights(door), about, now)
        try {
            return work(look).also { look.close(null) }
        } catch (e: Throwable) {
            val why = if (e is InterruptedException) "broken off" else (e.message ?: e.javaClass.simpleName).take(300)
            runCatching { look.close(why) }.exceptionOrNull()?.let(e::addSuppressed)
            throw e
        }
    }
}

/** What the recorder offers its sources. */
interface Recording {
    val context: Context
    val handler: Handler
    val ledger: Ledger
    val looks: Looks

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

    /** An [errand] is over, and [trouble] is what went wrong. May be called from any thread. */
    fun ended(errand: Errand, trouble: Exception?)

    /** So many readings have come in through [door], which is counted by the hour. With none, only that it was looked at. */
    fun saw(door: Door, n: Int = 1)

    /** Stores [entry], which came in through [door], with the next batch. Null is ignored, so buffers can hand over directly. */
    fun write(door: Door, entry: Entry?)

    /** An event that happened now and came in through [door]. Fields without a value are left out. */
    fun event(door: Door, stream: String, vararg fields: Pair<String, Any?>) {
        val t = now()
        write(door, Entry.json(stream, t, zone(t), *fields))
    }

    /**
     * One look at something that is kept elsewhere. [work] says what it saw and hands over what is worth keeping. The
     * look goes into the log of reads whatever comes of it. [rights] is only given where [door] can't know it. May be
     * called from any thread.
     */
    fun <T> look(door: Door, about: String? = null, rights: String? = null, work: (Look) -> T): T = looks.look(door, about, rights, work)

    /** Looks at the state of something, and stores it when it differs from the last time. */
    fun snapshot(door: Door, stream: String, json: () -> String)

    /** What the owner has left out, by the names that the sources give it. */
    fun without(part: Part): Set<String>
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

/** What [door] is open by at this moment: those of its rights that the app has. Null where Android asks for none. */
fun Context.rights(door: Door): String? = door.rights.filter { it != it.uppercase() || has("android.permission.$it") }.joinToString(", ").ifEmpty { null }
