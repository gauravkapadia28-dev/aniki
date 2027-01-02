package app.aniki.ui

import app.aniki.Aniki
import app.aniki.core.Checks
import app.aniki.core.Coverage
import app.aniki.core.Enc
import app.aniki.core.Entry
import app.aniki.core.Gap
import app.aniki.core.Json
import app.aniki.core.Life
import app.aniki.core.Plain
import app.aniki.core.SamsungExport
import app.aniki.core.SeriesCodec
import app.aniki.core.Streams
import app.aniki.engine.Doings
import app.aniki.engine.Looks
import app.aniki.engine.Side
import app.aniki.engine.Span
import app.aniki.engine.Steps
import app.aniki.engine.Zones
import app.aniki.made.LedgerBook
import app.aniki.store.Ledger
import app.aniki.store.Stored
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What a line of the day is about. The timeline can be narrowed to one of these. */
enum class Sort(val title: String) {
    SLEEP("Sleep"), PLACES("Places and ways"), PEOPLE("People"), PLANS("Plans"), PHONE("Phone use"), SOUND("Music and sound"), NOTICES("Notifications"), BODY("Body"), GUNA("Guna"), PHOTOS("Photos"), YOURS("From you"),
    DEVICES("Devices and connection"), AROUND("Surroundings"), ITSELF("The phone itself"), ANIKI("Aniki itself"),

    /** Hours of which nothing is known. They stand among all the others. */
    GAP("Not recorded"),
}

/**
 * Everything that the ledger has for one day, as lines of a timeline. It reads the entries themselves, so it is there from
 * the first minute and doesn't wait for the engine. Nothing is left out: what comes often is folded, and each fold says
 * what it holds and opens on it. A kind of entry that nobody has thought of here gets a line of its own at the end.
 */
internal class Happenings(private val app: Aniki, side: Side, private val number: Long, private val span: Span, private val zones: Zones, private val now: Long, private val time: (Long) -> String, private val named: (String) -> String = { it }) {
    private class Raw(val s: Stored) {
        val id = s.id
        val t0 = s.entry.t0
        val t1 = s.entry.t1
        val o: Map<String, Any?> by lazy { if (s.entry.enc == Enc.SERIES) emptyMap() else runCatching { Json.fields(Entry.text(s.entry.enc, s.entry.body)) }.getOrDefault(emptyMap()) }
        fun text(name: String) = (o[name] as? String)?.takeIf { it.isNotBlank() }
        fun number(name: String) = (o[name] as? Number)?.toDouble()
    }

    private val ledger = app.ledger
    private val plain = Plain(Log::clock, app.labels::of)
    private val end = min(span.to, now)
    private val names = ledger.names().filterTo(HashSet()) { !it.startsWith(Streams.MADE) && it != "said.question" && (side == Side.WITH || !Streams.entered(it)) }
    private val by = HashMap<String, List<Raw>>()

    /** The entries of this day that no episode of the engine holds, once it is known which those are. */
    private fun raw(stream: String): List<Raw> = by.getOrPut(stream) { if (stream !in names) emptyList() else ledger.read(stream, span.from, span.to, Int.MAX_VALUE).filter { it.entry.t0 in span.from until span.to }.map(::Raw) }

    /** The last one before the day began, to see what has changed. */
    private fun before(stream: String): Raw? = if (stream !in names) null else ledger.read(stream, span.from - 3 * DAY, span.from - 1, Int.MAX_VALUE).lastOrNull { it.entry.t0 < span.from }?.let(::Raw)

    /** [told] are the numbers of the entries that the engine's own episodes hold, and [covered] the streams that are told elsewhere. */
    fun all(told: Set<Long>, covered: Set<String>): List<Moment> {
        val out = ArrayList<Moment>()
        out += gaps()
        out += phone()
        out += messages()
        out += notices()
        out += playing()
        out += screen()
        out += sound()
        out += devices()
        out += connection()
        out += settings()
        out += charger()
        out += calls(told)
        out += plans(told)
        out += body(told)
        out += samsung()
        out += guna()
        out += said()
        out += chats()
        out += contacts()
        out += rare()
        out += installed()
        out += blocks()
        out += aniki()
        val seen = out.flatMapTo(HashSet(covered)) { it.streams } + WORDS
        // Whatever else there is, so that nothing is kept and never shown.
        for (stream in names.sorted()) if (stream !in seen) raw(stream).filter { it.id !in told }.takeIf { it.isNotEmpty() }?.let { some ->
            val title = Streams.describe(stream).title
            out += line(some[0].t0, some.last().t1, if (some.size == 1) plain.of(some[0].s.entry).title else "$title, ${count(some.size)} entries", "", sortOf(stream), some, stream)
        }
        return out.sortedBy { it.from }
    }

    // What the recorder missed

    val missed: List<Gap> by lazy { gaps(ledger, span.from, end, now) }

    private fun gaps() = missed.map { g ->
        Moment(Page.moment(g.from), time(g.from), "Not recorded, ${Checks.span(g.length)}", why(g.why), Tone.INK, Sort.GAP, g.from, g.to, streams = setOf("recorder.start"))
    }

    // The phone in hand

    private fun phone(): List<Moment> {
        val looks = Looks.of(LedgerBook(ledger, now), span.from, span.to)
        val times = Doings.sessions(looks).filter { it.from in span.from until span.to }
        val both = setOf("phone.apps", "phone.screen")
        val used = folded(times, { it.from }, { it.to }, QUARTER).map { some ->
            val by = LinkedHashMap<String, Long>()
            for (e in some) for (row in e.detail["seconds"] as? List<*> ?: emptyList<Any>()) (row as? List<*>)?.let { by.merge(app.labels.of("${it[0]}"), (it[1] as Number).toLong(), Long::plus) }
            val apps = by.entries.sortedByDescending { it.value }.map { it.key }
            Moment(
                Page.entries(both.joinToString(","), some.first().from, some.last().to), time(some.first().from), "On the phone, ${Checks.span(some.sumOf { it.length })}",
                (if (some.size > 1) "${count(some.size)} times: " else "") + if (apps.isEmpty()) "no app in front" else Plain.some(apps), Tone.INK, Sort.PHONE, some.first().from, some.last().to, apps, both,
            )
        }
        val lit = looks.all.filter { !it.used && it.from in span.from until span.to }
        val glances = lit.groupBy { part(it.from) }.values.map { some ->
            Moment(
                Page.entries(both.joinToString(","), some.first().from, some.last().to), time(some.first().from), if (some.size == 1) "The screen lit up, and you didn't use it" else "The screen lit up ${count(some.size)} times without being used",
                if (time(some.first().from) == time(some.last().to)) "" else until(some.last().to), Tone.INK, Sort.PHONE, some.first().from, some.last().to, streams = both,
            )
        }
        return used + glances
    }

    // Who wrote, and what came besides

    private val gone by lazy { raw("phone.notices_gone").groupBy { it.text("id") } }
    private fun personal(r: Raw) = r.text("kind") in setOf("msg", "email", "voicemail", "missed_call") && (r.text("from") ?: r.text("chat")) != null

    private fun messages(): List<Moment> {
        class Said(val r: Raw, val who: String, val own: Boolean, val by: String, val stream: String)
        val all = (raw("phone.notices").filter(::personal).map { Said(it, if (it.o["own"] == true) it.text("chat") ?: it.text("from") ?: "somebody" else it.text("from") ?: it.text("chat")!!, it.o["own"] == true, app.labels.of("${it.text("app")}"), "phone.notices") } +
            raw("phone.texts").map { Said(it, it.text("number")?.let(named) ?: "a hidden number", it.text("way") == "out", "text messages", "phone.texts") }).sortedBy { it.r.t0 }
        // A text message rings as well, and is still one message.
        val texts = all.filter { it.stream == "phone.texts" && !it.own }
        val single = all.filter { a -> a.stream == "phone.texts" || a.own || texts.none { it.who == a.who && abs(it.r.t0 - a.r.t0) < 5 * MIN } }
        return folded(single, { it.r.t0 }, { it.r.t0 }, HALF).map { some ->
            val came = some.filter { !it.own }
            val people = some.groupingBy { it.who }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
            val title = when {
                some.size == 1 -> if (came.isEmpty()) "You wrote to ${people[0]}" else plain.of(came[0].r.s.entry).title.let { if (came[0].stream == "phone.texts") "A text message from ${people[0]}" else it }
                came.isEmpty() -> "You wrote ${Plain.few(some.size)} messages"
                people.size == 1 && came.size == some.size -> "${Plain.few(some.size).replaceFirstChar { it.uppercase() }} messages from ${people[0]}"
                people.size == 1 -> "${people[0]} and you, ${Plain.few(some.size)} messages"
                else -> "${Plain.few(some.size).replaceFirstChar { it.uppercase() }} messages ${if (came.size == some.size) "from" else "with"} ${Plain.few(people.size)} people"
            }
            val opened = opened(some.map { it.r })
            line(
                some.first().r.t0, some.last().r.t0, title,
                listOfNotNull(if (people.size > 1) Plain.some(people, 3) else null, "in ${Plain.some(some.map { it.by }.distinct())}", until(some.last().r.t0).replaceFirstChar { it.lowercase() }.takeIf { some.size > 1 && some.last().r.t0 - some[0].r.t0 > MIN }, opened).joinToString(", ").replaceFirstChar { it.uppercase() },
                Sort.PEOPLE, some.map { it.r }, some.first().stream, people, (some.map { it.stream } + if (opened != null) listOf("phone.notices_gone") else emptyList()).toSet(),
            )
        }
    }

    private fun opened(some: List<Raw>): String? {
        val how = some.mapNotNull { r -> gone[r.place()]?.firstOrNull { it.t0 >= r.t0 }?.text("how") }.groupingBy { it }.eachCount()
        return listOfNotNull(how["opened"]?.let { "${count(it)} opened" }, ((how["dismissed"] ?: 0) + (how["cleared"] ?: 0)).takeIf { it > 0 }?.let { "${count(it)} dismissed" }).joinToString(", ").ifEmpty { null }
    }

    /** Which notification it stood in. Several messages can share one. */
    private fun Raw.place() = text("id").orEmpty().substringBeforeLast('@')

    private fun notices(): List<Moment> {
        val all = raw("phone.notices").filter { !personal(it) }
        val own = raw("phone.notices").map { it.place() }.toSet()
        val folds = all.groupBy { Math.floorDiv(it.t0 + zones.at(it.t0) * MIN, 2 * HOUR) }.values.map { some ->
            val apps = some.groupingBy { app.labels.of("${it.text("app")}") }.eachCount().entries.sortedByDescending { it.value }
            val opened = opened(some)
            line(
                some.first().t0, some.last().t0, if (some.size == 1) plain.of(some[0].s.entry).title else "${count(some.size)} notifications: ${Plain.some(apps.map { it.key })}",
                listOfNotNull(if (some.size > 1 && apps.size > 1) apps.take(4).joinToString(", ") { "${it.key} ${it.value}" } else null, opened, until(some.last().t0).replaceFirstChar { it.lowercase() }.takeIf { some.size > 1 && time(some[0].t0) != time(some.last().t0) }).joinToString(", ").replaceFirstChar { it.uppercase() },
                Sort.NOTICES, some, "phone.notices", apps.map { it.key }, if (opened == null) setOf("phone.notices") else setOf("phone.notices", "phone.notices_gone"),
            )
        }
        val older = raw("phone.notices_gone").filter { it.text("id") !in own }
        return folds + if (older.isEmpty()) emptyList() else listOf(
            line(older[0].t0, older.last().t0, if (older.size == 1) "An older notification went away" else "${count(older.size)} older notifications went away", Plain.some(older.map { app.labels.of("${it.text("app")}") }.distinct()), Sort.NOTICES, older, "phone.notices_gone"),
        )
    }

    // The reader

    /** One line for each app and part of the day. What was read or typed stands behind it, never in it. */
    private fun screen(): List<Moment> {
        val told = listOf("screen.pages" to Sort.PHONE, "screen.typed" to Sort.PHONE, "screen.keys" to Sort.PHONE).flatMap { (stream, sort) ->
            raw(stream).groupBy { it.text("app") to part(it.t0) }.values.map { some ->
                val says = plain.of(some[0].s.entry).title
                val name = some[0].text("app")?.let(app.labels::of)
                line(some[0].t0, some.maxOf { it.t1 }, if (some.size == 1) says else name?.let { screenOf(stream, it) } ?: says, if (some.size == 1) "" else "${count(some.size)} times, ${until(some.last().t0).replaceFirstChar { it.lowercase() }}", sort, some, stream, listOfNotNull(name))
            }
        }
        return told + raw("screen.reader").map { line(it.t0, it.t0, plain.of(it.s.entry).title, "", Sort.ITSELF, listOf(it), "screen.reader") }
    }

    private fun screenOf(stream: String, name: String) = when (stream) {
        "screen.typed" -> "You typed in $name"
        "screen.keys" -> "How you typed in $name"
        else -> "$name on the screen"
    }

    // Sound

    private class Played(val from: Long, var to: Long, val app: String, val pieces: LinkedHashSet<String>, val rows: ArrayList<Raw>, var long: Long)

    /** What was played, a stretch for each app. A break of less than ten minutes doesn't end one. */
    private val played: List<Played> by lazy {
        val out = ArrayList<Played>()
        for ((who, all) in raw("phone.playing").groupBy { "${it.text("app")}" }) {
            var one: Played? = null
            for ((i, r) in all.withIndex()) {
                val on = r.o["state"] == "playing"
                // Without a word of its end, a piece is taken to have lasted for as long as it says it is.
                val until = all.getOrNull(i + 1)?.t0 ?: if (on) min(end, r.t0 + ((r.number("length_s")?.minus(r.number("at_s") ?: 0.0) ?: 600.0) * 1000).toLong().coerceAtLeast(0)) else r.t0
                if (one == null || r.t0 - one.to > 10 * MIN) one = Played(r.t0, r.t0, who, LinkedHashSet(), ArrayList(), 0).also { out += it }
                one.rows += r
                plain.piece(r.o)?.let(one.pieces::add)
                if (on) {
                    // Nothing plays through a whole night because nobody said that it stopped.
                    val to = min(until, r.t0 + 6 * HOUR)
                    one.long += to - r.t0
                    one.to = max(one.to, to)
                } else one.to = max(one.to, r.t0)
            }
        }
        out.sortedBy { it.from }
    }

    val music: List<Bar> get() = played.filter { it.long > 0 }.map { Bar(Page.entries("phone.playing", it.from, it.to), it.from, max(it.to, it.from), app.labels.of(it.app), Tone.INK, 1.0) }

    private fun playing() = played.map { p ->
        val name = app.labels.of(p.app)
        val pieces = p.pieces.toList()
        val on = p.rows.filter { it.o["state"] == "playing" }
        val away = on.count { it.o["elsewhere"] == true }
        line(
            p.from, p.to, if (pieces.size == 1) pieces[0] else if (pieces.isEmpty()) "Something played in $name" else "${Plain.few(pieces.size).replaceFirstChar { it.uppercase() }} pieces in $name",
            listOfNotNull(if (pieces.size > 1) Plain.some(pieces) else null, if (pieces.size == 1) "in $name" else null, if (away == 0) null else if (away == on.size) "on another device" else "partly on another device", if (p.long > MIN) Checks.span(p.long) else null).joinToString(", ").replaceFirstChar { it.uppercase() }, Sort.SOUND, p.rows, "phone.playing", listOf(name),
        )
    }

    private fun sound(): List<Moment> {
        val all = raw("phone.audio")
        if (all.isEmpty()) return emptyList()
        val out = ArrayList<Moment>()
        var last = before("phone.audio")
        val open = LinkedHashMap<String, Raw>()
        last?.let { b -> for (name in plain.outputs(b.o)) open[name] = b }
        class Change(val r: Raw, val says: String, val kind: String)
        val changes = ArrayList<Change>()
        var since: Raw? = null
        for (r in all) {
            val there = plain.outputs(r.o)
            for (name in open.keys - there.toSet()) open.remove(name)!!.let { a -> out += line(max(a.t0, span.from), r.t0, "$name was connected for sound", "For ${Checks.span(r.t0 - max(a.t0, span.from))}", Sort.SOUND, listOf(r), "phone.audio", listOf(name)) }
            for (name in there) open.putIfAbsent(name, r)
            val on = (r.o["playing"] as? List<*>).orEmpty().isNotEmpty()
            if (on && since == null) since = r
            if (!on && since != null) {
                heard(since, r.t0)?.let(out::add)
                since = null
            }
            val was = last?.o
            if (was == null || was["volume"] != r.o["volume"]) r.number("volume")?.let { v -> changes += Change(r, "Volume ${v.toInt()} of ${r.number("volume_max")?.toInt()}", "volume") }
            if (was != null && was["ringer"] != r.o["ringer"]) changes += Change(r, plain.sound(r.o).last(), "ringer")
            last = r
        }
        since?.let { heard(it, end)?.let(out::add) }
        for ((name, a) in open) if (a.t0 >= span.from) out += line(a.t0, end, "$name was connected for sound", if (end >= now - FRESH) "Still connected" else "Connected until the day ended", Sort.SOUND, listOf(a), "phone.audio", listOf(name))
        for (some in changes.groupBy { it.kind }.values.flatMap { folded(it, { c -> c.r.t0 }, { c -> c.r.t0 }, HOUR) }) {
            out += line(
                some[0].r.t0, some.last().r.t0, if (some.size == 1) some[0].says else if (some[0].kind == "volume") "The volume changed ${Plain.times(some.size)}" else "Ringing was changed ${Plain.times(some.size)}", if (some.size == 1) "" else "In the end: ${some.last().says}",
                Sort.SOUND, some.map { it.r }, "phone.audio",
            )
        }
        return out
    }

    /** Sound of which no player said what it was. */
    private fun heard(from: Raw, to: Long): Moment? =
        if (to - from.t0 < MIN || played.any { Span(it.from, max(it.to, it.from + 1)).touches(Span(from.t0, to)) }) null
        else line(from.t0, to, "Sound was playing, ${Checks.span(to - from.t0)}", plain.outputs(from.o).firstOrNull()?.let { "Through $it" } ?: "From the phone itself", Sort.SOUND, listOf(from), "phone.audio")

    // What it was connected with

    private fun devices(): List<Moment> {
        val out = ArrayList<Moment>()
        for ((_, all) in raw("phone.bluetooth").groupBy { "${it.o["address"]}" }) {
            var since: Raw? = null
            var full: Int? = null
            fun close(to: Long, last: Raw?, says: String) {
                val a = since
                val name = (last ?: a)?.text("name") ?: "A Bluetooth device"
                val from = a?.t0 ?: span.from
                val rows = listOfNotNull(a, last)
                out += line(from, to, if (a == null) "$name disconnected" else "$name connected, ${Checks.span(to - from)}", if (a == null) "It was connected before this day began" else says + charged(full, last?.number("charge")?.toInt()), Sort.DEVICES, rows, "phone.bluetooth", listOf(name))
                since = null
                full = null
            }
            for (r in all) if (r.o["connected"] == true) { if (since == null) since = r; full = full ?: r.number("charge")?.toInt() } else close(r.t0, r, until(r.t0))
            if (since != null) close(end, null, if (end >= now - FRESH) "Still connected" else "Until the day ended or later")
        }
        // One that comes and goes all the time is told once for each part of the day.
        return out.groupBy { it.names.first() to part(it.from) }.values.flatMap { some ->
            if (some.size < 4) some else listOf(some.sortedBy { it.from }.let { s -> Moment(Page.entries("phone.bluetooth", s[0].from, s.last().to), s[0].time, "${s[0].names[0]} connected ${Plain.times(s.size)}", "${Checks.span(s.sumOf { it.to - it.from })} in all, ${until(s.last().to).replaceFirstChar { it.lowercase() }}", Tone.INK, Sort.DEVICES, s[0].from, s.last().to, s[0].names, s[0].streams) })
        }
    }

    private fun charged(first: Int?, last: Int?): String = when {
        first != null && last != null && first != last -> ", from $first% to $last% charged"
        last != null -> ", $last% charged"
        else -> first?.let { ", $it% charged at first" } ?: ""
    }

    private fun connection(): List<Moment> = raw("phone.network").groupBy { part(it.t0) }.values.flatMap { some ->
        val says = some.map { plain.network(it.o) }
        if (some.size <= 3) some.zip(says).map { (r, it) -> line(r.t0, r.t0, it, "", Sort.DEVICES, listOf(r), "phone.network", listOfNotNull(r.text("wifi"))) }
        else listOf(line(some[0].t0, some.last().t0, "The connection changed ${Plain.times(some.size)}", Plain.some(says.distinct(), 3) + ", " + until(some.last().t0).replaceFirstChar { it.lowercase() }, Sort.DEVICES, some, "phone.network", some.mapNotNull { it.text("wifi") }.distinct()))
    }

    private fun settings(): List<Moment> {
        var last = before("phone.settings")?.o?.let(plain::settings)
        val changes = raw("phone.settings").map { r -> plain.settings(r.o).let { all -> r to (last?.let { before -> all - before.toSet() } ?: emptyList()).also { last = all } } }
        return folded(changes, { it.first.t0 }, { it.first.t0 }, HOUR).map { some ->
            val says = some.flatMap { it.second }.distinct()
            line(some[0].first.t0, some.last().first.t0, if (says.size == 1) says[0] else if (says.isEmpty()) "The phone's settings were noted" else "Settings changed ${Plain.times(some.size)}", if (says.size > 1) Plain.some(says, 3) else "", Sort.ITSELF, some.map { it.first }, "phone.settings")
        }
    }

    private fun charger(): List<Moment> {
        val all = raw("phone.power")
        val out = ArrayList<Moment>()
        var since: Raw? = null
        for (r in all.filter { "charger" in it.o }) {
            if (r.o["charger"] == true) since = since ?: r
            else {
                val a = since?.t0 ?: span.from
                out += line(a, r.t0, "Charged, ${Checks.span(r.t0 - a)}", level(a, r.t0), Sort.ITSELF, listOfNotNull(since, r), "phone.power")
                since = null
            }
        }
        since?.let { out += line(it.t0, end, "On the charger since ${time(it.t0)}", level(it.t0, end), Sort.ITSELF, listOf(it), "phone.power") }
        val (deep, rest) = all.filter { "charger" !in it.o }.partition { "deep_sleep" in it.o }
        rest.groupBy { it.o.keys to part(it.t0) }.values.forEach { some -> out += line(some[0].t0, some.last().t0, plain.of(some.last().s.entry).title, if (some.size == 1) "" else "Changed ${Plain.times(some.size)}, ${until(some.last().t0).replaceFirstChar { it.lowercase() }}", Sort.ITSELF, some, "phone.power") }
        deep.groupBy { part(it.t0) }.values.forEach { some -> out += line(some[0].t0, some.last().t0, "The phone was in deep sleep ${Plain.times(max(1, some.count { it.o["deep_sleep"] == true }))}", "Android lets it rest when it lies still", Sort.ITSELF, some, "phone.power") }
        return out
    }

    private fun level(from: Long, to: Long): String {
        val all = raw("phone.battery").flatMap { r -> SeriesCodec.decode(r.s.entry.body, r.t0).let { s -> List(s.size) { s.times[it] to s.channels[0][it] } } }.filter { it.first in from - HALF..to + HALF && !it.second.isNaN() }
        return if (all.size < 2) "" else "From ${all.first().second.toInt()}% to ${all.last().second.toInt()}%"
    }

    // Calls, plans and the body, where the engine has made nothing of them

    private fun calls(told: Set<Long>) = raw("phone.calls").filter { it.id !in told }.map { r ->
        val who = r.text("name") ?: r.text("number")?.let(named) ?: "A hidden number"
        line(r.t0, r.t1, plain.call(r.number("type")?.toInt(), who, r.number("seconds")?.toLong() ?: 0), "", Sort.PEOPLE, listOf(r), "phone.calls", listOf(who))
    }

    /** What the calendar has for this day, in its last version. Whole days are kept as the date they stand on, wherever that is. */
    private val planned by lazy {
        if ("phone.calendar" !in names) emptyList() else ledger.read("phone.calendar", span.from - DAY, span.to + DAY, Int.MAX_VALUE).sortedBy { it.id }.associateBy { it.entry.key?.substringBefore('#') ?: "${it.id}" }.values.map(::Raw)
            .filter { r -> if (r.o["all_day"] == true) number in Math.floorDiv(r.t0, DAY)..Math.floorDiv(max(r.t0, r.t1 - 1), DAY) else r.t0 in span.from until max(span.to, zones.time(number + 1, 4.0)) }
    }

    private fun plans(told: Set<Long>): List<Moment> = planned.filter { it.id !in told && it.t0 <= now }.map(::plan)

    /** What is still to come on this day. What was taken out of the calendar isn't. */
    fun ahead(): List<Moment> = planned.filter { it.t0 > now && it.o["gone"] != true && it.number("status") != 2.0 }.map(::plan).sortedBy { it.from }

    private fun plan(r: Raw): Moment {
        val said = plain.of(r.s.entry)
        val all = r.o["all_day"] == true
        return Moment(Page.entry(r.id), if (all) "all day" else time(r.t0), said.title, said.lines.filter { it != "All day" }.joinToString(", "), Tone.INK, Sort.PLANS, if (all) span.from else r.t0, if (all) span.from else r.t1, listOf(said.title), setOf("phone.calendar"))
    }

    private fun body(told: Set<Long>): List<Moment> {
        val out = ArrayList<Moment>()
        val folds = ArrayList<Pair<String, List<Raw>>>()
        for (stream in names.filter { it.startsWith(Streams.HEALTH) }.sorted()) {
            // A record that was corrected comes again under the same number, and the last one counts.
            val some = raw(stream).filter { it.id !in told }.sortedBy { it.id }.associateBy { it.s.entry.key?.substringBefore('@') ?: "${it.id}" }.values.sortedBy { it.t0 }
            if (some.isEmpty()) continue
            if (some.size <= 3 || stream == "health.sleep" || stream == "health.exercise") for (r in some) {
                val said = plain.of(r.s.entry)
                out += line(r.t0, r.t1, said.title, said.lines.joinToString(", "), if (stream == "health.sleep") Sort.SLEEP else Sort.BODY, listOf(r), stream, listOf(Streams.describe(stream).title))
            } else some.groupBy { part(it.t0) }.values.forEach { folds += stream to it }
        }
        for ((_, some) in folds.groupBy { part(it.second[0].t0) }) {
            val from = some.minOf { it.second[0].t0 }
            val to = some.maxOf { (_, rows) -> rows.maxOf { it.t1 } }
            val says = some.mapNotNull { (stream, rows) -> readings(stream, rows) }
            out += Moment(Page.entries(some.joinToString(",") { it.first }, from, some.maxOf { it.second.last().t0 }), time(from), "Readings of your body", (says + until(to).replaceFirstChar { it.lowercase() }).joinToString(", "), Tone.INK, Sort.BODY, from, to, some.map { Streams.describe(it.first).title }, some.map { it.first }.toSet())
        }
        return out
    }

    /** What many readings of one kind come to. What is added up is only added up within one app, because two may have counted the same. */
    private fun readings(stream: String, rows: List<Raw>): String {
        val title = Streams.describe(stream).title.lowercase()
        SUMS[stream]?.let { (field, unit) ->
            val most = rows.groupBy { it.text("app") }.values.maxOf { some -> some.sumOf { it.number(field) ?: 0.0 } }
            return "${count(Math.round(most).toInt())} $unit"
        }
        val field = rows.firstNotNullOfOrNull { r -> r.o.entries.firstOrNull { it.value is Number && it.key !in setOf("modified", "how", "where", "source", "method") }?.key }
        val values = rows.flatMap { r -> (r.o["samples"] as? List<*>)?.mapNotNull { ((it as? List<*>)?.getOrNull(1) as? Number)?.toDouble() } ?: listOfNotNull(field?.let(r::number)) }
        if (values.isEmpty()) return "$title ${count(rows.size)} times"
        fun short(x: Double) = if (x >= 20) "${Math.round(x)}" else Checks.one(x)
        val (low, high) = short(values.min()) to short(values.max())
        return "${NAMES[stream] ?: title} ${if (low == high) low else "$low to $high"}${UNITS[stream] ?: ""}"
    }

    private fun samsung(): List<Moment> {
        val all = names.filter { it.startsWith(SamsungExport.PREFIX) && it != "samsung.export" }.sorted().map { it to raw(it) }.filter { it.second.isNotEmpty() }
        val (told, rest) = all.partition { (_, some) -> some.any { plain.main(it.o) != null } }
        val lines = told.map { (stream, some) ->
            val values = some.mapNotNull { plain.main(it.o) }
            val title = Streams.describe(stream).title
            val (low, high) = Checks.one(values.min()) to Checks.one(values.max())
            line(some[0].t0, some.maxOf { it.t1 }, "$title ${if (low == high) low else "$low to $high"}", "${if (some.size == 1) "One reading" else "${count(some.size)} readings"} from Samsung Health's export", Sort.BODY, some, stream, listOf(title))
        }
        if (rest.isEmpty()) return lines
        val kinds = rest.map { Streams.describe(it.first).title }.distinct()
        val from = rest.minOf { it.second[0].t0 }
        return lines + Moment(
            Page.entries(rest.joinToString(",") { it.first }, from, rest.maxOf { it.second.last().t0 }), time(from), "More from Samsung Health's export", "${kinds.joinToString(", ")}: ${count(rest.sumOf { it.second.size })} entries", Tone.INK, Sort.BODY, from,
            rest.maxOf { (_, some) -> some.maxOf { it.t1 } }, kinds, rest.map { it.first }.toSet(),
        )
    }

    // What the owner entered

    private fun guna(): List<Moment> = names.filter { it.startsWith(Streams.GUNA) }.sorted().flatMap { stream ->
        // One about whole days or weeks began long before.
        ledger.read(stream, span.from - MONTHS, span.to, Int.MAX_VALUE).map(::Raw).filter { it.t0 in span.from until span.to || it.t0 < span.from && it.t1 > span.from }
            .sortedBy { it.number("version") ?: 0.0 }.associateBy { it.text("entry") ?: "${it.id}" }.values.map { r ->
                val said = plain.of(r.s.entry)
                val early = r.t0 < span.from
                Moment(Page.entry(r.id), if (early) "before" else time(r.t0), said.title, said.lines.filter { it != "You entered this in Guna" }.joinToString(", "), Tone.INK, Sort.GUNA, max(r.t0, span.from), r.t1, listOf(said.title.substringBefore(':').substringBefore(" (")), setOf(stream))
            }
    }

    private fun said(): List<Moment> = listOf("said.name", "said.wrong", "said.verdict").flatMap { stream -> raw(stream).map { r -> plain.of(r.s.entry).let { line(r.t0, r.t0, it.title, it.lines.joinToString(", "), Sort.YOURS, listOf(r), stream) } } } +
        raw("said.mark").filter { it.o["gone"] == true }.map { line(it.t0, it.t0, "A mark that you took back", "", Sort.YOURS, listOf(it), "said.mark") }

    private fun chats(): List<Moment> = raw("file.chat").groupBy { it.text("chat") ?: it.text("with") ?: it.text("from") ?: "somebody" }.flatMap { (who, all) ->
        folded(all, { it.t0 }, { it.t0 }, HOUR).map { some -> line(some[0].t0, some.last().t0, if (some.size == 1) "A message with $who" else "${count(some.size)} messages with $who", "From a conversation you added", Sort.PEOPLE, some, "file.chat", listOf(who)) }
    }

    private fun contacts(): List<Moment> = folded(raw("phone.contacts"), { it.t0 }, { it.t0 }, HOUR).map { some ->
        val names = some.mapNotNull { it.text("name") }.distinct()
        line(some[0].t0, some.last().t0, if (some.size == 1) plain.of(some[0].s.entry).title else "${count(some.size)} names for numbers were noted", if (some.size == 1) "" else Plain.some(names, 3), Sort.PEOPLE, some, "phone.contacts", names)
    }

    /** What changes seldom: each by itself, and many in one part of the day together. */
    private fun rare(): List<Moment> = RARE.flatMap { (stream, sort) ->
        raw(stream).groupBy { part(it.t0) }.values.flatMap { some ->
            if (some.size <= 3) some.map { r -> plain.of(r.s.entry).let { line(r.t0, r.t1, it.title, it.lines.take(3).joinToString(", "), sort, listOf(r), stream) } }
            else listOf(line(some[0].t0, some.last().t1, "${Streams.describe(stream).title}, ${count(some.size)} entries", "In the end: ${plain.of(some.last().s.entry).title}", sort, some, stream))
        }
    }

    private fun installed(): List<Moment> = folded(raw("phone.installed"), { it.t0 }, { it.t0 }, HOUR).map { some ->
        val apps = some.map { it.text("name") ?: "${it.text("app")}" }.distinct()
        line(some[0].t0, some.last().t0, if (apps.size == 1) plain.of(some[0].s.entry).title else "${Plain.few(apps.size).replaceFirstChar { it.uppercase() }} apps were updated or installed", if (apps.size == 1) "" else Plain.some(apps, 3), Sort.ITSELF, some, "phone.installed", apps)
    }

    // What is measured all the time, told once for each part of the day

    private fun blocks(): List<Moment> {
        val out = ArrayList<Moment>()
        for ((title, sort, streams) in BLOCKS) {
            val all = streams.associateWith { raw(it) }.filterValues { it.isNotEmpty() }
            for (p in all.values.flatten().map { part(it.t0) }.distinct().sorted()) {
                val here = all.mapValues { (_, some) -> some.filter { part(it.t0) == p } }.filterValues { it.isNotEmpty() }
                val from = here.values.minOf { it[0].t0 }
                val to = here.values.maxOf { some -> some.maxOf { it.t1 } }
                val says = here.map { (stream, some) -> block(stream, some, from, min(to, end)) }
                out += Moment(Page.entries(here.keys.joinToString(","), from, here.values.maxOf { it.last().t0 }), time(from), title, (says + until(to).replaceFirstChar { it.lowercase() }).filter { it.isNotEmpty() }.joinToString(". ") { s -> s.replaceFirstChar { it.uppercase() } }, Tone.INK, sort, from, to, streams = here.keys)
            }
        }
        return out
    }

    private fun block(stream: String, some: List<Raw>, from: Long, to: Long): String = when (stream) {
        "phone.steps" -> Steps.of(LedgerBook(ledger, now), from, max(to, from + 1)).count(from, max(to, from + 1))?.let { "${count(Math.round(it).toInt())} steps" } ?: "Too little to count steps"
        "phone.moves" -> "Moved or put down ${Plain.times(some.size)}"
        "phone.cells" -> "The mobile cells in reach changed ${Plain.times(some.size)}"
        "phone.walk" -> "How you walk was measured ${Plain.times(some.size)}"
        "phone.diary" -> "Android's own notes on the battery"
        "phone.sensors", "phone.device", "phone.capacity", "phone.clock", "samsung.export" -> plain.of(some.last().s.entry).title
        else -> plain.range(stream, some.map { SeriesCodec.decode(it.s.entry.body, it.t0) }) ?: "${Streams.describe(stream).title}, ${count(some.size)} times"
    }

    private fun aniki(): List<Moment> {
        val streams = names.filter { it.startsWith("recorder.") && it != "recorder.erased" }.sorted()
        val all = streams.flatMap { stream -> raw(stream).map { stream to it } }.sortedBy { it.second.t0 }
        val erased = raw("recorder.erased").map { line(it.t0, it.t0, "You erased something for good", "", Sort.ANIKI, listOf(it), "recorder.erased") }
        if (all.isEmpty()) return erased
        val says = all.filter { it.first != "recorder.cost" }.map { plain.of(it.second.s.entry).title }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        return erased + Moment(
            Page.entries(all.map { it.first }.distinct().joinToString(","), all[0].second.t0, all.last().second.t0), time(all[0].second.t0), "Aniki about itself, ${count(all.size)} notes", Plain.some(says, 2), Tone.INK, Sort.ANIKI, all[0].second.t0, all.last().second.t0, streams = all.map { it.first }.toSet(),
        )
    }

    // Pieces

    private fun line(from: Long, to: Long, title: String, about: String, sort: Sort, rows: List<Raw>, stream: String, names: List<String> = emptyList(), streams: Set<String> = setOf(stream)): Moment {
        val page = if (rows.size == 1) Page.entry(rows[0].id) else if (rows.size <= MANY) Page.these(rows.map { it.id }) else Page.entries(streams.joinToString(","), rows.first().t0, rows.last().t0)
        return Moment(page, time(from), title, about, Tone.INK, sort, from, max(from, to), names, streams)
    }

    private fun until(t: Long) = "Until ${time(t)}"
    private fun part(t: Long) = Math.floorDiv(t + zones.at(t) * MIN, 6 * HOUR)
    private fun count(n: Int) = Plain.count(n.toLong())

    /** Puts together what follows within [gap]. */
    private fun <T> folded(all: List<T>, from: (T) -> Long, to: (T) -> Long, gap: Long): List<List<T>> =
        all.fold(ArrayList<ArrayList<T>>()) { out, one -> out.also { if (it.isNotEmpty() && from(one) - it.last().maxOf(to) < gap) it.last() += one else it += arrayListOf(one) } }

    companion object {
        private const val MIN = 60_000L
        private const val HOUR = 60 * MIN
        private const val DAY = 24 * HOUR
        private const val HALF = 30 * MIN
        private const val QUARTER = 15 * MIN
        private const val FRESH = 20 * MIN
        private const val MONTHS = 60 * DAY

        /** A gap shorter than this is a restart. */
        private const val SHORT = 3 * MIN

        /** Why the recorder stopped, in words for the owner. */
        internal fun why(ended: String?): String = when {
            ended == null -> "The recorder didn't run, and nobody told it why. This says nothing about what you did."
            ended.startsWith("the device restarted") -> "The phone was off or starting up."
            ended == "paused" -> "You had paused it."
            ended.startsWith("held back") -> "Android let the phone sleep and held Aniki back."
            ended.startsWith("the clock") -> "The phone's clock was moved."
            ended.startsWith("the app was updated") || ended.startsWith("closed or updated") -> "Aniki was updated or closed."
            else -> "Aniki was ended: ${Plain.told(ended)}."
        }

        /** So many entries are named one by one in the address of a page. */
        private const val MANY = 120

        /** They stand behind the message or the visit they belong to, one tap further. */
        private val WORDS = setOf("phone.notice_words", "phone.text_words", "file.chat_words", "screen.text")

        private val RARE = mapOf("phone.operator" to Sort.DEVICES, "phone.paired" to Sort.DEVICES, "phone.app_sizes" to Sort.ITSELF, "phone.wallpaper" to Sort.ITSELF, "phone.alarm" to Sort.ITSELF, "phone.car" to Sort.PLACES, "phone.recordings" to Sort.PEOPLE, "phone.light_day" to Sort.PLACES)

        private val BLOCKS = listOf(
            Triple("Steps", Sort.BODY, listOf("phone.steps", "phone.walk")), Triple("Where the phone was", Sort.PLACES, listOf("phone.location", "phone.moves", "phone.cells")),
            Triple("Around the phone", Sort.AROUND, listOf("phone.light", "phone.pressure", "phone.temperature", "phone.humidity", "phone.near")), Triple("How you held the phone", Sort.PHONE, listOf("phone.hold")),
            Triple("The phone's battery", Sort.ITSELF, listOf("phone.battery", "phone.capacity", "phone.diary")), Triple("About the phone", Sort.ITSELF, listOf("phone.clock", "phone.sensors", "phone.device")), Triple("Samsung Health's export was read", Sort.BODY, listOf("samsung.export")),
        )
        private val SUMS = mapOf("health.steps" to ("count" to "steps"), "health.distance" to ("m" to "metres"), "health.active_calories" to ("kcal" to "kcal by moving"), "health.total_calories" to ("kcal" to "kcal in all"), "health.floors" to ("count" to "floors"), "health.elevation" to ("m" to "metres climbed"), "health.hydration" to ("ml" to "ml drunk"))
        private val NAMES = mapOf("health.heart_rate" to "pulse", "health.resting_heart_rate" to "resting pulse", "health.oxygen_saturation" to "blood oxygen", "health.respiratory_rate" to "breaths a minute", "health.steps_cadence" to "steps a minute", "health.skin_temperature" to "skin temperature against usual")
        private val UNITS = mapOf("health.oxygen_saturation" to "%", "health.heart_rate_variability" to " ms", "health.skin_temperature" to " °C", "health.speed" to " m/s", "health.weight" to " kg")

        /** The stretches from [from] to [end] in which the recorder of [ledger] wasn't running. */
        internal fun gaps(ledger: Ledger, from: Long, end: Long, now: Long): List<Gap> {
            if (end <= from) return emptyList()
            val all = ledger.lives("phone").let { some -> some.map { if (it === some.last() && now - it.alive in 0..FRESH) Life(it.started, now, it.reason) else it } }
            return if (all.isEmpty() || all.first().started >= end) emptyList() else Coverage.of(all, max(from, all.first().started), end, slack = SHORT).gaps
        }

        private fun sortOf(stream: String): Sort = when {
            stream.startsWith("recorder.") -> Sort.ANIKI
            stream.startsWith("said.") || stream.startsWith(Streams.FILE) -> Sort.YOURS
            stream.startsWith(Streams.HEALTH) || stream.startsWith(SamsungExport.PREFIX) -> Sort.BODY
            stream.startsWith(Streams.GUNA) -> Sort.GUNA
            stream.startsWith("world.") -> Sort.AROUND
            else -> Sort.ITSELF
        }
    }
}
