package app.aniki.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** What the days say about their owner, by chapter, with how sure that is and how it has kept (S6). [model] has it all in `worked(LocalSide.current)`. */
@Composable
fun PortraitScreen(@Suppress("UNUSED_PARAMETER") model: MainModel, actions: Actions, inset: PaddingValues) = ListPage(inset) {
    item { Heading("Portrait", "What your days say about you will stand here, with how sure it is.") }
    item { Quiet("Nothing yet.", Modifier.padding(horizontal = EDGE)) }
    item { HitLine(Hit(Page.METHODS, "How it is worked out", "Every method, and what it still waits for"), actions) }
}
