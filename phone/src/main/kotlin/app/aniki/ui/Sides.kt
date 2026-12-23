package app.aniki.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aniki.engine.Side

/** Which version the screens show. */
val LocalSide = staticCompositionLocalOf { Side.WITH }

/** What the screens call the two versions. */
val Side.title get() = if (this == Side.ALONE) "Devices alone" else "With your entries"

/** The switch between the versions (V6). It is there as soon as something was entered. Before that, both are the same. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SideBar(side: Side, turn: (Side) -> Unit) = FlowRow(Modifier.padding(horizontal = EDGE).semantics { contentDescription = "Which version you see" }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    for (one in listOf(Side.WITH, Side.ALONE)) FilterChip(selected = one == side, onClick = { turn(one) }, label = { Text(one.title) })
}

/** What the version on the screen has, and what the other one has. [there] is null as long as nothing was entered. */
class Beside<T>(val here: T?, val there: T?)

/** Asks both versions, if there are two. */
@Composable
internal fun <T> besides(key: Any?, model: MainModel, every: Long = 60_000, load: suspend (Side) -> T?): Beside<T>? {
    val side = LocalSide.current
    return fresh(key, every) { Beside(load(side), if (model.parted.value) load(side.other) else null) }
}

/** Writes below each value what the other version has instead (V6). */
internal fun List<Pair<String, String>>.beside(others: List<Pair<String, String>>?, side: Side): List<Pair<String, String>> {
    val there = others?.toMap() ?: return this
    return map { (name, value) -> name to if (there[name] == value) value else "$value\n${side.other.title}: ${there[name] ?: "nothing"}" } +
        others.filter { (name, _) -> none { it.first == name } }.map { (name, value) -> name to "Nothing\n${side.other.title}: $value" }
}

/** The same for what was found, or belongs to a day or a place. */
internal fun List<Hits>.besideHits(others: List<Hits>?, side: Side): List<Hits> {
    val there = others?.flatMap { it.some }?.associateBy { it.page } ?: return this
    return map { hits -> Hits(hits.title, hits.some.map { h -> there[h.page]?.takeIf { it.about != h.about }?.let { Hit(h.page, h.title, "${h.about}\n${side.other.title}: ${it.about}") } ?: h }) }
}
