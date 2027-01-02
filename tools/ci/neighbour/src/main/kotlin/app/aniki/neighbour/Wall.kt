package app.aniki.neighbour

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Bundle
import android.util.SizeF
import android.view.Gravity
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Plays a home screen that Aniki's widget was added to, in one row and in two. Simulated phones have home screens that
 * can't be driven alike. The cable allows it first: `appwidget grantbind --package app.aniki.neighbour --user 0`.
 */
class Wall : Activity() {
    private val host by lazy { AppWidgetHost(this, 1) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val manager = AppWidgetManager.getInstance(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val density = resources.displayMetrics.density
        val kept = getPreferences(MODE_PRIVATE)
        for (high in HEIGHTS) {
            // It stays the same widget when the screen is made again, as on a real home screen.
            val id = kept.getInt("$high", 0).takeIf { it != 0 && manager.getAppWidgetInfo(it) != null } ?: host.allocateAppWidgetId().also { kept.edit().putInt("$high", it).apply() }
            if (manager.getAppWidgetInfo(id) == null && !manager.bindAppWidgetIdIfAllowed(id, ComponentName("app.aniki", "app.aniki.Widget"))) {
                column.addView(TextView(this).apply { text = "Android doesn't allow this widget." })
                continue
            }
            val view = host.createView(applicationContext, id, manager.getAppWidgetInfo(id))
            // As a home screen does, it names the size on a phone held upright and the one on a phone on its side.
            view.updateAppWidgetSize(Bundle(), listOf(SizeF(WIDE.toFloat(), high.toFloat()), SizeF(2f * WIDE, high.toFloat())))
            column.addView(view, LinearLayout.LayoutParams((WIDE * density).toInt(), (high * density).toInt()).apply { topMargin = (24 * density).toInt() })
        }
        setContentView(column)
    }

    override fun onStart() {
        super.onStart()
        host.startListening()
    }

    override fun onStop() {
        super.onStop()
        host.stopListening()
    }

    private companion object {
        /** With the 8 dp that Android keeps free on each side of a widget, and takes off the size that it tells it. */
        const val WIDE = 316
        val HEIGHTS = listOf(64, 136)
    }
}
