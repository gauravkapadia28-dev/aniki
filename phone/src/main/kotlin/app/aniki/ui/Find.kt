package app.aniki.ui

import android.text.format.DateUtils
import app.aniki.Aniki
import app.aniki.core.Checks
import app.aniki.engine.Chronicle
import app.aniki.engine.Kind
import app.aniki.engine.Numbers
import app.aniki.engine.Tie
import app.aniki.engine.Ties
import app.aniki.engine.Touch
import app.aniki.made.Bound
import app.aniki.made.Known
import app.aniki.record.Part
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.max

/** Something that was found, or that belongs to a day or a place. [page] opens it. */
class Hit(val page: String, val title: String, val about: String)

class Hits(val title: String, val some: List<Hit>)

/** Columns beside each other. Each is a share of the highest one, or null where nothing is known. */
class Columns(
    val title: String, val all: List<Double?>, val names: List<Pair<Int, String>>, val says: String,
    /** The one that is meant, where a sentence speaks of one. */ val meant: Int? = null,
)

/**
 * A person, a group, an app or a device: when, how often, how long and what goes on around it. [part] and [keys] are
 * how the sources name them, to leave them out, and [left] says that they are.
 */
class TieStory(
    val title: String, val about: String, val facts: List<Pair<String, String>>, val columns: List<Columns>, val days: List<Hit>,
    val part: Part, val keys: List<String>, val left: Boolean,
)

/** All episodes of a kind. */
class KindStory(val title: String, val facts: List<Pair<String, String>>, val moments: List<Moment>)

/** Finds people, places, apps, devices, kinds of episode and days by what they are called (S4), and tells all about one of them (S12). */
class Finder(private val app: Aniki, private val story: Story, private val log: Log) {
    private val made get() = app.made.of(story.side)

    /** What was found for some [words]. Without any, those that came up most in the last weeks. */
    suspend fun find(words: String): List<Hits> = withContext(Dispatchers.IO) {
        val names = story.names()
        val asked = plain(words.trim())
        val today = made.dates()?.last ?: return@withContext emptyList()
        val all = if (asked.isEmpty()) made.known(today - RECENT) else made.known()
        val called = if (Numbers.isOne(asked)) names.directory.name(asked) else null
        fun hits(tie: Tie): List<Hit> = all.filter { it.tie == tie }.groupBy { story.called(tie, it.name, names) }
            .mapNotNull { (name, some) -> (if (name == called) 0 else fit(name + if (tie == Tie.APP) " ${some[0].name}" else "", asked))?.let { Triple(it, name, some) } }
            .filter { asked.isNotEmpty() || it.third.sumOf { k -> k.often } > 0 }
            .sortedWith(compareBy<Triple<Int, String, List<Known>>> { it.first }.thenByDescending { (_, _, some) -> if (tie == Tie.APP || tie == Tie.DEVICE) some.sumOf { it.long } else some.sumOf { it.often } }.thenBy { it.second })
            .take(if (asked.isEmpty()) FEW else MANY).map { (_, name, some) -> Hit(Page.tie(tie, some[0].name), name, amount(tie, some) + if (asked.isEmpty()) "" else ", last on ${day(some.maxOf { it.last })}") }
        val places = story.places(names).mapNotNull { p -> fit(p.title, asked)?.let { it to p } }.sortedWith(compareBy({ it.first }, { -it.second.last }))
            .take(if (asked.isEmpty()) FEW else MANY).map { (_, p) -> Hit(Page.place(p.site), p.title, "${times(p.stays)}, last on ${day(names.zones.day(p.last))}") }
        val kinds = KINDS.filter { (_, said) -> asked.isNotEmpty() && said.split(' ').any { it.startsWith(asked) } }.keys.map { (kind, what) -> kind to what }
            .mapNotNull { (kind, what) -> made.sum(kind, what).takeIf { it.first > 0 }?.let { (n, long) -> Hit(Page.kind(kind, what), title(kind, what), "${times(n)}, ${Checks.span(long)} in all") } }
        val plans = if (asked.length < 2) emptyList() else made.last(Kind.MEETING, limit = 2_000).filter { fit(it.episode.what.orEmpty(), asked) != null }.groupBy { it.episode.what!! }
            .map { (what, some) -> Hit(Page.kind(Kind.MEETING, what), what, "${times(some.size)} in the calendar, last on ${day(names.zones.day(some[0].episode.from))}") }.take(MANY)
        val marks = names.marks.groupBy { it.word.orEmpty() }.filterKeys { it.isNotEmpty() && fit(it, asked) != null }.entries.sortedByDescending { it.value.size }.take(if (asked.isEmpty()) FEW else MANY)
            .map { (word, some) -> Hit(Page.marked(word), word, "marked ${times(some.size)}, last on ${day(names.zones.day(some.maxOf { it.at }))}") }
        val dates = date(asked, today)?.takeIf { d -> story.reach()?.contains(d) == true }?.let { listOf(Hit(Page.day(it), story.date(it, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR), "The whole day")) }.orEmpty()
        listOf(
            Hits("Days", dates), Hits("Kinds of time", kinds), Hits("People", hits(Tie.PERSON)), Hits("Places", places), Hits("Groups", hits(Tie.GROUP)),
            Hits("Apps", hits(Tie.APP)), Hits("Devices", hits(Tie.DEVICE)), Hits("Your marks", marks), Hits("In the calendar", plans),
        ).filter { it.some.isNotEmpty() }
    }

    /** All about one of them. [name] is one of the names that the chapters know them by. */
    suspend fun tie(tie: Tie, name: String): TieStory? = withContext(Dispatchers.IO) {
        val names = story.names()
        val title = story.called(tie, name, names)
        val same = if (tie == Tie.PERSON) names.same(title) + name else listOf(name)
        val days = made.touches(tie, same.distinct())
        val dates = made.dates()
        if (days.isEmpty() || dates == null) return@withContext null
        val bonds = made.bonds(tie, same.distinct())
        val ways = bonds.map { it.bond.ways }.sum()
        val hours = LongArray(24).also { h -> for (b in bonds) b.bond.hours.forEachIndexed { i, n -> h[i] += n } }
        val byTime = tie == Tie.APP || tie == Tie.DEVICE
        val met = days.filter { it.often > 0 || it.long > 0 }
        val long = met.map { it.long }.filter { it > 0 }.sorted()
        val seen = dates.last - max(dates.first, days.last().day) + 1
        val facts = listOfNotNull(
            "On" to "${met.size} of ${String.format("%,d", seen)} days since then",
            "In all" to listOfNotNull(ways(tie, ways).takeIf { it.isNotEmpty() }, long.takeIf { it.isNotEmpty() }?.let { Checks.span(it.sum()) + if (tie == Tie.PERSON) " of talk" else "" }).joinToString(", "),
            if (byTime && long.isNotEmpty()) "On such a day" to "usually ${Checks.span(long[long.size / 2])}" else null,
            if (tie == Tie.PERSON) whoBegan(ways) else null,
            through(ways)?.let { "Through" to it },
            mostly(hours)?.let { "Mostly between" to it },
            around(bonds, names)?.let { "Where you were" to it },
            weekdays(met)?.let { "Most often on" to it },
            "First" to day(days.last().day, year = true), "Last" to day(days.first().day, year = true),
            if (tie == Tie.APP) "In Android" to name else null,
        )
        val part = when (tie) {
            Tie.APP -> Part.APP
            Tie.DEVICE -> Part.DEVICE
            else -> Part.PERSON
        }
        val keys = when (tie) {
            Tie.PERSON -> app.namesakes.theirs((same + title + names.numbers(title)).distinct())
            Tie.DEVICE -> log.choices(part).filter { it.title == name }.map { it.key }
            else -> listOf(name)
        }
        val out = if (tie == Tie.PERSON) app.namesakes.leftOut() else null
        val chosen = app.prefs.without(part)
        TieStory(
            title, ABOUT.getValue(tie), facts,
            listOf(byHour(hours), byWeek(days, dates, byTime)),
            days.take(DAYS).map { t -> Hit(Page.day(t.day), story.date(t.day, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_ALL), one(tie, t)) },
            part, keys, keys.isNotEmpty() && keys.all { if (out == null) it in chosen else it in out },
        )
    }

    suspend fun kind(kind: Kind, what: String?): KindStory? = withContext(Dispatchers.IO) {
        val (n, long) = made.sum(kind, what)
        if (n == 0) return@withContext null
        val names = story.names()
        val last = made.last(kind, what)
        val usual = last.map { it.episode.length }.sorted().let { it[it.size / 2] }
        KindStory(
            title(kind, what), listOf("How often" to times(n), "In all" to Checks.span(long), "Usually" to Checks.span(usual)),
            last.map { story.moment(it, names, dated = true) },
        )
    }

    /** All moments that the owner marked with the same [word]. */
    suspend fun marked(word: String): KindStory? = withContext(Dispatchers.IO) {
        val names = story.names()
        val some = names.marks.filter { it.word.orEmpty() == word }.sortedByDescending { it.at }
        if (some.isEmpty()) return@withContext null
        val days = some.map { names.zones.day(it.at) }
        KindStory(
            word.ifEmpty { "Marks without a word" }, listOf("How often" to times(some.size), "On" to "${days.distinct().size} days", "First" to day(days.last(), year = true), "Last" to day(days.first(), year = true)),
            some.take(200).map { story.moment(it, names, dated = true) },
        )
    }

    /** What rests on the streams of a source (T8). */
    suspend fun restsOn(brings: List<String>): List<Hit> = withContext(Dispatchers.IO) {
        fun touches(streams: Set<String>) = streams.any { s -> brings.any { it == s || it.endsWith(".*") && s.startsWith(it.dropLast(1)) } }
        val known = made.known().groupBy { it.tie }
        Chronicle.USES.filter { touches(it.value) }.keys.mapNotNull { kind ->
            made.sum(kind).takeIf { it.first > 0 }?.let { (n, _) -> Hit(Page.kind(kind), title(kind, null), "${String.format("%,d", n)} so far") }
        } + Chronicle.TIES.filter { touches(it.value) }.keys.mapNotNull { tie -> known[tie]?.map { it.name }?.distinct()?.size?.let { Hit(Page.FIND, TITLES.getValue(tie), "${String.format("%,d", it)} so far") } }
    }

    // In words

    private fun amount(tie: Tie, some: List<Known>): String {
        val often = some.sumOf { it.often }
        val long = some.sumOf { it.long }
        return when (tie) {
            Tie.APP -> if (long == 0L) "only notifications" else "${Checks.span(long)} in ${times(often.toInt())}"
            Tie.DEVICE -> "connected ${Checks.span(long)}"
            Tie.GROUP -> "${count(often)} messages"
            Tie.PERSON -> if (often == 0L) "only in groups or by mail" else "${times(often.toInt())} on ${some.sumOf { it.days }} days"
        }
    }

    /** One day with one of them. */
    private fun one(tie: Tie, t: Touch): String = when {
        t.often == 0 && t.long == 0L -> if (tie == Tie.APP) "Only notifications" else "In a group or by mail"
        tie == Tie.APP || tie == Tie.DEVICE -> Checks.span(t.long) + if (t.often > 1) " in ${t.often} times" else ""
        else -> times(t.often) + if (t.long > 0) ", ${Checks.span(t.long)} of talk" else ""
    }

    private fun ways(tie: Tie, w: Map<String, Long>): String = when (tie) {
        Tie.APP -> listOf("opened" to w["used"], "notifications" to w["notices"]).filter { (it.second ?: 0) > 0 }.joinToString(", ") { (name, n) -> if (name == "opened") "opened ${times(n!!.toInt())}" else "${count(n!!)} notifications" }
        Tie.DEVICE -> "connected ${times((w["connected"] ?: 0).toInt())}"
        else -> listOf(
            "calls" to listOf("in_calls", "out_calls"), "calls that nobody took" to listOf("missed", "unanswered"), "text messages" to listOf("in_texts", "out_texts"),
            "messages" to listOf("in_messages", "out_messages"), "messages in groups" to listOf("groups"), "mails" to listOf("mails"),
        ).map { (name, keys) -> name to keys.sumOf { w[it] ?: 0 } }.filter { it.second > 0 }.joinToString(", ") { (name, n) -> "${count(n)} $name" }
    }

    private fun whoBegan(w: Map<String, Long>): Pair<String, String>? {
        val came = listOf("in_calls", "missed", "in_texts", "in_messages").sumOf { w[it] ?: 0 }
        val went = listOf("out_calls", "unanswered", "out_texts", "out_messages").sumOf { w[it] ?: 0 }
        return if (came + went < 10) null else "From whom" to "${percent(came, came + went)} from them, ${percent(went, came + went)} from you"
    }

    private fun through(w: Map<String, Long>): String? {
        val by = w.filterKeys { it.startsWith(Ties.VIA) }.mapKeys { app.labels.of(it.key.removePrefix(Ties.VIA)) } + mapOf("text message" to (w["in_texts"] ?: 0) + (w["out_texts"] ?: 0))
        return shares(by.filterValues { it > 0 }).takeIf { it.isNotEmpty() }
    }

    /** The three hours in a row with the most in them. */
    private fun mostly(hours: LongArray): String? {
        val all = hours.sum()
        if (all == 0L) return null
        val from = (0..23).maxBy { h -> (0..2).sumOf { hours[(h + it) % 24] } }
        return "${story.hour(from)} and ${story.hour((from + 3) % 24)}, ${percent((0..2).sumOf { hours[(from + it) % 24] }, all)}"
    }

    private fun around(bonds: List<Bound>, names: Story.Names): String? {
        val by = HashMap<String, Long>()
        for (b in bonds) for ((place, n) in b.bond.places) {
            val where = if (place == Ties.WAY) "on the way" else story.placeOf(b.chapter, place.toInt(), names)
            by.merge(where, n, Long::plus)
        }
        return shares(by).takeIf { it.isNotEmpty() }
    }

    private fun weekdays(days: List<Touch>): String? {
        val by = days.groupingBy { DayOfWeek.of(Math.floorMod(it.day + 3, 7L).toInt() + 1) }.eachCount().entries.sortedByDescending { it.value }
        return if (days.size < 7) null else by.take(2).joinToString(" and ") { "${it.key.getDisplayName(TextStyle.FULL, Locale.getDefault())} (${it.value})" }
    }

    private fun byHour(hours: LongArray): Columns {
        val most = hours.max().coerceAtLeast(1)
        return Columns("By the hour", hours.map { it / most.toDouble() }, listOf(0, 6, 12, 18).map { it to story.hour(it) }, "Most between ${mostly(hours) ?: "none"}")
    }

    /** The last year, week by week. */
    private fun byWeek(days: List<Touch>, dates: LongRange, byTime: Boolean): Columns {
        val by = days.groupBy { (dates.last - it.day) / 7 }.mapValues { (_, some) -> some.sumOf { if (byTime) it.long else it.often.toLong() } }
        val most = (0L until WEEKS).maxOf { by[it] ?: 0 }.coerceAtLeast(1)
        val all = (WEEKS - 1 downTo 0L).map { week -> if (dates.last - week * 7 < dates.first) null else (by[week] ?: 0) / most.toDouble() }
        val months = (WEEKS - 1 downTo 0L).mapIndexedNotNull { i, week ->
            val monday = LocalDate.ofEpochDay(dates.last - week * 7)
            if (monday.dayOfMonth <= 7 && monday.monthValue % 3 == 1) i to monday.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()) else null
        }
        return Columns("By the week, over a year", all, months, "The most in a week: ${if (byTime) Checks.span(most) else times(most.toInt())}")
    }

    private fun shares(by: Map<String, Long>): String {
        val all = by.values.sum()
        return if (all == 0L) "" else by.entries.sortedByDescending { it.value }.filter { it.value * 50 >= all }.take(4).joinToString(", ") { "${it.key} ${percent(it.value, all)}" }
    }

    private fun title(kind: Kind, what: String?): String = when {
        kind == Kind.MEETING && what != null -> what
        kind == Kind.TRIP && what == "air" -> "Flights"
        kind == Kind.TRIP && what == "foot" -> "Ways on foot"
        kind == Kind.TRIP && what == "wheels" -> "Rides"
        else -> KIND_TITLES.getValue(kind)
    }

    /** What a date is written like: today, a weekday, 2026-03-14, 14 March, March 14 2026. */
    private fun date(asked: String, today: Long): Long? {
        val now = LocalDate.ofEpochDay(today)
        if (asked.length < 3) return null
        val here = Locale.getDefault()
        if ("today".startsWith(asked) && asked.length > 3) return today
        if ("yesterday".startsWith(asked) && asked.length > 4) return today - 1
        for (day in DayOfWeek.entries) if (listOf(here, Locale.ENGLISH).any { plain(day.getDisplayName(TextStyle.FULL, it)).startsWith(asked) }) {
            return (1..7L).map { now.minusDays(it) }.first { it.dayOfWeek == day }.toEpochDay()
        }
        runCatching { return LocalDate.parse(asked, DateTimeFormatter.ISO_LOCAL_DATE).toEpochDay() }
        val parts = asked.split(' ', '.', ',', '/').filter { it.isNotEmpty() }
        val month = parts.firstNotNullOfOrNull { p ->
            Month.entries.firstOrNull { m -> p.length >= 3 && p.none { it.isDigit() } && listOf(here, Locale.ENGLISH).any { plain(m.getDisplayName(TextStyle.FULL, it)).startsWith(p) } }
        } ?: return null
        val numbers = parts.mapNotNull { it.toIntOrNull() }
        val day = numbers.firstOrNull { it in 1..31 } ?: return null
        val year = numbers.firstOrNull { it > 31 }
        // Without a year it is the last one that there was.
        return (if (year != null) listOf(year) else listOf(now.year, now.year - 1)).firstNotNullOfOrNull { y -> runCatching { LocalDate.of(y, month, day) }.getOrNull()?.takeIf { year != null || !it.isAfter(now) } }?.toEpochDay()
    }

    /** How well [name] fits what was [asked]: 0 when it begins so, 1 when one of its words does, 2 when it is somewhere inside. */
    private fun fit(name: String, asked: String): Int? {
        val plain = plain(name)
        if (Numbers.isOne(asked) && Numbers.isOne(name)) return if (Numbers.same(asked, name)) 0 else null
        return when {
            plain.startsWith(asked) -> 0
            plain.split(' ', '-', '.', '_').any { it.startsWith(asked) } -> 1
            asked in plain -> 2
            else -> null
        }
    }

    /** Small letters without their accents. */
    private fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

    private fun day(number: Long, year: Boolean = false) = story.date(number, DateUtils.FORMAT_SHOW_DATE or if (year) DateUtils.FORMAT_SHOW_YEAR else DateUtils.FORMAT_ABBREV_ALL)
    private fun times(n: Int) = if (n == 1) "once" else if (n == 2) "twice" else "${count(n.toLong())} times"
    private fun count(n: Long) = String.format("%,d", n)
    private fun percent(part: Long, whole: Long) = "${Math.round(part * 100.0 / whole)}%"
    private fun List<Map<String, Long>>.sum(): Map<String, Long> = HashMap<String, Long>().also { all -> for (one in this) for ((k, n) in one) all.merge(k, n, Long::plus) }

    private companion object {
        val MARKS = Regex("\\p{Mn}+")
        const val RECENT = 60L
        const val WEEKS = 52L
        const val FEW = 6
        const val MANY = 25
        const val DAYS = 60

        val ABOUT = mapOf(
            Tie.PERSON to "What went back and forth between you, as far as this phone knows.",
            Tie.GROUP to "A conversation among several.",
            Tie.APP to "When it was in front of you, and what it told you.",
            Tie.DEVICE to "When it was connected with the phone.",
        )
        val TITLES = mapOf(Tie.PERSON to "People", Tie.GROUP to "Groups", Tie.APP to "Apps", Tie.DEVICE to "Devices")
        val KIND_TITLES = mapOf(
            Kind.SLEEP to "Sleep", Kind.STAY to "Stays", Kind.TRIP to "Ways", Kind.WALK to "Walks", Kind.WORKOUT to "Workouts", Kind.CALL to "Calls", Kind.MEETING to "Meetings",
            Kind.SESSION to "Times at the phone",
        )

        /** What somebody might type for a kind of episode. */
        val KINDS: Map<Pair<Kind, String?>, String> = mapOf(
            (Kind.SLEEP to null) to "sleep asleep nap night slept", (Kind.STAY to null) to "stay place", (Kind.TRIP to null) to "way trip journey travel commute", (Kind.TRIP to "air") to "flight flew plane",
            (Kind.TRIP to "wheels") to "ride drive car bus train taxi", (Kind.TRIP to "foot") to "walk foot", (Kind.WALK to null) to "walk", (Kind.WORKOUT to null) to "workout training sport exercise gym run",
            (Kind.CALL to null) to "call phone talk", (Kind.MEETING to null) to "meeting plan calendar appointment", (Kind.SESSION to null) to "phone screen",
        )
    }
}
