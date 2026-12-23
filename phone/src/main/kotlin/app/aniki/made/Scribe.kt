package app.aniki.made

import android.content.Context
import android.os.PowerManager
import app.aniki.core.Life
import app.aniki.engine.Book
import app.aniki.engine.Chronicle
import app.aniki.engine.Page
import app.aniki.record.Power
import app.aniki.store.Ledger
import java.util.concurrent.atomic.AtomicBoolean

/** The ledger as the engine reads it. */
class LedgerBook(private val ledger: Ledger, private val now: Long) : Book {
    private val all by lazy {
        // The ledger knows when the recorder last signed in, which is some minutes ago while it runs.
        val lives = ledger.lives("phone")
        lives.map { if (it === lives.last() && now - it.alive in 0..FRESH) Life(it.started, now, it.reason) else it }
    }

    override fun read(stream: String, from: Long, to: Long): List<Page> = ledger.read(stream, from, minOf(to, now), Int.MAX_VALUE).map { Page(it.id, it.entry) }
    override fun lives(): List<Life> = all

    private companion object {
        const val FRESH = 20 * 60_000L
    }
}

/**
 * Keeps what the engine makes of the ledger up to date: on the charger, and when somebody opens a screen that shows it.
 * Only those chapters are written anew that something new touches.
 */
class Scribe(private val context: Context, private val ledger: Ledger, val made: Made, private val now: () -> Long = System::currentTimeMillis) {
    private val busy = AtomicBoolean()
    @Volatile private var last = 0L

    /** What went wrong the last time, or null. */
    @Volatile var trouble: String? = null
        private set

    /** Called at the end of a round. The work takes a thread of its own, and the phone stays awake for it a few minutes at most. */
    fun onTheCharger(battery: Power) {
        if (!battery.ample || now() - last in 0..REST || busy.get()) return
        Thread({
            val awake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aniki:scribe")
            awake.acquire(PATIENCE)
            try {
                val until = now() + PATIENCE
                write(maxAge = 0) { now() < until }
            } finally {
                if (awake.isHeld) awake.release()
            }
        }, "scribe").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** Does some [work] while nothing is being written, and nothing can begin to be. */
    fun <T> alone(work: () -> T): T {
        val until = System.nanoTime() + PATIENCE * 1_000_000
        while (!busy.compareAndSet(false, true)) {
            check(System.nanoTime() < until) { "Aniki is still working out the last days. Try again in some minutes" }
            Thread.sleep(200)
        }
        try {
            return work()
        } finally {
            busy.set(false)
        }
    }

    /**
     * Writes what is missing or out of date, the newest chapter first, for as long as it [may] go on. The one that is
     * still growing is left alone when it is younger than [maxAge]. Returns whether anything changed.
     */
    fun write(maxAge: Long = 0, may: () -> Boolean = { true }): Boolean {
        if (!busy.compareAndSet(false, true)) return false
        try {
            val t = now()
            val began = ledger.earliest(Chronicle.READS - "recorder.source", OLDEST) ?: return false
            val written = made.chapters().associateBy { it.number }
            val book = LedgerBook(ledger, t)
            val chronicle = Chronicle(book, began)
            val numbers = Chronicle.number(began)..Chronicle.number(t)
            var changed = false
            for (gone in written.keys.filter { it !in numbers }) {
                made.remove(gone)
                changed = true
            }
            for (number in numbers.reversed()) {
                if (!may()) return changed
                val reach = chronicle.reach(number)
                val before = written[number]
                if (before != null && !before.settled && t - before.to in 0..maxAge) continue
                val through = ledger.newestId
                val stale = before == null || !before.settled && t >= reach.to || ledger.touched(Chronicle.READS, reach.from, reach.to, before.through)
                if (!stale || before == null && !ledger.touched(Chronicle.READS - "recorder.source", reach.from, reach.to)) continue
                made.put(chronicle.write(number, t), through)
                changed = true
            }
            last = t
            trouble = null
            return changed
        } catch (e: Exception) {
            trouble = e.message ?: e.javaClass.simpleName
            return false
        } finally {
            busy.set(false)
        }
    }

    private companion object {
        const val PATIENCE = 5 * 60_000L

        /** Between two times on the charger. */
        const val REST = 3 * 60 * 60_000L

        /** Older than any phone that could have written it, in 2008. A time before that is a mistake. */
        const val OLDEST = 1_199_145_600_000L
    }
}
