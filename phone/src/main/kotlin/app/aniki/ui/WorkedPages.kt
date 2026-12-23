package app.aniki.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Every method there is, with how it stands. */
@Composable
internal fun MethodsPage(model: MainModel, actions: Actions, inset: PaddingValues) {
    val all = besides("methods", model) { model.worked(it).methods() } ?: return
    val side = LocalSide.current
    ListPage(inset) {
        item { Heading("How it is worked out", "Every method that Aniki uses, and how it stands. Tap one to see what it rests on.") }
        hitsOf(all.here.orEmpty().besideHits(all.there, side), actions)
    }
}

@Composable
internal fun MethodPage(id: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    val both = besides(id, model) { model.worked(it).method(id) } ?: return
    val story = both.here ?: return
    val side = LocalSide.current
    ListPage(inset) {
        item { Heading(story.title, story.question) }
        item { Text(story.state, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = EDGE, vertical = 6.dp)) }
        val says = story.says.beside(both.there?.says, side)
        val others = both.there
        val elsewhere = if (others == null || others.words == story.words) null else "${side.other.title}: ${others.words ?: others.state}"
        if (story.words != null || says.isNotEmpty()) item { Title("What came out") }
        item {
            Column(Modifier.padding(horizontal = EDGE)) {
                story.words?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                story.advice?.let { Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 6.dp)) }
                elsewhere?.let { Quiet(it, Modifier.padding(top = 6.dp)) }
            }
        }
        story.picture?.let { item { ColumnsOf(it) } }
        if (says.isNotEmpty()) item { Facts(says, null) {} }
        item { Title("What it rests on") }
        items(story.rests) { HitLine(it, actions) }
        item { Title("About the method") }
        item { Facts(story.about, null) {} }
    }
}

@Composable
internal fun MeasurePage(id: String, model: MainModel, actions: Actions, inset: PaddingValues) {
    val both = besides(id, model) { model.worked(it).measure(id) } ?: return
    val story = both.here ?: return
    val side = LocalSide.current
    ListPage(inset) {
        item { Heading(story.title, "A number for each day, from the first of its sources that saw enough of it.") }
        item { Facts(story.ways, null) {} }
        item { Title("Day by day") }
        if (story.days.isEmpty()) item { Quiet("Nothing yet.", Modifier.padding(horizontal = EDGE)) }
        items(listOf(Hits("", story.days)).besideHits(both.there?.let { listOf(Hits("", it.days)) }, side).single().some) { HitLine(it, actions) }
    }
}

@Composable
internal fun FigurePage(id: String, day: Long, model: MainModel, actions: Actions, inset: PaddingValues) {
    val both = besides(id to day, model) { model.worked(it).figure(id, day) } ?: return
    val story = both.here ?: return
    val side = LocalSide.current
    ListPage(inset) {
        item { Heading(story.title, "Aniki worked this out. It isn't a reading.") }
        item { Facts(story.facts.beside(both.there?.facts, side), "Day" to "All of that day") { actions.open(Page.day(day)) } }
        if (story.entries.isNotEmpty()) item { Title("What it rests on") }
        items(story.entries) { HitLine(it, actions) }
    }
}
