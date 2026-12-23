package app.aniki.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import app.aniki.engine.Statements
import kotlin.math.abs
import kotlin.math.roundToInt

/** A statement in words. [about] is all that there is room for while it is closed, [facts] and [moved] are the rest, and [doubt] is the rival when it comes close. */
class Said(val method: String, val says: String, val about: String, val doubt: String?, val facts: List<Pair<String, String>>, val moved: Columns?)

/** What stands on the screen: how the statements have kept so far, the statements by their chapters, and how many more could be made one day. */
class Portrait(val score: String, val scores: List<Pair<String, String>>, val chapters: List<Pair<String, List<Said>>>, val waiting: Int) {
    companion object {
        /**
         * Puts the statements among the results [here] into words. [there] are those of the other version, if there is one.
         * [date] writes a date, and [nameOf] says what a source is called.
         */
        fun of(here: Map<String, Result>, there: Map<String, Result>?, side: Side, register: Register, date: (Long) -> String, nameOf: (String) -> String): Portrait {
            fun all(some: Map<String, Result>) = register.methods.mapNotNull { m -> some[m.id]?.let(Statement::of)?.let { m to it } }
            val own = all(here)
            val others = there?.let(::all)?.associate { (m, s) -> m.id to s }
            val missing = others.orEmpty().filterKeys { id -> own.none { it.first.id == id } }
            val said = own.map { (m, s) -> m to told(m, s, others?.let { beside(s, it[m.id], side) }, date, nameOf) } +
                missing.map { (id, s) -> register.method(id)!! to Said(id, "Nothing yet", "${side.other.title}: ${s.says}, ${percent(s.sure)} sure", null, emptyList(), null) }
            val kept = Statement.score(own.map { it.second })
            val times = kept.sumOf { it.times }
            return Portrait(
                if (times == 0) "No score yet. Each statement is about the next ${Statements.AHEAD} days, and is judged when they are over."
                else "So far ${number(kept.sumOf { it.right })} of $times were right. As sure as they were, it should have been about ${kept.sumOf { it.expected }.roundToInt()}." +
                    if (kept.any { it.right != Math.rint(it.right) }) " Where the days were split evenly it counts as half." else "",
                kept.map { (if (it.from >= 0.9) "90% sure or more" else if (it.from >= 0.7) "70 to 90% sure" else "Less sure") to "${number(it.right)} of ${it.times} right" },
                Register.CHAPTERS.mapNotNull { (chapter, title) -> said.filter { it.first.chapter == chapter }.map { it.second }.takeIf { it.isNotEmpty() }?.let { title to it } },
                register.methods.count { it.compute == "tendency" && here[it.id]?.standing != Standing.RUNS && it.id !in missing },
            )
        }

        private fun told(method: Method, s: Statement, beside: String?, date: (Long) -> String, nameOf: (String) -> String): Said {
            val before = s.kept.lastOrNull()
            val sure = "${percent(s.sure)} sure" + if (s.sure < CLOSE) ", so it may well be the other way" else ""
            return Said(
                method.id, if (method.compute == "phases") "${method.title}: ${s.says.replaceFirstChar { it.lowercase() }}" else s.says,
                listOfNotNull(sure, "from ${days(s.days)}", before?.let { "right ${number(s.right)} of ${times(s.kept.size)}" }).joinToString(", ") + beside?.let { "\n$it" }.orEmpty(),
                s.rival?.takeIf { s.rivalSure >= 0.5 }?.let { "But maybe: $it" },
                listOfNotNull(
                    before?.let { "How that moved" to "${percent(it.sure)} on ${date(it.day)}, ${percent(s.sure)} now" },
                    "What it says of" to if ("yes" in method.with) "Most of the next ${Statements.AHEAD} ${method.with["next"] ?: "days"}" else method.expects,
                    "What it rests on" to days(s.days) + if (s.rests < 0.995) ", which are ${percent(s.rests)} sure themselves" else "",
                    before?.let { "In the ${Statements.AHEAD} days after ${date(it.day)}" to "${it.held} of ${Statements.AHEAD} were like that" },
                    s.rival?.let { "What else it could be" to "$it. ${percent(s.rivalSure)} likely" },
                    "What would change it" to (s.change?.let { "${days(it)} in a row that are the other way" } ?: "Only a long time of other days"),
                ) + s.without.map { w ->
                    "Without ${nameOf(w.source)}" to when {
                        w.sure == null -> "Aniki couldn't tell"
                        w.sure!! < 0.5 -> "It would say the opposite, ${percent(1 - w.sure!!)} sure"
                        percent(w.sure!!) == percent(w.whole) -> "It would be as sure"
                        else -> "It would be ${percent(w.sure!!)} sure after the same days, not ${percent(w.whole)}"
                    } + if (w.scored > 0) ", and right ${number(w.right)} of ${times(w.scored)}" else ""
                },
                if (s.kept.size < 2) null else (s.kept.map { it.sure } + s.sure).takeLast(MONTHS).let { all ->
                    Columns("How sure it was", all, listOf(0 to date(s.kept.takeLast(MONTHS - 1).first().day), all.size - 1 to "Now").filter { (i, _) -> i == 0 || all.size > 3 }, "Every four weeks, from ${percent(all.min())} to ${percent(all.max())}")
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
        private const val MONTHS = 26

        private fun days(n: Int) = if (n == 1) "1 day" else "$n days"
        private fun times(n: Int) = if (n == 1) "1 time" else "$n times"
        private fun percent(x: Double) = "${(x * 100).roundToInt()}%"

        /** Where the days were split evenly a statement was half right. */
        private fun number(x: Double) = if (x == Math.rint(x)) "${x.toInt()}" else "%.1f".format(x)
    }
}

/** What the days say about their owner, by chapter, with how sure that is and how it has kept (S6). */
@Composable
fun PortraitScreen(model: MainModel, actions: Actions, inset: PaddingValues) {
    val both = besides("portrait", model) { model.worked(it).results() } ?: return
    val side = LocalSide.current
    val story = model.story(side)
    val portrait = Portrait.of(both.here.orEmpty(), both.there, side, Register.own, { story.date(it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL) }, actions.nameOf)
    PortraitPage(portrait, actions, inset) { AskBar(model, actions) }
}

@Composable
internal fun PortraitPage(portrait: Portrait, actions: Actions, inset: PaddingValues, ask: @Composable () -> Unit = {}) {
    ListPage(inset) {
        item { Heading("Portrait", "What your days say about you. The days that follow show whether it is true, and you never have to answer anything.") }
        item { ask() }
        if (portrait.chapters.isEmpty()) {
            item { Quiet("Nothing yet. A statement needs some weeks of days.", Modifier.padding(horizontal = EDGE)) }
        } else {
            item { Quiet(portrait.score, Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
            if (portrait.scores.size > 1) item { Facts(portrait.scores, null) {} }
        }
        for ((chapter, said) in portrait.chapters) {
            item { Title(chapter) }
            items(said, key = { it.method }) { SaidCard(it, actions) }
        }
        item { Title("More") }
        item {
            val more = when (portrait.waiting) {
                0 -> ""
                1 -> ". 1 more statement waits for days or for a source"
                else -> ". ${portrait.waiting} more statements wait for days or for a source"
            }
            HitLine(Hit(Page.METHODS, "How it is worked out", "Every method, and what it still waits for$more"), actions)
        }
    }
}

@Composable
private fun SaidCard(said: Said, actions: Actions) {
    var open by rememberSaveable(said.method) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 6.dp)) {
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Show less" else "Show what it rests on") { open = !open }.padding(16.dp)) {
            Text(said.says, style = MaterialTheme.typography.titleMedium)
            Quiet(said.about, Modifier.padding(top = 4.dp))
            said.doubt?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
        }
        if (open) {
            said.moved?.let { ColumnsOf(it) }
            if (said.facts.isNotEmpty()) Facts(said.facts, null) {}
            TextButton(onClick = { actions.open(Page.method(said.method)) }, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { Text("The method and the days behind it") }
        }
    }
}
