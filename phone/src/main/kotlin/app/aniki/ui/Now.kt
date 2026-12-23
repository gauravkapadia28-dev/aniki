package app.aniki.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** What is unusual today, in one sentence, and each figure against its range (S5). [model] has it all in `worked(LocalSide.current)`. */
@Composable
fun NowScreen(model: MainModel, actions: Actions, inset: PaddingValues) = ListPage(inset) {
    item { Heading("Now", "What is unusual today will stand here.") }
    item { AskBar(model, actions) }
    item { Quiet("Nothing yet. The numbers of each day are being gathered already.", Modifier.padding(horizontal = EDGE)) }
}
