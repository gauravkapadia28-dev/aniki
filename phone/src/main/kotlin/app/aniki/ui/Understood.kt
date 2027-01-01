package app.aniki.ui

import android.text.format.DateUtils
import app.aniki.Aniki
import app.aniki.core.Checks
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Plain
import app.aniki.core.SamsungExport
import app.aniki.core.Streams
import app.aniki.engine.AtHome
import app.aniki.engine.Chronicle
import app.aniki.engine.Kind
import app.aniki.engine.Mark
import app.aniki.engine.Measure
import app.aniki.engine.Method
import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Role
import app.aniki.engine.Side
import app.aniki.engine.Span
import app.aniki.engine.Standing
import app.aniki.engine.Statement
import app.aniki.engine.Tie
import app.aniki.engine.View
import app.aniki.made.LedgerBook
import app.aniki.made.Verdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** How Aniki comes to say something. */
enum class Ground(val title: String) { SEEN("Seen"), THINKS("Aniki thinks"), OPEN("Can't tell yet") }

/** A part of a life, with the chapters of the register that belong to it. */
enum class Area(val title: String, val chapters: Set<String>) {
    PLACES("Home and places", setOf("places")), SLEEP("Sleep", setOf("sleep")), PEOPLE("People", setOf("people")), PHONE("The phone", setOf("attention")), BODY("Body", setOf("heart", "illness", "body", "food")), HABITS("Habits", setOf("mind", "common"));

    /** The same part with its colour. */
    val part: LifePart get() = LifePart.valueOf(name)
}

/**
 * One sentence of what Aniki understands. [core] is the part of it that is an opinion, without the numbers that move every
 * day, and [by] tells whether the phone, the watch or the owner said so.
 */
class Learned(val id: String, val ground: Ground, val part: Area, val says: String, val about: String, val by: String?, val page: String?, val said: Said? = null, val core: String = id, val verdict: String? = null, val sure: Double? = null, val found: Boolean = true)

/** Something that wasn't there the last time, or that said something else [before]. */
class News(val one: Learned, val before: String?)

class AreaStory(val area: Area, val some: List<Learned>)

/** [about] says from how much all of it comes. [left] is what the owner doesn't want to have looked into, and with [opening] the page begins. */
class Understood(val about: String, val news: List<News>, val areas: List<AreaStory>, val left: List<Learned>, val score: String?, val scores: List<Pair<String, String>>, val agreed: String? = null, val nothing: List<Learned> = emptyList(), val open: List<Learned> = emptyList(), val next: String? = null, val opening: Opening = Opening(emptyList(), null), /** For so many days something has been recorded. */ val days: Long = 0)

/**
 * All that Aniki understands so far, from the first hour on: what it has simply seen, what it thinks and how sure it is, and
 * what it can't tell yet and why. What was seen is read here, and the rest comes from the methods.
 */
class Learner(private val app: Aniki, private val story: Story, private val worked: Worked, private val nameOf: (String) -> String, private val register: Register = Register.own.on(story.side)) {
    private val made get() = app.made.of(story.side)
    private val ledger get() = app.ledger
    private val told = Results(register) { x, unit -> worked.value(x, unit) }

    suspend fun tell(now: Long = System.currentTimeMillis()): Understood = withContext(Dispatchers.IO) {
        val names = story.names()
        val results = made.results()
        val verdicts = Verdict.all(ledger)
        fun date(day: Long) = story.date(day, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)
        val portrait = Portrait.of(results, null, story.side, register, ::date, nameOf, verdicts.values, Verdict.wrong(verdicts, results, register), worked::sentence)
        val said = portrait.chapters.flatMap { it.said }.associateBy { it.method }
        val seen = facts(names, now)
        val known = made.dates()?.let { (it.last - it.first + 1).toInt() } ?: 0
        val all = (seen + register.methods.map { method(it, results[it.id], said[it.id], known) }).map { one ->
            val word = verdicts[one.id]?.takeIf { it.holds(one.id, one.core) }?.word
            Learned(one.id, one.ground, one.part, one.says, one.about, one.by, one.page, one.said, one.core, word, one.sure, one.found)
        }
        val (left, here) = all.partition { it.verdict == Verdict.LEAVE }
        val nothing = here.filter { !it.found }
        val open = here.filter { it.ground == Ground.OPEN }
        val next = results.values.filter { it.standing == Standing.WAITS }.minByOrNull { it.more }?.let { if (it.more == 1) "The next one in 1 day" else "The next one in about ${it.more} days" }
        val news = made.looked(here.filter { it.found && it.ground != Ground.OPEN }.associate { it.id to it.core }, now)
        val by = here.associateBy { it.id }
        val first = ledger.lives("phone").firstOrNull()?.started
        val areas = Area.entries.map { part -> AreaStory(part, here.filter { it.part == part && it.found && it.ground != Ground.OPEN }.sortedWith(compareBy({ it.ground }, { rank(it, results) }))) }.filter { it.some.isNotEmpty() }
        val pictures = register.methods.mapNotNull { m -> worked.picture(m, results[m.id])?.let { m.id to it } }.toMap()
        Understood(
            if (first == null) "Nothing has been recorded yet." else "From ${days(names.zones.day(now) - names.zones.day(first) + 1)} of recording, since ${date(names.zones.day(first))}. " +
                if (results.isEmpty()) "So far these are things that Aniki has seen. What it thinks is worked out while the phone charges." else "Tap a sentence for what is behind it.",
            // A sentence that was an opinion before and is one still has changed. One that has only just become one is new.
            news.mapNotNull { (id, before) -> by[id]?.let { News(it, before?.takeIf { b -> b != it.id && it.core != it.id }) } }.sortedByDescending { it.before != null },
            areas,
            left, portrait.score.takeIf { portrait.scores.isNotEmpty() }, portrait.scores, portrait.agreed, nothing, open, next, opening(areas.flatMap { it.some }, pictures) { register.method(it)?.view },
            if (first == null) 0 else names.zones.day(now) - names.zones.day(first) + 1,
        )
    }

    /** The surest first, and among those that wait the ones that will be known soonest. What the owner called wrong goes last. */
    private fun rank(one: Learned, results: Map<String, Result>): Double {
        val result = results[one.id]
        if (one.verdict == Verdict.WRONG) return 10_000.0
        return when (one.ground) {
            Ground.SEEN -> if (result == null) 0.0 else 1.0
            Ground.THINKS -> -((result?.says?.get("sure") as? Number)?.toDouble() ?: 0.0)
            Ground.OPEN -> when (result?.standing) {
                Standing.WAITS -> result.more.toDouble()
                Standing.LACKS -> 5_000.0
                else -> 1_000.0
            }
        }
    }

    private fun method(m: Method, result: Result?, said: Said?, known: Int): Learned {
        val measure = m.reads.firstOrNull()?.firstNotNullOfOrNull { register.measure(it) }
        val part = Area.entries.firstOrNull { m.chapter in it.chapters } ?: part(measure)
        val page = Page.method(m.id)
        val streams = result?.used.orEmpty().flatMap { (id, ways) -> ways.keys.flatMap { register.measure(id)?.way(it)?.reads.orEmpty() } }.toSet()
        if (said != null) {
            val sure = if (m.view == View.NONE) null else (result?.says?.get("sure") as? Number)?.toDouble()
            if (!told.found(m, result)) return Learned(m.id, Ground.THINKS, part, m.question, worked.sentence(m, result, bare = true).orEmpty(), by(streams), page, sure = sure, found = false)
            return Learned(m.id, Ground.THINKS, part, "${said.says}.", said.about + said.facts.firstOrNull { it.first == "What would change it" }?.let { if (it.second.startsWith("Only")) ". ${it.second} would change that" else ". It would take ${it.second} to change that" }.orEmpty(), by(streams), page, said, result?.let(Statement::of)?.says ?: said.says, sure = sure)
        }
        val sentence = worked.sentence(m, result, bare = true)
        if (sentence != null) {
            val nights = result?.used.orEmpty().values.maxOfOrNull { it.values.sum() }
            val thinks = "sure" in result!!.says
            val ground = if (thinks) Ground.THINKS else Ground.SEEN
            val sure = if (ground == Ground.THINKS && m.view != View.NONE) (result.says["sure"] as? Number)?.toDouble() else null
            if (!told.found(m, result)) return Learned(m.id, ground, part, m.question, sentence, by(streams), page, sure = sure, found = false)
            val about = listOfNotNull(nights?.let { "From ${days(it.toLong())}" }, sure?.let { "${percent(it)} sure" }).joinToString(", ")
            return Learned(m.id, ground, part, "${m.title}: ${sentence.replaceFirstChar(Char::lowercase)}", about, by(streams), page, sure = sure, found = true)
        }
        return Learned(m.id, Ground.OPEN, part, m.question, waits(m, result, known), null, page)
    }

    private fun waits(m: Method, result: Result?, known: Int): String = when (result?.standing) {
        Standing.WAITS -> if (result.more == 1) "One more day." else if (result.more < 730) "${Plain.count((result.more).toLong())} more days." else "About ${result.more / 365} more years."
        Standing.LACKS -> result.lacks.mapNotNull { register.measure(it) }.let { some ->
            val sources = some.flatMap { it.ways }.flatMap { it.reads }.filter { it != "recorder.source" }.toSet()
            "That needs ${some.joinToString(" and ") { "\"${it.title}\"" }}, and nothing tells it yet." + by(sources)?.let { " It would come from ${it.removePrefix("From ")}." }.orEmpty()
        }
        Standing.BROKE -> "Working it out failed: ${result.trouble}. Aniki tries again."
        else -> if (known < m.days) "At least ${Plain.count((m.days - known).toLong())} more days." else "It is worked out while the phone charges."
    }

    /** Of the chapters that are about everything, a method belongs where its numbers come from. */
    private fun part(measure: Measure?): Area = when (measure?.ways?.firstOrNull()?.kind) {
        Kind.SLEEP -> Area.SLEEP
        Kind.STAY, Kind.TRIP -> Area.PLACES
        Kind.SESSION -> Area.PHONE
        Kind.CALL, Kind.MEETING -> Area.PEOPLE
        else -> Area.BODY
    }

    /** From whom Aniki knows it, or null when nobody was asked. */
    private fun by(streams: Set<String>): String? = listOfNotNull(
        "the phone".takeIf { streams.any { it.startsWith("phone.") } }, "the watch and the health apps".takeIf { streams.any { it.startsWith(Streams.HEALTH) } }, "Samsung Health's export".takeIf { streams.any { it.startsWith(SamsungExport.PREFIX) } },
        "the weather that comes with the app".takeIf { streams.any { it.startsWith("world.") } }, "what you entered in Guna".takeIf { streams.any { it.startsWith(Streams.GUNA) } }, "what you said or added here".takeIf { streams.any { it.startsWith(Streams.SAID) || it.startsWith(Streams.FILE) } },
    ).takeIf { it.isNotEmpty() }?.let { "From ${Plain.some(it, 9)}" }

    // What was simply seen

    private fun facts(names: Story.Names, now: Long): List<Learned> {
        val out = ArrayList<Learned>()
        fun seen(id: String, part: Area, says: String, about: String, streams: Set<String>, page: String?) {
            out += Learned("seen:$id", Ground.SEEN, part, says, about, by(streams), page)
        }
        val days = made.dates()?.let { it.last - it.first + 1 } ?: 0
        val nights = made.right(Kind.SLEEP).map { it.episode }.filter { it.length >= 3 * HOUR }
        val stays = made.right(Kind.STAY)
        val spots = stays.groupBy { k -> k.episode.what?.let { names.sites[k.chapter to it.toInt()] } }.filterKeys { it != null }.mapKeys { it.key!! }
        // Places
        for ((site, some) in spots) {
            val role = names.known[site] ?: continue
            val called = story.called(site, names)
            val by = names.given[site]?.let { "at \"$it\"" } ?: "at the same place"
            if (role == Role.HOME) {
                val here = nights.count { n -> some.any { Span(it.episode.from, it.episode.to).shared(Span(n.from, n.to)) > n.length / 2 } }
                val dates = some.map { names.zones.day(it.episode.from) }.distinct().size
                seen("home", Area.PLACES, if (nights.isEmpty()) "You were $by on ${days(dates.toLong())}, longer than anywhere else, so Aniki calls it home." else "You slept $by on ${nights(here)} out of ${Plain.few(nights.size)}, so Aniki calls it home.", "$called, ${Checks.span(some.sumOf { it.episode.length })} in all", Chronicle.USES.getValue(Kind.STAY), Page.place(site))
            } else {
                val dates = some.map { names.zones.day(it.episode.from) }.distinct().size
                seen("work", Area.PLACES, "You were $by on ${days(dates.toLong())}, mostly in working hours, so Aniki calls it work.", "$called, ${Checks.span(some.sumOf { it.episode.length })} in all", Chronicle.USES.getValue(Kind.STAY), Page.place(site))
            }
        }
        if (spots.isNotEmpty()) {
            val often = spots.entries.sortedByDescending { it.value.size }
            val others = often.filter { names.known[it.key] == null }
            seen("places", Area.PLACES, if (spots.size == 1) "You have been at one place so far." else "You have been at ${Plain.few(spots.size)} places so far.", others.take(3).joinToString(", ") { "${story.called(it.key, names)} ${Plain.times(it.value.size)}" }.ifEmpty { "None but those above" }, Chronicle.USES.getValue(Kind.STAY), Page.FIND)
        }
        made.right(Kind.TRIP).map { it.episode.length }.sorted().takeIf { it.isNotEmpty() }?.let { trips ->
            seen("trips", Area.PLACES, "You were on the way ${Plain.times(trips.size)}, usually for ${Checks.span(trips[trips.size / 2])}.", "The longest took ${Checks.span(trips.last())}", Chronicle.USES.getValue(Kind.TRIP), Page.kind(Kind.TRIP))
        }
        AtHome.of(LedgerBook(ledger, now), names.zones, made.right(Kind.SLEEP).map { it.episode }, now).guess()?.let {
            seen("athome", Area.PLACES, it.line, it.about, setOf("phone.network", "phone.cells", "phone.power"), Page.source("network"))
        }
        // Sleep
        if (nights.isNotEmpty()) {
            val long = nights.map { e -> (e.detail["asleep_min"] as? Number)?.toLong()?.times(MIN) ?: e.length }.sorted()
            val last = nights.maxBy { it.to }
            seen("nights", Area.SLEEP, if (nights.size == 1) "Aniki has seen one night of yours: ${Checks.span(long[0])}." else "Aniki has seen ${Plain.few(nights.size)} nights of yours, from ${Checks.span(long.first())} to ${Checks.span(long.last())} long.", "The last began at ${worked.value(names.zones.hour(last.from), "clock")} and ended at ${worked.value(names.zones.hour(last.to), "clock")}", Chronicle.USES.getValue(Kind.SLEEP), Page.kind(Kind.SLEEP))
        }
        // People
        val ties = made.known()
        ties.filter { it.tie == Tie.PERSON && it.often > 0 }.groupBy { story.called(Tie.PERSON, it.name, names) }.takeIf { it.isNotEmpty() }?.let { people ->
            val (name, some) = people.maxBy { (_, k) -> k.sumOf { it.days } * 1_000_000L + k.sumOf { it.often } }
            seen("person", Area.PEOPLE, "You had to do with $name more than with anybody else: on ${days(some.sumOf { it.days }.toLong())}.", "${Plain.count(people.size.toLong())} ${if (people.size == 1) "person" else "people"} so far, by calls and messages", setOf("phone.calls"), Page.tie(Tie.PERSON, some[0].name))
        }
        made.sum(Kind.CALL).takeIf { it.first > 0 }?.let { (times, long) -> seen("calls", Area.PEOPLE, "You were on calls ${Plain.times(times)}, ${Checks.span(long)} in all.", "As far as the phone's list goes back", Chronicle.USES.getValue(Kind.CALL), Page.kind(Kind.CALL)) }
        // The phone
        ties.filter { it.tie == Tie.APP && it.long > 0 }.groupBy { story.called(Tie.APP, it.name, names) }.takeIf { it.isNotEmpty() }?.let { apps ->
            val most = apps.entries.sortedByDescending { (_, k) -> k.sumOf { it.long } }
            seen("app", Area.PHONE, "You spent more time in ${most[0].key} than in any other app: ${Checks.span(most[0].value.sumOf { it.long })}.", "Then come ${Plain.some(most.drop(1).take(3).map { it.key }, 3)}".takeIf { most.size > 1 } ?: "The only one so far", Chronicle.USES.getValue(Kind.SESSION), Page.tie(Tie.APP, most[0].value[0].name))
        }
        fun usually(measure: String, part: Area, page: String, says: (String) -> String) {
            val m = register.measure(measure) ?: return
            val some = made.figures(measure).filter { it.valid && Mark.OPEN !in it.marks }
            if (some.isEmpty()) return
            val sorted = some.map { it.value!! }.sorted()
            val top = some.maxBy { it.value!! }
            seen(measure, part, says(worked.value(sorted[sorted.size / 2], m.unit)), if (some.size == 1) "One day so far" else "Most on ${story.date(top.day, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE)}: ${worked.value(top.value!!, m.unit)}. From ${days(some.size.toLong())}", some.mapNotNull { m.way(it.way) }.distinct().flatMap { it.reads }.toSet(), page)
        }
        usually("screen_hours", Area.PHONE, Page.measure("screen_hours")) { "On a typical day you were at the screen for $it." }
        usually("notifications", Area.PHONE, Page.measure("notifications")) { "On a typical day you got $it." }
        usually("steps", Area.BODY, Page.measure("steps")) { "On a typical day you walked $it." }
        usually("day_pulse", Area.BODY, Page.measure("day_pulse")) { "By day your pulse is usually $it." }
        usually("night_pulse", Area.BODY, Page.measure("night_pulse")) { "At night your pulse is usually $it." }
        made.sum(Kind.WORKOUT).takeIf { it.first > 0 }?.let { (times, long) -> seen("workouts", Area.BODY, "You worked out ${Plain.times(times)}, ${Checks.span(long)} in all.", "By your watch or a health app", setOf("health.exercise"), Page.kind(Kind.WORKOUT)) }
        // Habits
        ledger.read("phone.playing", now - MONTH, now, Int.MAX_VALUE).takeIf { it.isNotEmpty() }?.let { some ->
            val apps = some.mapNotNull { runCatching { Json.fields(Entry.text(it.entry.enc, it.entry.body)) }.getOrNull() }.filter { it["state"] == "playing" }
            val most = apps.groupingBy { app.labels.of("${it["app"]}") }.eachCount().maxByOrNull { it.value }
            if (most != null) seen("listening", Area.HABITS, "You listened on ${days(some.map { names.zones.day(it.entry.t0) }.distinct().size.toLong())}, mostly in ${most.key}.", "In the last 30 days", setOf("phone.playing"), Page.source("playing"))
        }
        val entered = ledger.names().filter { it.startsWith(Streams.GUNA) }
        if (story.side == Side.WITH && entered.isNotEmpty()) {
            val count = ledger.totals("phone").filter { it.stream in entered }.sumOf { it.records }
            if (count > 0) seen("guna", Area.HABITS, "You wrote down ${Plain.count(count)} ${if (count == 1L) "thing" else "things"} in Guna.", Plain.some(entered.mapNotNull { ledger.newest(it) }.sortedByDescending { it.entry.t0 }.map { Plain({ "" }).of(it.entry).title.substringBefore(':') }.distinct(), 3), entered.toSet(), Page.source("guna"))
        }
        if (names.marks.isNotEmpty()) seen("marks", Area.HABITS, "You marked ${if (names.marks.size == 1) "one moment" else "${Plain.few(names.marks.size)} moments"}.", app.marks.words(3).joinToString(", ").ifEmpty { "Without a word so far" }, setOf("said.mark"), Page.mark(names.marks.maxOf { it.at }))
        charges(names, now)?.let { (says, about) -> seen("charging", Area.HABITS, says, about, setOf("phone.power"), Page.source("battery")) }
        // In the first hours there are no days yet, and still there is something to say.
        if (days < 2) {
            val counted = ledger.totals("phone").filter { !it.stream.startsWith("recorder.") && !it.stream.startsWith(Streams.MADE) && it.stream != "phone.installed" }
            ledger.newest("phone.network")?.let { s -> seen("network", Area.PLACES, "Now you are ${Plain({ "" }).of(s.entry).title.replaceFirstChar(Char::lowercase)}.", "The names of networks help to tell your places apart", setOf("phone.network"), Page.entry(s.id)) }
            counted.sumOf { it.samples }.takeIf { it > 0 }?.let { seen("readings", Area.PHONE, "Aniki has noted ${Plain.count(it)} things so far.", "Of ${counted.size} kinds", setOf("phone."), Page.day(names.zones.day(now))) }
            ledger.names().filter { it == "phone.installed" }.firstOrNull()?.let { ledger.numbers(it).size }?.takeIf { it > 0 }?.let { seen("installed", Area.PHONE, "${Plain.count(it.toLong())} apps are on your phone.", "Those of Android itself among them", setOf("phone.installed"), Page.source("installed")) }
        }
        return out
    }

    /** When the phone goes on the charger, if most of the times lie together. */
    private fun charges(names: Story.Names, now: Long): Pair<String, String>? {
        val hours = ledger.read("phone.power", now - MONTH, now, Int.MAX_VALUE).filter { runCatching { Json.fields(Entry.text(it.entry.enc, it.entry.body)) }.getOrNull()?.get("charger") == true }.map { names.zones.hour(it.entry.t0) }
        if (hours.isEmpty()) return null
        val part = hours.groupingBy { if (it < 6) "at night" else if (it < 12) "in the morning" else if (it < 18) "in the afternoon" else "in the evening" }.eachCount().maxBy { it.value }
        return "You put the phone on the charger ${Plain.times(hours.size)}, ${if (part.value == hours.size) "" else "mostly "}${part.key}." to "In the last 30 days"
    }

    private fun percent(x: Double) = "${(x * 100).roundToInt()}%"
    private fun days(n: Long) = if (n == 1L) "one day" else if (n <= 12) "${Plain.few(n.toInt())} days" else "${Plain.count(n)} days"
    private fun nights(n: Int) = if (n == 1) "one night" else "${Plain.few(n)} nights"

    private companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
        const val MONTH = 30 * 24 * HOUR
    }
}
