package app.aniki.ui

import android.text.format.DateUtils
import app.aniki.Aniki
import app.aniki.core.Checks
import app.aniki.core.Entry
import app.aniki.core.Fix
import app.aniki.core.Json
import app.aniki.core.Plain
import app.aniki.core.Streams
import app.aniki.engine.Day
import app.aniki.engine.Directory
import app.aniki.engine.Episode
import app.aniki.engine.Kind
import app.aniki.engine.Register
import app.aniki.engine.Role
import app.aniki.engine.Side
import app.aniki.engine.Span
import app.aniki.engine.Steps
import app.aniki.engine.Tie
import app.aniki.engine.Zones
import app.aniki.engine.merged
import app.aniki.engine.Wrong
import app.aniki.made.Kept
import app.aniki.made.LedgerBook
import app.aniki.made.Made
import app.aniki.made.QUESTION
import app.aniki.made.Verdict
import app.aniki.record.Hidden
import app.aniki.record.Marked
import app.aniki.record.Part
import app.aniki.store.Stored
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Date
import java.util.SimpleTimeZone
import java.util.TreeMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What somebody's time went into. The colours of the timeline tell these apart, and nothing else. */
enum class Tone(val title: String) { ASLEEP("Asleep"), HOME("At home"), WORK("At work"), ELSEWHERE("Elsewhere"), WAY("On the way"), INK("") }

/** Something with a beginning and an end on a lane. [page] opens it. */
class Bar(val page: String?, val from: Long, val to: Long, val label: String, val tone: Tone, val sure: Double)

/** [says] is the lane in words, for whoever can't see it. */
class Lane(val title: String, val bars: List<Bar>, val says: String) {
    companion object {
        /** The one lane whose bars have no length. */
        const val MARKS = "Marks"
    }
}

/** One line of the day, hour by hour. It lasts [from] one time [to] another, is about one [sort] of thing, and [names] those in it. [streams] are where it comes from. */
class Moment(
    val page: String, val time: String, val title: String, val about: String, val tone: Tone, val sort: Sort? = null, val from: Long = 0, val to: Long = from, val names: List<String> = emptyList(), val streams: Set<String> = emptySet(),
)

/** One moment across everything: what went [on] then, what came shortly before and after it, and the last readings until then. */
class AtStory(val title: String, val on: List<Moment>, val near: List<Moment>, val readings: List<Pair<String, String>>, val day: Long)

/** The rows of one kind of file that fall on a day. There are [more] than these [some], and [page] has them all. */
class Filed(val title: String, val page: String, val some: List<Moment>, val more: Int)

class DayStory(
    val number: Long,
    val span: Span,
    val title: String,
    /** The weekday of the day, as it stands above the timeline. */
    val weekday: String,
    /** The date of the day, without the weekday. */
    val date: String,
    val summary: String,
    /** The weather and the air of the city that was nearest, or null when nobody knows. */
    val weather: String?,
    val lanes: List<Lane>,
    /** The heartbeat, one value for five minutes. */
    val heart: List<Pair<Long, Int>>,
    /** Where the hours stand that are written below the lanes. */
    val hours: List<Pair<Long, String>>,
    val moments: List<Moment>,
    /** What the calendar has for later. */
    val ahead: List<Moment>,
    /** When nothing was recorded. */
    val missed: List<Span>,
    /** From when to when this day goes, and why. */
    val about: String,
    /** Whether it is still going on. */
    val open: Boolean,
    /** What the owner's own files say about this day. */
    val files: List<Filed>,
    /** Whom and what there was to do with on this day. */
    val others: List<Hits>,
    val earlier: Long?,
    val later: Long?,
    /** In what the other version differs on this day, or null when it doesn't (V6). */
    val differs: String?,
    /** A time as it is written on this day. */
    val clock: (Long) -> String,
)

/** A date as a strip, from midnight to midnight. Parts of it are shares of that day. */
class Strip(val number: Long, val label: String?, val parts: List<Triple<Double, Double, Tone>>)

/** Some weeks at a glance. */
class Spread(val title: String, val strips: List<Strip>, /** Midnight, six, noon, six and midnight. */ val hours: List<String>, val summary: String, val earlier: Long?, val later: Long?, /** On how many of these days the other version shows something else. */ val differing: Int, /** The mean of the valid figures of these days, by measure, when there are seven of them. */ val means: List<Pair<String, Double>>)

/** An episode by itself, with the entries it rests on. [subject] leads on to all about the place or the person in it. [wrong] when its owner says so. */
class EpisodeStory(val title: String, val facts: List<Pair<String, String>>, val entries: List<Told>, val more: Int, val subject: Hit?, val wrong: Boolean)

/** A place, with how often, how long and when somebody was there, and whom and what they had to do with meanwhile. [choice] leaves it out from now on. */
class PlaceStory(val title: String, val given: String, val facts: List<Pair<String, String>>, val stays: List<Moment>, val others: List<Hits>, val choice: Choice)

/** A mark by itself. [words] are those that were used before, the most frequent first. */
class MarkStory(val time: String, val word: String, val words: List<String>, val alike: Int)

/** One of the places, by its number, with how often somebody stayed there and when last. */
class Spotted(val site: Int, val title: String, val stays: Int, val last: Long)

/**
 * Tells what the engine has made of the ledger, in words and in shapes that can be drawn. There is one for each version:
 * the one from the devices alone knows nothing of marks and files. Only the names of places are labels in both.
 */
class Story(private val app: Aniki, private val log: Log, val side: Side = Side.WITH) {
    private val made get() = app.made.of(side)

    /** What places and people are called. It is good for as long as the chapters are the same. */
    internal class Names(
        val of: List<Long>, val sites: Map<Pair<Long, Int>, Int>, val roles: Map<Pair<Long, Int>, Role>, val known: Map<Int, Role>, val zones: Zones,
        /** What the owner calls some of the places, by their number. */
        val given: Map<Int, String>,
        val wrong: Wrong,
        val marks: List<Marked>,
        /** Tells which numbers belong to whom, and [people] by all the names that the chapters have for each. */
        val directory: Directory,
        private val people: Map<String, List<String>>, private val aliases: List<Map<String, String>>,
    ) {
        fun same(person: String): List<String> = people[person].orEmpty()
        fun numbers(person: String): List<String> = aliases.flatMap { some -> some.filterValues { it == person }.keys }.distinct()
    }

    @Volatile private var names: Names? = null

    internal fun names(): Names {
        val now = made.chapters().map { it.through } + listOf("said.name", "said.wrong").map { app.ledger.newest(it)?.id ?: 0 } + app.marks.count
        names?.takeIf { it.of == now }?.let { return it }
        val atlas = made.atlas()
        val roles = made.roles()
        val sites = made.places().mapNotNull { key -> atlas.site(key.first, key.second)?.let { key to it } }.toMap()
        val known = roles.entries.groupBy { sites[it.key] }.mapNotNull { (site, some) -> site?.let { it to some.maxBy { s -> s.value.second }.value.first } }.toMap()
        val given = HashMap<Int, String>()
        for (o in said("said.name")) {
            val here = Fix(0, (o["latitude"] as Number).toDouble(), (o["longitude"] as Number).toDouble(), 0.0)
            val site = atlas.sites.minByOrNull { it.place.metresTo(here) }?.takeIf { it.place.metresTo(here) < SAME } ?: continue
            given[site.id] = o["name"] as? String ?: ""
        }
        val wrong = Wrong.of(side.of(LedgerBook(app.ledger, Long.MAX_VALUE / 2)))
        val people = made.known().filter { it.tie == Tie.PERSON }.map { it.name }
        val aliases = made.aliases()
        val directory = Directory(aliases, people)
        return Names(
            now, sites, roles.mapValues { it.value.first }, known, if (made.dates() != null) made.zones() else Zones(TreeMap(mapOf(0L to app.recorder.zone(System.currentTimeMillis())))), given.filterValues { it.isNotBlank() }, wrong, if (side == Side.WITH) app.marks.all() else emptyList(), directory, people.groupBy(directory::name), aliases,
        ).also { names = it }
    }

    /** What the screens call a person, an app or a device that the chapters know as [name]. */
    internal fun called(tie: Tie, name: String, names: Names): String = when (tie) {
        Tie.PERSON -> names.directory.name(name)
        Tie.APP -> app.labels.of(name)
        else -> name
    }

    /** What a place is called, by its number across all chapters. */
    internal fun called(site: Int, names: Names): String = name(site, names.known[site], names)

    /** All places, by what they are called now. */
    internal fun places(names: Names): List<Spotted> = made.visits().groupBy { names.sites[it.chapter to it.place] }.mapNotNull { (site, some) ->
        site?.let { Spotted(it, name(it, names.known[it], names), some.sumOf { v -> v.times }, some.maxOf { v -> v.last }) }
    }

    /** From when to when a day went. */
    suspend fun hours(number: Long): Hours? = withContext(Dispatchers.IO) {
        val names = names()
        dayAt(number, names)?.let { Hours(date(number, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE), it.from, it.to) { t -> time(t, names.zones) } }
    }

    /** The places, to leave them out or take them in again. */
    suspend fun places(): List<Choice> = withContext(Dispatchers.IO) {
        val names = names()
        val sites = made.atlas().sites
        val out = app.prefs.without(Part.PLACE).map(Hidden::of)
        val there = places(names).sortedByDescending { it.stays }.map { p ->
            val site = sites[p.site - 1].place
            val left = out.firstOrNull { it.holds(Fix(0, site.latitude, site.longitude, 0.0)) }
            Choice((left ?: Hidden(site.latitude, site.longitude, site.routers, p.title)).key, p.title, "${count(p.stays.toLong())} stays", left != null)
        }
        // One that was left out long ago may not be among them any more.
        (there + out.filter { h -> there.none { it.key == h.key } }.map { Choice(it.key, it.name, null, true) }).distinctBy { it.key }
    }

    /** What a [place] of a [chapter] is called. */
    internal fun placeOf(chapter: Long, place: Int, names: Names): String = names.sites[chapter to place].let { name(it, names.roles[chapter to place] ?: names.known[it], names) }

    /** What the owner has said, in the order in which it was. The last word holds. */
    private fun said(stream: String): List<Map<String, Any?>> =
        app.ledger.read(stream, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).sortedBy { it.id }.map { Json.fields(Entry.text(it.entry.enc, it.entry.body)) }

    /** Gives a place a name of the owner's, or takes it away again when [name] is empty (L5). */
    suspend fun call(site: Int, name: String) = withContext(Dispatchers.IO) {
        val spot = made.atlas().sites.getOrNull(site - 1) ?: return@withContext
        val now = System.currentTimeMillis()
        app.ledger.append(listOf(Entry.json("said.name", now, app.recorder.zone(now), "of" to "place", "latitude" to spot.latitude, "longitude" to spot.longitude, "name" to name.trim())))
    }

    /** Notes that an episode is [wrong], or that it isn't after all. */
    suspend fun judge(kind: Kind, from: Long, what: String?, wrong: Boolean) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        app.ledger.append(listOf(Entry.json("said.wrong", now, app.recorder.zone(now), "kind" to kind.name, "from" to from, "what" to what, "wrong" to wrong)))
    }

    /** Notes what the owner says about a sentence of the portrait. */
    suspend fun verdict(one: Learned, word: String?) = verdict(one.id, if (one.core == one.id) one.says else one.core, word)

    /** The same about anything that has a name: [of] is the name, and [says] the sentence that stands there now. */
    suspend fun verdict(of: String, says: String, word: String?) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        app.ledger.append(listOf(Entry.json(Verdict.STREAM, now, app.recorder.zone(now), "of" to of, "says" to says, "verdict" to word)))
    }

    /** Saves a question of the owner's (S8), or takes it back. Each entry has a key of its own, because the ledger keeps one for each key. */
    suspend fun question(x: String, y: String, lag: Int, sign: Int, gone: Boolean = false) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val fields = listOf("x" to x, "y" to y, "lag" to lag, "sign" to sign) + if (gone) listOf("gone" to true) else emptyList()
        app.ledger.append(listOf(Entry.packed(QUESTION, now, now, app.recorder.zone(now), 1, Json.obj(*fields.toTypedArray()), "$x>$y>$lag@$now")))
    }

    /** Brings the results up to date. Returns whether something changed. */
    suspend fun refresh(maxAge: Long = 10 * MIN): Boolean = withContext(Dispatchers.Default) { app.scribe.write(maxAge).also { app.tonight.write(System.currentTimeMillis()) } }

    val trouble: String? get() = app.scribe.trouble

    suspend fun mark(at: Long): MarkStory? = withContext(Dispatchers.IO) {
        val names = names()
        val one = names.marks.firstOrNull { it.at == at } ?: return@withContext null
        MarkStory(
            "${date(names.zones.day(at), DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE)}, ${time(at, names.zones)}", one.word.orEmpty(), app.marks.words(12),
            names.marks.count { it.word == one.word && it.at != at },
        )
    }

    internal fun moment(m: Marked, names: Names, dated: Boolean = false): Moment {
        val hour = time(m.at, names.zones)
        val sort = Sort.YOURS
        val word = m.word ?: "A moment you marked"
        return if (dated) Moment(Page.mark(m.at), date(names.zones.day(m.at), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL), hour, "", Tone.INK, sort, m.at) else Moment(Page.mark(m.at), hour, word, "Your mark", Tone.INK, sort, m.at, streams = MARKS)
    }

    /** The dates that can be opened, or null when there is nothing in the ledger yet. */
    suspend fun range(): LongRange? = withContext(Dispatchers.IO) { open() }

    /** The dates that were worked out, or null when there are none yet. */
    suspend fun dates(): LongRange? = withContext(Dispatchers.IO) { reach() }

    /** From the first date to the last. Files and photos can tell of times before there was a recorder. */
    internal fun reach(): LongRange? {
        val dates = made.dates() ?: return null
        val first = app.ledger.earliest(files() + PHOTOS, OLDEST) ?: return dates
        return min(dates.first, Math.floorDiv(first + Adding.zone(first) * MIN, 24 * HOUR))..dates.last
    }

    /**
     * All dates that can be opened: from the first that anything is known of, whether or not it was worked out, to today,
     * and on for as long as the calendar has something in the next two weeks.
     */
    internal fun open(names: Names = names(), now: Long = System.currentTimeMillis()): LongRange? {
        // The weather goes back further than anybody's use of the phone, and so does the last update of some apps.
        val some = app.ledger.names().filter { mine(it) && !it.startsWith("world.") && it != "phone.installed" && it != "phone.app_totals" && it != "phone.screen_totals" && it != "phone.app_data" }
        val first = app.ledger.earliest(some, OLDEST)?.let(names.zones::day) ?: return null
        val reach = reach()
        val today = names.zones.day(now)
        val ahead = Noticed.plans(app.ledger.read("phone.calendar", now, now + AHEAD * 24 * HOUR)).maxOfOrNull { names.zones.day(it.entry.t0) } ?: today
        return min(min(first, today), reach?.first ?: today)..max(max(today, reach?.last ?: today), min(ahead, today + AHEAD))
    }

    /** The day that is going on: the last one that was worked out, unless a new one has begun since. */
    suspend fun today(now: Long = System.currentTimeMillis()): Long? = withContext(Dispatchers.IO) {
        val names = names()
        open(names, now)?.let {
            val today = names.zones.day(now)
            made.dates()?.last?.takeIf { it == today || it == today - 1 && now < names.zones.time(today, 4.0) } ?: today
        }
    }

    private fun mine(stream: String) = side == Side.WITH || !Streams.entered(stream)

    /** The day of a date. One of which nothing was recorded begins at four in the morning, like any without a waking, and the last one goes on until now. */
    private fun dayAt(number: Long, names: Names, now: Long = System.currentTimeMillis()): Day? {
        val last = made.dates()?.last
        val kept = made.day(number)?.takeIf { it.number == number }
        if (kept != null && number != last) return kept
        if (open(names, now)?.contains(number) != true) return null
        fun end(day: Day) = max(day.to, min(now, names.zones.time(day.number + 1, 4.0)))
        if (kept != null) return Day(number, kept.from, end(kept), kept.woke)
        val before = if (last == number - 1) made.day(last)?.let(::end) else null
        val from = max(names.zones.time(number, 4.0), before ?: 0)
        return Day(number, from, max(names.zones.time(number + 1, 4.0), from + HOUR), false)
    }

    /** The kinds of file that were added, apart from conversations, which are told as people. */
    private fun files(): List<String> = if (side == Side.ALONE) emptyList() else app.ledger.names().filter { it.startsWith(Streams.FILE) && it != "file.chat" && it != Adding.WORDS }.sorted()

    /** What the files say about a day. A row without an hour belongs to its date, and any other to the day in which it lies. */
    private fun filed(day: Day): List<Filed> = files().mapNotNull { stream ->
        val some = app.ledger.read(stream, day.from - 24 * HOUR, day.to).filter { s ->
            val e = s.entry
            if (e.t1 - e.t0 >= Adding.WHOLE) Math.floorDiv(e.t0 + e.zone * MIN, 24 * HOUR) == day.number else e.t0 in day.from until day.to
        }
        if (some.isEmpty()) null else Filed(Streams.describe(stream).title, Page.table(stream), some.take(ROWS).map(::row), max(0, some.size - ROWS))
    }

    private fun weather(day: Day): String? = app.ledger.read("world.weather", day.from, day.to).filter { Math.floorDiv(it.entry.t0 + it.entry.zone * MIN, 24 * HOUR) == day.number }.map { s ->
        val o = Json.fields(Entry.text(s.entry.enc, s.entry.body))
        fun number(name: String) = (o[name] as? Number)?.toDouble()
        val said = listOfNotNull(
            number("low")?.let { low -> number("high")?.let { "${low.roundToInt()} to ${it.roundToInt()} °C" } },
            number("rain")?.takeIf { it >= 0.5 }?.let { "${it.roundToInt().coerceAtLeast(1)} mm of rain" },
            number("pm2_5")?.let { "${it.roundToInt()} µg/m³ of fine dust" },
        )
        "${o["city"]}: ${said.joinToString(", ")}"
    }.joinToString(". ").ifEmpty { null }

    /** Photos that were taken soon after each other are one moment, with the place if it has a name. */
    private fun photos(day: Day, names: Names): List<Pair<Long, Moment>> {
        class Taken(val at: Long, val kind: String, val where: Fix?)
        val all = app.ledger.read(PHOTOS, day.from, day.to, Int.MAX_VALUE).filter { it.entry.t0 in day.from until day.to }.map { s ->
            val o = Json.fields(Entry.text(s.entry.enc, s.entry.body))
            val latitude = o["latitude"] as? Number
            val longitude = o["longitude"] as? Number
            Taken(s.entry.t0, "${o["kind"]}", if (latitude != null && longitude != null) Fix(0, latitude.toDouble(), longitude.toDouble(), 0.0) else null)
        }
        val sites = made.atlas().sites
        return all.groupBy { "screen" in it.kind }.values.flatMap { some ->
            some.sortedBy { it.at }.fold(ArrayList<ArrayList<Taken>>()) { groups, one -> groups.also { if (it.isNotEmpty() && one.at - it.last().last().at < 30 * MIN) it.last() += one else it += arrayListOf(one) } }
        }.map { some ->
            val title = some.groupingBy { it.kind }.eachCount().entries.joinToString(" and ") { (kind, n) -> if (n == 1) "a $kind" else "$n ${kind}s" }
            val where = some.mapNotNull { it.where }.let { it.getOrNull(it.size / 2) }?.let { here -> sites.minByOrNull { it.place.metresTo(here) }?.takeIf { it.place.metresTo(here) < NEAR } }?.let { name(it.id, names.known[it.id], names) }
            val until = some.last().at.takeIf { it - some[0].at >= MIN }?.let { "until ${time(it, names.zones)}" }
            some[0].at to Moment(Page.entries(PHOTOS, some[0].at, some.last().at), time(some[0].at, names.zones), title.replaceFirstChar { it.uppercase() }, listOfNotNull(until, where).joinToString(", ").replaceFirstChar { it.uppercase() }, Tone.INK, Sort.PHOTOS, some[0].at, some.last().at, listOfNotNull(where), setOf(PHOTOS))
        }
    }

    /** The first words of a row are its title, and the rest stands below with the names of the columns. */
    private fun row(s: Stored): Moment {
        val e = s.entry
        val fields = Json.fields(Entry.text(e.enc, e.body))
        val first = fields.entries.firstOrNull { it.value is String } ?: fields.entries.firstOrNull()
        val title = first?.let { if (it.value is String) "${it.value}" else "${it.key} ${Adding.said(it.value)}" } ?: "A row without anything but its time"
        val rest = fields.entries.filter { it != first }.joinToString(", ") { "${it.key} ${Adding.said(it.value)}" }
        val hour = if (e.t1 - e.t0 >= Adding.WHOLE) "that day" else android.text.format.DateFormat.getTimeFormat(app).apply { timeZone = SimpleTimeZone((e.zone * MIN).toInt(), "there") }.format(Date(e.t0))
        return Moment(Page.entry(s.id), hour, title.take(LONG), rest.take(LONG), Tone.INK)
    }

    suspend fun day(number: Long, now: Long = System.currentTimeMillis()): DayStory? = withContext(Dispatchers.IO) {
        val names = names()
        val day = dayAt(number, names, now) ?: return@withContext null
        val some = Happenings(app, side, number, Span(day.from, day.to), names.zones, now, { t -> time(t, names.zones) }) { who -> names.directory.name(who) }
        val span = Span(day.from, day.to)
        val all = made.episodes(day.from, day.to)
        val sleeps = all.of(Kind.SLEEP)
        val stays = all.of(Kind.STAY)
        val ways = all.of(Kind.TRIP)
        val walks = all.of(Kind.WALK, Kind.WORKOUT)
        val people = all.of(Kind.CALL, Kind.MEETING)
        val phone = all.of(Kind.SESSION)
        val marks = names.marks.filter { it.at in day.from until day.to }
        val lanes = listOfNotNull(
            lane("Sleep", sleeps, names, span), lane("Places", stays, names, span), lane("Moving", (ways + walks).sortedBy { it.episode.from }, names, span), lane("People", people, names, span),
            Lane("Phone", phone.map { bar(it, names) }, "${phone.size} times, ${Checks.span(phone.sumOf { it.episode.span().shared(span) })} in all"),
            some.music.takeIf { it.isNotEmpty() }?.let { m -> Lane("Sound", m, m.joinToString(", ") { "${it.label} from ${time(it.from, names.zones)} to ${time(it.to, names.zones)}" }) },
            Lane(Lane.MARKS, marks.map { Bar(Page.mark(it.at), it.at, it.at, "", Tone.INK, 1.0) }, marks.joinToString(", ") { "${it.word ?: "a mark"} at ${time(it.at, names.zones)}" }).takeIf { marks.isNotEmpty() },
        )
        // A walk that is part of a way on foot is told once. The times at the phone are read off what the phone noted.
        val told = all.filter { k ->
            when (k.episode.kind) {
                Kind.SESSION -> false
                Kind.WALK -> ways.none { it.episode.span().shared(k.episode.span()) > k.episode.length / 2 && it.episode.what == "foot" }
                else -> true
            }
        }
        val moments = (told.map { moment(it, names, since = day.from) } + marks.map { moment(it, names) } + photos(day, names).map { it.second } +
            some.all(all.filter { it.episode.kind != Kind.SESSION }.flatMapTo(HashSet()) { it.episode.entries }, setOf(PHOTOS, "said.mark", "world.weather") + files())).sortedBy { it.from }
        val files = filed(day)
        val summary = summary(day, sleeps, stays, phone, names)
        val silent = all.isEmpty() && marks.isEmpty() && summary.isEmpty()
        val early = made.dates()?.let { day.number < it.first } != false
        val dates = open(names, now)
        DayStory(
            day.number, span, date(day.number, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE),
            date(day.number, DateUtils.FORMAT_SHOW_WEEKDAY), date(day.number, DateUtils.FORMAT_SHOW_DATE),
            if (silent && early && (moments.isNotEmpty() || files.isNotEmpty())) "From before Aniki. What is here comes from your photos and files." else summary,
            weather(day), if (silent) emptyList() else lanes, heart(span), hours(span, names.zones), moments, some.ahead(), some.missed.map { Span(it.from, it.to) }, goes(day, names, now), now in day.from..day.to, files, others(day.number, names),
            (day.number - 1).takeIf { dates != null && it >= dates.first }, (day.number + 1).takeIf { dates != null && it <= dates.last }, differs(day), { time(it, names.zones) },
        )
    }

    /** Weeks go from midnight to midnight, and a day doesn't. That needs a word. */
    private fun goes(day: Day, names: Names, now: Long): String {
        if (day.from > now) return "Not here yet. This is what your calendar has for it."
        val from = if (day.woke) "This day begins when you got up, at ${time(day.from, names.zones)}" else "This day begins at ${time(day.from, names.zones)}, because no waking was found"
        return "$from, and ${if (now in day.from..day.to) "goes on until now" else "ends at ${time(day.to, names.zones)}"}."
    }

    /** One moment, across all there is (from what went on to the last reading of each kind). */
    suspend fun at(t: Long, now: Long = System.currentTimeMillis()): AtStory? = withContext(Dispatchers.IO) {
        val names = names()
        val date = names.zones.day(t)
        val number = listOf(date, date - 1, date + 1).firstOrNull { n -> dayAt(n, names, now)?.let { t in it.from until it.to || t == now && t == it.to } == true } ?: return@withContext null
        val all = day(number, now)?.moments.orEmpty()
        val (on, others) = all.partition { it.from <= t && it.to >= t }
        AtStory(
            "${date(date, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE)}, ${time(t, names.zones)}", on.sortedByDescending { it.from }, others.filter { it.from - t in 0..QUARTER || t - it.to in 0..QUARTER },
            Noticed(app).readings(t) { time(it, names.zones) }, number,
        )
    }

    /** What the two versions have for a day of the one with everything, and in what they aren't the same (V6). */
    private fun differs(day: Day): String? {
        val (with, alone) = app.made.with to app.made.alone
        val date = day.number
        if (alone.dates()?.contains(date) != true) return null
        val said = LinkedHashSet<String>()
        fun some(made: Made) = made.episodes(day.from, day.to).groupBy { it.episode.kind }.mapValues { (_, some) -> some.map { listOf(it.episode.from, it.episode.to, it.episode.certainty, it.episode.detail) } }
        val (a, b) = some(with) to some(alone)
        for (kind in Kind.entries) if (a[kind] != b[kind]) said += NOUNS.getValue(kind)
        fun others(made: Made, tie: Tie) = made.on(date).filter { it.tie == tie }.map { listOf(it.name, it.often, it.long) }.toSet()
        for ((tie, name) in listOf(Tie.PERSON to "people", Tie.GROUP to "groups", Tie.APP to "apps", Tie.DEVICE to "devices")) if (others(with, tie) != others(alone, tie)) said += name
        fun figures(made: Made) = made.figures(date).associate { it.measure to it.value }
        val (x, y) = figures(with) to figures(alone)
        for (measure in Register.own.on(Side.ALONE).measures) if (x[measure.id] != y[measure.id]) said += "\"${measure.title}\""
        if (app.marks.all().any { it.at in day.from until day.to }) said += "marks"
        if (app.ledger.names().any { it.startsWith(Streams.FILE) && it != "file.chat" && it != Adding.WORDS && app.ledger.touched(listOf(it), day.from, day.to) }) said += "files"
        return said.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    /** The last days on which the versions differ, and in what. */
    suspend fun apart(): List<Hit> = withContext(Dispatchers.IO) {
        val names = names()
        val last = made.dates()?.last ?: return@withContext emptyList()
        (last downTo last - COMPARED + 1).mapNotNull { n -> dayAt(n, names)?.let(::differs)?.let { Hit(Page.both(Page.day(n)), date(n, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE), "Differs in: $it") } }
    }

    /** On which dates between two moments the versions have other sleeps, stays or ways. */
    private fun differing(from: Long, to: Long, zones: Zones): Int {
        val kinds = listOf(Kind.SLEEP, Kind.STAY, Kind.TRIP)
        fun some(made: Made) = made.episodes(from, to, kinds).map { listOf(it.episode.kind, it.episode.from, it.episode.to) }.toSet()
        val dates = app.made.alone.dates() ?: return 0
        val (a, b) = some(app.made.with) to some(app.made.alone)
        return ((a - b) + (b - a)).map { zones.day(it[1] as Long) }.distinct().count { it in dates }
    }

    /** An episode as a line. What began before the time [since] says so, and [dated] puts the date in front instead of the hour. */
    internal fun moment(k: Kept, names: Names, since: Long = Long.MIN_VALUE, dated: Boolean = false): Moment {
        val e = k.episode
        val hours = "${time(e.from, names.zones)} to ${time(e.to, names.zones)}"
        val sort = when (e.kind) {
            Kind.SLEEP -> Sort.SLEEP
            Kind.STAY, Kind.TRIP, Kind.WALK -> Sort.PLACES
            Kind.WORKOUT -> Sort.BODY
            Kind.CALL -> Sort.PEOPLE
            Kind.MEETING -> Sort.PLANS
            Kind.SESSION -> Sort.PHONE
        }
        val called = title(k, names)
        val who = listOf(if (e.kind == Kind.CALL && e.what != null) called(Tie.PERSON, e.what!!, names) else called)
        val about = if (wrong(e, names)) "You called this wrong" else about(e)
        return when {
            dated -> Moment(Page.episode(e), date(names.zones.day(e.from), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL), if (e.kind == Kind.STAY || e.kind == Kind.SLEEP) hours else title(k, names), if (e.kind == Kind.STAY || e.kind == Kind.SLEEP) about else "$hours, $about", tone(k, names), sort, e.from, e.to, who)
            e.from < since -> Moment(Page.episode(e), "before", called, "Since ${time(e.from, names.zones)}, $about", tone(k, names), sort, e.from, e.to, who)
            else -> Moment(Page.episode(e), time(e.from, names.zones), called, about, tone(k, names), sort, e.from, e.to, who)
        }
    }

    /** Who is in the owner's life, or null when nothing was worked out yet (S18). */
    suspend fun circle(now: Long = System.currentTimeMillis()): Circle? = withContext(Dispatchers.IO) {
        val names = names()
        made.dates()?.let { circle(contacts(names), names.zones.day(now), it.first) }
    }

    /** Everybody there ever was contact with, by name, with the date of the last one. */
    suspend fun everybody(): List<Hit> = withContext(Dispatchers.IO) {
        contacts(names()).entries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key.first }).map { (who, days) ->
            val (name, group) = who
            Hit(Page.tie(if (group) Tie.GROUP else Tie.PERSON, name), name, "${if (group) "A group, last" else "Last"} on ${date(days.max(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)}")
        }
    }

    /** The dates of contact with each person and each group. Whoever only wrote to a group or by mail wasn't in touch with the owner. */
    private fun contacts(names: Names): Map<Pair<String, Boolean>, Set<Long>> = listOf(Tie.PERSON, Tie.GROUP).flatMap(made::ties)
        .groupBy({ called(it.tie, it.name, names) to (it.tie == Tie.GROUP) }, { bond -> bond.days.filter { it.often > 0 }.map { it.day } })
        .mapValues { it.value.flatten().toSet() }.filterValues { it.isNotEmpty() }

    /** What played in the last seven dates beside the four weeks before, or null when nothing was ever recorded of it (S19). */
    suspend fun listening(now: Long = System.currentTimeMillis()): Listened? = withContext(Dispatchers.IO) {
        val first = app.ledger.earliest(listOf(PLAYING), OLDEST) ?: return@withContext null
        val zones = names().zones
        val today = zones.day(now)
        val plain = Plain({ "" })
        val some = app.ledger.read(PLAYING, zones.time(today - 34, 0.0), now, Int.MAX_VALUE).map { s ->
            val o = Json.fields(Entry.text(s.entry.enc, s.entry.body))
            Piece(s.entry.t0, app.labels.of("${o["app"]}"), o["state"] == "playing", (o["length_s"] as? Number)?.toDouble(), (o["at_s"] as? Number)?.toDouble(), plain.piece(o))
        }
        val told = listening(sounded(some, now), now, made.dates()?.first ?: today, zones::day, zones::hour) { h -> time(zones.time(today, h), zones) }
        val most = told.hours.max()
        val hours = if (most == 0L) null else told.hours.indexOf(most).let { top ->
            Columns("When", told.hours.map { it / most.toDouble() }, listOf(0, 6, 12, 18).map { it to hour(it) }, "Most between ${hour(top)} and ${hour((top + 1) % 24)}")
        }
        Listened(told, hours, "Since ${date(zones.day(first), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)}", Page.entries(PLAYING, zones.time(today - 6, 0.0), now))
    }

    /** Android's own totals of app use by stretches of 30 days, or null while there are none (R18, R19, S15). */
    suspend fun months(): Months? = withContext(Dispatchers.IO) {
        val zones = names().zones
        fun rows(o: Map<String, Any?>) = (o["rows"] as? List<*>).orEmpty().filterIsInstance<List<*>>()
        fun said(s: Stored) = Json.fields(Entry.text(s.entry.enc, s.entry.body))
        // Days and weeks are the same time once more. The newest entry about a stretch counts.
        val spans = app.ledger.read(TOTALS, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).filter { s -> LONG_SPANS.any { s.entry.key?.startsWith("$it:") == true } }.groupBy { it.entry.key!!.substringBefore(':') }
            .mapValues { (_, some) ->
                some.associateBy { it.entry.t0 }.values.map { s ->
                    val o = said(s)
                    Stretch(s.entry.t0, (o["until"] as Number).toLong(), rows(o).map { app.labels.of("${it[0]}") to (it[1] as Number).toLong() })
                }
            }
        val some = spans["month"].orEmpty()
        val data = some.maxByOrNull { it.from }?.let { newest ->
            app.ledger.read(DATA, newest.from, newest.until - 1, Int.MAX_VALUE).filter { it.entry.t0 >= newest.from }.associateBy { it.entry.t0 }.values.flatMap { s ->
                rows(said(s)).map { (name, network, received, sent) -> Moved("$name".split('+').joinToString(" and ", transform = app.labels::of), network == "mobile", (received as Number).toLong(), (sent as Number).toLong()) }
            }
        }.orEmpty()
        val screen = app.ledger.read(SCREEN, 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).filter { it.entry.key?.startsWith("month:") == true }.associateBy { it.entry.t0 }.values.map { s ->
            val o = said(s)
            Lit(s.entry.t0, (o["until"] as Number).toLong(), (o["on_ms"] as? Number)?.toLong(), (o["unlocked"] as? Number)?.toLong())
        }
        val sizes = app.ledger.read("phone.app_sizes", 0, Long.MAX_VALUE / 2, Int.MAX_VALUE).map { s -> Sizes(s.entry.t0, rows(said(s)).associate { "${it[0]}" to (it[2] as Number).toLong() * 1_000_000 }) }
            // While the source is off, the last look says nothing of the last weeks.
            .takeIf { some -> some.maxOfOrNull { it.at }?.let { it > System.currentTimeMillis() - 14 * 24 * HOUR } == true }.orEmpty()
        val how = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
        months(some, spans["year"].orEmpty(), data, screen, sizes, app.labels::of, short = { t -> zones.day(t).let { date(it, how, year(it)) } }) { date(zones.day(it), how) }
    }

    /** Whom and what there was to do with on one day, those with the most first. */
    private fun others(number: Long, names: Names): List<Hits> {
        val all = made.on(number)
        fun some(tie: Tie, many: Int, weight: (app.aniki.made.Known) -> Long, says: (Long, Long) -> String) = all.filter { it.tie == tie && weight(it) > 0 }.groupBy { called(tie, it.name, names) }
            .map { (name, k) -> Triple(name, k, k.sumOf(weight)) }.sortedByDescending { it.third }.take(many).map { (name, k, _) -> Hit(Page.tie(tie, k[0].name), name, says(k.sumOf { it.often }, k.sumOf { it.long })) }
        fun often(n: Long, long: Long) = (if (n == 1L) "once" else "${count(n)} times") + if (long > 0) ", ${Checks.span(long)} of talk" else ""
        return listOf(
            Hits("People", some(Tie.PERSON, 8, { it.often }, ::often) + some(Tie.GROUP, 4, { it.often }) { n, _ -> if (n == 1L) "1 message in the group" else "${count(n)} messages in the group" }),
            Hits("Apps", some(Tie.APP, 8, { it.long }) { n, long -> Checks.span(long) + if (n > 1) " in ${count(n)} times" else "" }),
            Hits("Devices", some(Tie.DEVICE, 5, { it.long }) { _, long -> "connected ${Checks.span(long)}" }),
        ).filter { it.some.isNotEmpty() }
    }

    /** [count] dates, of which [last] is the last one. */
    suspend fun spread(last: Long, count: Int): Spread? = withContext(Dispatchers.IO) {
        val names = names()
        val dates = reach()?.let { it.first..max(it.last, names.zones.day(System.currentTimeMillis())) } ?: return@withContext null
        val numbers = last - count + 1..last
        val from = names.zones.time(numbers.first, 0.0)
        val to = names.zones.time(numbers.last + 1, 0.0)
        val all = made.episodes(from, to, listOf(Kind.SLEEP, Kind.STAY, Kind.TRIP))
        // Sleep lies on top of the place it happened at.
        val drawn = all.sortedBy { it.episode.kind == Kind.SLEEP }.map { Triple(it.episode.from, it.episode.to, tone(it, names)) }
        val strips = numbers.map { number ->
            val a = names.zones.time(number, 0.0)
            val b = names.zones.time(number + 1, 0.0)
            val long = (b - a).toDouble()
            Strip(number, label(number, count), drawn.filter { it.first < b && it.second > a }.map { (x, y, tone) -> Triple((max(x, a) - a) / long, (min(y, b) - a) / long, tone) })
        }
        val nights = made.days(from, to).mapNotNull { day -> all.of(Kind.SLEEP).filter { it.episode.from < day.to && it.episode.from >= day.from }.sumOf { slept(it.episode) }.takeIf { it > 0 } }
        val out = all.of(Kind.STAY).filter { tone(it, names) != Tone.HOME && it.episode.what != null }.sumOf { it.episode.span().shared(Span(from, to)) }
        val some = strips.count { it.parts.isNotEmpty() }.coerceAtLeast(1)
        val said = listOfNotNull(nights.takeIf { it.isNotEmpty() }?.let { "asleep ${Checks.span(it.sum() / it.size)} a day" }, "away from home ${Checks.span(out / some)} a day")
        val means = if (count == 7) listOf("sleep_hours", "screen_hours", "steps").mapNotNull { id ->
            val values = numbers.mapNotNull { n -> made.figures(n).firstOrNull { it.measure == id && it.valid }?.value }
            if (values.isEmpty()) null else id to values.average()
        } else emptyList()
        Spread(
            if (count > 60) "The year to ${date(numbers.last, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)}" else dates(numbers.first, numbers.last), strips, listOf(0, 6, 12, 18, 0).map(::hour), "On average ${said.joinToString(", ")}.",
            (last - count).takeIf { it >= dates.first }, min(last + count, dates.last).takeIf { it > last }, differing(from, to, names.zones), means,
        )
    }

    /** Today from midnight to midnight, as far as it is known, with what is still to come of it. */
    suspend fun band(now: Long = System.currentTimeMillis()): DayBand = withContext(Dispatchers.IO) {
        val names = names()
        val date = names.zones.day(now)
        val from = names.zones.time(date, 0.0)
        val to = names.zones.time(date + 1, 0.0)
        val all = made.episodes(from, to, listOf(Kind.STAY, Kind.SLEEP, Kind.TRIP, Kind.SESSION))
        fun cut(k: Kept): Bar? {
            val a = max(k.episode.from, from)
            val b = min(k.episode.to, now)
            if (b <= a) return null
            val one = bar(k, names)
            return Bar(one.page, a, b, one.label, one.tone, one.sure)
        }
        // Sleep comes last, because it lies on top of the place where it happened.
        val parts = all.of(Kind.STAY).mapNotNull(::cut) + all.of(Kind.SLEEP).mapNotNull(::cut)
        val ways = all.of(Kind.TRIP).mapNotNull(::cut)
        val phone = all.of(Kind.SESSION).mapNotNull { k ->
            val a = max(k.episode.from, from)
            val b = min(k.episode.to, now)
            if (b <= a) null else Span(a, b)
        }
        val plans = Noticed.plans(app.ledger.read("phone.calendar", now, to)).mapNotNull { s ->
            val o = runCatching { Json.fields(Entry.text(s.entry.enc, s.entry.body)) }.getOrDefault(emptyMap())
            if (o["all_day"] == true || s.entry.t0 <= now || s.entry.t0 >= to) null
            else Bar(Page.entry(s.id), s.entry.t0, s.entry.t1, o["title"] as? String ?: "A plan without a name", Tone.INK, 1.0)
        }
        val unknown = Happenings.gaps(app.ledger, from, min(to, now), now).map { Span(it.from, it.to) }
        val first = app.ledger.lives("phone").firstOrNull()?.started
        val before = first?.takeIf { it > from && it < to && parts.none { p -> p.from < it } }?.let { Span(from, it) }
        val axis = listOf(0, 6, 12, 18).map { names.zones.time(date, it.toDouble()) to hour(it) }
        val said = parts.map { "${it.label} from ${time(it.from, names.zones)} to ${time(it.to, names.zones)}" } + plans.map { "${it.label} at ${time(it.from, names.zones)}" }
        DayBand(
            from, to, now, parts, ways, phone, plans, unknown, before, axis,
            if (parts.isEmpty()) "Nothing is known of today yet." else "Today so far: ${said.joinToString(", ")}",
        )
    }

    suspend fun episode(kind: Kind, from: Long, what: String?): EpisodeStory? = withContext(Dispatchers.IO) {
        val kept = made.at(kind, from, what) ?: return@withContext null
        val names = names()
        val e = kept.episode
        val shown = e.entries.take(ENTRIES).mapNotNull { log.entry(it) }
        val facts = listOf("When" to "${date(names.zones.day(e.from), DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE)}, ${time(e.from, names.zones)} to ${time(e.to, names.zones)}", "How long" to Checks.span(e.length)) +
            details(e) + ("How sure" to "${percent(e.certainty)}, ${sure(e.certainty)}")
        val subject = when (kind) {
            Kind.STAY -> e.what?.let { names.sites[kept.chapter to it.toInt()] }?.let { Hit(Page.place(it), "Place", "${title(kept, names)}, all stays") }
            Kind.CALL -> e.what?.let { Hit(Page.tie(Tie.PERSON, it), "Person", "All about ${called(Tie.PERSON, it, names)}") }
            else -> null
        }
        EpisodeStory(title(kept, names), facts, shown, (e.entries.size - shown.size).coerceAtLeast(0), subject, wrong(e, names))
    }

    suspend fun place(site: Int): PlaceStory? = withContext(Dispatchers.IO) {
        val names = names()
        val out = app.prefs.without(Part.PLACE).map(Hidden::of)
        val here = names.sites.filterValues { it == site }.keys
        val stays = here.flatMap { (chapter, place) -> made.stays(chapter, place) }.sortedByDescending { it.episode.from }
        if (stays.isEmpty()) return@withContext null
        val long = stays.map { it.episode.length }.sorted()
        val days = stays.map { names.zones.day(it.episode.from) }.distinct().size
        val spot = made.atlas().sites[site - 1]
        val week = stays.groupingBy { DAYS[Math.floorMod(names.zones.day(it.episode.from) + 3, 7L).toInt()] }.eachCount().entries.sortedByDescending { it.value }
        PlaceStory(
            name(site, names.known[site], names), names.given[site].orEmpty(),
            listOf(
                "Stays" to "${stays.size}, on $days days", "In all" to Checks.span(long.sum()), "Usually" to Checks.span(long[long.size / 2]),
                "Most often on" to week.take(2).joinToString(" and ") { "${it.key} (${it.value})" },
                "First" to date(names.zones.day(stays.last().episode.from), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR),
                "Last" to date(names.zones.day(stays.first().episode.from), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR),
                "Where" to "%.4f, %.4f".format(spot.latitude, spot.longitude),
            ),
            stays.take(60).map { moment(it, names, dated = true) }, there(here, names),
            out.firstOrNull { it.holds(Fix(0, spot.latitude, spot.longitude, 0.0)) }.let { left ->
                val title = name(site, names.known[site], names)
                Choice((left ?: Hidden(spot.latitude, spot.longitude, spot.routers, title)).key, title, null, left != null)
            },
        )
    }

    /** Whom and what there was to do with at a place, which is [here] in the chapters. */
    private fun there(here: Set<Pair<Long, Int>>, names: Names): List<Hits> {
        val at = here.groupBy({ it.first }, { "${it.second}" })
        val by = HashMap<Pair<Tie, String>, Pair<String, Long>>()
        for (b in made.bonds(at.keys)) {
            val weight = at.getValue(b.chapter).sumOf { b.bond.places[it] ?: 0 }
            if (weight > 0) by.merge(b.bond.tie to called(b.bond.tie, b.bond.name, names), b.bond.name to weight) { a, c -> a.first to a.second + c.second }
        }
        fun some(tie: Tie, says: (Long) -> String) = by.filterKeys { it.first == tie }.entries.sortedByDescending { it.value.second }.take(6).map { (key, v) -> Hit(Page.tie(tie, v.first), key.second, says(v.second)) }
        return listOf(
            Hits("People you were in touch with there", some(Tie.PERSON) { if (it == 1L) "once" else "${count(it)} times" }),
            Hits("Apps you used there", some(Tie.APP) { Checks.span(it) }), Hits("Devices connected there", some(Tie.DEVICE) { Checks.span(it) }),
        ).filter { it.some.isNotEmpty() }
    }

    // In words

    private fun lane(title: String, some: List<Kept>, names: Names, within: Span): Lane {
        val says = some.joinToString(", ") { "${title(it, names)} from ${time(max(it.episode.from, within.from), names.zones)} to ${time(min(it.episode.to, within.to), names.zones)}" }
        return Lane(title, some.map { bar(it, names) }, says.ifEmpty { "nothing" })
    }

    private fun bar(k: Kept, names: Names) = Bar(Page.episode(k.episode), k.episode.from, k.episode.to, if (k.episode.kind == Kind.SESSION) "" else title(k, names), tone(k, names), k.episode.certainty)

    private fun tone(k: Kept, names: Names): Tone = when (k.episode.kind) {
        Kind.SLEEP -> Tone.ASLEEP
        Kind.TRIP -> Tone.WAY
        Kind.STAY -> when (role(k, names)) {
            Role.HOME -> Tone.HOME
            Role.WORK -> Tone.WORK
            null -> Tone.ELSEWHERE
        }
        else -> Tone.INK
    }

    private fun role(k: Kept, names: Names): Role? = k.episode.what?.toInt()?.let { place -> names.roles[k.chapter to place] ?: names.sites[k.chapter to place]?.let { names.known[it] } }

    private fun wrong(e: Episode, names: Names) = names.wrong.holds(e)

    private fun name(site: Int?, role: Role?, names: Names) = names.given[site] ?: when {
        role == Role.HOME -> "Home"
        role == Role.WORK -> "Work"
        site == null -> "Somewhere"
        else -> "Place $site"
    }

    private fun title(k: Kept, names: Names): String {
        val e = k.episode
        return when (e.kind) {
            Kind.SLEEP -> if (e.length >= 3 * HOUR) "Asleep" else "Nap"
            Kind.STAY -> name(e.what?.toInt()?.let { names.sites[k.chapter to it] }, role(k, names), names)
            Kind.TRIP -> {
                val to = (e.detail["to"] as? Number)?.toInt()
                val there = to?.let { name(names.sites[k.chapter to it], names.roles[k.chapter to it] ?: names.known[names.sites[k.chapter to it]], names) }
                val how = when (e.what) {
                    "foot" -> "Walk"
                    "wheels" -> "Ride"
                    "air" -> "Flight"
                    else -> "Way"
                }
                if (there == null) how else if (there == "Home") "$how home" else "$how to ${if (there == "Work") "work" else there}"
            }
            Kind.WALK -> "Walk"
            Kind.WORKOUT -> e.detail["title"] as? String ?: Plain.WORKOUTS[e.what?.toIntOrNull()] ?: "Workout"
            Kind.CALL -> e.what?.let { "Call with ${called(Tie.PERSON, it, names)}" } ?: "Call through an app"
            Kind.MEETING -> e.what ?: "A plan"
            Kind.SESSION -> "On the phone"
        }
    }

    private fun slept(e: Episode): Long = ((e.detail["asleep_min"] as? Number)?.toLong() ?: 0) * MIN

    private fun about(e: Episode): String {
        val says = when (e.kind) {
            Kind.SLEEP -> "${Checks.span(slept(e))} asleep"
            Kind.TRIP -> listOfNotNull(metres(e), Checks.span(e.length)).joinToString(", ")
            Kind.WALK -> listOfNotNull((e.detail["steps"] as? Number)?.let { "${count(it.toLong())} steps" }, Checks.span(e.length)).joinToString(", ")
            Kind.MEETING -> "In the calendar, ${Checks.span(e.length)}"
            else -> Checks.span(e.length)
        }
        return if (e.certainty < 0.9) "$says, ${percent(e.certainty)} sure" else says
    }

    private fun details(e: Episode): List<Pair<String, String>> = when (e.kind) {
        Kind.SLEEP -> {
            val up = (e.detail["up"] as? List<*>)?.size ?: 0
            listOf("Asleep" to Checks.span(slept(e)), "Up in between" to if (up == 0) "not noticed" else if (up == 1) "once" else "$up times", "Seen by" to if (e.detail["watch"] == true) "the watch and the phone" else "the phone alone")
        }
        Kind.TRIP -> listOfNotNull(metres(e)?.let { "How far" to it }, (e.detail["steps"] as? Number)?.let { "Steps" to count(it.toLong()) })
        Kind.WALK -> listOfNotNull((e.detail["steps"] as? Number)?.let { "Steps" to count(it.toLong()) })
        Kind.CALL -> listOfNotNull((e.detail["way"] as? String)?.let { "Who called" to if (it == "out") "you" else "they" }, (e.detail["number"] as? String)?.let { "Number" to it }, (e.detail["app"] as? String)?.let { "Through" to app.labels.of(it) })
        Kind.MEETING -> listOfNotNull((e.detail["place"] as? String)?.let { "Where" to it }, (e.detail["calendar"] as? String)?.let { "Calendar" to it })
        Kind.SESSION -> (e.detail["seconds"] as? List<*>).orEmpty().mapNotNull { row -> (row as? List<*>)?.let { app.labels.of("${it[0]}") to Checks.span((it[1] as Number).toLong() * 1000) } }
        else -> emptyList()
    } + listOfNotNull((e.detail["unheard_min"] as? Number)?.toLong()?.takeIf { it > 10 }?.let { "Not recorded" to "${Checks.span(it * MIN)} of it" })

    private fun metres(e: Episode): String? = (e.detail["metres"] as? Number)?.toLong()?.takeIf { it >= 25 }?.let { if (it < 950) "${(it / 50.0).roundToInt() * 50} m" else if (it < 99_500) "%.1f km".format(it / 1000.0) else "${count(it / 1000)} km" }

    private fun summary(day: Day, sleeps: List<Kept>, stays: List<Kept>, phone: List<Kept>, names: Names): String {
        val span = Span(day.from, day.to)
        val out = stays.filter { tone(it, names) != Tone.HOME && it.episode.what != null }.sumOf { it.episode.span().shared(span) }
        val steps = Steps.of(LedgerBook(app.ledger, System.currentTimeMillis()), day.from, day.to).count(day.from, day.to)
        val nights = sleeps.filter { it.episode.from >= day.from }.sumOf { slept(it.episode) }
        return listOfNotNull(
            if (day.woke) "Up at ${time(day.from, names.zones)}" else null, nights.takeIf { it > 0 }?.let { "asleep ${Checks.span(it)}" }, if (out > 0) "away from home ${Checks.span(out)}" else null,
            steps?.let { "${count(Math.round(it))} steps" }, phone.map { it.episode.span() }.merged().sumOf { it.shared(span) }.takeIf { it > 0 }?.let { "${Checks.span(it)} on the phone" },
        ).joinToString(", ").replaceFirstChar { it.uppercase() }
    }

    private fun heart(span: Span): List<Pair<Long, Int>> {
        val beats = java.util.TreeMap<Long, ArrayList<Int>>()
        for (page in LedgerBook(app.ledger, System.currentTimeMillis()).read("health.heart_rate", span.from, span.to)) for (row in page.rows("samples")) {
            val t = page.t0 + (row[0] as Number).toLong()
            if (t in span.from until span.to) beats.getOrPut(t - Math.floorMod(t, 5 * MIN)) { ArrayList() } += (row[1] as Number).toInt()
        }
        return beats.map { (t, some) -> t to some.sorted()[some.size / 2] }
    }

    private fun hours(span: Span, zones: Zones): List<Pair<Long, String>> {
        val out = ArrayList<Pair<Long, String>>()
        var t = span.from - Math.floorMod(span.from + zones.at(span.from) * MIN, HOUR) + HOUR
        while (t < span.to) {
            val hour = zones.hour(t).roundToInt() % 24
            if (hour % 6 == 0) out += t to hour(hour)
            t += HOUR
        }
        return out
    }

    /** What the owner's phone would call an hour. */
    internal fun hour(hour: Int): String = if (android.text.format.DateFormat.is24HourFormat(app)) "%02d".format(hour) else "${(hour + 11) % 12 + 1} ${if (hour < 12) "AM" else "PM"}"

    /** What stands below a strip: each day of a week, each seventh of a month, each month of a year. */
    private fun label(number: Long, count: Int): String? {
        val date = LocalDate.ofEpochDay(number)
        val here = java.util.Locale.getDefault()
        return when {
            count <= 7 -> "${date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, here)} ${date.dayOfMonth}"
            count <= 60 -> if (date.dayOfWeek == java.time.DayOfWeek.MONDAY) written(number, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL) else null
            else -> if (date.dayOfMonth == 1) date.month.getDisplayName(java.time.format.TextStyle.NARROW, here) else null
        }
    }

    /** In the time of the place where it happened. */
    private fun time(t: Long, zones: Zones): String =
        android.text.format.DateFormat.getTimeFormat(app).apply { timeZone = SimpleTimeZone((zones.at(t) * MIN).toInt(), "there") }.format(Date(t))

    /** A date the way this phone writes it. One of another year says which, and shortens the weekday to make room for it. */
    internal fun date(number: Long, how: Int, thisYear: Int = LocalDate.now().year): String =
        written(number, if (year(number) == thisYear) how else how or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_WEEKDAY)

    /** From one date to another. A year they share is said once, and this year not at all. */
    internal fun dates(first: Long, last: Long, thisYear: Int = LocalDate.now().year): String {
        val short = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
        val shared = year(first) == year(last)
        return "${written(first, if (shared) short else short or DateUtils.FORMAT_SHOW_YEAR)} to ${written(last, if (shared && year(last) == thisYear) short else short or DateUtils.FORMAT_SHOW_YEAR)}"
    }

    private fun year(number: Long) = LocalDate.ofEpochDay(number).year

    private fun written(number: Long, how: Int): String =
        DateUtils.formatDateTime(app, number * 24 * HOUR, how or DateUtils.FORMAT_UTC or if (how and DateUtils.FORMAT_SHOW_YEAR == 0) DateUtils.FORMAT_NO_YEAR else 0)

    private fun List<Kept>.of(vararg kinds: Kind) = filter { it.episode.kind in kinds }
    private fun Episode.span() = Span(from, to)
    private fun count(n: Long) = String.format("%,d", n)
    private fun percent(x: Double) = "${(x * 100).roundToInt()}%"
    private fun sure(x: Double) = when {
        x >= 0.95 -> "as good as certain"
        x >= 0.85 -> "quite sure"
        x >= 0.7 -> "probably"
        else -> "a guess"
    }

    internal companion object {
        /** So many days are compared where the two versions stand beside each other. */
        const val COMPARED = 30
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
        const val ENTRIES = 40

        /** So many rows of a file are shown on a day, and so much of each. */
        const val ROWS = 12
        const val LONG = 120

        /** As the scribe has it. */
        const val OLDEST = 1_199_145_600_000L

        const val PHOTOS = "phone.photos"
        const val PLAYING = "phone.playing"
        const val TOTALS = "phone.app_totals"
        const val DATA = "phone.app_data"
        const val SCREEN = "phone.screen_totals"
        val LONG_SPANS = setOf("month", "year")
        val MARKS = setOf("said.mark")

        /** So many days of the calendar are shown before they come. */
        const val AHEAD = 14L

        /** What is this close to a moment stands beside it. */
        const val QUARTER = 15 * MIN

        /** So close to its middle, a photo was taken at a place. */
        const val NEAR = 250.0

        /** A name belongs to a place no further off than this. Places move a little as more is known of them. */
        const val SAME = 150.0
        val NOUNS = mapOf(
            Kind.SLEEP to "sleep", Kind.STAY to "places", Kind.TRIP to "ways", Kind.WALK to "walks", Kind.WORKOUT to "workouts", Kind.CALL to "calls", Kind.MEETING to "meetings", Kind.SESSION to "times at the phone",
        )
        val DAYS = listOf("Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays", "Saturdays", "Sundays")

    }
}
