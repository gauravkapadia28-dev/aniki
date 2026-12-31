package app.aniki.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aniki.engine.Method
import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.engine.Statement
import app.aniki.engine.View
import app.aniki.made.Verdict
import kotlin.math.abs
import kotlin.math.roundToInt

/** A statement in words. [about] is all that there is room for while it is closed, [facts] and [moved] are the rest, and [doubt] is the rival when it comes close, or when the sentence was called wrong. */
class Said(val method: String, val says: String, val about: String, val doubt: String?, val facts: List<Pair<String, String>>, val moved: Columns?)

/** A chapter with its statements, and with what else was worked out in it. */
class Chaptered(val title: String, val said: List<Said>, val also: List<Hit>)

/** What stands on the screen: how the statements have kept so far, all that is known by its chapters, and how many more statements could be made one day. */
class Portrait(val score: String, val scores: List<Pair<String, String>>, val chapters: List<Chaptered>, val waiting: Int, val agreed: String? = null) {
    companion object {
        /**
         * Puts the statements among the results [here] into words. [there] are those of the other version, if there is one.
         * [date] writes a date, [nameOf] says what a source is called, and [sentence] what came of a method that makes no statement.
         * [wrong] are those whose sentence the owner called wrong: with Guna, their rival is said at once, however likely it is (V9).
         */
        fun of(here: Map<String, Result>, there: Map<String, Result>?, side: Side, register: Register, date: (Long) -> String, nameOf: (String) -> String, verdicts: Collection<Verdict> = emptyList(), wrong: Set<String> = emptySet(), sentence: (Method, Result?) -> String? = { _, _ -> null }): Portrait {
            fun all(some: Map<String, Result>) = register.methods.filter { it.view != View.NONE }.mapNotNull { m -> some[m.id]?.let(Statement::of)?.let { m to it } }
            val own = all(here)
            val others = there?.let(::all)?.associate { (m, s) -> m.id to s }
            val missing = others.orEmpty().filterKeys { id -> own.none { it.first.id == id } }
            val said = own.map { (m, s) -> m to told(m, s, others?.let { beside(s, it[m.id], side) }, date, nameOf, here[m.id]?.let { if (m.compute in Results.PHASES) sentence(m, it) else null }, side == Side.WITH && m.id in wrong) } +
                missing.map { (id, s) -> register.method(id)!! to Said(id, "Nothing yet", "${side.other.title}: ${s.says}, ${percent(s.sure)} sure", null, emptyList(), null) }
            val statements = said.map { it.first.id }.toSet()
            val also = register.methods.filter { it.id !in statements }.mapNotNull { m ->
                val mine = sentence(m, here[m.id])
                val other = there?.let { sentence(m, it[m.id]) }
                val apart = if (there == null || mine == other) null else "${side.other.title}: ${other ?: "nothing yet"}"
                if (mine == null && other == null) null else m to Hit(Page.method(m.id), m.title, listOfNotNull(mine ?: "Nothing yet", apart).joinToString("\n"))
            }
            val kept = Statement.score(own.map { it.second })
            val times = kept.sumOf { it.times }
            val (right, wrong) = Verdict.counted(verdicts)
            val told = right + wrong
            return Portrait(
                if (times == 0) "No score yet. Each statement is about the next seven days, and is judged when they are over."
                else "So far ${number(kept.sumOf { it.right })} of $times were right. As sure as they were, it should have been about ${kept.sumOf { it.expected }.roundToInt()}." +
                    if (kept.any { it.right != Math.rint(it.right) }) " Where the days were split evenly it counts as half." else "",
                kept.map { (if (it.from >= 0.9) "90% sure or more" else if (it.from >= 0.7) "70 to 90% sure" else "Less than 70% sure") to "${number(it.right)} of ${it.times} right" },
                Register.CHAPTERS.mapNotNull { (chapter, title) -> Chaptered(title, said.filter { it.first.chapter == chapter }.map { it.second }, also.filter { it.first.chapter == chapter }.map { it.second }).takeIf { it.said.isNotEmpty() || it.also.isNotEmpty() } },
                register.methods.count { it.compute == "tendency" && here[it.id]?.standing != Standing.RUNS && it.id !in missing },
                if (side == Side.WITH && told > 0) "You called $right of $told ${if (told == 1) "sentence" else "sentences"} right." else null,
            )
        }

        private fun told(method: Method, s: Statement, beside: String?, date: (Long) -> String, nameOf: (String) -> String, phases: String?, wrong: Boolean): Said {
            val before = s.kept.lastOrNull()
            val sure = "${percent(s.sure)} sure" + if (s.sure < CLOSE) ", so it may well be the other way" else ""
            return Said(
                method.id, if (phases != null) "${method.title}: ${phases.replaceFirstChar { it.lowercase() }.removeSuffix(".")}" else s.says,
                listOfNotNull(sure, "from ${days(s.days)}", before?.let { "right ${number(s.right)} of ${times(s.kept.size)}" }).joinToString(", ") + beside?.let { "\n$it" }.orEmpty(),
                s.rival?.takeIf { wrong || s.rivalSure >= 0.5 }?.let { "But maybe: $it" },
                listOfNotNull(
                    before?.let { "How that moved" to "${percent(it.sure)} on ${date(it.day)}, ${percent(s.sure)} now" },
                    "What it expects" to (if (method.view == View.NONE) Results.expects(method) else if ("yes" !in method.with) method.expects else (method.with["next"]?.let { "Most of the $it in the next seven days" } ?: "Most of the next seven days") + " will be like that") +
                        s.tomorrow?.let { "${if ("yes" in method.with) "." else ""} ${s.next?.let(date)?.replaceFirstChar(Char::uppercase) ?: "Tomorrow"}: ${percent(it)} likely to be like that" }.orEmpty(),
                    "What it rests on" to days(s.days) + s.of?.let { ", $it" }.orEmpty() + if (s.rests < 0.995) ". Aniki is ${percent(s.rests)} sure of what happened on them" else "",
                    before?.let { "In the seven days after ${date(it.day)}" to "${number(it.held)} of ${it.came} were like that" },
                    s.rival?.let { "What else it could be" to "$it. ${percent(s.rivalSure)} likely" },
                    "What would change it" to (s.change?.let { if (it == 1) "1 day that goes the other way" else "$it days in a row that go the other way" } ?: "Only a long time of other days"),
                ) + s.without.map { w ->
                    "Without ${nameOf(w.source)}" to when {
                        w.sure == null -> "Aniki couldn't tell"
                        w.sure!! < 0.5 -> "It would say the opposite, ${percent(1 - w.sure!!)} sure"
                        percent(w.sure!!) == percent(w.whole) -> "It would be as sure"
                        else -> "It would be ${percent(w.sure!!)} sure after the same days, not ${percent(w.whole)}"
                    } + if (w.scored > 0) ", and right ${number(w.right)} of ${times(w.scored)}" else ""
                },
                if (s.kept.size < 2) null else (s.kept.map { it.sure } + s.sure).takeLast(WEEKS).let { all ->
                    Columns("How sure it was", all, listOf(0 to date(s.kept.takeLast(WEEKS - 1).first().day), all.size - 1 to "Now").filter { (i, _) -> i == 0 || all.size > 3 }, "Week by week, from ${percent(all.min())} to ${percent(all.max())}")
                },
            )
        }

        /** What the other version makes of it, if that is something else (V6). */
        private fun beside(here: Statement, there: Statement?, side: Side): String? = when {
            there == null -> "${side.other.title}: nothing yet"
            there.says != here.says -> "${side.other.title}: ${there.says}, ${percent(there.sure)} sure"
            abs(there.sure - here.sure) >= 0.05 -> "${side.other.title}: ${percent(there.sure)} sure"
            else -> null
        }

        /** Below this it is hardly better than a guess. */
        private const val CLOSE = 0.6

        /** So many columns stand beside each other on a phone. */
        private const val WEEKS = 26

        private fun days(n: Int) = if (n == 1) "1 day" else "$n days"
        private fun times(n: Int) = if (n == 1) "1 time" else "$n times"
        private fun percent(x: Double) = "${(x * 100).roundToInt()}%"

        /** Where the days were split evenly a statement was half right. */
        private fun number(x: Double) = if (x == Math.rint(x)) "${x.toInt()}" else "%.1f".format(x)
    }
}

/** Everything that Aniki understands so far (S6), and never an empty page: what it has seen, what it thinks, and what it can't tell yet. */
@Composable
fun PortraitScreen(model: MainModel, actions: Actions, inset: PaddingValues) {
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { if (model.story.refresh()) turn++ }
    // The page keeps standing while it is asked again.
    val all by produceState<Understood?>(null, turn) { value = model.understood() }
    PortraitPage(all, actions, inset, { one, word -> model.verdict(one, word) { turn++ } }) { AskLine(actions, "long") }
}

@Composable
internal fun PortraitPage(all: Understood?, actions: Actions, inset: PaddingValues, judge: (Learned, String?) -> Unit = { _, _ -> }, ask: @Composable () -> Unit = {}) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var whole by rememberSaveable { mutableStateOf("") }
    ListPage(inset) {
        item { Heading("What Aniki understands so far", all?.about ?: "Reading…") }
        if (all == null) return@ListPage
        fun toggle(id: String) = { open = if (open == id) null else id }
        if (all.news.isNotEmpty()) {
            item { Title("New since you last looked") }
            items(all.news.take(NEW), key = { "new ${it.one.id}" }) { news ->
                val key = "new ${news.one.id}"
                LearnedLine(news.one, news.before, open == key, actions, judge, toggle(key))
            }
            if (all.news.size > NEW) item { Quiet("And ${all.news.size - NEW} more, below.", Modifier.padding(horizontal = EDGE, vertical = 4.dp)) }
        }
        item { ask() }
        for (story in all.areas) {
            val name = story.area.name
            item(key = name) { Title(story.area.title) }
            val best = Ground.entries.flatMap { g -> story.some.filter { it.ground == g }.take(if (g == Ground.OPEN) 1 else BEST) }
            val shown = if (name in whole.split(' ')) story.some else best
            items(shown, key = { it.id }) { LearnedLine(it, null, open == it.id, actions, judge, toggle(it.id)) }
            if (story.some.size > best.size) item(key = "all $name") {
                TextButton(onClick = { whole = if (name in whole.split(' ')) whole.split(' ').minus(name).joinToString(" ") else "$whole $name" }, Modifier.padding(horizontal = 8.dp)) {
                    Text(if (shown.size > best.size) "Show less" else "${story.area.title}: show all ${story.some.size}")
                }
            }
        }
        if (all.nothing.isNotEmpty()) {
            item { Title("Looked, and found nothing") }
            items(all.nothing, key = { "nothing ${it.id}" }) { LearnedLine(it, null, open == it.id, actions, judge, toggle(it.id)) }
        }
        if (all.open.isNotEmpty()) {
            item { Title("Can't tell yet") }
            items(all.open, key = { "open ${it.id}" }) { LearnedLine(it, null, open == it.id, actions, judge, toggle(it.id)) }
        }
        if (all.score != null || all.agreed != null) {
            item { Title("How often Aniki was right") }
            all.score?.let { item { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) } }
            all.agreed?.let { item { Quiet(it, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) } }
            if (all.scores.size > 1) item { Facts(all.scores, null) {} }
        }
        if (all.left.isNotEmpty()) item { Title("Not looked into, because you asked") }
        items(all.left, key = { "left ${it.id}" }) { one ->
            Line(one.says, "") { TextButton(onClick = { judge(one, null) }) { Text("Look into it again") } }
        }
        item { Title("More") }
        item { HitLine(Hit(Page.VERSIONS, "With and without your entries", "Everything is worked out twice. Here both stand side by side."), actions) }
        item { HitLine(Hit(Page.METHODS, "How it is worked out", "Every method, and what it still waits for"), actions) }
    }
}

/** One sentence. What was seen stands as it is, what Aniki thinks stands on a card of its own colour, and what it can't tell yet is pale. */
@Composable
private fun LearnedLine(one: Learned, before: String?, open: Boolean, actions: Actions, judge: (Learned, String?) -> Unit, toggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val inside: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Show less" else "Show what is behind it", onClick = toggle).padding(horizontal = if (one.ground == Ground.THINKS) 14.dp else EDGE, vertical = if (one.ground == Ground.THINKS) 12.dp else 7.dp)) {
            if (one.ground != Ground.SEEN) Text(one.ground.title, style = MaterialTheme.typography.labelMedium, color = if (one.ground == Ground.THINKS) scheme.primary else scheme.onSurfaceVariant)
            Text(one.says, style = if (one.ground == Ground.OPEN) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, color = if (one.ground == Ground.OPEN) scheme.onSurfaceVariant else scheme.onSurface)
            before?.let { Quiet("Aniki changed its mind. Before, it was: $it.", Modifier.padding(top = 2.dp)) }
            if (one.about.isNotEmpty()) Quiet(one.about, Modifier.padding(top = 2.dp))
            one.said?.doubt?.let { Quiet(it, Modifier.padding(top = 2.dp)) }
            when (one.verdict) {
                Verdict.RIGHT -> Quiet("You said that's right.", Modifier.padding(top = 2.dp))
                Verdict.WRONG -> Quiet("You said that's wrong.", Modifier.padding(top = 2.dp))
            }
        }
        if (open) Behind(one, actions, judge)
    }
    if (one.ground == Ground.THINKS) Card(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 5.dp)) { inside() } else Column(Modifier.fillMaxWidth()) { inside() }
}

/** What is behind a sentence, and where its owner can say what they think of it. Nobody has to. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Behind(one: Learned, actions: Actions, judge: (Learned, String?) -> Unit) = Column(Modifier.padding(bottom = 8.dp)) {
    one.said?.moved?.let { ColumnsOf(it) }
    Facts(listOfNotNull(one.by?.let { "How it knows" to it }) + one.said?.facts.orEmpty(), null) {}
    FlowRow(Modifier.padding(horizontal = 8.dp)) {
        if (one.ground != Ground.OPEN) for ((word, name) in listOf(Verdict.RIGHT to "That's right", Verdict.WRONG to "That's wrong")) {
            FilterChip(selected = one.verdict == word, onClick = { judge(one, if (one.verdict == word) null else word) }, label = { Text(name) }, modifier = Modifier.padding(horizontal = 4.dp))
        }
        TextButton(onClick = { judge(one, Verdict.LEAVE) }) { Text("Don't look into this") }
        one.page?.let { page -> TextButton(onClick = { actions.open(page) }) { Text("What is behind it") } }
    }
}

/** So many of a kind stand in front in each part, and so many news. */
private const val BEST = 2
private const val NEW = 6
