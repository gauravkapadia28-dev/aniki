package app.aniki.ui

import android.text.format.DateUtils
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.aniki.Aniki
import app.aniki.core.Checks
import app.aniki.engine.Answer
import app.aniki.engine.Bound
import app.aniki.engine.Difference
import app.aniki.engine.Figure
import app.aniki.engine.Kind
import app.aniki.engine.Mark
import app.aniki.engine.Measure
import app.aniki.engine.Named
import app.aniki.engine.Once
import app.aniki.engine.Questions
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Stretch
import app.aniki.engine.Tie
import app.aniki.engine.find.Bell
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.LAGS
import app.aniki.engine.find.LEAST
import app.aniki.engine.find.PAIRS
import app.aniki.engine.find.SCALED
import app.aniki.engine.find.SHARE
import app.aniki.engine.find.Stand
import app.aniki.engine.find.Table
import app.aniki.engine.find.pairs
import app.aniki.engine.find.together
import app.aniki.made.Verdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToLong

/** What the questions are about that a screen offers. */
class Offer(val questions: List<String>) {
    companion object {
        /** For any screen without a day of its own. */
        val ANY = Offer(
            listOf(
                "How long was I on my phone today?", "When did I last call somebody?", "How long did I sleep last week?", "How many steps did I walk today?", "When do I usually wake up?", "When was I last at work?",
                "How long am I on my phone?", "How many steps do I walk?", "When did I last work out?",
            ),
        )

        /** What only many days can tell. */
        val LONG = Offer(listOf("How do weekends differ from weekdays?", "What goes with my sleep?", "When do I usually wake up?", "How often did I sleep less than 7 hours?", "How long am I on my phone?") + ANY.questions)

        fun day(number: Long, today: Long = LocalDate.now().toEpochDay()): Offer {
            val date = LocalDate.ofEpochDay(number)
            val on = when (number) {
                today -> "today"
                today - 1 -> "yesterday"
                else -> "on ${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}${if (date.year == LocalDate.now().year) "" else " ${date.year}"}"
            }
            return Offer(listOf("How long did I sleep $on?", "How long was I on my phone $on?", "When did I wake up $on?", "How many steps did I walk $on?") + ANY.questions)
        }
    }
}

/**
 * Where a question can be typed (S7), with the answer below it. What is asked is stored nowhere, but for what the owner wants tested. Some of the questions of
 * an [offer] stand below it, and only such that can be answered already.
 */
@Composable
fun AskBar(model: MainModel, actions: Actions, offer: Offer = Offer.ANY) = Column(Modifier.fillMaxWidth()) {
    var words by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val ask = {
        asked = words.trim()
        focus.clearFocus()
    }
    OutlinedTextField(
        words,
        {
            words = it
            // An empty field has no answer below it.
            if (it.isBlank()) asked = ""
        },
        label = { Text("Ask a question") }, placeholder = { Text("How long did I sleep last week?") }, singleLine = true,
        trailingIcon = { TextButton(onClick = ask, enabled = words.isNotBlank()) { Text("Ask") } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { ask() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = EDGE).padding(bottom = 6.dp),
    )
    val ready = fresh("offer" to offer.questions, 10 * 60_000) { Asker(model.getApplication(), model.story, model.worked(Side.WITH)).ready(offer.questions) }
    if (asked.isEmpty()) {
        if (!ready.isNullOrEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (one in ready) SuggestionChip(onClick = {
                words = one
                ask()
            }, label = { Text(one) })
        }
        return@Column
    }
    val both = besides(asked, model) { Asker(model.getApplication(), model.story(it), model.worked(it)).ask(asked) }
    val reply = both?.here
    if (reply == null) Quiet("Looking…", Modifier.padding(horizontal = EDGE)) else {
        // Two of one family go together anyway.
        val look = reply.look?.takeIf { Register.own.measure(it.x)?.family != Register.own.measure(it.y)?.family }
        ReplyOf(asked, reply, look?.let { { model.test(it) } }, both.there?.takeIf { it.title != reply.title || it.about != reply.about }?.let { "${Side.ALONE.title}: ${it.title}\n${it.about}" }, reply.rests.besideHits(both.there?.rests), actions)
        if (both.apart && both.there == null) Apart(Page.VERSIONS, actions)
    }
}

/** A line that leads to the question (S14). The example is one that can be asked about what this screen is about. */
@Composable
fun AskLine(actions: Actions, about: String = "") {
    val example = when {
        about == "long" -> "How do weekends differ from weekdays?"
        about.startsWith("day:") -> Offer.day(about.substringAfter(':').toLong()).questions.first()
        else -> "How long did I sleep last week?"
    }
    val page = if (LocalBoth.current) Page.both(Page.ask(about)) else Page.ask(about)
    Into("Ask a question", example) { actions.open(page) }
}

/** Where a question is typed, about nothing in particular, about a long time, or about one day. */
@Composable
fun AskPage(about: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    val offer = when {
        about == "long" -> Offer.LONG
        about.startsWith("day:") -> Offer.day(about.substringAfter(':').toLong())
        else -> Offer.ANY
    }
    ListPage(inset) {
        item { Heading("Ask a question", "What you ask is stored nowhere, unless you have it tested.") }
        item { AskBar(model, actions, offer) }
    }
}

@Composable
private fun ReplyOf(asked: String, reply: Reply, test: (() -> Unit)?, other: String?, rests: List<Hits>, actions: Actions) {
    Column(Modifier.padding(horizontal = EDGE, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(reply.title, style = MaterialTheme.typography.headlineSmall)
        Quiet(reply.about, Modifier.padding(top = 4.dp))
        if (other != null) Quiet(other, Modifier.padding(top = 8.dp))
    }
    if (test != null) {
        var saved by rememberSaveable(asked) { mutableStateOf(false) }
        if (saved) Quiet("Saved. Only days from now on count.", Modifier.padding(horizontal = EDGE, vertical = 12.dp)) else TextButton(onClick = {
            saved = true
            test()
        }, Modifier.padding(horizontal = 8.dp)) { Text("Test this on the days to come") }
    }
    for (hits in rests) {
        var all by remember(asked, hits.title) { mutableStateOf(false) }
        Title(hits.title)
        for (hit in hits.some.take(if (all) MANY else FEW)) HitLine(hit, actions)
        if (!all && hits.some.size > FEW) TextButton(onClick = { all = true }, Modifier.padding(horizontal = 8.dp)) { Text("Show ${if (hits.some.size > MANY) "the first $MANY" else "all ${hits.some.size}"}") }
    }
}

private const val FEW = 4
private const val MANY = 60

/** An answer in words, and what it rests on. */
class Reply(
    val title: String, val about: String, val rests: List<Hits> = emptyList(), /** Whether that is an answer, and not a word on why there is none. */ val well: Boolean = true,
    /** What seems to go together in the days that are already there, where nothing had asked about it before. */ val look: Look? = null,
)

/** That [y] is higher (a [sign] of 1) or lower (-1) when [x] was high [lag] days before. */
data class Look(val x: String, val y: String, val lag: Int, val sign: Int)

/** Asks one version, and puts into words what comes back. */
class Asker(private val app: Aniki, private val story: Story, private val worked: Worked, private val register: Register = Register.own.on(story.side)) {
    private val made get() = app.made.of(story.side)

    /** The first few of some [questions] that there is an answer to. */
    suspend fun ready(questions: List<String>, many: Int = 3): List<String> = questions.distinct().asFlow().filter { runCatching { ask(it).well }.getOrDefault(false) }.take(many).toList()

    suspend fun ask(question: String): Reply = withContext(Dispatchers.IO) {
        if (made.dates() == null) return@withContext Reply("Nothing to answer from yet", "Aniki first has to work out the days that it has recorded. That happens by itself.", well = false)
        when (val a = Questions(register, worked.known, ::named).ask(question)) {
            is Answer.Unknown -> Reply("Aniki doesn't understand that", (if (a.words.isEmpty()) "" else "It can't make anything of ${a.words.distinct().joinToString(", ") { "\"$it\"" }}. ") + EXAMPLES, well = false)
            is Answer.Which -> Reply("Which one?", "Several are called that. Ask again with the whole name, or open one.", listOf(Hits("Called that", a.some.map { Hit(it.page, it.name, KINDS.getValue(it.tie)) })))
            is Answer.Much -> much(a)
            is Answer.Times -> times(a)
            is Answer.Days -> days(a)
            is Answer.Differ -> differ(a)
            is Answer.Goes -> goes(a.measure)
            is Answer.Two -> two(a.one, a.other)
        }
    }

    /** Everybody and everything with a name, those that came up most first. */
    private fun named(): List<Named> {
        val names = story.names()
        val ties = made.known().filter { it.often > 0 || it.long > 0 }.groupBy { it.tie to story.called(it.tie, it.name, names) }.entries.sortedByDescending { (_, some) -> some.sumOf { it.days } }.map { (key, some) ->
            val (tie, name) = key
            val same = (some.map { it.name } + if (tie == Tie.PERSON) names.same(name) else emptyList()).distinct()
            Named(tie, name, Page.tie(tie, some[0].name)) { talks ->
                // A day with somebody can hold calls and messages, so calls are looked up one by one.
                if (talks) made.right(Kind.CALL).map { it.episode }.filter { e -> e.what?.let { it in same || names.directory.name(it) == name } == true }.map { Once(names.zones.day(it.from), it.from, it.to, episode = it) }
                else made.touches(tie, same).filter { it.long > 0 || it.often > 0 }.map { Once(it.day, it.from, it.to, it.often, it.long) }
            }
        }
        val places = story.places(names).sortedByDescending { it.stays }.map { p ->
            Named(null, p.title, Page.place(p.site)) {
                val stays = made.right(Kind.STAY).filter { k -> k.episode.what?.let { names.sites[k.chapter to it.toInt()] } == p.site }.map { it.episode }
                Questions.joined(stays).map { Once(names.zones.day(it.from), it.from, it.to, episode = it) }
            }
        }
        return ties + places
    }

    // In words

    private fun much(a: Answer.Much): Reply {
        val m = a.measure
        val middle = a.middle ?: return lacking(m, a.over, a.used, a.missing, a.closed)
        if (a.used.size == 1) return Reply(worked.value(middle, m.unit), "${m.title}, ${date(a.used[0].day)}" + if (Mark.OPEN in a.used[0].marks) ". The day isn't over." else "", listOf(rests(m, a.used)))
        return Reply(
            worked.value(middle, m.unit),
            "${m.title}: the middle of ${a.used.size} days, ${over(a.over)}. The lowest was ${worked.value(a.low!!, m.unit)}, the highest ${worked.value(a.high!!, m.unit)}." + (a.total?.let { " Those days together: ${if (m.unit == "hours") span((it * HOUR).roundToLong()) else worked.value(it, m.unit)}." } ?: ""),
            listOf(rests(m, a.used.reversed())),
        )
    }

    private fun lacking(m: Measure, over: Stretch, used: List<Figure>, missing: Int, closed: Boolean): Reply {
        val rests = listOf(if (used.isEmpty()) Hits("What it would rest on", listOf(Hit(Page.measure(m.id), m.title, "Where this number comes from"))) else rests(m, used.reversed()))
        if (over.single) return Reply("That day is blank", "${m.title}, ${date(over.from)}: nothing saw enough of it.", rests, false)
        val has = if (used.isEmpty()) "no day that can be used" else "only ${days(used.size)} that can be used"
        return if (closed) Reply("Too few days", "${m.title}, ${over(over)}: there ${if (used.size == 1) "is" else "are"} $has, and it takes ${Questions.LEAST}.", rests, false)
        else Reply("It needs ${missing} more ${if (missing == 1) "day" else "days"}", "${m.title}, ${over(over)}: so far there ${if (used.size == 1) "is" else "are"} $has.", rests, false)
    }

    private fun rests(m: Measure, some: List<Figure>) = Hits("What it rests on", some.map { Hit(Page.figure(m.id, it.day), date(it.day), worked.value(it, m)) } + Hit(Page.measure(m.id), m.title, "Where this number comes from"))

    private fun times(a: Answer.Times): Reply {
        val name = a.theme.run {
            when {
                named == null -> title
                talks -> "Calls with $title"
                named!!.tie == Tie.PERSON -> "Calls and messages with $title"
                named!!.tie == Tie.GROUP -> "Messages in $title"
                else -> title
            }
        }
        val more = a.theme.named?.let { listOf(Hit(it.page, it.name, "All about it")) }.orEmpty()
        if (a.times.isEmpty()) return Reply("None that Aniki knows of", "$name, ${over(a.over)}." + if (a.ever) " There were some at other times." else " Nothing of that kind has been recorded so far.", if (more.isEmpty()) emptyList() else listOf(Hits("What it rests on", more)), false)
        val rests = listOf(Hits("What it rests on", a.times.map { t -> Hit(t.episode?.let(Page::episode) ?: Page.day(t.day), moment(t), held(t)) } + more))
        if (a.last) return a.times[0].let { t -> Reply(moment(t), "$name: the last that Aniki knows of, ${ago(t.day)}. ${if (t.episode == null) held(t) else "It took ${Checks.span(t.long)}"}.", rests) }
        val often = a.times.sumOf { it.often }
        val long = a.times.map { it.long }.filter { it > 0 }.sorted()
        return Reply(
            (if (often > 0) "${count(often)} on " else "") + days(a.times.map { it.day }.distinct().size),
            "$name, ${over(a.over)}, as far as Aniki knows." + if (long.isEmpty()) "" else " ${span(long.sum())} in all, usually ${Checks.span(long[long.size / 2])}${if (a.times[0].episode != null) "" else " a day"}.",
            rests,
        )
    }

    /** Of a day with somebody only the date is told, because it has more than one beginning. */
    private fun moment(t: Once) = date(t.day) + if (t.episode == null) "" else ", ${time(t.from)}"

    private fun held(t: Once): String = listOfNotNull(if (t.episode == null && t.often > 0) count(t.often) else null, if (t.long > 0) Checks.span(t.long) else null).joinToString(", ").replaceFirstChar { it.uppercase() }

    private fun days(a: Answer.Days): Reply {
        val m = a.measure
        val what = "${m.title} ${limit(a.bound, m.unit)}"
        if (a.missing > 0) return lacking(m, a.over, a.among, a.missing, a.closed)
        val rests = listOf(rests(m, a.days))
        if (a.last) return a.days.firstOrNull()?.let { f -> Reply(date(f.day), "$what: the last such day that Aniki knows of, ${ago(f.day)}. It was ${worked.value(f, m)}.", rests) }
            ?: Reply("None that Aniki knows of", "$what, among ${days(a.among.size)}, ${over(a.over)}.", rests)
        return Reply("${a.days.size} of ${days(a.among.size)}", "$what, ${over(a.over)}. Days that were not recorded well enough aren't counted.", rests)
    }

    private fun limit(b: Bound, unit: String) = "${if (unit == "clock") (if (b.below) "before" else "after") else if (b.below) "under" else "over"} ${worked.value(b.value, unit)}"

    private fun differ(a: Answer.Differ): Reply {
        val clear = a.all.filter { it.clear }
        val others = a.all.filter { !it.clear && it.missing == 0 }
        val few = a.all.filter { it.missing > 0 }
        fun line(d: Difference) = Hit(Page.measure(d.measure.id), d.measure.title, "${worked.value(d.middle!!, d.measure.unit)} against ${worked.value(d.against!!, d.measure.unit)} (${d.one.size} and ${d.other.size} days)")
        // Two days never become five.
        val open = maxOf(a.one.to, a.other.to) >= (made.dates()?.last ?: 0) && listOf(a.one, a.other).all { s -> (s.from..s.to).count(s::holds) >= Questions.LEAST }
        return Reply(
            when {
                clear.isNotEmpty() -> "${if (clear.size == 1) "1 thing differs" else "${clear.size} things differ"} clearly"
                others.isNotEmpty() -> "Nothing differs clearly"
                else -> "Too few days to compare"
            },
            "${over(a.one).replaceFirstChar { it.uppercase() }}, against ${over(a.other)}. These are the values in the middle, only from days that were recorded alike.",
            listOf(
                Hits("What differs", clear.map(::line)), Hits("What may be chance", others.map(::line)),
                Hits("Too few days", few.map { d ->
                    Hit(Page.measure(d.measure.id), d.measure.title, "${d.one.size} and ${d.other.size} days recorded alike. It takes ${Questions.LEAST} on each side" + if (open) ", so ${days(d.missing)} more" else "")
                }),
            ).filter { it.some.isNotEmpty() },
            clear.isNotEmpty() || others.isNotEmpty(),
        )
    }

    // What goes with what

    private val sentences by lazy { LinkWords(register, { story.date(it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL) }) { x, unit -> worked.value(x, unit) } }

    /** What the tab about findings may show, without anything that is held back or was set aside. */
    private fun findings() = FindingsStory.of(made.found(), null, emptyList(), Verdict.left(app.ledger), register.measures.associate { it.id to it.family })

    private fun line(link: FoundLink, about: String) = Hit(Page.finding(link.id), sentences.sentence(link.x, link.y, link.lag, link.sign), about)
    private fun source(m: Measure) = Hit(Page.measure(m.id), m.title, "Where this number comes from")

    private fun goes(m: Measure): Reply {
        val all = findings()
        fun about(link: FoundLink) = link.x == m.id || link.y == m.id
        val standing = all.links.filter { it.state == Stand.STANDS && about(it) }.sortedByDescending { it.sure }
        val trial = all.trial.filter(::about)
        return Reply(
            when (standing.size) {
                0 -> "Nothing stands yet"
                1 -> "1 finding stands"
                else -> "${standing.size} findings stand"
            },
            "${m.title}. " + when {
                all.found == null -> "Aniki hasn't looked for what goes with it yet. That happens while the phone is on the charger."
                standing.isEmpty() && trial.isEmpty() -> "Nothing that goes with it has reached 10% so far."
                else -> LinkWords.NOT_WHY
            },
            listOf(
                Hits("Standing", standing.map { line(it, sentences.sure(it)) }), Hits("On trial", trial.map { line(it, sentences.soFar(it, all.found?.asked ?: 0)) }),
                Hits("What it rests on", listOf(source(m))),
            ).filter { it.some.isNotEmpty() },
            standing.isNotEmpty() || trial.isNotEmpty(),
        )
    }

    private fun two(one: Measure, other: Measure): Reply {
        val all = findings()
        val some = all.links.filter { it.x == one.id && it.y == other.id || it.x == other.id && it.y == one.id }.sortedWith(compareBy({ STATES.indexOf(it.state) }, { -it.sure }))
        // What is held back, or was set aside, is being asked about already.
        val link = some.firstOrNull() ?: return look(one, other, all.found?.links.orEmpty().none { setOf(it.x, it.y) == setOf(one.id, other.id) })
        fun state(it: FoundLink) = when (it.state) {
            Stand.STANDS -> "Standing, ${sentences.sure(it)}"
            Stand.TRIAL -> "On trial, ${sentences.soFar(it, all.found?.asked ?: 0)}"
            Stand.FADED -> "Faded, ${sentences.sure(it)}"
        }
        return Reply(
            sentences.sentence(link.x, link.y, link.lag, link.sign), "${state(link)}. It rests on ${days(link.days)}. ${kin(one, other, link.lag)}${LinkWords.NOT_WHY}",
            listOf(Hits("What Aniki asks about the two", some.map { line(it, state(it)) }), Hits("What it rests on", listOf(source(one), source(other)))),
        )
    }

    /** Works out on the spot whether two measures go together. That is seven looks, so chance gets seven tries. What came of it is only kept to be tested when it is [new]. */
    private fun look(one: Measure, other: Measure, new: Boolean): Reply {
        val rests = listOf(Hits("What it rests on", listOf(source(one), source(other))))
        val columns = Table.of(worked.known, register.measures)?.finished().orEmpty()
        val a = columns[one.id]
        val b = columns[other.id]
        val common = if (a != null && b != null) pairs(a, b, 0).size else 0
        if (a == null || b == null || common < PAIRS) {
            val known = figures(one).intersect(figures(other)).size
            // Before a day can be compared, some have to show what is usual.
            val more = maxOf(1, PAIRS - if (a != null && b != null) common else known - LEAST - SCALED)
            return Reply("That takes ${if (more == 1) "1 more day" else "$more more days"} with both", "${one.title}, and ${other.title}: so far there ${if (known == 1) "is" else "are"} ${if (known == 0) "no days" else days(known)} on which Aniki knows both.", rests, false)
        }
        // At lag 0 there is no first and second.
        val (first, second) = listOf(one.id, other.id).sorted()
        val tries = listOf(Triple(first, second, 0)) + (1..LAGS).flatMap { listOf(Triple(one.id, other.id, it), Triple(other.id, one.id, it)) }
        val best = tries.mapNotNull { (x, y, lag) -> together(columns.getValue(x), columns.getValue(y), lag)?.let { Look(x, y, lag, if (it.r > 0) 1 else -1) to it } }.minByOrNull { (_, size) -> Bell.chance(size.r, size.days) }
        if (best == null || Bell.chance(best.second.r, best.second.days) * tries.size >= SHARE) return Reply("No link can be seen between them so far", "${one.title}, and ${other.title}, on ${days(common)}. $LITTLE", rests, false)
        val (look, size) = best
        return Reply("It looks as if they go together", "${sentences.sentence(look.x, look.y, look.lag, look.sign)} On ${days(size.days)}. ${kin(one, other, look.lag)}$LITTLE", rests, look = look.takeIf { new })
    }

    /** The days that are over and have a figure that counts. */
    private fun figures(m: Measure): Set<Long> = worked.known.run { figures(m.id).filter { it.valid && it.day < days.last().number }.map { it.day }.toSet() }

    private fun kin(one: Measure, other: Measure, lag: Int) = if (lag == 0 && one.family == other.family) "Both rest partly on the same readings, so they go together anyway. " else ""

    private fun over(s: Stretch): String {
        // Nothing is known of the time before the first day.
        val dates = if (s.single) date(s.from) else story.dates(maxOf(s.from, minOf(s.to, made.dates()?.first ?: s.from)), s.to)
        return s.on?.let { on -> "${if (on == WEEKEND) "weekends" else if (on == DayOfWeek.entries.toSet() - WEEKEND) "weekdays" else on.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }} from $dates" } ?: dates
    }

    private fun ago(day: Long): String = when (val n = LocalDate.now().toEpochDay() - day) {
        0L -> "today"
        1L -> "yesterday"
        else -> "${String.format("%,d", n)} days ago"
    }

    private fun span(ms: Long) = if (ms < 2 * 24 * HOUR) Checks.span(ms) else "${String.format("%,d", (ms / HOUR.toDouble()).roundToLong())} h"
    private fun date(day: Long) = story.date(day, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE)
    private val zones by lazy { made.zones() }
    private fun time(t: Long) = worked.value(zones.hour(t), "clock")
    private fun days(n: Int) = if (n == 1) "1 day" else "${String.format("%,d", n)} days"
    private fun count(n: Int) = if (n == 1) "once" else if (n == 2) "twice" else "${String.format("%,d", n)} times"

    private companion object {
        const val HOUR = 3_600_000L
        val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        const val EXAMPLES = "It can tell when something was, how much or how often, how days differ, and what goes with what. For example: When did I last work out? How often did I sleep less than 6 hours last month? How do weekends differ from weekdays? What goes with my sleep?"
        const val LITTLE = "This was looked up in days that are already there, so it proves little."
        val STATES = listOf(Stand.STANDS, Stand.TRIAL, Stand.FADED)
        val KINDS = mapOf(null to "A place", Tie.PERSON to "A person", Tie.GROUP to "A group", Tie.APP to "An app", Tie.DEVICE to "A device")
    }
}
