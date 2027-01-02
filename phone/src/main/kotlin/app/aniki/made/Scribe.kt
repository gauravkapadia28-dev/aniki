package app.aniki.made

import android.content.Context
import android.os.PowerManager
import app.aniki.core.Entry
import app.aniki.core.Life
import app.aniki.core.Streams
import app.aniki.engine.Book
import app.aniki.engine.Choices
import app.aniki.engine.Chronicle
import app.aniki.engine.Figure
import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.LeftAlone
import app.aniki.engine.Less
import app.aniki.engine.Night
import app.aniki.engine.NightForecasts
import app.aniki.engine.Page
import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Side
import app.aniki.engine.Span
import app.aniki.engine.TimeUp
import app.aniki.engine.Wrong
import app.aniki.engine.Zones
import app.aniki.engine.find.Asked
import app.aniki.engine.find.CaseBook
import app.aniki.engine.find.Change
import app.aniki.engine.find.Dated
import app.aniki.engine.find.Findings
import app.aniki.engine.find.Found
import app.aniki.engine.find.Played
import app.aniki.engine.find.Table
import app.aniki.record.Power
import app.aniki.store.Ledger
import app.aniki.store.Move
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/** The ledger as the engine reads it. */
class LedgerBook(private val ledger: Ledger, private val now: Long) : Book {
    private val all by lazy {
        // The ledger knows when the recorder last signed in, which is some minutes ago while it runs.
        val lives = ledger.lives("phone")
        lives.map { if (it === lives.last() && now - it.alive in 0..FRESH) Life(it.started, now, it.reason) else it }
    }

    override fun read(stream: String, from: Long, to: Long): List<Page> {
        val until = minOf(to, now)
        // An entry of Guna that was moved to another time would otherwise still be found where it was.
        val found = if (stream.startsWith(Streams.GUNA)) ledger.current(stream, from, until) else ledger.read(stream, from, until, Int.MAX_VALUE)
        return found.map { Page(it.id, it.entry) }
    }
    override fun lives(): List<Life> = all

    private companion object {
        const val FRESH = 20 * 60_000L
    }
}

/**
 * Keeps what the engine makes of the ledger up to date, in both versions: on the charger, and when somebody opens a
 * screen that shows it. Only those chapters are written anew that something new touches. The methods of the register
 * and the search for findings follow on the charger, because they can take long.
 */
class Scribe(
    private val context: Context, private val ledger: Ledger, val made: Both, private val register: Register = Register.own, private val now: () -> Long = System::currentTimeMillis,
) {
    private val gathers = register.gathers
    private val reads = Chronicle.reads(register.worked, gathers)

    /** The measures that the version alone doesn't know, and the rows. */
    private val hidden = register.worked.filter { it.guna }.map { it.id }.toSet()
    private val hiddenRows = gathers.asked - register.on(Side.ALONE).gathers.asked

    private val busy = AtomicBoolean()

    /** When the methods last had their turn, or something failed. */
    @Volatile private var last = 0L

    /** Whether the days were all written the last time. Only touched while [busy]. */
    private var whole = false

    /** How many methods had their turn since a night began, and whether its rest is still to come. Only touched while [busy]. */
    private var had = 0
    private var begun = false

    /** What went wrong the last time, or null. */
    @Volatile var trouble: String? = null
        private set

    /** Called at the end of a round. The work takes a thread of its own, and the phone stays awake for it a few minutes at most. */
    fun onTheCharger(battery: Power) {
        if (!battery.ample || now() - last in 0..REST || busy.get()) return
        Thread({
            val awake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aniki:scribe")
            awake.acquire(NIGHT)
            try {
                val began = now()
                val until = began + PATIENCE
                write(maxAge = 0) { now() < until }
                // This takes several nights the first time. The methods get their half of each.
                lessen { now() < until - PATIENCE / 2 }
                leftAlone { now() < until - PATIENCE / 2 }
                // A screen that somebody has just opened may be bringing the days up to date.
                while (workShown { now() < until } == null && now() < until) Thread.sleep(1_000)
                // The search has minutes of its own, so that the methods can't use them up (E19).
                val end = minOf(now() + PATIENCE, began + 2 * PATIENCE)
                while (busy.get() && now() < end) Thread.sleep(1_000)
                find { now() < end }
                play { now() < end }
                // What nobody sees tonight comes last, with all that is left of the night but a minute to write down its forecasts.
                val last = began + NIGHT - 60_000
                while (work { now() < last } == null && now() < last) Thread.sleep(1_000)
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

    /** Runs the methods that are due, for as long as it [may] go on. Returns how many are left for another night, or null when something else is being written. */
    fun work(may: () -> Boolean = { true }): Int? = work(false, may)

    /** The same for those alone that have their turn every night, because a screen shows what they say. */
    private fun workShown(may: () -> Boolean): Int? = work(true, may)

    private fun work(shown: Boolean, may: () -> Boolean): Int? {
        if (!busy.compareAndSet(false, true)) return null
        try {
            // Only this counts as a time on the charger. A screen that brings the days up to date doesn't put the methods off.
            if (may()) last = now()
            val verdicts = Verdict.all(ledger)
            val until by lazy { now() + FACTS }
            val night = Night(
                register, made, without = verdicts.filterValues { it.word == Verdict.LEAVE }.keys,
                first = Verdict.wrong(verdicts, made.with.results(), register), leading = Side.entries.associateWith { made.of(it).leaders() },
                weekly = ahead().let { written -> Side.entries.filterTo(HashSet()) { side -> ahead(side)?.let { isWeekDue(written, side, it) } == true } },
                briefly = { now() < until },
            )
            val left = if (shown) night.workShown(may) else night.work(may)
            // The rest of a night is counted with what came before the search.
            had = night.ran + if (shown || !begun) 0 else had
            begun = shown
            made.with.turns(had, had + left)
            night.trouble.firstOrNull()?.let { trouble = it }
            // All forecasts are gone through for this. What is written after the search changes nothing that is known by now.
            if (shown || had == night.ran) lead()
            foresee(night::told, expected(night))
            return left
        } catch (e: Exception) {
            failed(e)
            return 0
        } catch (e: OutOfMemoryError) {
            failed(e)
            return 0
        } finally {
            busy.set(false)
        }
    }

    /**
     * Looks through the days of each version for findings, for as long as it [may] go on, unless nothing that they rest on
     * has changed. Then writes the reviews that are due. Returns whether both versions are up to date.
     */
    fun find(may: () -> Boolean = { true }): Boolean {
        if (!busy.compareAndSet(false, true)) return false
        try {
            val go = { if (!may()) throw TimeUp() }
            val question = ledger.lastOf(QUESTION)
            // The one that is further behind goes first, so that a night that is cut short doesn't leave it behind for ever.
            for (side in Side.entries.sortedBy { made.of(it).found()?.finished ?: Long.MIN_VALUE }) {
                val kept = made.of(side)
                val stamp = "${kept.changes()} ${register.print} ${kept.dates()?.last?.minus(1)} $question ${Findings.FINDINGS}"
                val before = kept.found()
                if (before != null && kept.foundStamp() == stamp) continue
                go()
                kept.put(findings(side, before, go), stamp)
            }
            // A review is never written again, so it waits until no day and no number is missing.
            if (whole && Night(register, made).derived) Reviews.write(ledger, made, register, now(), go)
            return true
        } catch (e: TimeUp) {
            return false
        } catch (e: Exception) {
            failed(e)
            return false
        } catch (e: OutOfMemoryError) {
            failed(e)
            return false
        } finally {
            busy.set(false)
        }
    }

    /**
     * Plays the days to come of each version from what was last found in it, and writes down the ranges (E27), for as
     * long as it [may] go on. Returns whether both versions were done.
     */
    fun play(may: () -> Boolean = { true }): Boolean {
        if (!busy.compareAndSet(false, true)) return false
        try {
            val go = { if (!may()) throw TimeUp() }
            foresee { side ->
                go()
                val found = made.of(side).found()
                val table = found?.let { Table.of(made.known(side), register.on(side).measures) }
                if (found == null || table == null) { _, _ -> emptyList() } else Played(table, found.links, side, go)::rows
            }
            return true
        } catch (e: TimeUp) {
            return false
        } finally {
            busy.set(false)
        }
    }

    private fun findings(side: Side, before: Found?, go: () -> Unit): Found {
        val kept = made.of(side)
        val known = made.known(side)
        // Too few days: that is kept too, so that it isn't tried again before something changes.
        val table = Table.of(known, register.on(side).measures) ?: return Found(0, -1, emptyList(), emptyList(), null, 0)
        val events = Dated.of(known, table, changes(kept.zones()))
        val cases = CaseBook.of(table, known, register.on(side).cases, go = go)
        // They come after the search, and the other version and the reviews come after them.
        val until by lazy { now() + TOOLS }
        return Findings.of(table, side, kept.all(Choices.METHOD)[Choices.METHOD], Asked.own, if (side == Side.WITH) saved(ledger) else emptyList(), events, before?.check, go, cases, before, days = { known.kinds }, goOn = { go(); if (now() > until) throw TimeUp() })
    }

    /** New devices and updates, each on the date from which the ledger has it (E16). A security patch alone is none. */
    private fun changes(zones: Zones): List<Change> {
        val book = LedgerBook(ledger, now())
        fun between(stream: String, what: (Page, Page) -> List<String>) = book.read(stream, 0, Long.MAX_VALUE / 2)
            .zipWithNext().flatMap { (a, b) -> what(a, b).map { Change(zones.day(b.t0), it) } }
        return between("phone.device") { a, b ->
            listOfNotNull(
                "another phone".takeIf { a.text("model") != b.text("model") },
                "an update of the phone".takeIf { a.text("android") != b.text("android") || a.text("one_ui") != b.text("one_ui") },
            )
        } + between("recorder.start") { a, b -> listOfNotNull("an update of Aniki".takeIf { a.text("app") != b.text("app") }) }
    }

    /**
     * Notes who leads each question that several methods, or one with several choices of days, answer (E31, E35). Only the forecasts in the ledger and the figures that came
     * after them decide, so it is all gone through again each time, and needs no state of its own. The entries of the
     * nights are opened one at a time, because years of them are too many to hold at once.
     */
    private fun lead() {
        try {
            val stored = ledger.read(Forecasts.STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).sortedBy { it.id }
            val entries = stored.asSequence().mapNotNull { NightForecasts.read(Entry.text(it.entry.enc, it.entry.body)) }.asIterable()
            val until = Side.entries.associateWith { side ->
                made.of(side).run { chapters().filter { it.settled }.maxOfOrNull { it.to }?.let { zones().day(it) } ?: Long.MIN_VALUE }
            }
            val looked = Looked(ledger) { 0 }
            val contests = Forecasts.contests(entries, register, { side, measure -> made.of(side).figures(measure) }, { side, day -> day < until.getValue(side) }, looked::dates)
            for (side in Side.entries) made.of(side).lead(contests)
        } catch (e: Exception) {
            failed(e)
        } catch (e: OutOfMemoryError) {
            failed(e)
        }
    }

    /** The rows of the methods that are done, as [foresee] asks for them. */
    private fun expected(night: Night): (Side) -> (String, Set<List<Any?>>) -> List<Forecast> = { side ->
        val kept = made.of(side)
        val results = HashMap<String, Map<String, Result>>()
        val figures = HashMap<String, List<Figure>>()
        val rows = { view: String, there: Set<List<Any?>> ->
            night.forecasts(
                side, view, { choice -> results.getOrPut(choice) { kept.named(choice) } }, { measure -> figures.getOrPut(measure) { kept.figures(measure) } },
            ).filterNot { it.key in there }
        }
        rows
    }

    /** The forecasts that can still matter, each with its number: none is about a date more than a week after the day it was written. */
    private fun ahead(): List<Pair<NightForecasts, Int>> = now().let { t ->
        ledger.read(Forecasts.STREAM, t - 9 * DAY, t + 2 * DAY, Int.MAX_VALUE).mapNotNull { s ->
            NightForecasts.read(Entry.text(s.entry.enc, s.entry.body))?.let { it to (s.entry.key?.substringAfterLast('/')?.toIntOrNull() ?: 0) }
        }
    }

    /** The date that is foretold tonight, or null where there is none. */
    private fun ahead(side: Side): Long? {
        val t = now()
        val kept = made.of(side)
        val newest = kept.dates()?.last ?: return null
        // Dates are those of the chapters, by the clock that they go by. The night belongs to the date to come
        // until four in its morning, unless the chapters hold that day already.
        val zones = kept.zones()
        val date = max(zones.day(t) + if (zones.hour(t) < MORNING) 0 else 1, newest + 1)
        // What a result calls tomorrow is the date after the newest day it knew. That is [newest] for one that was
        // worked out from the chapters as they are now.
        return date.takeIf { it == newest + 1 }
    }

    /** Whether a week is foretold again that begins on [date]. It is once every seven days. */
    private fun isWeekDue(written: List<Pair<NightForecasts, Int>>, side: Side, date: Long): Boolean =
        written.filter { (it, _) -> it.side == side.name.lowercase() && it.view == Forecasts.WEEK }.maxOfOrNull { it.first.from }.let { it == null || it == date || date - it >= WEEK }

    /**
     * Writes down what is expected (E17): for one date to come, and once a week for seven of them. For each version
     * [expected] gives the rows of a view, but for those whose keys are there already. What is written stays. A later
     * visit for the same date only adds what was missing. [told] hears of each version that was looked through. Trouble here leaves the night be.
     */
    private fun foresee(told: (Side) -> Unit = {}, expected: (Side) -> (String, Set<List<Any?>>) -> List<Forecast>) {
        try {
            val t = now()
            val written = ahead()
            for (side in Side.entries) {
                val zones = made.of(side).zones()
                val date = ahead(side) ?: continue
                val of = expected(side)
                val same = written.filter { it.first.side == side.name.lowercase() }
                for (view in listOf(Forecasts.DAY, Forecasts.WEEK)) {
                    val some = same.filter { it.first.view == view }
                    if (view == Forecasts.WEEK && !isWeekDue(written, side, date)) continue
                    val before = some.filter { it.first.from == date }
                    val there = before.flatMapTo(HashSet()) { (entry, _) -> entry.all.map { it.key } }
                    val rows = of(view, there)
                    if (rows.isEmpty()) continue
                    val entry = NightForecasts.of(side, view, date, if (view == Forecasts.DAY) date else date + WEEK - 1, rows)
                    val number = (before.maxOfOrNull { it.second } ?: 0) + 1
                    ledger.append(listOf(Entry.packed(Forecasts.STREAM, t, t, zones.at(t), 1, entry.json(), "${entry.side}/$view/$date/$number")))
                }
                told(side)
            }
        } catch (e: TimeUp) {
            throw e
        } catch (e: Exception) {
            failed(e)
        } catch (e: OutOfMemoryError) {
            failed(e)
        }
    }

    /**
     * Works out the last year again with each source taken out (E9), chapter by chapter, for as long as it [may] go on.
     * After the first time that is one chapter a month, or one that something late has changed.
     */
    fun lessen(may: () -> Boolean = { true }) {
        if (!busy.compareAndSet(false, true)) return
        try {
            val t = now()
            val book = LedgerBook(ledger, t)
            val sources = Less.sources(register.worked)
            val began = Side.entries.associateWith(::began)
            val said = said()
            val open = Side.entries.associateWith { made.of(it).whole().toSet() }
            for (number in open.values.flatten().distinct().sortedDescending()) {
                val sides = Side.entries.filter { number in open.getValue(it) && began[it] != null }
                fun differing(side: Side): Map<String, List<Figure>>? = made.of(side).within(number).let { all ->
                    sources.associateWith { source ->
                        if (!may()) return null
                        Less.differing(all, Chronicle(side.of(Less(book, source)), began.getValue(side)!!, register.on(side).worked, register.on(side).gathers).write(number, t, rows = false).figures)
                    }
                }
                val shared = if (sides.size > 1 && alike(Chronicle.reach(number, register.worked, gathers), said, began.values.filterNotNull())) differing(Side.WITH) ?: return else null
                fun mine(side: Side, all: Map<String, List<Figure>>) = if (side == Side.WITH || hidden.isEmpty()) all else all.mapValues { (_, some) -> some.filter { it.measure !in hidden } }
                for (side in sides) made.of(side).lessen(number, shared?.let { mine(side, it) } ?: differing(side) ?: return)
            }
        } catch (e: Exception) {
            failed(e)
        } catch (e: OutOfMemoryError) {
            failed(e)
        } finally {
            busy.set(false)
        }
    }

    /**
     * Works out what each source tells by itself (S20), for the newest finished chapter that [lessen] has done, with everything only. It goes on source by
     * source for as long as it [may], and the next time begins with the first one that is missing.
     */
    fun leftAlone(may: () -> Boolean = { true }) {
        if (!busy.compareAndSet(false, true)) return
        try {
            val kept = made.with
            val chapter = kept.newestLessened() ?: return
            val done = kept.alone().filter { it.chapter == chapter }.mapTo(HashSet()) { it.source }
            val whole = kept.within(chapter)
            val compared = LeftAlone.compared(whole)
            if (compared.isEmpty()) return kept.alone(chapter, emptyList())
            val sources = Less.sources(register.worked)
            val clocks = register.worked.filter { it.unit == "clock" }.mapTo(HashSet()) { it.id }
            val t = now()
            val book = LedgerBook(ledger, t)
            val began = began(Side.WITH) ?: return
            for (source in sources - done) {
                if (!may()) return
                val known = LeftAlone.known(whole, Chronicle(Less.only(book, source, sources), began, register.worked, gathers).write(chapter, t, rows = false).figures, clocks)
                val without = LeftAlone.known(whole, kept.less(source, chapter), clocks)
                kept.alone(chapter, compared.map { Lone(source, it, chapter, it in known, it !in without) })
            }
        } catch (e: Exception) {
            failed(e)
        } catch (e: OutOfMemoryError) {
            failed(e)
        } finally {
            busy.set(false)
        }
    }

    /** What a version sees of the ledger, and since when. */
    private inner class View(val side: Side, val book: Book, val began: Long) {
        val chronicle = Chronicle(side.of(book), began, register.on(side).worked, register.on(side).gathers)
        val written = made.of(side).chapters().associateBy { it.number }

        /** What was called wrong is said on another day than the one it is about, so that is looked at by itself. */
        val reads = this@Scribe.reads.filter { it != Wrong.STREAM && mayRead(side, it) }
        val tells = Chronicle.TELLS.filter { it != "recorder.source" && mayRead(side, it) }
    }

    private val entered = reads.filter { it != Wrong.STREAM && Streams.entered(it) }
    private val versioned = entered.filter { it.startsWith(Streams.GUNA) }

    /** Where entries that have a newer version were before, as far as the record numbered [seen]. Only touched while [busy]. */
    private val moves = ArrayList<Move>()
    private var seen = 0L

    private fun learnMoves() {
        val top = ledger.newestId
        // A damaged ledger that was set aside counts from the start again.
        if (top < seen) {
            moves.clear()
            seen = 0
        }
        moves += ledger.moves(versioned, seen)
        seen = top
    }

    /** Since when there is something to tell for a [side]. */
    private fun began(side: Side): Long? = ledger.earliest(Chronicle.TELLS.filter { it != "recorder.source" && mayRead(side, it) }, OLDEST)

    /** What was called wrong, or right again. */
    private fun said(): List<Page> = ledger.read(Wrong.STREAM, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).map { Page(it.id, it.entry) }
    private fun List<Page>.about(reach: Span) = filter { it.long("from") in reach.from..reach.to }

    /** Where nothing was entered both versions are the same, and what is worked out for one is good for both. */
    private fun alike(reach: Span, said: List<Page>, began: List<Long>) =
        said.about(reach).isEmpty() && !ledger.touched(entered, reach.from, reach.to) && began.map { max(it, reach.from) }.distinct().size == 1

    private fun mayRead(side: Side, stream: String) = side == Side.WITH || !Streams.entered(stream)

    /**
     * Writes what is missing or out of date, the newest chapter first, for as long as it [may] go on. The one that is
     * still growing is left alone when it is younger than [maxAge]. Returns whether anything changed.
     */
    fun write(maxAge: Long = 0, may: () -> Boolean = { true }): Boolean {
        if (!busy.compareAndSet(false, true)) return false
        whole = false
        try {
            val t = now()
            val book = LedgerBook(ledger, t)
            val views = Side.entries.mapNotNull { side ->
                began(side)?.let { View(side, book, it) }
            }
            var changed = false
            for (side in Side.entries) {
                val numbers = views.firstOrNull { it.side == side }?.let { Chronicle.number(it.began)..Chronicle.number(t) } ?: LongRange.EMPTY
                for (gone in made.of(side).chapters().map { it.number }.filter { it !in numbers }) {
                    made.of(side).remove(gone)
                    changed = true
                }
            }
            if (views.isEmpty()) return changed
            val said = said()
            val broke = LinkedHashSet<String>()
            learnMoves()
            for (number in (Chronicle.number(views.minOf { it.began })..Chronicle.number(t)).reversed()) {
                if (!may()) return changed
                val reach = Chronicle.reach(number, register.worked, gathers)
                val due = views.filter { it.isDue(number, reach, said.about(reach), t, maxAge) }
                if (due.isEmpty()) continue
                val through = ledger.newestId
                val shared = if (alike(reach, said, views.map { it.began })) due.maxBy { it.side }.chronicle.write(number, t) else null
                for (view in due) {
                    val chapter = shared?.let { if (view.side == Side.ALONE) it.without(hidden, hiddenRows) else it } ?: view.chronicle.write(number, t)
                    broke += chapter.trouble
                    made.of(view.side).put(chapter, through, register.print)
                }
                changed = true
            }
            trouble = broke.firstOrNull()
            whole = true
            return changed
        } catch (e: Exception) {
            failed(e)
            return false
        } catch (e: OutOfMemoryError) {
            failed(e)
            return false
        } finally {
            busy.set(false)
        }
    }

    /** The recorder lives in the same process, so nothing that goes wrong here may end it. What failed isn't tried again on every round. */
    private fun failed(e: Throwable) {
        trouble = if (e is OutOfMemoryError) "The phone has too little memory free just now" else e.message ?: e.javaClass.simpleName
        last = now()
    }

    private fun View.isDue(number: Long, reach: Span, told: List<Page>, t: Long, maxAge: Long): Boolean {
        if (number < Chronicle.number(began)) return false
        val before = written[number] ?: return ledger.touched(tells, reach.from, reach.to)
        if (before.measures != register.print) return true
        if (side == Side.WITH && told.any { it.id > before.through }) return true
        if (!before.settled && t - before.to in 0..maxAge) return false
        if (!before.settled && t >= reach.to || ledger.touched(reads, reach.from, reach.to, before.through)) return true
        // A day's allowance, as in reading: an entry can have begun before the reach and last into it.
        return side == Side.WITH && moves.any { it.id > before.through && it.from in reach.from - DAY..reach.to && it.to >= reach.from }
    }

    private companion object {
        const val PATIENCE = 5 * 60_000L

        /** What the tools that stand beside a finding get of it, for each version. */
        const val TOOLS = 60_000L

        /** What the sentences about numbers get before the old versions and the other choices of days. */
        const val FACTS = 60_000L

        /** All of it together (E19). */
        const val NIGHT = 3 * PATIENCE
        const val DAY = 24 * 3_600_000L

        /** So early in the morning a night still belongs to the date that begins with it. */
        const val MORNING = 4.0
        const val WEEK = 7

        /** Between two times on the charger. */
        const val REST = 3 * 60 * 60_000L

        /** Older than any phone that could have written it, in 2008. A time before that is a mistake. */
        const val OLDEST = 1_199_145_600_000L
    }
}
