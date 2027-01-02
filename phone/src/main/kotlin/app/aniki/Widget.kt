package app.aniki

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import app.aniki.ui.DayBand
import app.aniki.ui.Tone
import app.aniki.ui.tints
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** The widget on the home screen (S24). Android calls it when one is added, when its size changes and after a restart. Until it is drawn it says "Open Aniki". */
class Widget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = again(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = again(context)

    private fun again(context: Context) {
        (context.applicationContext as? Aniki)?.widgets?.soon()
    }
}

/**
 * Draws the widgets that there are. What they say is only worked out while the screen is on and somebody has added one,
 * and they are only drawn again when they would say something else or are a quarter of an hour old.
 */
class Widgets(
    private val context: Context,
    private val says: () -> WidgetSays,
    private val awake: () -> Boolean = { context.getSystemService(PowerManager::class.java).isInteractive },
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val ids: () -> IntArray = { manager(context)?.getAppWidgetIds(ComponentName(context, Widget::class.java)) ?: IntArray(0) },
    private val put: (Int, RemoteViews) -> Unit = { id, views -> manager(context)?.updateAppWidget(id, views) },
) {
    private val worker by lazy { Executors.newSingleThreadExecutor { Thread(it, "widget") } }
    private var last: WidgetSays? = null
    private var drawn = 0L

    /** Draws them on a thread of its own, at once when it is done [anew] and otherwise if it is time. */
    fun soon(anew: Boolean = true) = worker.execute { draw(anew) }

    /** Returns whether anything was drawn. */
    @Synchronized
    fun draw(anew: Boolean = false): Boolean {
        if (!awake()) return false
        val all = ids()
        if (all.isEmpty()) return false
        // The recorder runs in the same process, so nothing that goes wrong with a picture may end it.
        val fresh = runCatching(says).getOrNull() ?: return false
        if (!anew && last?.let { same(it, fresh) } == true && now() - drawn < QUARTER) return false
        for (id in all) runCatching { put(id, views(id, fresh)) }
        last = fresh
        drawn = now()
        return true
    }

    private fun views(id: Int, says: WidgetSays): RemoteViews {
        val options = manager(context)?.getAppWidgetOptions(id) ?: Bundle.EMPTY
        // On a lock screen anybody can read it, so there it says no more than with Aniki's own lock on.
        val locked = options.getInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY) and AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD != 0
        val shown = if (locked) WidgetSays(LOCKED, says.at, null) else says
        // The home screen names the sizes it can have: one for a phone held upright, one for a phone on its side, and so on.
        @Suppress("DEPRECATION")
        val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().distinct().take(4).ifEmpty { listOf(SizeF(WIDE, LOW), SizeF(WIDE, HIGH)) }
        return RemoteViews(sizes.associateWith { one(shown, (it.width - BESIDE).toInt().coerceAtLeast(1), it.height) })
    }

    /** One size of it, [height] dp high and its strip [wide] dp wide. Where there is room, the hours stand below the strip. */
    internal fun one(says: WidgetSays, wide: Int, height: Float) = RemoteViews(context.packageName, R.layout.widget).apply {
        val high = height >= HIGH
        val metrics = context.resources.displayMetrics
        // How much larger than usual its letters come out.
        val letters = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LETTERS, metrics) / (LETTERS * metrics.density)
        // About how wide the sentence is, without drawing it.
        val lines = if (high && says.line.length * LETTER * letters > wide - TIME * letters) 2 else 1
        // On the lowest heights the strip gives way first, so that the sentence isn't cut.
        val strip = if (high) tall(true) else (height - ABOVE - LEAST).coerceIn(tall(false) / 2, tall(false))
        val room = (height - ABOVE - if (says.band == null) 0f else strip).coerceAtLeast(1f)
        val row = (LINE * lines * letters).coerceAtMost(room)
        setViewLayoutHeight(R.id.row, row, TypedValue.COMPLEX_UNIT_DIP)
        setViewLayoutMargin(R.id.row, RemoteViews.MARGIN_TOP, if (says.band == null) 0f else (room - row).coerceIn(0f, GAP), TypedValue.COMPLEX_UNIT_DIP)
        setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(context, 0, Intent(TO_NOW, null, context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        setTextViewText(R.id.line, says.line)
        setInt(R.id.line, "setMaxLines", lines)
        val band = says.band
        setTextViewText(R.id.at, if (band == null) "" else says.at)
        // In one row there is no room for larger letters. The sentence beside it takes the size that fits by itself.
        setTextViewTextSize(R.id.at, if (high) TypedValue.COMPLEX_UNIT_SP else TypedValue.COMPLEX_UNIT_DIP, 12f)
        setViewVisibility(R.id.band, if (band == null) View.GONE else View.VISIBLE)
        if (band != null) {
            setViewLayoutHeight(R.id.band, strip, TypedValue.COMPLEX_UNIT_DIP)
            // Both go along, so that it changes with the phone between light and dark without being drawn again.
            setIcon(R.id.band, "setImageIcon", Icon.createWithBitmap(picture(band, wide, high, dark = false)), Icon.createWithBitmap(picture(band, wide, high, dark = true)))
            setContentDescription(R.id.band, band.says)
        }
    }

    /** The day as [app.aniki.ui.BandOf] draws it, without the labels and the line about the phone. */
    internal fun picture(band: DayBand, wide: Int, high: Boolean, dark: Boolean): Bitmap {
        val density = context.resources.displayMetrics.density
        // Never over a megabyte, or Android would refuse it.
        val scale = min(density, sqrt(LARGEST / (4f * wide * tall(high))))
        val bitmap = Bitmap.createBitmap((wide * scale).toInt().coerceAtLeast(1), (tall(high) * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        val tints = tints(scheme, dark)
        val (width, foot) = bitmap.width.toFloat() to (if (high) 40 else 16) * scale
        val span = (band.to - band.from).toFloat().coerceAtLeast(1f)
        fun x(t: Long) = ((t - band.from) / span * width).coerceIn(0f, width)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun block(a: Float, b: Float, color: Int, line: Float = 0f, dashed: Boolean = false) {
            if (b <= a) return
            paint.color = color
            paint.style = if (line > 0) Paint.Style.STROKE else Paint.Style.FILL
            paint.strokeWidth = line
            paint.pathEffect = if (dashed) DashPathEffect(floatArrayOf(4 * scale, 3 * scale), 0f) else null
            val half = line / 2
            canvas.drawRoundRect(RectF(a + half, half, b - half, foot - half), 4 * scale, 4 * scale, paint)
        }
        fun hatch(a: Float, b: Float) {
            if (b <= a) return
            canvas.save()
            canvas.clipRect(a, 0f, b, foot)
            paint.color = scheme.outlineVariant.toArgb()
            paint.strokeWidth = scale
            paint.pathEffect = null
            var from = a - foot
            while (from < b) {
                canvas.drawLine(from, foot, from + foot, 0f, paint)
                from += 5 * scale
            }
            canvas.restore()
        }
        val until = x(band.now)
        block(0f, until, scheme.surfaceContainer.toArgb())
        for (bar in band.parts) x(bar.from).let { a -> if (bar.to > bar.from) block(a, max(x(bar.to) - 1.5f * scale, a + scale), tints.getValue(bar.tone).fill.toArgb()) }
        paint.pathEffect = null
        paint.color = tints.getValue(Tone.WAY).fill.toArgb()
        paint.strokeWidth = (if (high) 4 else 3) * scale
        for (bar in band.ways) if (bar.to > bar.from) canvas.drawLine(x(bar.from), foot / 2, x(bar.to), foot / 2, paint)
        for (gap in band.unknown + listOfNotNull(band.before)) hatch(x(gap.from), x(gap.to))
        block(until, width, scheme.outline.toArgb(), line = scale, dashed = true)
        for (plan in band.plans) x(plan.from).coerceAtMost(width - 6 * scale).let { a -> block(a, max(x(plan.to), a + 6 * scale), scheme.primary.toArgb(), line = 2 * scale) }
        paint.style = Paint.Style.FILL
        paint.pathEffect = null
        paint.color = scheme.onSurface.toArgb()
        canvas.drawRect(until.coerceAtMost(width - 2 * scale), 0f, until.coerceAtMost(width - 2 * scale) + 2 * scale, foot, paint)
        if (high) {
            paint.color = scheme.onSurfaceVariant.toArgb()
            paint.textSize = 12 * scale
            for ((t, name) in band.axis) canvas.drawText(name, (x(t) - if (t == band.from) 0f else paint.measureText(name) / 2).coerceIn(0f, max(0f, width - paint.measureText(name))), foot + 14 * scale, paint)
        }
        return bitmap
    }

    companion object {
        private const val QUARTER = 15 * 60_000L

        /** The sizes in dp: four columns, one row, and from where on the hours have room. */
        private const val WIDE = 250f
        private const val LOW = 40f
        private const val HIGH = 100f

        /** What the layout leaves free on the left and the right together. */
        private const val BESIDE = 36

        /** The same above and below, and between the strip and the sentence where there is room for it. */
        private const val ABOVE = 6f
        private const val GAP = 8f

        /** The letters of the sentence, one line of it, one letter, and the time beside it, with letters of the usual size. */
        private const val LETTERS = 14f
        private const val LINE = 19f

        /** What the smallest letters of the sentence need, which is 11 dp high. */
        private const val LEAST = 14f
        private const val LETTER = 7f
        private const val TIME = 60f
        private const val LARGEST = 1_000_000f

        private fun tall(high: Boolean) = if (high) 58f else 16f

        /** Null on a phone whose home screen has no widgets. */
        private fun manager(context: Context): AppWidgetManager? = AppWidgetManager.getInstance(context)

        /** Whether two say the same. The day goes on all the time, so how far it has come makes no difference. */
        internal fun same(a: WidgetSays, b: WidgetSays): Boolean {
            fun shape(band: DayBand?) = band?.let { one -> (one.parts + one.ways + one.plans).map { it.from to it.tone } }
            return a.line == b.line && shape(a.band) == shape(b.band)
        }
    }
}
