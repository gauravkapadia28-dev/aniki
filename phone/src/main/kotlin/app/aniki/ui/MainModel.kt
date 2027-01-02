package app.aniki.ui

import android.app.Application
import android.net.Uri
import android.text.format.DateUtils
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.aniki.Aniki
import app.aniki.BuildConfig
import app.aniki.core.Charge
import app.aniki.core.Check
import app.aniki.core.Checks
import app.aniki.core.Coverage
import app.aniki.core.Drain
import app.aniki.core.Entry
import app.aniki.core.Life
import app.aniki.core.Report
import app.aniki.core.SamsungExport
import app.aniki.core.SeriesCodec
import app.aniki.core.Streams
import app.aniki.engine.Kind
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.find.Saved
import app.aniki.engine.find.What
import app.aniki.made.Reviews
import app.aniki.made.Verdict
import app.aniki.made.saved
import app.aniki.record.BackupFolder
import app.aniki.record.Capacity
import app.aniki.record.CostBook
import app.aniki.record.Need
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.RecorderService
import app.aniki.record.Restore
import app.aniki.record.Rounds
import app.aniki.record.sources.CityWeather
import app.aniki.record.sources.DeviceFacts
import app.aniki.record.sources.Health
import app.aniki.record.sources.Mate
import app.aniki.record.sources.SensorList
import app.aniki.store.Ledger
import app.aniki.store.Total
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.TimeZone

/** One line of what came in today. */
class Tally(val stream: String, val title: String, val samples: Long, val last: Long)

/** The newest export from Samsung Health, and the days it covers. */
class Exported(val made: Long, val from: Long?, val to: Long?)

/** The figures on the first screen. */
class Numbers(
    val coverage: Coverage? = null,
    val today: List<Tally> = emptyList(),
    val needs: List<Need> = emptyList(),
    /** Percent of a full battery a day, once there is a whole day to judge by. */
    val cost: Double? = null,
    val export: Exported? = null,
    val backupAt: Long? = null,
    val backupFolder: Boolean = false,
    val backupTrouble: String? = null,
    val backupLocked: Boolean = false,
    /** Of when the backup is that was last copied to a computer. */
    val copiedAt: Long? = null,
    /** How many backup files lie there from before there was a passphrase. */
    val openFiles: Int = 0,
    val bytes: Long = 0,
)

class MainModel(application: Application) : AndroidViewModel(application) {
    private val app = application as Aniki
    private val ledger: Ledger get() = app.ledger
    val board = app.recorder.state

    private val shown = MutableStateFlow(Numbers())
    val numbers: StateFlow<Numbers> = shown

    private val answers = MutableStateFlow<List<Check>>(emptyList())
    val checks: StateFlow<List<Check>> = answers

    private val message = MutableStateFlow<String?>(null)
    val said: StateFlow<String?> = message

    /** What was read, and what came of it. */
    val log = Log(app)

    /** What the engine makes of it. */
    private val stories = Side.entries.associateWith { Story(app, log, it) }
    private val finders = stories.mapValues { Finder(app, it.value, log) }
    private val workings = stories.mapValues { Worked(app, it.value) }
    fun story(side: Side): Story = stories.getValue(side)
    fun finder(side: Side): Finder = finders.getValue(side)

    /** The figures and what the methods made of them, in one version. */
    fun worked(side: Side): Worked = workings.getValue(side)

    /** The version with everything in it. It is the one that changes when the owner says something. */
    val story: Story = story(Side.WITH)
    val finder: Finder = finder(Side.WITH)

    /** What was found, in words, for every page that tells of it. */
    val words = LinkWords(Register.own, ::dated) { x, unit -> worked(Side.WITH).value(x, unit) }

    /** A date by its number, as the pages about findings write it, and what a measure is called. */
    fun dated(day: Long): String = story.date(day, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)
    fun titled(measure: String): String = Register.own.measure(measure)?.title ?: measure

    /** What the rest of today, tomorrow and the next week hold. */
    val aheads = Aheads(app, story, worked(Side.WITH))

    /** Whether anything was entered at all, so that the two versions can differ. */
    val parted = MutableStateFlow(false)
    /** What is being recorded at this moment. */
    val noticed = Noticed(app, story)
    val erasing = Erasing(app, story, finder)
    val adding = Adding(app, log)

    /** Files that another app has handed over, until the screens have opened a page for each. */
    val handed = MutableStateFlow<List<Uri>>(emptyList())

    /** The cost of the last days, and the entry it was worked out from. A new one comes once an hour. */
    @Volatile private var cost: Pair<Long?, Double?>? = null

    /** When the last backup was made, and how many files that aren't locked lay there then. */
    @Volatile private var open: Pair<Long, Int>? = null

    /** Called whenever the app comes to the front: the moment when Android always lets the recorder start. */
    fun wake() {
        if (app.prefs.recording) RecorderService.ensure(app, "opened")
        app.recorder.review()
        refresh()
    }

    /** Before Android 14 only Health Connect itself knows what was allowed, and says so once, in its answer. */
    fun healthAllowed(kinds: Int) {
        app.prefs.healthGranted = kinds
        wake()
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            // A name for a place is only a label, and a word on a sentence changes no numbers.
            parted.value = ledger.names().any { Streams.entered(it) && it != "said.name" && it != Verdict.STREAM }
            shown.value = numbers()
        }
    }

    /** Called every few seconds while somebody looks: reads now what would otherwise be read on the next round. */
    fun look() = app.recorder.look()

    /** Whether the screens ask for the phone's lock. */
    val guarded = MutableStateFlow(app.prefs.guarded)

    fun guard(on: Boolean) {
        app.prefs.guarded = on
        guarded.value = on
        app.widgets.soon()
    }

    /** Whether the phone has a lock at all. */
    val lockable: Boolean get() = app.gate.possible

    fun pause() {
        app.pause()
        refresh()
    }

    fun go() {
        app.go()
        refresh()
    }

    fun isOn(source: String) = app.prefs.isOn(source)

    fun turn(source: String, on: Boolean) {
        app.prefs.turn(source, on)
        app.recorder.review()
    }

    /** Leaves something out of the sources that know it, or takes it in again. */
    fun leave(part: Part, key: String, out: Boolean) = leave(part, listOf(key), out)

    /** The same for somebody who goes by several names. */
    fun leave(part: Part, keys: List<String>, out: Boolean) {
        // Somebody is left out by every name and number that is theirs, so one of them alone wouldn't bring them back.
        val all = if (part == Part.PERSON && !out) keys + app.namesakes.chosen(keys) else keys
        for (key in all) app.prefs.leave(part, key, out)
        app.recorder.review()
    }

    /** How many were chosen. Of people, that counts names and numbers, but not what the contacts add to them. */
    fun left(part: Part): Int = app.prefs.without(part).size

    fun isMet(need: Need): Boolean = need.met(app)

    fun asked(need: Need): Boolean = need.id in app.prefs.asked

    fun ask(need: Need) {
        app.prefs.asked = app.prefs.asked + need.id
    }

    fun heard() {
        message.value = null
    }

    private fun numbers(): Numbers {
        val now = System.currentTimeMillis()
        app.prefs.note(app)
        val today = ledger.totals("phone", CostBook.day(now))
            .filterNot { it.stream.startsWith("recorder.") || it.stream.startsWith(Streams.MADE) || it.stream.startsWith(SamsungExport.PREFIX) || it.stream in QUIET }
        return Numbers(
            coverage(now), today.map { it.tally() }.sortedByDescending { it.last }, toRecordMore(),
            cost(now), exported(), app.backup.last?.at, app.prefs.backupFolder != null, app.backup.trouble, app.prefs.lock != null, app.prefs.copied.takeIf { it > 0 }, openFiles(), ledger.sizeOnDisk(),
        )
    }

    /** Looks into the folder once after each backup. */
    private fun openFiles(): Int {
        val at = app.backup.last?.at ?: return 0
        open?.takeIf { it.first == at }?.let { return it.second }
        return (runCatching { app.backup.open().size }.getOrNull() ?: return 0).also { open = at to it }
    }

    private fun cost(now: Long): Double? {
        val newest = ledger.newest(CostBook.STREAM)?.id
        cost?.takeIf { it.first == newest }?.let { return it.second }
        return CostBook.days(ledger, now).filter { it.hours >= 20 }.map { it.total }.average().takeIf { it.isFinite() }.also { cost = newest to it }
    }

    private fun exported(): Exported? {
        val stored = ledger.newest("samsung.export") ?: return null
        val o = JSONObject(Entry.text(stored.entry.enc, stored.entry.body))
        return Exported(o.getLong("made"), o.optLong("from").takeIf { it > 0 }, o.optLong("to").takeIf { it > 0 })
    }

    /** What the Recorder screen lists under "To record more". The export folder is chosen on its source's page. */
    internal fun toRecordMore(): List<Need> =
        PhoneNeed.entries.filter { it != PhoneNeed.EXPORT && !it.met(app) && !hidden(it) && app.prefs.asks(it) }

    /** Asking for location all the time only makes sense once location is allowed; Android won't show it otherwise. */
    private fun hidden(need: Need) = when (need) {
        PhoneNeed.LOCATION_ALWAYS -> !PhoneNeed.LOCATION.met(app)
        PhoneNeed.HEALTH -> Health().missing(app) != null
        PhoneNeed.NOTICES, PhoneNeed.TEXTS -> Mate.missing(app) != null
        PhoneNeed.EXPORT -> runCatching { app.packageManager.getPackageInfo(SAMSUNG_HEALTH, 0) }.isFailure
        else -> false
    }

    /** The phone counts steps, and so does Health Connect. */
    private fun Total.tally() = Tally(stream, Streams.describe(stream).title + if (stream.startsWith(Streams.HEALTH)) " (Health Connect)" else "", samples, last)

    private fun coverage(now: Long): Coverage? {
        val since = board.value.since
        // The ledger knows when the recorder last signed in; the screen knows that it is running at this moment.
        val lives = ledger.lives("phone").map { if (it.started == since) Life(it.started, maxOf(it.alive, now), it.reason) else it }
        val first = lives.firstOrNull()?.started ?: return null
        return Coverage.of(lives, maxOf(first, now - (Checks.DAYS * DAY).toLong() - 60_000), now)
    }

    fun loadChecks() {
        viewModelScope.launch(Dispatchers.IO) { answers.value = answer() }
    }

    /** What the ledger holds, stream by stream. */
    suspend fun totals(): List<Total> = withContext(Dispatchers.IO) { ledger.totals("phone") }

    private fun clock(t: Long): String =
        DateUtils.formatDateTime(app, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)

    private fun answer(): List<Check> {
        val now = System.currentTimeMillis()
        val lives = ledger.lives("phone")
        val coverage = coverage(now) ?: Coverage.of(lives, now, now)
        val first = lives.firstOrNull()?.started ?: now
        val days = (now - maxOf(first, now - 7 * DAY)) / DAY.toDouble()
        // Less than a day says little about a day. Samsung's exports come all at once, so they are left out.
        val perDay = if (now - first < DAY) emptyMap() else ledger.totals("phone", CostBook.day(now) - 6)
            .filterNot { it.stream.startsWith(SamsungExport.PREFIX) }.associate { it.stream to it.bytes / days }
        val exports = ledger.totals("phone").filter { it.stream.startsWith(SamsungExport.PREFIX) && it.stream != "samsung.export" }
        return listOf(
            Checks.recording(coverage, ::clock),
            Checks.battery(CostBook.days(ledger, now), ::sourceName, power(now), byDiary(now)),
            Checks.export(exports.associate { it.stream to it.records }, if (PhoneNeed.EXPORT.met(app)) null else "Aniki hasn't been shown the folder yet"),
            Checks.health(Health.writers(ledger), if (PhoneNeed.HEALTH.met(app)) null else "Health Connect isn't allowed yet"),
            Checks.storage(perDay),
        )
    }

    fun sourceName(id: String): String = when (id) {
        CostBook.ROUNDS -> "The rounds"
        CostBook.REST -> "The app itself"
        else -> board.value.sources.firstOrNull { it.source.id == id }?.source?.title ?: id
    }

    /** What else is known about the battery: Android's own count, and how fast it falls. */
    private fun power(now: Long): List<String> {
        val counted = CostBook.counted(ledger, now)
        val charges = charges("phone.battery", now - 3 * DAY, now)
        return listOfNotNull(
            counted.takeIf { it.isNotEmpty() }?.let { c ->
                fun span(name: String) = Checks.span(((c[name] ?: 0.0) * 1000).toLong())
                "Android's own count, last 7 days: ${span("busy_s")} of processor time, ${span("awake_s")} kept awake, ${span("satellites_s")} of satellites"
            },
            Drain.of(charges, screen = false).perHour?.let { "With the screen off, the whole phone loses ${Checks.one(it)}% an hour" },
            Capacity.now(app)?.let { holds -> "The battery holds about ${holds.toInt()} mAh" + (Capacity.new(app)?.let { ", new it held ${it.toInt()}" } ?: "") },
        )
    }

    /**
     * What the app took by Android's own diary, in percent of a full battery a day, once that covers most of a day.
     * Each diary runs from one full charge to the next and is read more than once, so the largest figure of each counts.
     */
    private fun byDiary(now: Long): Double? {
        class Span(val began: Long, val to: Long, val took: Double)
        val spans = ledger.read("phone.diary", now - 7 * DAY, now).mapNotNull { stored ->
            val o = runCatching { JSONObject(Entry.text(stored.entry.enc, stored.entry.body)) }.getOrNull() ?: return@mapNotNull null
            if (o.has("began")) Span(o.getLong("began"), stored.entry.t1, o.optJSONObject("took")?.optDouble(app.packageName, 0.0) ?: 0.0) else null
        }.groupBy { it.began }.values.map { same -> Span(same[0].began, same.maxOf { it.to }, same.maxOf { it.took }) }
        val hours = spans.sumOf { it.to - it.began } / 3_600_000.0
        return if (hours < 20) null else spans.sumOf { it.took } / hours * 24 * 100 / Capacity.best(app)
    }

    private fun charges(stream: String, from: Long, to: Long): List<Charge> = ledger.read(stream, from, to).flatMap { stored ->
        val s = SeriesCodec.decode(stored.entry.body, stored.entry.t0)
        List(s.size) { i -> Charge(s.times[i], s.channels[0][i], s.channels[4][i] > 0, s.channels[5][i] > 0) }
    }

    /** Every right that the phone knows, and how it stands with Aniki's apps. */
    suspend fun rights(): RightsStory = withContext(Dispatchers.IO) { RightsBook(app).story() }

    /** The text of the test report. It describes the devices, never what the owner did. */
    fun report(): String {
        val board = board.value
        val about = DeviceFacts.facts() + listOf(
            "app" to BuildConfig.VERSION_NAME,
            "ledger" to "${ledger.newestId} records, ${Checks.size(ledger.sizeOnDisk().toDouble())}",
            "newest export" to (exported()?.let { clock(it.made) } ?: "none"),
        )
        val sources = board.sources.map { s ->
            "${s.source.title}: ${s.state.name.lowercase()}" + (s.need?.let { " (${it.id})" } ?: "") + (s.detail?.let { ", $it" } ?: "")
        }
        val notes = ledger.read("recorder.note", System.currentTimeMillis() - 7 * DAY, System.currentTimeMillis()).takeLast(20)
            .map { "${clock(it.entry.t0)}: ${Entry.text(it.entry.enc, it.entry.body)}" }
        return Report.text("Aniki test report", about, answer(), listOf("Sources" to sources, "Notes" to notes, "Rights" to listOf(Rights.line(RightsBook(app).unknown())), "Sensors" to SensorList.lines(app)))
    }

    fun useFolder(folder: Uri) {
        if (!BackupFolder.onPhone(folder)) return say("That folder isn't on the phone itself. Choose one that no online service keeps.")
        app.prefs.backupFolder = folder
        viewModelScope.launch(Dispatchers.IO) { backUp() }
    }

    private fun backUp() {
        message.value = attempt { app.backup.piece()?.let { "Backup written, ${Checks.size(it.toDouble())}" } ?: "Nothing to back up yet" }
        refresh()
    }

    /** Locks the backups from now on, and says whether that went well. */
    fun lock(passphrase: String, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val well = withContext(Dispatchers.IO) { runCatching { app.backup.lock(passphrase) } }
            done(well.isSuccess)
            if (well.isFailure) say("That didn't work: ${well.exceptionOrNull()?.message}")
            if (well.isSuccess && hasFolder()) withContext(Dispatchers.IO) { backUp() } else refresh()
        }
    }

    fun hasFolder(): Boolean = app.prefs.backupFolder != null

    /** Opens the newest backup with the [passphrase], and tells what it found. */
    fun tryOut(passphrase: String, done: (String) -> Unit) {
        viewModelScope.launch {
            done(
                withContext(Dispatchers.IO) {
                    attempt {
                        val it = app.backup.tryOut(passphrase)
                        "It opens. The newest file, ${it.name}, holds ${String.format("%,d", it.entries)} entries. The last one was stored on ${clock(it.newest)}."
                    }
                },
            )
        }
    }

    /** The ledgers of other installs whose files lie in the backup folder, or null when there is no folder. */
    suspend fun others(): List<Restore.Set>? = withContext(Dispatchers.IO) { app.prefs.backupFolder?.let { folder -> runCatching { Restore(app, ledger).sets(folder) }.getOrDefault(emptyList()) } }

    /**
     * Puts one of them together, to take the place of this ledger when the app starts again. The recorder stands still
     * meanwhile, or what it writes would stay behind. [done] gets what to say, and whether it went well.
     */
    fun bringBack(set: Restore.Set, passphrase: String, told: (String) -> Unit, done: (String, Boolean) -> Unit) {
        val folder = app.prefs.backupFolder ?: return
        viewModelScope.launch {
            app.still = true
            RecorderService.end(app)
            val back = withContext(Dispatchers.IO) {
                delay(1_500)
                runCatching { Restore(app, ledger).bring(folder, set, passphrase) { n -> told("File $n of ${set.files.size}") } }
            }
            app.still = false
            back.fold(
                { b ->
                    val holes = if (b.missing.isEmpty()) "" else " ${b.missing.sumOf { it.last - it.first + 1 }} entries are missing, because their file is."
                    done("${String.format("%,d", b.entries)} entries are together.$holes", true)
                },
                { e ->
                    wake()
                    done("It didn't work: ${e.message ?: e.javaClass.simpleName}", false)
                },
            )
        }
    }

    /** The owner's own word on something that was worked out. It goes into the ledger like everything else. */
    fun call(site: Int, name: String, then: () -> Unit) {
        viewModelScope.launch {
            story.call(site, name)
            then()
        }
    }

    /** Marks this moment, and says which it was. */
    fun mark(then: (Long) -> Unit) {
        viewModelScope.launch { then(withContext(Dispatchers.IO) { app.marks.mark() }) }
    }

    fun callMark(at: Long, word: String, then: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { app.marks.call(at, word) }
            then()
        }
    }

    fun removeMark(at: Long, then: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { app.marks.remove(at) }
            then()
        }
    }

    fun judge(kind: Kind, from: Long, what: String?, wrong: Boolean, then: () -> Unit) {
        viewModelScope.launch {
            story.judge(kind, from, what, wrong)
            then()
        }
    }

    /** The owner has just copied the backup folder to a computer (L13). */
    /** What the owner says about a sentence, or takes back when [word] is null. */
    fun verdict(one: Learned, word: String?, then: () -> Unit) {
        viewModelScope.launch {
            story.verdict(one, word)
            then()
        }
    }

    fun verdict(of: String, says: String, word: String?, then: () -> Unit) {
        viewModelScope.launch {
            story.verdict(of, says, word)
            then()
        }
    }

    /** Saves a question of the owner's, to be tested on the days to come, or takes one back. */
    fun test(look: Look) {
        viewModelScope.launch { story.question(look.x, look.y, look.lag, look.sign) }
    }

    fun untest(one: Saved, then: () -> Unit) {
        viewModelScope.launch {
            story.question(one.x, one.y, one.lag, one.sign, gone = true)
            then()
        }
    }

    suspend fun understood(): Understood = Learner(app, story, worked(Side.WITH), ::sourceName).tell()

    /** One link that was found, or null when it is gone. */
    suspend fun finding(id: String): FindingPage? = withContext(Dispatchers.IO) { FindingPage.of(id, app.made.with.found(), app.made.alone.found(), Verdict.all(ledger), Register.own.measures, words, Reviews.all(ledger, Side.WITH).firstOrNull()) }

    /** What was different after something happened, or null when it is gone. */
    suspend fun event(kind: What, lastBefore: Long): EventPage? = withContext(Dispatchers.IO) { EventPage.of(kind, lastBefore, app.made.with.found(), Register.own.measures, words) }

    /** The review that was made on a date, or null when there is none. Only that of the version with everything in it is shown. */
    suspend fun review(date: Long): ReviewStory? = withContext(Dispatchers.IO) { ReviewStory.on(ledger, date, Register.own.measures, words) }

    /** The weeks that are over, and what one of them brought. */
    suspend fun weeks(): List<Long> = withContext(Dispatchers.IO) { WeekStory.weeks(app.made.known(Side.WITH), Register.own.measures, story.names().zones.day(System.currentTimeMillis())) }
    suspend fun week(week: Long): WeekStory = withContext(Dispatchers.IO) { WeekStory.of(week, app.made.known(Side.WITH), app.made.with.found(), Verdict.left(ledger), Register.own.measures, words) }

    /** What becomes of each kind of reading that a source brings. */
    suspend fun uses(brings: List<String>): List<StreamUse> = withContext(Dispatchers.IO) { worked(Side.WITH).uses().streams(brings, ledger.names()) }

    /** What the tab Findings shows. */
    suspend fun findings(): FindingsStory = withContext(Dispatchers.IO) {
        FindingsStory.of(app.made.with.found(), app.made.alone.found(), Reviews.all(ledger, Side.WITH), Verdict.left(ledger), Register.own.measures.associate { it.id to it.family }, saved(ledger), changes().some, words::case)
    }

    /** What took over from what, and which findings went back on trial. */
    suspend fun changes(): ChangesStory = withContext(Dispatchers.IO) {
        // Without entries both versions are the same, but for what is drawn by lot.
        ChangesStory.of(Side.entries.filter { it == Side.WITH || parted.value }.associateWith { app.made.of(it).contests() }, app.made.with.setBack(), app.made.with.found(), Verdict.left(ledger), Register.own, words) { x, unit -> worked(Side.WITH).value(x, unit) }
    }

    fun copied() {
        app.prefs.copied = app.backup.last?.at ?: return say("There is no backup to copy yet")
        refresh()
    }

    /** Whom the weather comes from. */
    suspend fun credits(): List<String> = withContext(Dispatchers.IO) { CityWeather.credits(app) }

    /** What can be left out one by one. */
    suspend fun choices(part: Part, shown: List<Choice> = emptyList()): List<Choice> = if (part == Part.PLACE) story.places() else log.choices(part, shown)

    fun removeOpen() {
        viewModelScope.launch(Dispatchers.IO) {
            message.value = attempt {
                app.backup.removeOpen()
                "The older files are gone"
            }
            open = null
            refresh()
        }
    }

    /** Takes only what another app keeps. A path could lead into Aniki's own files. */
    fun hand(files: List<Uri>) {
        val some = adding.texts(files.filter { it.scheme == "content" }.distinct())
        if (some.isEmpty()) say("There was no text file in that. Aniki takes tables saved as CSV, and conversations that a chat app wrote out") else handed.value = some
    }

    fun say(text: String) {
        message.value = text
    }

    /** The folder in which Samsung Health leaves its exports. */
    fun useExports(folder: Uri) {
        app.prefs.exportFolder = folder
        app.recorder.review()
        roundNow()
    }

    fun wholeCopy(target: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            message.value = attempt { app.backup.whole(target)?.let { "Copy written, ${Checks.size(it.toDouble())}" } ?: "Nothing to copy yet" }
        }
    }

    /** One round now, for someone who doesn't want to wait for the next. */
    fun roundNow() = Rounds.go(app, "started", asked = true) { refresh() }

    private fun attempt(work: () -> String): String = try {
        work()
    } catch (e: Exception) {
        "That didn't work: ${e.message ?: e.javaClass.simpleName}"
    }

    private companion object {
        const val DAY = 24 * 60 * 60_000L

        /** Kept in the ledger but no news on a screen. */
        val QUIET = setOf("phone.device", "phone.sensors", "phone.installed", "phone.clock", "phone.capacity", "phone.app_totals", "phone.screen_totals", "phone.app_data")
        const val SAMSUNG_HEALTH = "com.sec.android.app.shealth"
    }
}
