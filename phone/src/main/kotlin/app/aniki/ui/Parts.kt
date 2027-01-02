package app.aniki.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** A part of a life with a colour of its own, in [light] and in [dark]. Its name always stands beside it, because not every eye sees all six apart. */
enum class LifePart(val title: String, val light: Color, val dark: Color, private val chapters: Set<String>) {
    PLACES("Home and places", Color(0xFF1E9190), Color(0xFF56E0BE), setOf("places")),
    SLEEP("Sleep", Color(0xFF1A82FB), Color(0xFF63B3F8), setOf("sleep")),
    PEOPLE("People", Color(0xFF7E2266), Color(0xFFAC6A94), setOf("people")),
    PHONE("The phone", Color(0xFF581FBD), Color(0xFF8E5FFE), setOf("attention")),
    BODY("Body", Color(0xFFA21708), Color(0xFFE74B19), setOf("heart", "illness", "body", "food")),
    HABITS("Habits", Color(0xFFA67810), Color(0xFFF3B109), setOf("mind"));

    /** The colour that goes with the phone's look. It is for small things on the plain page, and never lies on a card. */
    val color: Color @Composable get() = if (isSystemInDarkTheme()) dark else light

    companion object {
        /** The part that a chapter of the register belongs to. Those that are about no part of a life have none. */
        fun of(chapter: String): LifePart? = entries.firstOrNull { chapter in it.chapters }
    }
}

/** The small square before the name of a part. It is square because round dots say how sure something is, and it has no words of its own. */
@Composable
internal fun PartMark(part: LifePart, modifier: Modifier = Modifier) = Box(modifier.size(11.dp).clip(RoundedCornerShape(3.dp)).background(part.color))

/** The name of a part with its square. */
@Composable
internal fun PartName(part: LifePart, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    PartMark(part)
    Text(part.title, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
