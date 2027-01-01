package app.aniki.ui

import android.text.format.DateFormat
import android.text.format.DateUtils
import app.aniki.Aniki
import app.aniki.core.Checks
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Fix
import app.aniki.core.Json
import app.aniki.core.Plain
import app.aniki.core.SeriesCodec
import app.aniki.core.Streams
import app.aniki.engine.Doings
import app.aniki.engine.Kind
import app.aniki.engine.Looks
import app.aniki.engine.Steps
import app.aniki.made.LedgerBook
import app.aniki.record.Board
import app.aniki.record.PhoneNeed
import app.aniki.record.Standing
import app.aniki.record.State
import app.aniki.record.sources.Mate
import app.aniki.store.Stored
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.TimeZone

/** One thing that is being recorded, as somebody would know it: what it is, how it stands, and [at] what time that was heard. [now] when it still holds. */
class Thing(val title: String, val value: String, val at: Long, val page: String, val now: Boolean = false, val by: String? = null)

/**
 * What should have come in and didn't, and why. [need] is what would mend it, and one that is [loud] deserves a look. It has [stopped] when it came before.
 * [cause] is the same for all that one thing holds back, and [word] says what is missing.
 */
class Lack(val title: String, val why: String, val need: PhoneNeed?, val loud: Boolean, val page: String, val stopped: Boolean = false, val cause: String = title, val word: String? = null)

/** One card for all that is missing for the same reason. It [holds] back that many. */
class Cause(val title: String, val about: String, val need: PhoneNeed?, val page: String, val loud: Boolean, val holds: Int)

/** How much is held back by how many causes, or null when nothing is. */
internal fun held(causes: List<Cause>): String? {
    if (causes.isEmpty()) return null
    val things = causes.sumOf { it.holds }
    return "${if (causes.size == 1) "1 cause holds" else "${causes.size} causes hold"} back ${if (things == 1) "1 thing" else "$things things"}"
}

class NoticedStory(val things: List<Thing>, val lacks: List<Lack>, /** What the owner has switched off, by name. */ val off: List<String>, val causes: List<Cause>, /** What merely hasn't come yet today. */ val quiet: String?)

/**
 * What is being recorded at this moment, and what isn't although it should be. All of it is read from the ledger itself, so
 * it is as new as the last entry and doesn't wait for anything to be worked out.
 */
class Noticed(private val app: Aniki, private val story: Story? = null) {
    private val ledger get() = app.ledger
    private val plain = Plain(Log::clock, app.labels::of)

    suspend fun story(board: Board, now: Long = System.currentTimeMillis()): NoticedStory = withContext(Dispatchers.IO) {
        val lacks = lacks(board, now)
        val quiet = lacks.filter { it.cause == QUIET }.mapNotNull { it.word }.takeIf { it.isNotEmpty() }?.let { "Nothing yet today: ${words(it)}." }
        NoticedStory(things(now), lacks, board.sources.filter { it.state == State.OFF }.map { it.source.title }, causes(lacks), quiet)
    }

    // What there is

    internal fun things(now: Long): List<Thing> {
        val midnight = midnight(now)
        val book = LedgerBook(ledger, now)
        return listOfNotNull(
            place(now), playing(), connected(now), message(now), other(now, midnight), call(), phone(book, now), steps(book, midnight, now), pulse(), sleep(now), body(), battery(), network(), around(),
            plan(now), photo(), guna(),
        )
    }

    private fun last(stream: String): Pair<Stored, Map<String, Any?>>? = ledger.newest(stream)?.let { it to fields(it) }
    private fun fields(s: Stored): Map<String, Any?> = runCatching { Json.fields(Entry.text(s.entry.enc, s.entry.body)) }.getOrDefault(emptyMap())
    private fun since(stream: String, from: Long, now: Long): List<Stored> = ledger.read(stream, from, now, Int.MAX_VALUE).filter { it.entry.t0 >= from }

    private fun place(now: Long): Thing? {
        val net = last("phone.network")
        val fixes = ledger.newest("phone.location")
        val fix = fixes?.let { SeriesCodec.decode(it.entry.body, it.entry.t0) }?.let { s -> Fix(s.times[s.size - 1], s.channels[0][s.size - 1], s.channels[1][s.size - 1], 0.0) }
        val moved = last("phone.moves")
        val names = story?.let { runCatching { it.names() }.getOrNull() }
        val sites = if (names == null) emptyList() else app.made.with.atlas().sites
        fun name(id: Int) = story!!.called(id, names!!)
        val router = net?.second?.get("router") as? String
        val joined = sites.firstOrNull { router != null && router in it.routers }
        if (joined != null) return Thing("Where you are", name(joined.id), net!!.first.entry.t0, Page.place(joined.id), now = true)
        val setOff = moved?.takeIf { it.second["moving"] == true && it.first.entry.t0 > (fix?.t ?: 0) - 10 * MIN && now - it.first.entry.t0 < 6 * HOUR }
        if (setOff != null) return Thing("Where you are", "On the way", setOff.first.entry.t0, Page.entry(setOff.first.id), now = true)
        if (fix == null) return null
        val near = sites.minByOrNull { it.place.metresTo(fix) }?.takeIf { it.place.metresTo(fix) < NEAR }
        return Thing("Where you are", near?.let { name(it.id) } ?: "A place without a name yet", fix.t, near?.let { Page.place(it.id) } ?: Page.entry(fixes.id))
    }

    private fun playing(): Thing? {
        val (s, o) = last("phone.playing") ?: return last("phone.audio")?.let { (s, o) ->
            val on = (o["playing"] as? List<*>).orEmpty().isNotEmpty()
            Thing("Playing", if (on) plain.sound(o).first { it.startsWith("Sound") || it.startsWith("A call") } else "Nothing", s.entry.t0, Page.entry(s.id), now = on)
        }
        val piece = "${plain.piece(o) ?: "Something"}, in ${app.labels.of("${o["app"]}")}"
        val on = o["state"] == "playing"
        return Thing("Playing", if (on) piece else "Nothing now. Before: $piece", s.entry.t0, Page.entry(s.id), now = on)
    }

    private fun connected(now: Long): Thing? {
        val some = since("phone.bluetooth", now - 3 * DAY, now).map { it to fields(it) }.groupBy { "${it.second["address"]}" }.map { it.value.last() }
        val there = some.filter { it.second["connected"] == true }
        val sound = last("phone.audio")
        val heard = sound?.second?.let(plain::outputs).orEmpty()
        // Without the right to hear of devices, that none is there would be a guess.
        if (heard.isEmpty() && ledger.newest("phone.bluetooth") == null) return null
        val names = (there.map { "${it.second["name"] ?: "A device"}" } + heard).distinct()
        val newest = (some.map { it.first } + listOfNotNull(sound?.first)).maxByOrNull { it.entry.t0 } ?: return null
        return Thing("Connected devices", if (names.isEmpty()) "None" else Plain.some(names, 3), (there.map { it.first }.maxByOrNull { it.entry.t0 } ?: newest).entry.t0, Page.entry(newest.id), now = names.isNotEmpty())
    }

    /** Who wrote last. What they wrote is behind it. */
    private fun message(now: Long): Thing? {
        val heard = since("phone.notices", now - 3 * DAY, now).lastOrNull { s -> fields(s).let { it["kind"] == "msg" && it["own"] != true && (it["from"] ?: it["chat"]) != null } }
        val text = since("phone.texts", now - 30 * DAY, now).lastOrNull { fields(it)["way"] == "in" }
        val s = listOfNotNull(heard, text).maxByOrNull { it.entry.t0 } ?: return null
        val o = fields(s)
        val value = if (s === text) "From ${named("${o["number"] ?: "a hidden number"}")}, as a text message" else "From ${o["from"] ?: o["chat"]}, in ${app.labels.of("${o["app"]}")}"
        return Thing("Last message", value, s.entry.t0, Page.entry(s.id))
    }

    private fun other(now: Long, midnight: Long): Thing? {
        val some = since("phone.notices", midnight, now)
        val last = some.lastOrNull() ?: return null
        return Thing("Notifications", "${Plain.count(some.size.toLong())} today, the last from ${app.labels.of("${fields(last)["app"]}")}", last.entry.t0, Page.entries("phone.notices", midnight, now))
    }

    private fun named(number: String): String = story?.let { s -> runCatching { s.names().directory.name(number) }.getOrNull() } ?: number

    private fun call(): Thing? = last("phone.calls")?.let { (s, o) ->
        Thing("Last call", plain.call((o["type"] as? Number)?.toInt(), "${o["name"] ?: o["number"] ?: "A hidden number"}", (o["seconds"] as? Number)?.toLong() ?: 0), s.entry.t0, Page.entry(s.id))
    }

    private fun phone(book: LedgerBook, now: Long): Thing? {
        val times = Doings.sessions(Looks.of(book, now - 12 * HOUR, now))
        val one = times.lastOrNull() ?: return null
        val apps = times.reversed().asSequence().flatMap { e -> (e.detail["seconds"] as? List<*>).orEmpty().map { "${(it as List<*>)[0]}" } }.filter { it != app.packageName }.map(app.labels::of).distinct().take(3).toList()
        return Thing("On the phone", if (apps.isEmpty()) "Which app you used isn't known" else Plain.some(apps, 3), one.to, Page.entries("phone.apps,phone.screen", one.from, one.to), now = now - one.to < 2 * MIN)
    }

    private fun steps(book: LedgerBook, midnight: Long, now: Long): Thing? {
        val last = listOf("phone.steps", "health.steps").mapNotNull { ledger.newest(it) }.maxByOrNull { it.entry.t1 } ?: return null
        return Thing("Steps today", stepsCount(book, midnight, now)?.let { Plain.count(Math.round(it)) } ?: "None counted yet", last.entry.t1, Page.entries("phone.steps,health.steps", midnight, now))
    }

    /** The steps counted since [midnight], or null when nobody counted any. */
    internal fun stepsCount(book: LedgerBook, midnight: Long, now: Long): Double? {
        val last = listOf("phone.steps", "health.steps").mapNotNull { ledger.newest(it) }.maxByOrNull { it.entry.t1 } ?: return null
        return Steps.of(book, midnight, now).count(midnight, now)?.takeIf { last.entry.t1 >= midnight }
    }

    private fun pulse(): Thing? = last("health.heart_rate")?.let { (s, o) ->
        val row = (o["samples"] as? List<*>)?.lastOrNull() as? List<*> ?: return null
        Thing("Pulse", "${row[1]}", s.entry.t0 + (row[0] as Number).toLong(), Page.entry(s.id), by = device(o))
    }

    private fun device(o: Map<String, Any?>): String = (o["device"] as? String) ?: app.labels.of("${o["app"]}")

    private fun sleep(now: Long): Thing? {
        val made = app.made.with.last(Kind.SLEEP, limit = 6).map { it.episode }.firstOrNull { it.length >= 3 * HOUR }
        val watch = last("health.sleep")
        if (made != null && (watch == null || made.to >= watch.first.entry.t1 - HOUR)) {
            val long = (made.detail["asleep_min"] as? Number)?.toLong()?.times(MIN) ?: made.length
            return Thing("Last sleep", "${Checks.span(long)}, until ${clock(made.to, now)}", made.to, Page.episode(made), by = if (made.detail["watch"] == true) watch?.second?.let(::device) else null)
        }
        return watch?.let { (s, o) -> Thing("Last sleep", "${Checks.span(s.entry.t1 - s.entry.t0)}, until ${clock(s.entry.t1, now)}", s.entry.t1, Page.entry(s.id), by = device(o)) }
    }

    private fun body(): Thing? = ledger.names().filter { it.startsWith(Streams.HEALTH) && it !in TOLD }.mapNotNull { ledger.newest(it) }.maxByOrNull { it.entry.t1 }?.let { s ->
        Thing("Last other body reading", plain.of(s.entry).title, s.entry.t1, Page.entry(s.id), by = device(fields(s)))
    }

    private fun battery(): Thing? = ledger.newest("phone.battery")?.let { s ->
        val all = SeriesCodec.decode(s.entry.body, s.entry.t0)
        val i = all.size - 1
        Thing("Battery", "${all.channels[0][i].toInt()}%" + if (all.channels[4][i] > 0) ", charging" else "", all.times[i], Page.entry(s.id))
    }

    private fun network(): Thing? = last("phone.network")?.let { (s, o) -> Thing("Connection", plain.network(o), s.entry.t0, Page.entry(s.id), now = true) }

    private fun around(): Thing? = listOf("phone.light", "phone.pressure", "phone.temperature", "phone.humidity").mapNotNull { stream ->
        ledger.newest(stream)?.let { s ->
            val all = SeriesCodec.decode(s.entry.body, s.entry.t0)
            val column = Streams[stream].columns[0]
            "${column.name} ${Math.round(all.channels[0][all.size - 1])} ${column.unit}" to (all.times[all.size - 1] to s.id)
        }
    }.takeIf { it.isNotEmpty() }?.let { some -> Thing("Around the phone", some.joinToString(", ") { it.first }.replaceFirstChar { it.uppercase() }, some.maxOf { it.second.first }, Page.entry(some.maxBy { it.second.first }.second.second)) }

    private fun plan(now: Long): Thing? {
        val next = plans(ledger.read("phone.calendar", now, now + 14 * DAY)).firstOrNull { it.entry.t0 > now } ?: return null
        val read = ledger.reads("calendar", limit = 1).firstOrNull()?.to ?: return null
        val o = fields(next)
        val time = if (o["all_day"] == true) DateUtils.formatDateTime(app, next.entry.t0, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE) else clock(next.entry.t0, now)
        return Thing("Next in the calendar", "${o["title"] ?: "A plan without a name"}, $time", read, Page.entry(next.id), by = "the calendar")
    }

    private fun photo(): Thing? = last("phone.photos")?.let { (s, o) -> Thing("Last photo", "A ${o["kind"] ?: "photo"}", s.entry.t0, Page.entry(s.id)) }

    private fun guna(): Thing? = ledger.names().filter { it.startsWith(Streams.GUNA) }.mapNotNull { ledger.newest(it) }.maxByOrNull { it.entry.t0 }?.let { s ->
        Thing("Last entry in Guna", plain.of(s.entry).title, s.entry.t0, Page.entry(s.id))
    }

    /** The last reading of each kind until [t], no older than half an hour. */
    internal fun readings(t: Long, clock: (Long) -> String): List<Pair<String, String>> = READINGS.mapNotNull { (stream, name) ->
        val near = ledger.read(stream, t - HALF, t, Int.MAX_VALUE).lastOrNull { it.entry.t0 <= t && it.entry.t1 >= t - HALF } ?: return@mapNotNull null
        val e = near.entry
        val (at, value) = if (stream == "health.heart_rate") {
            val row = (fields(near)["samples"] as? List<*>).orEmpty().mapNotNull { it as? List<*> }.map { e.t0 + (it[0] as Number).toLong() to it[1] }.lastOrNull { it.first <= t } ?: return@mapNotNull null
            row.first to "${row.second} beats a minute"
        } else {
            val all = SeriesCodec.decode(e.body, e.t0)
            val i = (all.size - 1 downTo 0).firstOrNull { all.times[it] <= t } ?: return@mapNotNull null
            all.times[i] to "${Math.round(all.channels[0][i])} ${Streams[stream].columns[0].unit}"
        }
        if (at < t - HALF) null else name to "$value, at ${clock(at)}"
    }

    /** What came in last of all, for the notification. It names the kind of thing and never a person, a place or a word. */
    fun last(now: Long = System.currentTimeMillis()): String? {
        val some = NAMES.mapNotNull { (stream, name) -> ledger.newest(stream)?.takeIf { it.entry.t1 <= now + MIN }?.let { it.entry.t1 to name } }
        return some.maxByOrNull { it.first }?.let { (at, name) -> "Last noticed: $name, ${DateFormat.getTimeFormat(app).format(Date(at))}" }
    }

    // What there isn't

    internal fun lacks(board: Board, now: Long): List<Lack> {
        if (!board.recording) return emptyList()
        val midnight = midnight(now)
        val by = board.sources.associateBy { it.source.id }
        val sources = EXPECTED.mapNotNull { (id, texts) -> by[id]?.let { lack(it, texts.first, texts.second, midnight, now) } }
        // What the watch and the health apps share comes by one way, and any of it can fail to come while the rest does.
        val shared = if (by["health"]?.state != State.WORKING || now - midnight < 9 * HOUR) emptyList() else SHARED.mapNotNull { (stream, none, from) ->
            val since = midnight - from
            if (ledger.touched(listOf(stream), since, now) || usual(listOf(stream), midnight) < 4) null
            else Lack("$none.", "It usually comes. Health Connect ${read("health", now)}. If your watch hasn't shared it, open its app once.", null, true, Page.source("health"), stopped = true)
        }
        return (sources + shared).sortedWith(compareByDescending<Lack> { it.loud }.thenByDescending { it.stopped })
    }

    private fun lack(standing: Standing, none: String, what: String, midnight: Long, now: Long): Lack? {
        val id = standing.source.id
        val page = Page.source(id)
        val streams = standing.source.doors.flatMap { it.brings }
        val names = streams.flatMap { s -> if (s.endsWith(".*")) ledger.names().filter { it.startsWith(s.dropLast(1)) } else listOf(s) }
        return when (standing.state) {
            State.WAITING -> (standing.need as? PhoneNeed)?.let { need -> app.prefs.asks(need).let { asks -> Lack("$none, because you haven't allowed it", need.why, need.takeIf { asks }, asks, page, cause = "$NEED${need.id}", word = what) } }
            State.MISSING -> when {
                id in setOf(Doors.NOTICES.source, Doors.PLAYERS.source, Doors.TEXTS.source) && Mate.missing(app) != null -> Lack("$none, because the companion app isn't installed", "It is a small app without a screen that hears this for Aniki. The install script puts it on the phone.", null, id == Doors.NOTICES.source, page, cause = COMPANION, word = what)
                id == "health" || names.isNotEmpty() && ledger.newest(names.first()) != null -> Lack("$none", "${standing.detail}.", null, id == "health", page, word = what)
                else -> null
            }
            State.FAILING -> Lack("$none for the moment", "It didn't work: ${standing.detail}. Aniki tries again by itself.", null, true, page, stopped = true, word = what)
            State.IDLE -> standing.detail?.let { Lack("$none", "$it.", null, true, page, word = what) }
            State.WORKING -> {
                val word = standing.source.word
                val trouble = standing.detail
                when {
                    word != null -> Lack("$none", "$word.", null, true, page, word = what)
                    trouble != null -> Lack("$none for the moment", "The last try didn't work: $trouble. Aniki tries again by itself.", null, true, page, stopped = true, word = what)
                    names.isNotEmpty() && ledger.touched(names, midnight, now) -> null
                    // A quiet day and a broken source look alike from outside. What came on most days before tells them apart.
                    names.isNotEmpty() && usual(names, midnight) >= 6 && !ledger.touched(names, midnight - DAY, now) ->
                        Lack("$none since ${since(names, now)}", "It came on most days before. ${title(id)} ${read(id, now)}.", null, true, page, stopped = true, word = what)
                    else -> Lack("$none yet today", "${title(id)} ${read(id, now)}.", null, false, page, cause = QUIET, word = what)
                }
            }
            State.OFF -> null
        }
    }

    /** On how many of the seven days before yesterday something of it came. */
    private fun usual(streams: List<String>, midnight: Long): Int = (2..8).count { ledger.touched(streams, midnight - it * DAY, midnight - (it - 1) * DAY - 1) }
    private fun since(streams: List<String>, now: Long) = streams.mapNotNull { ledger.newest(it)?.entry?.t1 }.maxOrNull()?.let { clock(it, now) } ?: "the start"
    private fun title(id: String) = READ[id] ?: "It"
    private fun read(id: String, now: Long): String = ledger.reads(id, limit = 1).firstOrNull()?.let { "was last read ${clock(it.to, now).let { t -> if (t[0].isDigit()) "at $t" else t }}" } ?: "hasn't been read yet"

    /** The time alone for today, and otherwise with its day. */
    private fun clock(t: Long, now: Long): String {
        val time = DateFormat.getTimeFormat(app).format(Date(t))
        val day = midnight(t)
        val today = midnight(now)
        return when {
            day == today -> time
            day == midnight(today - HOUR) -> "yesterday at $time"
            day == midnight(today + 26 * HOUR) -> "tomorrow at $time"
            else -> "${DateUtils.formatDateTime(app, t, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)}, $time"
        }
    }

    companion object {
        private const val MIN = 60_000L
        private const val HOUR = 60 * MIN
        private const val DAY = 24 * HOUR

        private const val HALF = 30 * MIN

        private const val NEED = "need:"
        private const val COMPANION = "companion"
        private const val QUIET = "quiet"
        private val READINGS = listOf("health.heart_rate" to "Pulse", "phone.battery" to "Battery", "phone.light" to "Light", "phone.pressure" to "Air pressure")

        /** As the story has it for places. */
        private const val NEAR = 150.0

        internal fun midnight(t: Long): Long = TimeZone.getDefault().getOffset(t).let { zone -> Math.floorDiv(t + zone, DAY) * DAY - zone }

        /** [lacks] by what holds them back, in the order in which each cause first comes. What merely hasn't come yet today has none. */
        internal fun causes(lacks: List<Lack>): List<Cause> = lacks.filter { it.cause != QUIET }.groupBy { it.cause }.map { (cause, some) ->
            val first = some.first()
            val bring = "It would bring ${words(some.mapNotNull { it.word })}."
            val (title, about) = when {
                cause.startsWith(NEED) -> "You haven't allowed ${named(cause.removePrefix(NEED))}." to bring
                cause == COMPANION -> "The companion app isn't installed." to "$bring It is a small app without a screen that hears this for Aniki. The install script puts it on the phone."
                else -> "${first.title.trimEnd('.')}." to first.why
            }
            Cause(title, about, first.need, first.page, some.any { it.loud }, some.size)
        }

        /** Where a word has an "and" of its own, a comma keeps the last one apart. */
        private fun words(some: List<String>) = if (some.size > 2 && some.any { " and " in it }) "${some.dropLast(1).joinToString(", ")}, and ${some.last()}" else Plain.some(some, some.size)

        /** A need as it is named after "You haven't allowed". */
        private fun named(id: String): String = PhoneNeed.entries.first { it.id == id }.let { need ->
            when (need) {
                PhoneNeed.LOCATION -> "your location"
                PhoneNeed.USAGE -> "usage access"
                PhoneNeed.ACTIVITY -> "counting steps"
                PhoneNeed.NOTICES -> "notifications for the companion"
                PhoneNeed.TEXTS -> "text messages for the companion"
                PhoneNeed.CALLS -> "the call list"
                PhoneNeed.CALENDAR -> "the calendar"
                PhoneNeed.PHOTOS -> "your photos"
                PhoneNeed.BLUETOOTH -> "Bluetooth devices"
                PhoneNeed.HEALTH -> "Health Connect"
                else -> "\"${need.title}\""
            }
        }

        /** The last version of each event that still stands, in the order of their times. */
        internal fun plans(some: List<Stored>): List<Stored> = some.sortedBy { it.id }.associateBy { it.entry.key?.substringBefore('#') ?: "${it.id}" }.values
            .filter { s -> Json.fields(Entry.text(s.entry.enc, s.entry.body)).let { it["gone"] != true && (it["status"] as? Number)?.toInt() != 2 } }.sortedBy { it.entry.t0 }

        /** These have a line of their own, or say too little alone. */
        private val TOLD = setOf("health.sleep", "health.heart_rate", "health.steps", "health.distance", "health.active_calories", "health.total_calories", "health.exercise", "health.speed", "health.floors", "health.elevation", "health.height", "health.basal_metabolic_rate")

        private val NAMES = mapOf(
            "phone.notices" to "a notification", "phone.playing" to "something playing", "phone.bluetooth" to "a device", "phone.network" to "the connection", "phone.steps" to "steps", "phone.location" to "where you are",
            "phone.calls" to "a call", "phone.texts" to "a text message", "phone.light" to "the light", "phone.battery" to "the battery", "phone.audio" to "sound", "phone.power" to "the charger", "phone.photos" to "a photo", "health.heart_rate" to "your pulse",
        )

        /** What somebody would miss, by the source that brings it, in the order of the screen: as a sentence, and in a word or two. */
        private val EXPECTED = linkedMapOf(
            "places" to ("No places" to "places"), "playing" to ("No music, podcasts or videos heard" to "music, podcasts and videos"), "bluetooth" to ("No devices" to "devices"),
            "notices" to ("No notifications" to "notifications"), "texts" to ("No text messages" to "text messages"), "calls" to ("No calls" to "calls"), "apps" to ("No app use" to "app use, Android's totals and the data of each app"),
            "steps" to ("No steps" to "steps"), "health" to ("Nothing from Health Connect" to "sleep, pulse and steps from the watch and health apps"),
            "calendar" to ("Nothing in the calendar" to "plans"), "photos" to ("No photos" to "photos"), "guna" to ("No entries from Guna" to "entries from Guna"),
        )
        private val READ = mapOf(
            "calls" to "The call list", "texts" to "The list of text messages", "calendar" to "The calendar", "photos" to "The list of photos", "apps" to "Android's list of app use", "health" to "Health Connect", "guna" to "Guna",
            "notices" to "The companion app", "playing" to "The companion app", "bluetooth" to "Bluetooth", "steps" to "The step counter", "places" to "Your position",
        )
        private val SHARED = listOf(Triple("health.sleep", "No sleep from your watch last night", 10 * HOUR), Triple("health.heart_rate", "No pulse from your watch today", 0L))
    }
}
