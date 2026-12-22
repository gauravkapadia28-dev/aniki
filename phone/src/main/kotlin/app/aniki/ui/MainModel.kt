package app.aniki.ui

import android.app.Application
import android.net.Uri
import android.text.format.DateUtils
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.aniki.Aniki
import app.aniki.BuildConfig
import app.aniki.core.Beats
import app.aniki.core.Charge
import app.aniki.core.Check
import app.aniki.core.Checks
import app.aniki.core.Coverage
import app.aniki.core.Drain
import app.aniki.core.Entry
import app.aniki.core.Life
import app.aniki.core.Rates
import app.aniki.core.Report
import app.aniki.core.SeriesCodec
import app.aniki.core.Streams
import app.aniki.record.Need
import app.aniki.record.PhoneNeed
import app.aniki.record.RecorderService
import app.aniki.record.Rounds
import app.aniki.record.sources.DeviceFacts
import app.aniki.record.sources.Health
import app.aniki.record.sources.SensorList
import app.aniki.record.sources.WatchLink
import app.aniki.store.Ledger
import app.aniki.store.Total
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

/** One line of what came in today. */
class Tally(val title: String, val samples: Long, val last: Long)

/** The figures on the first screen. */
class Numbers(
    val coverage: Coverage? = null,
    val phone: List<Tally> = emptyList(),
    val watch: List<Tally> = emptyList(),
    val link: WatchLink.Last? = null,
    val kit: String? = null,
    val needs: List<Need> = emptyList(),
    val backupAt: Long? = null,
    val backupFolder: Boolean = false,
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
        viewModelScope.launch(Dispatchers.IO) { shown.value = numbers() }
    }

    fun pause() {
        app.prefs.recording = false
        RecorderService.end(app)
        refresh()
    }

    fun go() {
        app.prefs.recording = true
        RecorderService.ensure(app, "started")
        refresh()
    }

    fun isOn(source: String) = app.prefs.isOn(source)

    fun turn(source: String, on: Boolean) {
        app.prefs.turn(source, on)
        app.recorder.review()
    }

    fun asked(need: Need): Boolean = need.id in app.prefs.asked

    fun ask(need: Need) {
        app.prefs.asked = app.prefs.asked + need.id
    }

    fun heard() {
        message.value = null
    }

    private fun numbers(): Numbers {
        val now = System.currentTimeMillis()
        val day = Math.floorDiv(now + TimeZone.getDefault().getOffset(now), DAY)
        fun tallies(kind: String) = ledger.totals(kind, day).filterNot { it.stream.startsWith("recorder.") || it.stream in QUIET }
            .map { it.tally() }.sortedByDescending { it.last }
        return Numbers(
            coverage(now), tallies("phone"), tallies("watch"), WatchLink.last(ledger), kit(),
            PhoneNeed.entries.filterNot { it.met(app) || hidden(it) }, app.backup.last?.at, app.prefs.backupFolder != null, ledger.sizeOnDisk(),
        )
    }

    /** Asking for location all the time only makes sense once location is allowed; Android won't show it otherwise. */
    private fun hidden(need: Need) = when (need) {
        PhoneNeed.LOCATION_ALWAYS -> !PhoneNeed.LOCATION.met(app)
        PhoneNeed.HEALTH -> Health().missing(app) != null
        else -> false
    }

    private fun Total.tally() = Tally(Streams.describe(stream).title, samples, last)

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

    private fun clock(t: Long): String =
        DateUtils.formatDateTime(app, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)

    private fun answer(): List<Check> {
        val now = System.currentTimeMillis()
        val lives = ledger.lives("phone")
        val coverage = coverage(now) ?: Coverage.of(lives, now, now)
        val charges = charges("phone.battery", now - 3 * DAY, now)
        val first = lives.firstOrNull()?.started ?: now
        val days = (now - maxOf(first, now - 7 * DAY)) / DAY.toDouble()
        val today = Math.floorDiv(now + TimeZone.getDefault().getOffset(now), DAY)
        // Less than a day says little about a day.
        val perDay = if (now - first < DAY) emptyMap() else (ledger.totals("phone", today - 6) + ledger.totals("watch", today - 6)).associate { it.stream to it.bytes / days }
        return listOf(
            Checks.recording(coverage, ::clock),
            Checks.nights(nights(now), ::clock, watchTrouble()),
            Checks.sensors(rates(now)),
            Checks.health(Health.writers(ledger), if (PhoneNeed.HEALTH.met(app)) null else "Health Connect isn't allowed yet"),
            Checks.cost(Drain.of(charges, screen = false), Drain.of(charges), perDay),
        )
    }

    /** Why there are no raw beats, if the watch has said so. */
    private fun watchTrouble(): String? = if (WatchLink.last(ledger) == null) "Nothing has come from the watch yet" else kit()

    /** What stands in the way of Samsung's sensor kit on the watch, in the watch's own words. */
    private fun kit(): String? {
        val sensors = ledger.newest("watch.sensors") ?: return null
        return runCatching { JSONObject(Entry.text(sensors.entry.enc, sensors.entry.body)).optString("kit").ifEmpty { null } }.getOrNull()
    }

    private fun charges(stream: String, from: Long, to: Long): List<Charge> = ledger.read(stream, from, to).flatMap { stored ->
        val s = SeriesCodec.decode(stored.entry.body, stored.entry.t0)
        List(s.size) { i -> Charge(s.times[i], s.channels[0][i], s.channels[4][i] > 0, s.channels[5][i] > 0) }
    }

    /** From nine in the evening to nine in the morning, for the last seven nights. */
    private fun nights(now: Long): List<app.aniki.core.Night> = (0..6).mapNotNull { back ->
        val evening = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_YEAR, -back - if (get(Calendar.HOUR_OF_DAY) < 21) 1 else 0)
            set(Calendar.HOUR_OF_DAY, 21)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
        }.timeInMillis
        val morning = evening + 12 * 60 * 60_000L
        val beats = ledger.read("watch.beats", evening, morning).map { SeriesCodec.decode(it.entry.body, it.entry.t0) }
        if (beats.isEmpty()) null else Beats.night(evening, morning, beats, charges("watch.battery", evening, morning))
    }

    private fun rates(now: Long) = Rates.sum(
        ledger.read("recorder.rates", now - 3 * DAY, now).mapNotNull { stored ->
            runCatching {
                val o = JSONObject(Entry.text(stored.entry.enc, stored.entry.body))
                val sensors = o.getJSONArray("sensors")
                val counts = (0 until sensors.length()).associate { i ->
                    val row = sensors.getJSONArray(i)
                    row.getString(0) to (row.getLong(1) to row.getLong(2))
                }
                Rates.Part(o.getDouble("hours_on"), o.getDouble("hours_off"), counts)
            }.getOrNull()
        },
    )

    /** The text of the test report. It describes the devices, never what the owner did. */
    fun report(): String {
        val board = board.value
        val about = DeviceFacts.facts() + listOf(
            "app" to BuildConfig.VERSION_NAME,
            "ledger" to "${ledger.newestId} records, ${Checks.size(ledger.sizeOnDisk().toDouble())}",
            "watch" to (WatchLink.last(ledger)?.let { "${it.watch}, last transfer ${clock(it.at)}, ${it.records} records" + (it.trouble?.let { t -> ", trouble since: $t" } ?: "") } ?: "nothing received"),
        )
        val sources = board.sources.map { s ->
            "${s.source.title}: ${s.state.name.lowercase()}" + (s.need?.let { " (${it.id})" } ?: "") + (s.detail?.let { ", $it" } ?: "")
        }
        val notes = ledger.read("recorder.note", System.currentTimeMillis() - 7 * DAY, System.currentTimeMillis()).takeLast(20)
            .map { "${clock(it.entry.t0)}: ${Entry.text(it.entry.enc, it.entry.body)}" }
        return Report.text("Aniki test report", about, answer(), listOf("Sources" to sources, "Notes" to notes, "Sensors of the phone" to SensorList.lines(app), "Sensors of the watch" to watchSensors()))
    }

    private fun watchSensors(): List<String> {
        val stored = ledger.newest("watch.sensors") ?: return emptyList()
        return runCatching {
            val o = JSONObject(Entry.text(stored.entry.enc, stored.entry.body))
            val list: JSONArray = o.getJSONArray("sensors")
            listOf("Samsung's sensor kit: ${o.optString("kit").ifEmpty { "working" }}") + (0 until list.length()).map { i ->
                val s = list.getJSONObject(i)
                "${s.optString("name")} (${s.optString("kind").substringAfterLast('.')}), memory ${s.optInt("memory")}" + if (s.optBoolean("wakes")) ", waking" else ""
            }
        }.getOrDefault(emptyList())
    }

    fun useFolder(folder: Uri) {
        app.prefs.backupFolder = folder
        viewModelScope.launch(Dispatchers.IO) {
            message.value = attempt { app.backup.piece()?.let { "Backup written, ${Checks.size(it.toDouble())}" } ?: "Nothing to back up yet" }
            refresh()
        }
    }

    fun wholeCopy(target: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            message.value = attempt { app.backup.whole(target)?.let { "Copy written, ${Checks.size(it.toDouble())}" } ?: "Nothing to copy yet" }
        }
    }

    /** One round now, for someone who doesn't want to wait for the next. */
    fun roundNow() = Rounds.go(app, "started") { refresh() }

    private fun attempt(work: () -> String): String = try {
        work()
    } catch (e: Exception) {
        "That didn't work: ${e.message ?: e.javaClass.simpleName}"
    }

    private companion object {
        const val DAY = 24 * 60 * 60_000L

        /** Kept in the ledger but no news on a screen. */
        val QUIET = setOf("phone.device", "phone.sensors", "phone.installed", "phone.clock", "watch.device", "watch.sensors", "watch.clock")
    }
}
