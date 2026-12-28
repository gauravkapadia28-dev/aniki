package app.aniki.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.aniki.engine.Span
import kotlin.math.max

/** Today from midnight to midnight, as far as it is known. */
class DayBand(
    val from: Long, val to: Long, val now: Long, val parts: List<Bar>, val ways: List<Bar>, val phone: List<Span>, val plans: List<Bar>,
    /** When nothing was recorded. */
    val unknown: List<Span>,
    /** From midnight until Aniki began, on its first day. */
    val before: Span?,
    val axis: List<Pair<Long, String>>, val says: String,
)

private const val TWO_HOURS = 2 * 60 * 60_000L

/** The day as one band, from midnight to midnight, with its labels above and its hours below. */
@Composable
fun BandOf(band: DayBand, open: () -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium
    val line = with(LocalDensity.current) { measurer.measure("Ag", style).size.height.toDp() }
    val height = line + 6.dp + 56.dp + 6.dp + 9.dp + 8.dp + line
    val tints = tints()
    val scheme = MaterialTheme.colorScheme
    val labelStyle = style.copy(color = scheme.onSurfaceVariant)
    val axisStyle = style.copy(color = scheme.onSurfaceVariant)
    val labels = buildList {
        band.before?.let { add(it.from to "Before Aniki was here") }
        for (bar in band.parts) {
            if (bar.label.isEmpty()) continue
            if (bar.tone == Tone.ASLEEP || (bar.tone != Tone.HOME && bar.to - bar.from >= TWO_HOURS)) add(bar.from to bar.label)
        }
        for (plan in band.plans) if (plan.label.isNotEmpty()) add(plan.from to plan.label)
    }.sortedBy { it.first }
    Canvas(
        Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = EDGE).height(height).semantics { contentDescription = band.says },
    ) {
        val span = (band.to - band.from).toFloat().coerceAtLeast(1f)
        fun x(t: Long): Float = ((t - band.from) / span * size.width).coerceIn(0f, size.width)
        val linePx = measurer.measure("Ag", style).size.height.toFloat()
        val bandTop = linePx + 6.dp.toPx()
        val bandBottom = bandTop + 56.dp.toPx()
        val middle = (bandTop + bandBottom) / 2
        val phoneTop = bandBottom + 6.dp.toPx()
        val phoneBottom = phoneTop + 9.dp.toPx()
        val corner = CornerRadius(5.dp.toPx())
        val nowX = x(band.now)

        // Ground: the part of the day that has come.
        if (nowX > 0f) drawRoundRect(scheme.surfaceContainer, Offset(0f, bandTop), Size(nowX, bandBottom - bandTop), corner)
        // Parts: what filled the day.
        for (bar in band.parts) {
            val a = x(bar.from)
            val b = x(bar.to)
            if (b <= a) continue
            val long = max(b - a - 1.5.dp.toPx(), 1.dp.toPx())
            drawRoundRect(tints.getValue(bar.tone).fill, Offset(a, bandTop), Size(long, bandBottom - bandTop), corner)
        }
        // Ways: the time spent on the way.
        for (bar in band.ways) {
            val a = x(bar.from)
            val b = x(bar.to)
            if (b > a) drawLine(tints.getValue(Tone.WAY).fill, Offset(a, middle), Offset(b, middle), 4.dp.toPx())
        }
        // Hours nobody recorded, and the time before Aniki was here.
        for (gap in band.unknown) hatch(x(gap.from), x(gap.to), scheme.outlineVariant, bandTop, bandBottom)
        band.before?.let { hatch(x(it.from), x(it.to), scheme.outlineVariant, bandTop, bandBottom) }
        // The rest of the day, still to come.
        if (nowX < size.width) drawRoundRect(
            scheme.outline, Offset(nowX, bandTop), Size(size.width - nowX, bandBottom - bandTop), corner,
            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
        )
        // Plans.
        for (plan in band.plans) {
            val a = x(plan.from).coerceAtMost(size.width - 6.dp.toPx())
            val b = x(plan.to)
            drawRoundRect(scheme.primary, Offset(a, bandTop), Size(max(b - a, 6.dp.toPx()), bandBottom - bandTop), corner, style = Stroke(2.dp.toPx()))
        }
        // When the phone was in use.
        for (span in band.phone) {
            val a = x(span.from)
            val b = x(span.to)
            if (b <= a) continue
            drawRect(scheme.primary, Offset(a, phoneTop), Size(max(b - a, 3.dp.toPx()), phoneBottom - phoneTop))
        }
        // Now.
        drawLine(scheme.onSurface, Offset(nowX, bandTop - 6.dp.toPx()), Offset(nowX, phoneBottom), 2.dp.toPx())
        // Labels above the band.
        var lastEnd = Float.NEGATIVE_INFINITY
        for ((t, label) in labels) {
            val text = measurer.measure(label, labelStyle, softWrap = false)
            val start = x(t)
            if (start < lastEnd + 6.dp.toPx()) continue
            if (start + text.size.width > size.width) continue
            drawText(text, topLeft = Offset(start, bandTop - 6.dp.toPx() - text.size.height))
            lastEnd = start + text.size.width
        }
        // Hours below.
        for ((t, name) in band.axis) {
            val text = measurer.measure(name, axisStyle, softWrap = false)
            val start = if (t == band.from) 0f else x(t) - text.size.width / 2f
            drawText(text, topLeft = Offset(start, phoneBottom + 8.dp.toPx()))
        }
    }
}
