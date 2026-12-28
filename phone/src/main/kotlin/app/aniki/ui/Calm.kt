package app.aniki.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.aniki.R

/** How sure a sentence is, in three steps. The percentage stays behind it. */
enum class Certainty(val dots: Int, val word: String) {
    LOW(1, "Not sure. It may well be the other way"), FAIR(2, "Fairly sure"), HIGH(3, "Quite sure");

    companion object {
        fun of(sure: Double) = if (sure >= 0.85) HIGH else if (sure >= 0.6) FAIR else LOW
    }
}

/** A row over the whole width that opens something more. */
@Composable
fun Into(title: String, about: String?, end: String? = null, open: () -> Unit) =
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = open).padding(horizontal = EDGE, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (about != null) Quiet(about)
        }
        if (end != null) Quiet(end, Modifier.padding(start = 8.dp))
        Icon(painterResource(R.drawable.ic_into), contentDescription = null, modifier = Modifier.padding(start = 8.dp).size(24.dp))
    }

/** A row over the whole width that folds something in or out. */
@Composable
fun Fold(title: String, about: String?, open: Boolean, toggle: () -> Unit) =
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = toggle)
            .semantics { stateDescription = if (open) "Open" else "Closed" }
            .padding(horizontal = EDGE, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (about != null) Quiet(about)
        }
        Icon(painterResource(if (open) R.drawable.ic_up else R.drawable.ic_down), contentDescription = null, modifier = Modifier.padding(start = 8.dp).size(24.dp))
    }

/** How sure a sentence is: a quiet mark of three dots and its word. */
@Composable
fun Sure(certainty: Certainty) {
    val color = MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            for (i in 0 until 3) {
                val fill = Modifier.size(8.dp)
                val dot = if (i < certainty.dots) fill.clip(CircleShape).background(color) else fill.border(1.5.dp, color, CircleShape)
                Box(dot)
            }
        }
        Quiet(certainty.word, Modifier.padding(start = 8.dp))
    }
}
